package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.*;
import dev.ted.jittertravel.infrastructure.EventStreamConsumer;
import dev.ted.jittertravel.infrastructure.StoredEvent;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * Turns the event stream into the {@code /schedule-problems} read models.
 * <p>
 * Detection itself lives in {@link ScheduleTimeline}: this class only holds the current state of
 * every located thing — legs, stays, conferences, gatherings, private events — and hands it over.
 * <strong>Any entry kind that has a location must be handled here</strong>, or it becomes invisible
 * to the location trace and silently breaks every problem after it; {@code
 * LocatedEventsReachScheduleProblemsTest} enforces that. See
 * {@code docs/archived/ScheduleProblemsRewritePlan.md}.
 *
 * <p><strong>A conference leaves the schedule when it is dropped, and only then.</strong> Three
 * things can drop one, and the third is why this projector folds {@link ConferenceState} rather
 * than watching for a removal event: the organizers cancel it, Ted declines it, or a
 * {@code TalkRejected} arrives at a conference where acceptance was the way in — and that last one
 * is <em>derived</em>, with no event to say so. Before this fold, such a conference left both
 * calendars and the dashboard while still asking here for a hotel and raising city conflicts for a
 * trip Ted was no longer taking. This is the fourth read model to ask that question, so it asks the
 * shared rules rather than restating them.
 *
 * <p><strong>A conference Ted has not committed to still occupies the schedule</strong> (Ted,
 * 2026-08-23) — {@code WATCHING} is not {@code NOT_GOING}, and the "Maybe" chip goes on raising
 * problems. That is not an oversight to tidy up later: {@link #awayDays()} is built from this same
 * timeline and is <strong>commitment-blind by decision</strong> — "if it is on the schedule, it
 * counts as away… a future reader should not fix the two into agreement"
 * ({@code docs/archived/CalendarAwayBandPlan.md}, decision 5). Filtering to committed conferences
 * here would quietly empty the away band on the one page anonymous visitors can see.
 */
public class ScheduleGapProjector implements EventStreamConsumer {

    private final AirportCityResolver cityResolver;
    private final HomeCities homeCities;
    private final Map<FlightId, ScheduleTimeline.Movement> flightLegs = new ConcurrentHashMap<>();
    private final Map<TrainTripId, ScheduleTimeline.Movement> trainLegs = new ConcurrentHashMap<>();
    private final Map<GroundTransferId, ScheduleTimeline.Movement> groundTransfers = new ConcurrentHashMap<>();
    private final Map<HotelBookingId, ScheduleTimeline.Stay> hotelStays = new ConcurrentHashMap<>();
    private final Map<ConferenceId, TrackedConference> conferences = new ConcurrentHashMap<>();
    private final Map<GatheringId, ScheduleTimeline.Occupancy> gatherings = new ConcurrentHashMap<>();
    private final Map<PrivateEventId, ScheduleTimeline.Occupancy> privateEvents = new ConcurrentHashMap<>();
    private final Set<ClearedConflict> clearedConflicts = new HashSet<>();
    // Places Ted added to his home area, lowercased key → the spelling he added it with. Ordered so
    // the home area is built the same way on every replay.
    private final Map<String, String> addedHomePlaces = new LinkedHashMap<>();

    // For the outdated-endpoint check (docs/GroundTransferEndpointReferencesPlan.md). A ride keeps
    // the whole event, because its snapshot and its sources are what get compared; what was
    // cancelled keeps the name it went by and how it went, since the ride must still say "Motel One
    // Berlin-Alexanderplatz was canceled" after the stay itself has left the maps above. And the
    // venue of whatever can move to another building under the ride (M6).
    private final Map<GroundTransferId, GroundTransferSnapshot> plannedTransfers = new ConcurrentHashMap<>();
    // A "Still fine" (D2d) re-plans one end around its moved moment without touching the ride, so it
    // overrides that end's time as planned until the ride is next planned, changed or cancelled.
    // Only touched on the handle() thread.
    private final Map<GroundTransferId, Map<TransferSide, ZonedTimestamp>> acceptedTimes = new HashMap<>();
    private final Map<HotelBookingId, TransferEndpointCheck.Gone> cancelledHotels = new ConcurrentHashMap<>();
    private final Map<FlightId, TransferEndpointCheck.Gone> cancelledFlights = new ConcurrentHashMap<>();
    private final Map<TrainTripId, TransferEndpointCheck.Gone> cancelledTrains = new ConcurrentHashMap<>();
    private final Map<ConferenceId, TransferEndpointCheck.Gone> droppedConferences = new ConcurrentHashMap<>();
    private final Map<PrivateEventId, TransferEndpointCheck.Gone> cancelledPrivateEvents = new ConcurrentHashMap<>();
    private final Map<GatheringId, TransferEndpointCheck.Venue> gatheringVenues = new ConcurrentHashMap<>();
    private final Map<ConferenceId, TransferEndpointCheck.Venue> conferenceVenues = new ConcurrentHashMap<>();
    private final TransferEndpointCheck endpointCheck = new TransferEndpointCheck();

    // For "cancelled by email" (docs/BookingEmailReconciliationPlan.md D8). Only touched on the
    // handle() thread.
    private final CancellationStays cancellationStays = new CancellationStays();
    private final Map<BookingEmailId, Instant> emailsReceivedAt = new HashMap<>();
    private final Set<BookingEmailId> dismissedEmails = new HashSet<>();

    // For "an email waiting to be handled" (D7). Same thread. In arrival order, so the problems
    // list them the same way on every replay.
    private final Map<BookingEmailId, BookingEmailReceived> receivedEmails = new LinkedHashMap<>();
    private final Map<BookingEmailId, HotelConfirmationRead> confirmationsRead = new HashMap<>();
    private final Map<BookingEmailId, HotelCancellationRead> cancellationsRead = new HashMap<>();
    private final Set<BookingEmailId> matchedEmails = new HashSet<>();
    // The day a waiting email arrived is shown in this zone: a problem has no viewer (D7).
    private final ZoneId receivedZone;

    // The read model. Problem detection depends only on event-derived state (no clock, no viewer),
    // so it is computed while events are handled and served from here — never re-derived on read.
    // volatile: handle() runs on the append/replay thread, problems() on a web thread.
    private volatile List<ScheduleProblem> cachedProblems = List.of();

    // The second read model, from the same state and the same batch: what the schedule holds,
    // which is what explains the problems above. See ScheduleContext.
    private volatile List<ScheduleContext> cachedContext = List.of();

    // The third: the days /calendar stripes as away from home. Same state, same batch, same
    // reasons — a day the band calls "away" and a night the report calls "no bed" have to be
    // talking about the same journey.
    private volatile Set<LocalDate> cachedAwayDays = Set.of();

    // The fourth: where the schedule's last word of each day left him, home or not. Same state,
    // same batch, and the necessary other half of the away band — see atHomeOn.
    private volatile NavigableMap<LocalDate, Boolean> cachedHomeByLastFact = Collections.emptyNavigableMap();

    // The fifth: every planned ride end that no longer fits what it was picked from. Computed before
    // the problems, which include it.
    private volatile List<OutdatedTransferEndpoint> cachedOutdatedEndpoints = List.of();

    // The sixth and seventh: the home area as of this batch, for the add page's "This clears" list,
    // and the places added to it, for /home-area. Copied here because addedHomePlaces is only safe
    // to touch on the handle() thread.
    private volatile HomeCities cachedHomeArea;
    private volatile List<String> cachedAddedHomePlaces = List.of();

    public ScheduleGapProjector(AirportCityResolver cityResolver) {
        this(cityResolver, new HomeCities(List.of()));
    }

    public ScheduleGapProjector(AirportCityResolver cityResolver, HomeCities homeCities) {
        this(cityResolver, homeCities, ZoneOffset.UTC);
    }

    /** {@code receivedZone}: the app's home zone, for the day a waiting hotel email arrived (D7). */
    public ScheduleGapProjector(AirportCityResolver cityResolver, HomeCities homeCities, ZoneId receivedZone) {
        this.cityResolver = cityResolver;
        this.homeCities = homeCities;
        this.cachedHomeArea = homeCities;
        this.receivedZone = receivedZone;
    }

    @Override
    public void handle(Stream<StoredEvent> events) {
        events.forEach(stored -> {
            switch (stored.payload()) {
                case FlightBooked e -> flightLegs.put(e.flightId(), flightLeg(
                        e.flightId(), e.airline(), e.flightNumber(),
                        e.departureAirport(), e.departureDateTime(),
                        e.arrivalAirport(), e.arrivalDateTime()));
                case FlightChanged e -> flightLegs.put(e.flightId(), flightLeg(
                        e.flightId(), e.airline(), e.flightNumber(),
                        e.departureAirport(), e.departureDateTime(),
                        e.arrivalAirport(), e.arrivalDateTime()));
                // Same reason as TrainCancelled below: a leftover leg relocates the walk.
                case FlightCancelled e -> remember(flightLegs.remove(e.flightId()), leg ->
                        cancelledFlights.put(e.flightId(), new TransferEndpointCheck.Gone(leg.leg().label(),
                                e.cause() == FlightCancellationCause.REBOOKED
                                        ? OutdatedTransferEndpoint.EndpointGone.How.REBOOKED
                                        : OutdatedTransferEndpoint.EndpointGone.How.CANCELLED)));
                case TrainBooked e -> trainLegs.put(e.tripId(), trainLeg(
                        e.tripId(), e.serviceId(), e.departureStation(), e.departureDateTime(),
                        e.arrivalStation(), e.arrivalDateTime()));
                case TrainChanged e -> trainLegs.put(e.tripId(), trainLeg(
                        e.tripId(), e.serviceId(), e.departureStation(), e.departureDateTime(),
                        e.arrivalStation(), e.arrivalDateTime()));
                // The reason cancel was built at all: a wrong leg is a Movement asserting Ted
                // travelled between two cities, and left in place its arrival becomes the walk's
                // last word on where he is — inventing a city that then feeds the missing-hotel
                // sweep, the away band and atHomeOn.
                case TrainCancelled e -> remember(trainLegs.remove(e.tripId()), leg ->
                        cancelledTrains.put(e.tripId(), cancelled(leg.leg().label())));
                // The whole point of a ground transfer: it is a leg like any other, so the gap it
                // fills stops being reported. Both ends are Places — the hotel's own, or the
                // airport's city — which is what the timeline matches conferences and stays against.
                case GroundTransferPlanned e -> putGroundTransfer(e);
                // A change replaces the whole ride: its old movement and its old ends both go, so
                // a ride changed to a live end stops being reported (plan D6).
                case GroundTransferChanged e -> putGroundTransfer(e);
                // The point of cancelling: a wrong transfer must stop asserting that the hop
                // happened, or it goes on masking the missing-travel gap it was entered to close.
                // And a ride no longer planned has no ends to be outdated.
                case GroundTransferCancelled e -> {
                    groundTransfers.remove(e.groundTransferId());
                    plannedTransfers.remove(e.groundTransferId());
                    acceptedTimes.remove(e.groundTransferId());
                }
                // "Still fine" (D2d): that end is now planned around where its endpoint moved to, so
                // the report goes away and a later move is measured from here. Ignored for a ride
                // no longer planned, which has no end to keep.
                case TransferEndpointMoveAccepted e -> {
                    if (plannedTransfers.containsKey(e.groundTransferId())) {
                        acceptedTimes.computeIfAbsent(e.groundTransferId(), id -> new EnumMap<>(TransferSide.class))
                                .put(e.side(), e.timeAsPlanned());
                    }
                }
                case HotelBooked e -> hotelStays.put(e.hotelBookingId(), new ScheduleTimeline.Stay(
                        e.hotelBookingId(), e.hotelName(), Place.of(e.address()).value(),
                        e.address().country(), e.checkIn(), e.checkOut(), e.bookingIntent()));
                case HotelChanged e -> hotelStays.put(e.hotelBookingId(), new ScheduleTimeline.Stay(
                        e.hotelBookingId(), e.hotelName(), Place.of(e.address()).value(),
                        e.address().country(), e.checkIn(), e.checkOut(), e.bookingIntent()));
                case HotelBookingCancelled e -> remember(hotelStays.remove(e.hotelBookingId()), stay ->
                        cancelledHotels.put(e.hotelBookingId(), cancelled(stay.hotelName())));
                // A planned conference occupies the schedule immediately, whatever Ted has
                // committed to — see the class comment on why only a *dropped* one leaves.
                case ConferencePlanned e -> {
                    conferences.put(e.conferenceId(), new TrackedConference(
                            new ScheduleTimeline.Occupancy(e.name(), Place.of(e.venueAddress()).value(),
                                    e.venueAddress().country(), e.startDate(), e.endDate(), ScheduleTimeline.Occupancy.Kind.CONFERENCE),
                            ConferenceState.planned(e.format())));
                    // Nothing moves it yet; ConferenceVenueChanged (ChangeConferenceNameVenueLinkPlan)
                    // will put a new one here, and the ride check picks it up with no other change.
                    conferenceVenues.put(e.conferenceId(),
                            new TransferEndpointCheck.Venue(e.venueName(), e.venueAddress()));
                }
                // The organizers called it off: there is no event to be at, so it does not come back.
                case ConferenceCancelled e -> remember(conferences.remove(e.conferenceId()), tracked ->
                        droppedConferences.put(e.conferenceId(), cancelled(tracked.occupancy().name())));
                // The organizers moved it: the gaps and the away band follow it to its new days.
                case ConferenceDatesChanged e -> conferences.computeIfPresent(e.conferenceId(),
                        (id, tracked) -> tracked.during(e.startDate(), e.endDate()));

                // Everything below moves the conference along the two axes and lets
                // ConferenceState decide whether that dropped it. Only `declined` and
                // `rejected` can, but the whole fold is kept so this stays the same reader as the
                // other three — a partial fold would answer a later question wrongly.
                case ConferenceAttendanceDeclined e ->
                        moveConference(e.conferenceId(), ConferenceState::declined);
                case ConferenceAttendanceConfirmed e ->
                        moveConference(e.conferenceId(), state -> state.confirmed(e.basis()));
                case TalkSubmitted e -> moveConference(e.conferenceId(), ConferenceState::submitted);
                case TalkAccepted e -> moveConference(e.conferenceId(), ConferenceState::accepted);
                case TalkRejected e -> moveConference(e.conferenceId(), ConferenceState::rejected);
                case TalkWithdrawn e -> moveConference(e.conferenceId(), ConferenceState::withdrawn);
                case InvitedToSpeak e -> moveConference(e.conferenceId(), ConferenceState::invited);
                case GatheringPlanned e -> {
                    gatherings.put(e.gatheringId(),
                            new ScheduleTimeline.Occupancy(e.title(), Place.of(e.location()).value(),
                                    e.location().country(), e.startsAt(), e.endsAt(),
                                    ScheduleTimeline.Occupancy.Kind.GATHERING));
                    gatheringVenues.put(e.gatheringId(), new TransferEndpointCheck.Venue(e.venueName(), e.location()));
                }
                case GatheringChanged e -> {
                    gatherings.put(e.gatheringId(),
                            new ScheduleTimeline.Occupancy(e.title(), Place.of(e.location()).value(),
                                    e.location().country(), e.startsAt(), e.endsAt(),
                                    ScheduleTimeline.Occupancy.Kind.GATHERING));
                    gatheringVenues.put(e.gatheringId(), new TransferEndpointCheck.Venue(e.venueName(), e.location()));
                }
                // A private event places Ted somewhere exactly as a gathering does; only who may
                // see it differs, and that is the redactor's problem, not this one's.
                case PrivateEventPlanned e -> privateEvents.put(e.privateEventId(),
                        new ScheduleTimeline.Occupancy(e.title(), Place.of(e.location()).value(),
                                e.location().country(), e.startsAt(), e.endsAt(),
                                ScheduleTimeline.Occupancy.Kind.PRIVATE_EVENT));
                // The one read model that reads locationForMatching, and so the only one this
                // event reaches — a dinner four miles from the hotel is not a journey, and saying
                // so here is what stops /schedule-problems demanding the drive out to it. One gap,
                // not a symmetric pair: an occupancy's end is a rank-0 LEAVE, which asserts nothing
                // about where Ted must be, so no return journey is ever reported (pinned by
                // PrivateEventMatchingLocationPropagationTest).
                // computeIfPresent, not put: an override for an evening already cancelled is a
                // no-op rather than a resurrected occupancy.
                //
                // Through Place, like every other city in this file, and not because the event is
                // unnormalized — its compact constructor trims, exactly as Address does for the
                // branch above. It is so that a value compared as a city has one normalization and
                // not two: strengthen Place past trim() (U+00A0 is the known gap CLAUDE.md names)
                // and a re-matched city picks the fix up with the planned one. A branch that missed
                // it would fail as event 92 did — a city that renders identically, compares as
                // somewhere else, and grows back the very MissingTravel and MissingHotel rows this
                // event exists to remove.
                case PrivateEventMatchingLocationChanged e ->
                        privateEvents.computeIfPresent(e.privateEventId(),
                                (id, occupancy) ->
                                        occupancy.inCity(new Place(e.locationForMatching()).value()));
                // The point of cancelling, and the reason cancel was built before edit: a wrong
                // private event must stop asserting Ted is in that city, or it goes on shaping
                // away days and hiding the night it appears to account for.
                case PrivateEventCancelled e -> remember(privateEvents.remove(e.privateEventId()), occupancy ->
                        cancelledPrivateEvents.put(e.privateEventId(), cancelled(occupancy.name())));
                case DifferentCityConflictCleared e ->
                        clearedConflicts.add(new ClearedConflict(e.gatheringId(), e.conferenceId()));
                // The home area (docs/HomeAreaPlan.md D3): folded here from the events themselves
                // (R12), and keyed without case so a removal finds the addition whatever casing
                // either carried. Through Place, like every other compared city in this file.
                case PlaceAddedToHomeArea e -> {
                    String place = new Place(e.place()).value();
                    addedHomePlaces.put(place.toLowerCase(), place);
                }
                case PlaceRemovedFromHomeArea e ->
                        addedHomePlaces.remove(new Place(e.place()).value().toLowerCase());
                case BookingEmailReceived e -> {
                    emailsReceivedAt.put(e.bookingEmailId(), e.receivedAt());
                    receivedEmails.put(e.bookingEmailId(), e);
                }
                case BookingEmailDismissed e -> dismissedEmails.add(e.bookingEmailId());
                case HotelConfirmationRead e -> confirmationsRead.put(e.bookingEmailId(), e);
                case HotelCancellationRead e -> cancellationsRead.put(e.bookingEmailId(), e);
                case BookingEmailLinked e -> matchedEmails.add(e.bookingEmailId());
                default -> {}
            }
            // Which stay a cancellation email names is the Hotel Emails rule, folded the same way
            // here from the same events (R12), so the problem and the row cannot disagree.
            cancellationStays.apply(stored.payload());
        });
        // Recompute the read models once per handled batch (replay: once; runtime: once per
        // append), so reads are O(1) and never re-derive from the event-shaped state. Both are
        // computed from the same state in the same pass, so a problem and its context cannot
        // describe two different versions of the schedule.
        ScheduleTimeline timeline = timeline();
        cachedOutdatedEndpoints = computeOutdatedEndpoints();
        cachedProblems = computeProblems(timeline);
        cachedContext = computeContext();
        cachedAwayDays = Set.copyOf(timeline.awayDays());
        cachedHomeByLastFact = Collections.unmodifiableNavigableMap(timeline.homeByLastFactOfDay());
        cachedHomeArea = homeArea();
        cachedAddedHomePlaces = List.copyOf(addedHomePlaces.values());
    }

    /**
     * The places Ted added to his home area and has not removed, in the order he added them, with
     * the spelling he added them with. For {@code /home-area}, which lists them with Remove.
     */
    public List<String> addedHomePlaces() {
        return cachedAddedHomePlaces;
    }

    /**
     * The home cities from {@code jittertravel.home-cities}, which {@code /home-area} lists as
     * configured: part of the home area, but not removable from inside the app.
     */
    public List<String> configuredHomeCities() {
        return homeCities.configured();
    }

    /**
     * Every planned ride end that no longer fits what it was picked from, unfiltered by {@code now}
     * like {@link #problems()}, sorted by the ride's departure, origin before destination. The same
     * ones {@link #problems()} holds; kept apart for the tests, which ask about these alone.
     */
    List<OutdatedTransferEndpoint> outdatedTransferEndpoints() {
        return cachedOutdatedEndpoints;
    }

    /**
     * The report on one end of one ride, if that end is no longer valid: for the Still fine page,
     * which says what it is keeping, and for its decision. Unfiltered by {@code now}, like
     * {@link #outdatedTransferEndpoints()}.
     */
    public Optional<OutdatedTransferEndpoint> outdatedTransferEndpoint(GroundTransferId groundTransferId,
                                                                       TransferSide side) {
        return cachedOutdatedEndpoints.stream()
                .filter(outdated -> outdated.groundTransferId().equals(groundTransferId)
                                    && outdated.side() == side)
                .findFirst();
    }

    /** What one end of a planned ride was picked from; empty when the ride is not planned. */
    public Optional<EndpointSource> endpointSource(GroundTransferId groundTransferId, TransferSide side) {
        return Optional.ofNullable(plannedTransfers.get(groundTransferId))
                .map(transfer -> side == TransferSide.ORIGIN ? transfer.originSource() : transfer.destinationSource());
    }

    private List<OutdatedTransferEndpoint> computeOutdatedEndpoints() {
        return plannedTransfers.values().stream()
                .sorted(Comparator.comparing((GroundTransferSnapshot transfer) -> transfer.departsAt().utc())
                                .thenComparing(transfer -> transfer.groundTransferId().id()))
                .flatMap(transfer -> endpointCheck.check(transfer,
                        timeAsPlanned(transfer, TransferSide.ORIGIN),
                        timeAsPlanned(transfer, TransferSide.DESTINATION),
                        this::endNow).stream())
                .toList();
    }

    /**
     * What the thing an end was picked from is now: still there, with its current days and venue,
     * or gone, with the name it went by. Empty for an id this projector never saw, which the plan
     * form cannot produce, so there is nothing true to say about it.
     */
    private Optional<TransferEndpointCheck.EndNow> endNow(EndpointSource source) {
        return switch (source) {
            case EndpointSource.None _ -> Optional.empty();
            case EndpointSource.Hotel(HotelBookingId id) -> presentOrGone(id, hotelStays, cancelledHotels,
                    stay -> new TransferEndpointCheck.Present(stay.hotelName(),
                            new TransferEndpointWindow(stay.checkIn(), stay.checkOut()), null));
            case EndpointSource.FlightArrival(FlightId id) -> presentOrGone(id, flightLegs, cancelledFlights,
                    leg -> legAt(leg, leg.arrival()));
            case EndpointSource.FlightDeparture(FlightId id) -> presentOrGone(id, flightLegs, cancelledFlights,
                    leg -> legAt(leg, leg.departure()));
            case EndpointSource.TrainArrival(TrainTripId id) -> presentOrGone(id, trainLegs, cancelledTrains,
                    leg -> legAt(leg, leg.arrival()));
            case EndpointSource.TrainDeparture(TrainTripId id) -> presentOrGone(id, trainLegs, cancelledTrains,
                    leg -> legAt(leg, leg.departure()));
            // A gathering has no cancel, so it is never gone (mockup M3).
            case EndpointSource.Gathering(GatheringId id) -> presentOrGone(id, gatherings, Map.of(),
                    gathering -> occupancyWithVenue(gathering, gatheringVenues.get(id)));
            case EndpointSource.Conference(ConferenceId id) -> presentOrGone(id, conferences, droppedConferences,
                    tracked -> occupancyWithVenue(tracked.occupancy(), conferenceVenues.get(id)));
            // Its venue has no event that moves it, so it is not watched for a move.
            case EndpointSource.PrivateEvent(PrivateEventId id) -> presentOrGone(id, privateEvents,
                    cancelledPrivateEvents, privateEvent -> occupancyWithVenue(privateEvent, null));
        };
    }

    private static <K, V> Optional<TransferEndpointCheck.EndNow> presentOrGone(
            K id, Map<K, V> present, Map<K, TransferEndpointCheck.Gone> gone,
            Function<V, TransferEndpointCheck.EndNow> asPresent) {
        V value = present.get(id);
        if (value != null) {
            return Optional.of(asPresent.apply(value));
        }
        return Optional.ofNullable(gone.get(id));
    }

    private static TransferEndpointCheck.EndNow legAt(ScheduleTimeline.Movement leg, ZonedTimestamp moment) {
        return new TransferEndpointCheck.Present(leg.leg().label(), TransferEndpointWindow.at(moment), null);
    }

    private static TransferEndpointCheck.EndNow occupancyWithVenue(ScheduleTimeline.Occupancy occupancy,
                                                                   TransferEndpointCheck.Venue venue) {
        return new TransferEndpointCheck.Present(occupancy.name(),
                new TransferEndpointWindow(occupancy.startsAt(), occupancy.endsAt()), venue);
    }

    private static TransferEndpointCheck.Gone cancelled(String name) {
        return new TransferEndpointCheck.Gone(name, OutdatedTransferEndpoint.EndpointGone.How.CANCELLED);
    }

    /** Runs {@code then} with what a {@code remove} took out, when it took anything. */
    private static <V> void remember(V removed, Consumer<V> then) {
        if (removed != null) {
            then.accept(removed);
        }
    }

    /** The whole read model: every detected problem, past ones included. */
    public List<ScheduleProblem> problems() {
        return cachedProblems;
    }

    /**
     * The still-actionable problems as of {@code now}: the read model filtered to those not yet
     * past. {@code now} is a caller-supplied criterion (not an event), applied here on read — see
     * H8 in EventSourcingRulesHeuristics.md. This is what the views want; a problem whose window
     * has closed can no longer be fixed.
     */
    public List<ScheduleProblem> problems(Instant now) {
        return cachedProblems.stream()
                .filter(problem -> TimeView.FUTURE.includes(problem, now))
                .toList();
    }

    /**
     * The still-actionable problems that adding {@code place} to the home area would clear — what
     * the confirmation page lists before Ted taps (docs/HomeAreaPlan.md, mockup C2): a missing
     * hotel in that place, and a gap between that place and home, in either direction.
     * <p>
     * A prediction from the problems as they stand, not a re-run of the walk with the place added.
     * The two agree for the cases the fix exists for, including a trip that ends weeks before the
     * place's event (pinned by {@code HomeAreaPropagationTest}; that one needed slice 4 of the plan).
     */
    public List<ScheduleProblem> clearedByAddingToHomeArea(String place, Instant now) {
        Place added = new Place(place);
        HomeCities homeArea = cachedHomeArea;
        return problems(now).stream()
                .filter(problem -> switch (problem) {
                    case ScheduleProblem.MissingHotel missingHotel -> new Place(missingHotel.city()).matches(added);
                    case ScheduleProblem.MissingTravel missingTravel ->
                            (new Place(missingTravel.toCity()).matches(added) && homeArea.includes(missingTravel.fromCity()))
                            || (new Place(missingTravel.fromCity()).matches(added) && homeArea.includes(missingTravel.toCity()));
                    // No other kind is cleared by a place becoming home.
                    default -> false;
                })
                .toList();
    }

    /**
     * Everything the schedule holds, unfiltered: conferences, gatherings, private events, booked
     * legs and booked stays, each as a run of local days. Unlike {@link #problems(Instant)} there
     * is no {@code now} cut — a caller showing context behind a problem already knows which days
     * it is drawing, and clipping to that window is its job, not this one's.
     */
    public List<ScheduleContext> context() {
        return cachedContext;
    }

    /**
     * Every day Ted is away from home, for the calendar's away band. Unfiltered by {@code now} on
     * purpose, unlike {@link #problems(Instant)}: the band's whole value is that it still shows in
     * collapsed past weeks, so a past cut would delete the feature.
     */
    public Set<LocalDate> awayDays() {
        return cachedAwayDays;
    }

    /**
     * The uncovered run of nights containing {@code date}, if there is one — where he is on a day
     * with a bed missing under it.
     * <p>
     * Deliberately answered from the {@link ScheduleProblem.MissingHotel} read model rather than
     * from a raw location lookup, so a view saying "he is in Denver and nothing is booked" is
     * saying exactly what {@code /schedule-problems} already says, with the same dates behind the
     * same fix link. It also inherits that sweep's two exclusions for free: a night at home and a
     * night spent in transit demand no bed, so neither is ever reported here.
     * <p>
     * The run is half-open, {@code [checkIn, checkOut)}: the checkout day is the morning he leaves
     * and is not itself a night without a bed.
     */
    public Optional<ScheduleProblem.MissingHotel> missingHotelOn(LocalDate date) {
        return cachedProblems.stream()
                .filter(problem -> problem instanceof ScheduleProblem.MissingHotel)
                .map(problem -> (ScheduleProblem.MissingHotel) problem)
                .filter(missing -> !date.isBefore(missing.checkIn()) && date.isBefore(missing.checkOut()))
                .findFirst();
    }

    /**
     * Whether the schedule <strong>positively places him at home</strong> on {@code date}, for a
     * view that wants to say so out loud. Two things must hold, and the second is the one that
     * matters: the day carries no away band, <em>and</em> the last fact the schedule holds on or
     * before that day left him in a home city.
     * <p>
     * Not-away is not the same as home. The band is built from nights the walk fills
     * <em>between</em> points, so a trip with no return booked yet — flown out, no hotel entered,
     * nothing after it — bands nothing, and a view trusting the band alone would announce he is
     * home while he is abroad. Asking where the last fact left him gets that case right and, with
     * no home configured or no facts at all, answers false rather than guessing.
     */
    public boolean atHomeOn(LocalDate date) {
        Map.Entry<LocalDate, Boolean> lastFact = cachedHomeByLastFact.floorEntry(date);
        return lastFact != null
               && lastFact.getValue()
               && !cachedAwayDays.contains(date);
    }

    /**
     * Moves one conference along both axes, and drops it from the schedule if that move dropped it.
     * An event for a conference this projector has never seen is a no-op.
     */
    private void moveConference(ConferenceId conferenceId,
                                UnaryOperator<ConferenceState> change) {
        conferences.computeIfPresent(conferenceId, (id, tracked) -> {
            ConferenceState moved = change.apply(tracked.state());
            if (moved.dropped()) {
                // Not "canceled": a decline is Ted's doing, and a rejection's drop is derived, so the
                // ride says the conference is no longer on the schedule without saying which (M3).
                droppedConferences.put(id, new TransferEndpointCheck.Gone(tracked.occupancy().name(),
                        OutdatedTransferEndpoint.EndpointGone.How.NO_LONGER_ON_THE_SCHEDULE));
                return null;
            }
            return tracked.movedTo(moved);
        });
    }

    /**
     * Where a conference is, and where it stands.
     * <p>
     * The state is held only to answer {@link ConferenceState#dropped()}: nothing about the
     * submission pipeline reaches a {@link ScheduleProblem}, and nothing should — the report names
     * conferences, cities and dates, never talks.
     */
    private record TrackedConference(ScheduleTimeline.Occupancy occupancy, ConferenceState state) {
        TrackedConference movedTo(ConferenceState moved) {
            return new TrackedConference(occupancy, moved);
        }

        TrackedConference during(ZonedTimestamp newStart, ZonedTimestamp newEnd) {
            return new TrackedConference(occupancy.during(newStart, newEnd), state);
        }
    }

    /** Every conference still on the schedule, which since a drop removes it is all of them. */
    private List<ScheduleTimeline.Occupancy> occupiedConferences() {
        return conferences.values().stream()
                .map(TrackedConference::occupancy)
                .toList();
    }

    private ScheduleTimeline timeline() {
        List<ScheduleTimeline.Occupancy> occupancies = new ArrayList<>();
        occupancies.addAll(occupiedConferences());
        occupancies.addAll(gatherings.values());
        occupancies.addAll(privateEvents.values());
        return new ScheduleTimeline(List.copyOf(hotelStays.values()), occupancies,
                allLegs(), homeArea());
    }

    /**
     * The configured home cities plus every place Ted added and has not removed — the one set that
     * missing hotels, missing travel, the away band and {@link #atHomeOn} all read. The configured
     * property still names home out loud ({@link HomeCities#primaryCity()}), and
     * {@code ItineraryChangeNews} keeps its own copy, which never sees an added place.
     */
    private HomeCities homeArea() {
        return homeCities.including(addedHomePlaces.values());
    }

    private List<ScheduleContext> computeContext() {
        List<ScheduleContext> context = new ArrayList<>();
        for (ScheduleTimeline.Occupancy conference : occupiedConferences()) {
            context.add(new ScheduleContext.Conference(conference.name(), conference.city(),
                    conference.firstDay(), conference.lastDay()));
        }
        for (ScheduleTimeline.Occupancy gathering : gatherings.values()) {
            context.add(new ScheduleContext.Gathering(gathering.name(), gathering.city(),
                    gathering.firstDay(), gathering.lastDay()));
        }
        for (ScheduleTimeline.Occupancy privateEvent : privateEvents.values()) {
            context.add(new ScheduleContext.PrivateEvent(privateEvent.name(), privateEvent.city(),
                    privateEvent.firstDay(), privateEvent.lastDay()));
        }
        for (ScheduleTimeline.Stay stay : hotelStays.values()) {
            context.add(new ScheduleContext.Stay(stay.hotelName(), stay.city(),
                    stay.checkInDay(), stay.checkOutDay()));
        }
        for (ScheduleTimeline.Movement leg : allLegs()) {
            context.add(new ScheduleContext.Travel(leg.fromCity(), leg.toCity(),
                    leg.departureDay(), leg.arrivalDay()));
        }
        return context.stream()
                .sorted(Comparator.comparing(ScheduleContext::firstDay))
                .toList();
    }

    private List<ScheduleProblem> computeProblems(ScheduleTimeline timeline) {
        List<ScheduleProblem> problems = new ArrayList<>();
        problems.addAll(timeline.missingTravel());
        problems.addAll(timeline.missingHotels());
        problems.addAll(timeline.duplicateHotels());
        problems.addAll(timeline.overlappingTravel());
        problems.addAll(overlappingOccupancies());
        problems.addAll(differentCityConflicts());
        problems.addAll(cachedOutdatedEndpoints);
        List<ScheduleProblem.CancelledByEmail> cancelledByEmail = cancelledByEmail();
        problems.addAll(cancelledByEmail);
        problems.addAll(emailsWaiting(cancelledByEmail));

        return problems.stream()
                .sorted(Comparator.comparing(this::firstDate))
                .toList();
    }

    private LocalDate firstDate(ScheduleProblem problem) {
        return switch (problem) {
            case ScheduleProblem.MissingTravel mt -> mt.arrivedAt().localDateTime().toLocalDate();
            case ScheduleProblem.MissingHotel mh -> mh.checkIn();
            case ScheduleProblem.DuplicateHotel dh -> dh.firstNight();
            case ScheduleProblem.OverlappingTravel ot -> ot.first().departure().localDateTime().toLocalDate();
            case ScheduleProblem.SchedulingConflict sc -> sc.first().startsAt().localDateTime().toLocalDate();
            case ScheduleProblem.DifferentCityConflict dc -> dc.date();
            case OutdatedTransferEndpoint outdated -> outdated.departsAt().localDateTime().toLocalDate();
            case ScheduleProblem.CancelledByEmail cancelled -> cancelled.checkIn();
            case ScheduleProblem.EmailWaiting waiting -> waiting.firstDay();
        };
    }

    /**
     * Every forwarded hotel email not yet matched with a stay, recorded as new or dismissed (D7),
     * except a cancellation already reported as {@code cancelledByEmail}: D8 wins, so an email
     * shows once (Ted, 2026-12-02).
     */
    private List<ScheduleProblem.EmailWaiting> emailsWaiting(List<ScheduleProblem.CancelledByEmail> cancelledByEmail) {
        Set<BookingEmailId> reportedByD8 = new HashSet<>();
        cancelledByEmail.forEach(cancelled -> reportedByD8.add(cancelled.bookingEmailId()));
        List<ScheduleProblem.EmailWaiting> problems = new ArrayList<>();
        for (BookingEmailReceived received : receivedEmails.values()) {
            BookingEmailId id = received.bookingEmailId();
            if (matchedEmails.contains(id) || dismissedEmails.contains(id) || reportedByD8.contains(id)) {
                continue;
            }
            problems.add(new ScheduleProblem.EmailWaiting(id,
                    new ZonedTimestamp(received.receivedAt(), receivedZone), reading(received)));
        }
        return problems;
    }

    /** A cancellation is read before a confirmation, as the Hotel Emails row reads it. */
    private ScheduleProblem.EmailWaiting.Reading reading(BookingEmailReceived received) {
        BookingEmailId id = received.bookingEmailId();
        HotelCancellationRead cancellation = cancellationsRead.get(id);
        if (cancellation != null) {
            return new ScheduleProblem.EmailWaiting.Cancellation(cancellation.sender(), cancellation.hotelName(),
                    cancellation.checkIn(), cancellation.checkOut(),
                    namedStay(cancellationStays.matchFor(id).orElseGet(CancellationMatch.None::new)));
        }
        HotelConfirmationRead confirmation = confirmationsRead.get(id);
        if (confirmation != null) {
            return new ScheduleProblem.EmailWaiting.Confirmation(confirmation.sender(), confirmation.hotelName(),
                    confirmation.checkIn(), confirmation.checkOut());
        }
        return new ScheduleProblem.EmailWaiting.NotRecognized(received.subject(), received.senderName(),
                received.senderAddress());
    }

    /** The four states {@code HotelEmailRow}'s first slot acts on, from the same match. */
    private static ScheduleProblem.EmailWaiting.NamedStay namedStay(CancellationMatch match) {
        List<CancellationMatch.StayOnRecord> stays = match.candidates();
        if (stays.isEmpty()) {
            return new ScheduleProblem.EmailWaiting.NoStay();
        }
        if (stays.size() > 1) {
            return new ScheduleProblem.EmailWaiting.SeveralStays(stays.size());
        }
        CancellationMatch.StayOnRecord stay = stays.getFirst();
        return stay.cancelled()
                ? new ScheduleProblem.EmailWaiting.OneCancelled(stay.hotelBookingId())
                : new ScheduleProblem.EmailWaiting.OneBooked(stay.hotelBookingId());
    }

    /**
     * Every stay a cancellation email names by its confirmation number while the app still has it
     * booked (D8), unless Ted dismissed the email. Dates and names are the stay's as booked here,
     * not the email's: the problem is about the stay.
     */
    private List<ScheduleProblem.CancelledByEmail> cancelledByEmail() {
        List<ScheduleProblem.CancelledByEmail> problems = new ArrayList<>();
        for (CancellationStays.FoundByNumber found : cancellationStays.foundByNumber()) {
            HotelCancellationRead cancellation = found.cancellation();
            ScheduleTimeline.Stay stay = hotelStays.get(found.stay().hotelBookingId());
            Instant receivedAt = emailsReceivedAt.get(cancellation.bookingEmailId());
            if (stay == null || receivedAt == null || dismissedEmails.contains(cancellation.bookingEmailId())) {
                continue;
            }
            problems.add(new ScheduleProblem.CancelledByEmail(stay.bookingId(), stay.hotelName(), stay.city(),
                    stay.checkInDay(), stay.checkOutDay(), cancellation.bookingEmailId(), cancellation.sender(),
                    new ZonedTimestamp(receivedAt, stay.checkIn().zone()), cancellation.confirmationNumber()));
        }
        return problems;
    }

    /**
     * Every booked leg, in a total order.
     * <p>
     * Departure instant alone is not one: two legs leaving at the same moment — what an exact
     * duplicate entry looks like — sort in whatever order the three {@link ConcurrentHashMap}s
     * iterate in. The walk re-sorts its own points and does not care, but
     * {@code overlappingTravel} reports <em>pairs in this order</em> and {@code ProblemKey} is
     * derived from it. The tiebreaker is the leg's id, which is unique; {@code detailsPath()} is
     * not, since every ground transfer shares {@code /itinerary}.
     * <p>
     * What the tiebreaker buys is not stability across recomputes — a {@code ConcurrentHashMap}
     * over a fixed key set already iterates deterministically (measured, 2026-09-06). It buys an
     * order that is <em>ours</em>: changing the map type or the fold would otherwise silently
     * renumber every open fix link.
     */
    private List<ScheduleTimeline.Movement> allLegs() {
        return Stream.of(flightLegs.values().stream(), trainLegs.values().stream(),
                         groundTransfers.values().stream())
                .flatMap(legs -> legs)
                .sorted(Comparator.comparing((ScheduleTimeline.Movement leg) -> leg.departure().utc())
                                .thenComparing(leg -> leg.leg().identity()))
                .toList();
    }

    private ScheduleTimeline.Movement flightLeg(FlightId flightId, String airline, String flightNumber,
                                                AirportCode dep, ZonedTimestamp depDt,
                                                AirportCode arr, ZonedTimestamp arrDt) {
        return new ScheduleTimeline.Movement(
                new TravelLeg.Flight(flightId, (airline + " " + flightNumber).trim()),
                Place.of(dep, cityResolver).value(), countryOf(dep), depDt,
                Place.of(arr, cityResolver).value(), countryOf(arr), arrDt);
    }

    /** The airport's country from the curated table, or {@code ""} for a code it does not know. */
    private String countryOf(AirportCode airport) {
        return cityResolver.addressFor(airport.code())
                .map(Address::country)
                .orElse("");
    }

    /**
     * The service id names a train where it has one, and it usually does — all twelve trips in the
     * 2026-09-06 production log carry one. Where it is blank the route stands in, so the label is
     * never empty; it is not a <em>disambiguator</em> then, which is why {@code ProblemFix} leads
     * with the departure time rather than with this.
     */
    private static ScheduleTimeline.Movement trainLeg(TrainTripId tripId, String serviceId,
                                                      TrainStationAddress dep, ZonedTimestamp depDt,
                                                      TrainStationAddress arr, ZonedTimestamp arrDt) {
        String from = Place.of(dep).value();
        String to = Place.of(arr).value();
        String label = serviceId.isBlank() ? from + " \u2192 " + to : serviceId;
        return new ScheduleTimeline.Movement(new TravelLeg.Train(tripId, label),
                from, dep.country(), depDt, to, arr.country(), arrDt);
    }

    private void putGroundTransfer(GroundTransferSnapshot e) {
        groundTransfers.put(e.groundTransferId(), transferLeg(e.groundTransferId(),
                e.origin(), e.departsAt(), e.destination(), e.arrivesAt()));
        plannedTransfers.put(e.groundTransferId(), e);
        // A plan or a change re-reads both ends' times as planned, so an earlier Still fine is spent.
        acceptedTimes.remove(e.groundTransferId());
    }

    /** The moment this end is planned around: the ride's own, unless Still fine has moved it. */
    private ZonedTimestamp timeAsPlanned(GroundTransferSnapshot transfer, TransferSide side) {
        ZonedTimestamp accepted = acceptedTimes.getOrDefault(transfer.groundTransferId(), Map.of()).get(side);
        if (accepted != null) {
            return accepted;
        }
        return side == TransferSide.ORIGIN ? transfer.originTimeAsPlanned() : transfer.destinationTimeAsPlanned();
    }

    /** A transfer has no service id and no name of its own, so its route is what it is called. */
    private static ScheduleTimeline.Movement transferLeg(GroundTransferId transferId,
                                                         Address origin, ZonedTimestamp depDt,
                                                         Address destination, ZonedTimestamp arrDt) {
        String from = Place.of(origin).value();
        String to = Place.of(destination).value();
        return new ScheduleTimeline.Movement(
                new TravelLeg.Transfer(transferId, from + " \u2192 " + to),
                from, origin.country(), depDt, to, destination.country(), arrDt);
    }

    /**
     * Two things Ted has said he will attend, at the same time. Private events count: being at a
     * dinner and at a meetup at once is the same impossibility as two meetups, and Ted asked for
     * private events to be treated like gatherings throughout the schedule problems.
     */
    private List<ScheduleProblem> overlappingOccupancies() {
        List<ScheduleTimeline.Occupancy> attended = new ArrayList<>(gatherings.values());
        attended.addAll(privateEvents.values());
        List<ScheduleProblem> conflicts = new ArrayList<>();
        for (int i = 0; i < attended.size(); i++) {
            for (int j = i + 1; j < attended.size(); j++) {
                ScheduleTimeline.Occupancy first = attended.get(i);
                ScheduleTimeline.Occupancy second = attended.get(j);
                if (first.overlapsWith(second)) {
                    conflicts.add(new ScheduleProblem.SchedulingConflict(
                            conflicting(first), conflicting(second)));
                }
            }
        }
        return conflicts;
    }

    /**
     * A gathering in one city while a conference runs in another. Detection compares instants, not
     * local dates — that hid a Tokyo morning gathering overlapping the last afternoon of a Chicago
     * conference, because the local dates never lined up.
     * <p>
     * Private events are excluded here, unlike in {@link #overlappingOccupancies()}: clearing one
     * of these is keyed to a {@code GatheringId}, and a private event has no such id to record
     * against. Nothing about the detection resists them; the clearing mechanism does.
     */
    private List<ScheduleProblem> differentCityConflicts() {
        List<ScheduleProblem> conflicts = new ArrayList<>();
        for (Map.Entry<GatheringId, ScheduleTimeline.Occupancy> ge : gatherings.entrySet()) {
            GatheringId gatheringId = ge.getKey();
            ScheduleTimeline.Occupancy gathering = ge.getValue();
            for (Map.Entry<ConferenceId, TrackedConference> ce : conferences.entrySet()) {
                ConferenceId conferenceId = ce.getKey();
                ScheduleTimeline.Occupancy conference = ce.getValue().occupancy();
                // Trimmed, like every other city comparison in the schedule: both sides arrive via
                // Place and are already clean, and this is the one comparison that does not go
                // through HomeCities.sameLocation — deliberately, since two home cities are one
                // place for travel but two different venues for a clash.
                boolean differentCity = !gathering.city().trim().equalsIgnoreCase(conference.city().trim());
                boolean alreadyCleared = clearedConflicts.contains(new ClearedConflict(gatheringId, conferenceId));
                if (gathering.overlapsWith(conference) && differentCity && !alreadyCleared) {
                    conflicts.add(new ScheduleProblem.DifferentCityConflict(
                            gathering.name(), gathering.city(),
                            conference.name(), conference.city(),
                            gathering.firstDay(),
                            gatheringId, conferenceId));
                }
            }
        }
        return conflicts;
    }

    private ScheduleProblem.ConflictingGathering conflicting(ScheduleTimeline.Occupancy occupancy) {
        return new ScheduleProblem.ConflictingGathering(occupancy.name(), occupancy.city(),
                occupancy.startsAt(), occupancy.endsAt());
    }

    private record ClearedConflict(GatheringId gatheringId, ConferenceId conferenceId) {}
}
