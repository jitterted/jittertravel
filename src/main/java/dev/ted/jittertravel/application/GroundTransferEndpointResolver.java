package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.AirportCityResolver;
import dev.ted.jittertravel.domain.AirportCode;
import dev.ted.jittertravel.domain.AirportZoneResolver;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.FlightId;
import dev.ted.jittertravel.domain.ConferenceId;
import dev.ted.jittertravel.domain.GatheringId;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.TransferEndpointWindow;
import dev.ted.jittertravel.domain.InvalidAirportCode;
import dev.ted.jittertravel.domain.LocationZoneResolver;
import dev.ted.jittertravel.domain.Place;
import dev.ted.jittertravel.domain.PrivateEventId;
import dev.ted.jittertravel.domain.TrainStationAddress;
import dev.ted.jittertravel.domain.TrainTripId;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZoneResolutionException;
import dev.ted.jittertravel.domain.ZonedTimestamp;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Turns a ground-transfer form token into a resolved {@link TransferEndpoint}. Ted never types an
 * address (D3): each end is picked from something the app already knows.
 *
 * <table>
 *   <tr><th>Token</th><th>Resolves to</th></tr>
 *   <tr><td>{@code airport:DEN:<flightId>}<br>{@code airport:DEN}</td>
 *       <td>the code {@code DEN}, the city from {@link AirportCityResolver}, and the airport's zone.
 *           The place is what the schedule matches, as ever (D3); the leg is kept only as the
 *           endpoint's source, so the transfer can be told when that flight moves or goes</td></tr>
 *   <tr><td>{@code hotel:<bookingId>}</td>
 *       <td>the hotel's name and its {@link Address} copied <em>verbatim</em> (including
 *           {@code locationForMatching}), and the zone its address resolves to</td></tr>
 *   <tr><td>{@code train:<tripId>:arrival}<br>{@code train:<tripId>:departure}</td>
 *       <td>that end's station name and city, and the zone carried on the trip's own
 *           {@code ZonedTimestamp} — resolved once at booking, never looked up again (D5)</td></tr>
 *   <tr><td>{@code gathering:<gatheringId>}</td>
 *       <td>the gathering's venue name and its {@link Address} verbatim, and the zone it was
 *           entered in</td></tr>
 *   <tr><td>{@code conference:<conferenceId>}</td>
 *       <td>the conference's venue name and {@link Address} verbatim, and the zone it was entered
 *           in — refused once the conference has been dropped</td></tr>
 *   <tr><td>{@code private-event:<privateEventId>}</td>
 *       <td>the event's venue name and {@link Address} verbatim, with the matching city the
 *           schedule uses, and the zone it was entered in — refused once it is cancelled</td></tr>
 * </table>
 *
 * A trip has two stations, so the end is part of the token; a hotel names one place, so its is not
 * (D7). An airport names one place too, and its leg is in the token for a different reason
 * entirely — see {@link #airportToken}.
 *
 * There is deliberately <strong>no free-text fallback</strong> (D12): a transfer whose end is a bare
 * venue cannot be recorded yet, rather than being recorded as an unmatched string that the schedule
 * timeline could never line up with anything.
 * <p>
 * Resolution happens server-side at submit time, and the address is <strong>snapshotted into the
 * command</strong>, never referenced live — changing the hotel later must not silently rewrite a
 * transfer already recorded. Each end also carries an {@link EndpointSource} naming the booking,
 * leg or event it came from: the snapshot answers "what did I plan", the source "is it still true"
 * ({@code docs/GroundTransferEndpointReferencesPlan.md}).
 */
public class GroundTransferEndpointResolver {

    private static final String AIRPORT_PREFIX = "airport:";
    static final String HOTEL_PREFIX = "hotel:";
    private static final String TRAIN_PREFIX = "train:";
    static final String GATHERING_PREFIX = "gathering:";
    static final String CONFERENCE_PREFIX = "conference:";
    static final String PRIVATE_EVENT_PREFIX = "private-event:";

    private static final String ARRIVAL_SUFFIX = ":arrival";
    private static final String DEPARTURE_SUFFIX = ":departure";

    private final HotelDetailsViewProjector hotelDetails;
    private final TrainDetailsViewProjector trainDetails;
    private final GatheringDetailsViewProjector gatheringDetails;
    private final ConferenceProjector conferenceDetails;
    private final AirportCityResolver airportCities;
    private final AirportZoneResolver airportZones;
    private final LocationZoneResolver locationZones;
    private final TransferEndpointProjector transferEndpoints;

    public GroundTransferEndpointResolver(HotelDetailsViewProjector hotelDetails,
                                          TrainDetailsViewProjector trainDetails,
                                          GatheringDetailsViewProjector gatheringDetails,
                                          ConferenceProjector conferenceDetails,
                                          AirportCityResolver airportCities,
                                          AirportZoneResolver airportZones,
                                          LocationZoneResolver locationZones,
                                          TransferEndpointProjector transferEndpoints) {
        this.hotelDetails = hotelDetails;
        this.trainDetails = trainDetails;
        this.gatheringDetails = gatheringDetails;
        this.conferenceDetails = conferenceDetails;
        this.airportCities = airportCities;
        this.airportZones = airportZones;
        this.locationZones = locationZones;
        this.transferEndpoints = transferEndpoints;
    }

    /**
     * The window the form offered for this token as the origin, if it offered one. A bare
     * {@code airport:DEN} offered none, so it has none, and the date rule then has nothing to say.
     */
    public Optional<TransferEndpointWindow> originWindow(String token) {
        return transferEndpoints.windowOf(token, true);
    }

    /** As {@link #originWindow}, for the destination side. */
    public Optional<TransferEndpointWindow> destinationWindow(String token) {
        return transferEndpoints.windowOf(token, false);
    }

    /**
     * The token a station endpoint submits — {@code train:<tripId>:arrival} (D7). A trip has two
     * stations, so unlike an airport the end has to be part of the token; it is built here, beside
     * the code that takes it apart again, so the two cannot drift.
     */
    public static String trainToken(TrainTripId tripId, TransferEnd end) {
        return TRAIN_PREFIX + tripId.id()
               + (end == TransferEnd.TRAIN_ARRIVAL ? ARRIVAL_SUFFIX : DEPARTURE_SUFFIX);
    }

    /**
     * The token a flight leg's airport submits — {@code airport:DEN:<flightId>}. The airport is the
     * place; the flight id says <em>which leg</em> offered it. It was added for the form, and is
     * now also the source the write path records (below).
     * <p>
     * <strong>Why a leg at all, when a transfer is between places (D3).</strong> An option's
     * {@code value} is what a {@code <select>} is selected <em>by</em>. Two legs out of DEN used to
     * be two options carrying one token, so {@code th:field} marked <em>both</em>
     * {@code selected="selected"} and the browser took the last — a form preselected from a Sep 28
     * gap displayed the Oct 15 flight, while the value it submitted and the times it filled in were
     * the right ones (2026-09-12). The place cannot identify the option, so the option carries the
     * occurrence too.
     * <p>
     * <strong>Since 2026-11-26 the leg is load-bearing:</strong> it becomes the end's
     * {@link EndpointSource}, the flight whose cancellation or move makes the transfer stale. A bare
     * {@code airport:DEN} still resolves to the same airport, pointing at no flight. Where "is this
     * the same place?" is asked, ask {@link #placeToken}.
     */
    public static String airportToken(AirportCode airport, FlightId flightId) {
        return AIRPORT_PREFIX + airport.code() + ":" + flightId.id();
    }

    /**
     * The token the option an end was picked from carries: the inverse of what {@link #resolveOrigin}
     * and {@link #resolveDestination} read, kept beside them so the two cannot drift. The Change form
     * opens on it. An end pointing at nothing has no option to open on.
     *
     * @param airportCode the end's airport code, which a flight's token names; ignored otherwise
     */
    public static Optional<String> tokenOf(EndpointSource source, String airportCode) {
        return Optional.ofNullable(switch (source) {
            case EndpointSource.None _ -> null;
            case EndpointSource.Hotel hotel -> HOTEL_PREFIX + hotel.hotelBookingId().id();
            case EndpointSource.FlightArrival flight -> AIRPORT_PREFIX + airportCode + ":" + flight.flightId().id();
            case EndpointSource.FlightDeparture flight -> AIRPORT_PREFIX + airportCode + ":" + flight.flightId().id();
            case EndpointSource.TrainArrival train -> TRAIN_PREFIX + train.trainTripId().id() + ARRIVAL_SUFFIX;
            case EndpointSource.TrainDeparture train -> TRAIN_PREFIX + train.trainTripId().id() + DEPARTURE_SUFFIX;
            case EndpointSource.Gathering gathering -> GATHERING_PREFIX + gathering.gatheringId().id();
            case EndpointSource.Conference conference -> CONFERENCE_PREFIX + conference.conferenceId().id();
            case EndpointSource.PrivateEvent privateEvent -> PRIVATE_EVENT_PREFIX + privateEvent.privateEventId().id();
        });
    }

    /**
     * The part of a token that names the place, with an airport's leg dropped — what the
     * two-different-places rule compares, because landing at DEN on one flight and leaving from DEN
     * on another is still a transfer that goes nowhere. {@code null} comes back unchanged.
     * <p>
     * <strong>Normalized exactly as {@link #resolve} reads it</strong>, or two spellings of one place
     * compare as two places and the rule is walked round: an airport code is trimmed and upper-cased
     * as {@link #parseAirportCode} does, and every other token is lower-cased, because the ids in
     * {@code hotel:} and {@code train:} tokens are UUIDs and {@code UUID.fromString} reads either
     * case. The form never offers two spellings; a hand-made POST can.
     */
    public static String placeToken(String token) {
        if (token == null) {
            return null;
        }
        if (!token.startsWith(AIRPORT_PREFIX)) {
            return token.toLowerCase(Locale.ENGLISH);
        }
        return AIRPORT_PREFIX + codePartOf(token.substring(AIRPORT_PREFIX.length()))
                .trim()
                .toUpperCase(Locale.ENGLISH);
    }

    /**
     * The end the transfer leaves from. An airport left from is the airport a flight landed at, so
     * its leg is recorded as that flight's arrival.
     *
     * @throws UnknownTransferEndpoint when the token has no recognized prefix, or names a hotel
     *         booking that no longer exists (cancelled between GET and POST).
     * @throws ZoneResolutionException when the airport code or the hotel's address is one the
     *         curated tables do not know.
     */
    public TransferEndpoint resolveOrigin(String token) {
        return resolve(token, TransferSide.ORIGIN);
    }

    /** The end the transfer goes to; an airport reached is where a flight departs from. */
    public TransferEndpoint resolveDestination(String token) {
        return resolve(token, TransferSide.DESTINATION);
    }

    /**
     * {@code side} matters only for an airport: a station's token names its own end, and every
     * other kind is one place whichever side it is on.
     */
    private TransferEndpoint resolve(String token, TransferSide side) {
        if (token == null || token.isBlank()) {
            throw new UnknownTransferEndpoint("Pick a place for each end");
        }
        if (token.startsWith(AIRPORT_PREFIX)) {
            return airportEndpoint(token.substring(AIRPORT_PREFIX.length()), side);
        }
        if (token.startsWith(HOTEL_PREFIX)) {
            return hotelEndpoint(token.substring(HOTEL_PREFIX.length()));
        }
        if (token.startsWith(TRAIN_PREFIX)) {
            return stationEndpoint(token.substring(TRAIN_PREFIX.length()), token);
        }
        if (token.startsWith(GATHERING_PREFIX)) {
            return gatheringEndpoint(token.substring(GATHERING_PREFIX.length()));
        }
        if (token.startsWith(CONFERENCE_PREFIX)) {
            return conferenceEndpoint(token.substring(CONFERENCE_PREFIX.length()), token);
        }
        if (token.startsWith(PRIVATE_EVENT_PREFIX)) {
            return privateEventEndpoint(token.substring(PRIVATE_EVENT_PREFIX.length()), token);
        }
        throw new UnknownTransferEndpoint(
                "Not an airport, a booked hotel, a train station, a gathering, a conference or a "
                + "private event: " + token);
    }

    /**
     * A private event's venue and address, snapshotted verbatim for the same reason a hotel's is —
     * with the matching city the schedule uses, which the endpoint read model already applied. The
     * read model is asked rather than a details projector because it holds exactly that, and
     * because it forgets a cancelled event, so a stale token is refused for free.
     * <p>
     * The venue name is private, as a hotel's is: it reaches the owner's label and the event, never
     * the public calendar, which reads a transfer's endpoints as a code or a city with its US
     * state or country, and nothing else.
     */
    private TransferEndpoint privateEventEndpoint(String rawPrivateEventId, String wholeToken) {
        PrivateEventId privateEventId = parsePrivateEventId(rawPrivateEventId, wholeToken);
        return transferEndpoints.privateEventEndpoint(privateEventId)
                .orElseThrow(() -> new UnknownTransferEndpoint(
                        "That private event is no longer available"));
    }

    private PrivateEventId parsePrivateEventId(String rawPrivateEventId, String wholeToken) {
        try {
            return PrivateEventId.of(UUID.fromString(rawPrivateEventId));
        } catch (IllegalArgumentException e) {
            throw new UnknownTransferEndpoint("Not a private event: " + wholeToken);
        }
    }

    /**
     * A conference's venue and {@link Address}, copied verbatim as a gathering's is, in the zone the
     * conference was entered in. Unlike the others, a conference can be <em>dropped</em> — declined,
     * or rejected where acceptance was the way in — and its details outlive that, so the endpoint
     * read model is asked first: a venue that is no longer offered is no longer somewhere to go.
     */
    private TransferEndpoint conferenceEndpoint(String rawConferenceId, String wholeToken) {
        ConferenceId conferenceId = parseConferenceId(rawConferenceId, wholeToken);
        if (!transferEndpoints.offers(wholeToken.toLowerCase(Locale.ENGLISH))) {
            throw new UnknownTransferEndpoint("That conference is no longer available");
        }
        ConferenceDetailView conference = conferenceDetails.detailById(conferenceId)
                .orElseThrow(() -> new UnknownTransferEndpoint(
                        "That conference is no longer available"));
        return new TransferEndpoint("", conference.venueName(), conference.venueAddress(),
                conference.startDate().zone(),
                new EndpointSource.Conference(conferenceId));
    }

    private ConferenceId parseConferenceId(String rawConferenceId, String wholeToken) {
        try {
            return ConferenceId.of(UUID.fromString(rawConferenceId));
        } catch (IllegalArgumentException e) {
            throw new UnknownTransferEndpoint("Not a conference: " + wholeToken);
        }
    }

    /**
     * A gathering's venue and {@link Address}, copied verbatim for the same reason a hotel's is —
     * {@code locationForMatching} is what the schedule matches the transfer against. The zone is
     * the one the gathering was entered in, so it cannot fail to resolve. The name is the venue,
     * which is what the transfer's own record says about a place; the title is the form's label.
     */
    private TransferEndpoint gatheringEndpoint(String rawGatheringId) {
        GatheringId gatheringId = parseGatheringId(rawGatheringId);
        GatheringDetailsView gathering = gatheringDetails.findById(gatheringId)
                .orElseThrow(() -> new UnknownTransferEndpoint(
                        "That gathering is no longer available"));
        return new TransferEndpoint("", gathering.venueName(), gathering.location(),
                gathering.startsAt().zone(),
                new EndpointSource.Gathering(gatheringId));
    }

    private GatheringId parseGatheringId(String rawGatheringId) {
        try {
            return GatheringId.of(UUID.fromString(rawGatheringId));
        } catch (IllegalArgumentException e) {
            throw new UnknownTransferEndpoint("Not a gathering: " + GATHERING_PREFIX + rawGatheringId);
        }
    }

    private TransferEndpoint airportEndpoint(String rawEndpoint, TransferSide side) {
        AirportCode airport = parseAirportCode(codePartOf(rawEndpoint));
        EndpointSource source = legOf(rawEndpoint, side);
        // The same derivation the gap report and the options list use, so what gets frozen into the
        // event is the place the schedule will look for when it decides the gap is closed.
        String city = Place.of(airport, airportCities).value();
        // Throws ZoneResolutionException for a well-formed code the curated table does not know,
        // which is the only way an airport token can be stale — the options only ever offer
        // airports that appear on a booked flight.
        // The table's whole place, so the frozen endpoint names its country and state; a city alone
        // is what left four DEN transfers with no country (docs/LocationDataCleanupPlan.md §4.3).
        Address address = airportCities.addressFor(airport.code())
                                       .orElse(new Address("", city, "", "", "", city));
        return new TransferEndpoint(airport.code(), "", address, airportZones.resolve(airport), source);
    }

    /**
     * The flight an airport token's leg names, as the arrival it was left from or the departure it
     * was reached for. A bare {@code airport:DEN} names no flight and points at nothing. The leg was
     * only ever for the form; now it is what can be cancelled or moved under the transfer, so one
     * that is not a flight id is refused rather than stored.
     */
    private static EndpointSource legOf(String rawEndpoint, TransferSide side) {
        int leg = rawEndpoint.indexOf(':');
        if (leg < 0) {
            return EndpointSource.NONE;
        }
        try {
            FlightId flightId = FlightId.of(UUID.fromString(rawEndpoint.substring(leg + 1)));
            return side == TransferSide.ORIGIN
                    ? new EndpointSource.FlightArrival(flightId)
                    : new EndpointSource.FlightDeparture(flightId);
        } catch (IllegalArgumentException e) {
            throw new UnknownTransferEndpoint("Not an airport: " + AIRPORT_PREFIX + rawEndpoint);
        }
    }

    /**
     * The code out of an airport token's tail, dropping the leg {@link #airportToken} appends. A
     * tail with no leg is the whole of it, which is what keeps a bare {@code airport:DEN}
     * resolvable.
     */
    private static String codePartOf(String rawEndpoint) {
        int leg = rawEndpoint.indexOf(':');
        return leg < 0 ? rawEndpoint : rawEndpoint.substring(0, leg);
    }

    private AirportCode parseAirportCode(String rawCode) {
        try {
            return AirportCode.of(rawCode.trim().toUpperCase(Locale.ENGLISH));
        } catch (InvalidAirportCode e) {
            throw new UnknownTransferEndpoint("Not an airport: " + AIRPORT_PREFIX + rawCode);
        }
    }

    private TransferEndpoint hotelEndpoint(String rawBookingId) {
        HotelBookingId bookingId = parseBookingId(rawBookingId);
        HotelDetailsView hotel = hotelDetails.findById(bookingId)
                .orElseThrow(() -> new UnknownTransferEndpoint(
                        "That hotel booking is no longer available — it may have been canceled"));
        // The address is copied verbatim, locationForMatching included: that field is what the
        // schedule timeline matches the transfer against, so re-deriving it here could silently
        // disagree with the stay it is meant to connect to.
        return new TransferEndpoint("", hotel.hotelName(), hotel.address(),
                locationZones.resolve(hotel.address()),
                new EndpointSource.Hotel(bookingId));
    }

    /**
     * A station endpoint, from {@code <tripId>:arrival} or {@code <tripId>:departure}.
     * <p>
     * The zone comes from the trip's own {@code ZonedTimestamp}, resolved at booking time by
     * {@code StationZone} (D5) — never from the curated table. So unlike the airport and hotel
     * branches this one cannot raise {@link ZoneResolutionException}, and it cannot disagree with
     * the train leg the transfer is being recorded next to.
     * <p>
     * The station's {@code name} is private exactly as a hotel's is, and the {@code Address} is
     * built with the same {@link Place} the gap report uses, so the write path and the report cannot
     * disagree about where the hop ended.
     */
    private TransferEndpoint stationEndpoint(String rawEndpoint, String wholeToken) {
        boolean arrival = rawEndpoint.endsWith(ARRIVAL_SUFFIX);
        boolean departure = rawEndpoint.endsWith(DEPARTURE_SUFFIX);
        if (!arrival && !departure) {
            throw new UnknownTransferEndpoint("Not a train station: " + wholeToken);
        }
        String rawTripId = rawEndpoint.substring(0, rawEndpoint.lastIndexOf(':'));
        TrainTripId tripId = parseTripId(rawTripId, wholeToken);
        TrainDetailsView trip = trainDetails.findById(tripId)
                .orElseThrow(() -> new UnknownTransferEndpoint(
                        "That train trip is no longer available"));
        TrainStationAddress station = arrival ? trip.arrivalStation() : trip.departureStation();
        ZonedTimestamp moment = arrival ? trip.arrivalDateTime() : trip.departureDateTime();
        return new TransferEndpoint("", station.name(),
                new Address("", station.city(), "", "", station.country(),
                        Place.of(station).value()),
                moment.zone(),
                arrival ? new EndpointSource.TrainArrival(tripId)
                        : new EndpointSource.TrainDeparture(tripId));
    }

    private TrainTripId parseTripId(String rawTripId, String wholeToken) {
        try {
            return TrainTripId.of(UUID.fromString(rawTripId));
        } catch (IllegalArgumentException e) {
            throw new UnknownTransferEndpoint("Not a train station: " + wholeToken);
        }
    }

    private HotelBookingId parseBookingId(String rawBookingId) {
        try {
            return HotelBookingId.of(UUID.fromString(rawBookingId));
        } catch (IllegalArgumentException e) {
            throw new UnknownTransferEndpoint("Not a booked hotel: " + HOTEL_PREFIX + rawBookingId);
        }
    }
}
