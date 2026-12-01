package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.*;
import dev.ted.jittertravel.infrastructure.AddressRenderer;
import dev.ted.jittertravel.infrastructure.EventStreamConsumer;
import dev.ted.jittertravel.infrastructure.StoredEvent;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

public class ItineraryProjector implements EventStreamConsumer {

    private final Map<FlightId, List<FlightItineraryEntry>> flightEntries = new ConcurrentHashMap<>();
    private final Map<TrainTripId, List<TrainItineraryEntry>> trainEntries = new ConcurrentHashMap<>();
    private final Map<HotelBookingId, List<HotelItineraryEntry>> hotelEntries = new ConcurrentHashMap<>();
    private final Map<ConferenceId, TrackedConference> conferences = new ConcurrentHashMap<>();
    private final Map<GatheringId, GatheringItineraryEntry> gatheringEntries = new ConcurrentHashMap<>();
    private final Map<PrivateEventId, PrivateEventItineraryEntry> privateEventEntries = new ConcurrentHashMap<>();
    private final Map<GroundTransferId, GroundTransferItineraryEntry> groundTransferEntries = new ConcurrentHashMap<>();

    // Where and when each leg leaves and lands, for hotel ordering only (see sortTime). Held apart
    // from the entries because a flight or transfer entry names its endpoint, not its city.
    private final Map<FlightId, Leg> flightLegs = new ConcurrentHashMap<>();
    private final Map<TrainTripId, Leg> trainLegs = new ConcurrentHashMap<>();
    private final Map<GroundTransferId, Leg> transferLegs = new ConcurrentHashMap<>();

    private final TransferEndpointLabel transferLabel = new TransferEndpointLabel();
    private final CityLabel cityLabel = new CityLabel();
    private final AirportCityResolver airportCities = new StaticAirportCityResolver();

    @Override
    public void handle(Stream<StoredEvent> eventStream) {
        eventStream.forEach(stored -> {
            switch (stored.payload()) {
                case FlightBooked e -> {
                    flightEntries.put(e.flightId(), toFlightEntries(e));
                    flightLegs.put(e.flightId(), new Leg(
                            Place.of(e.departureAirport(), airportCities), e.departureDateTime(),
                            Place.of(e.arrivalAirport(), airportCities), e.arrivalDateTime()));
                }
                case FlightChanged e -> {
                    flightEntries.put(e.flightId(), toFlightEntries(e));
                    flightLegs.put(e.flightId(), new Leg(
                            Place.of(e.departureAirport(), airportCities), e.departureDateTime(),
                            Place.of(e.arrivalAirport(), airportCities), e.arrivalDateTime()));
                }
                case FlightCancelled e -> {
                    flightEntries.remove(e.flightId());
                    flightLegs.remove(e.flightId());
                }
                case TrainBooked e -> {
                    trainEntries.put(e.tripId(), toTrainEntries(e));
                    trainLegs.put(e.tripId(), new Leg(
                            Place.of(e.departureStation()), e.departureDateTime(),
                            Place.of(e.arrivalStation()), e.arrivalDateTime()));
                }
                case TrainChanged e -> {
                    trainEntries.put(e.tripId(), toTrainEntries(e));
                    trainLegs.put(e.tripId(), new Leg(
                            Place.of(e.departureStation()), e.departureDateTime(),
                            Place.of(e.arrivalStation()), e.arrivalDateTime()));
                }
                case TrainCancelled e -> {
                    trainEntries.remove(e.tripId());
                    trainLegs.remove(e.tripId());
                }
                case HotelBooked e -> hotelEntries.put(e.hotelBookingId(), toHotelEntries(e));
                case HotelChanged e -> hotelEntries.put(e.hotelBookingId(), toHotelEntries(e));
                case HotelBookingCancelled(HotelBookingId hotelBookingId, String _) -> hotelEntries.remove(hotelBookingId);
                // The conference state machine, folded exactly as ConferenceCalendarProjector folds
                // it — same nine events, same ConferenceState, so the itinerary cannot disagree
                // with the calendar about whether Ted is going or speaking.
                case ConferencePlanned e -> conferences.put(e.conferenceId(), TrackedConference.from(e));
                case ConferenceCancelled(ConferenceId conferenceId, String _) -> conferences.remove(conferenceId);
                case ConferenceDatesChanged e -> conferences.computeIfPresent(e.conferenceId(),
                        (id, tracked) -> tracked.movedTo(e.startDate(), e.endDate()));
                case ConferenceAttendanceConfirmed e -> updateConference(e.conferenceId(), p -> p.confirmed(e.basis()));
                case ConferenceAttendanceDeclined e -> updateConference(e.conferenceId(), ConferenceState::declined);
                case TalkSubmitted e -> updateConference(e.conferenceId(), ConferenceState::submitted);
                case TalkAccepted e -> updateConference(e.conferenceId(), ConferenceState::accepted);
                case TalkRejected e -> updateConference(e.conferenceId(), ConferenceState::rejected);
                case TalkWithdrawn e -> updateConference(e.conferenceId(), ConferenceState::withdrawn);
                case InvitedToSpeak e -> updateConference(e.conferenceId(), ConferenceState::invited);
                case GatheringPlanned e -> gatheringEntries.put(e.gatheringId(), toGatheringEntry(
                        e.gatheringId(), e.title(), e.venueName(), e.location(),
                        e.speaking(), e.infoUrl(), e.startsAt(), e.endsAt()));
                case GatheringChanged e -> gatheringEntries.put(e.gatheringId(), toGatheringEntry(
                        e.gatheringId(), e.title(), e.venueName(), e.location(),
                        e.speaking(), e.infoUrl(), e.startsAt(), e.endsAt()));
                case PrivateEventPlanned e -> privateEventEntries.put(e.privateEventId(), toPrivateEventEntry(e));
                case PrivateEventCancelled(PrivateEventId privateEventId, String _) -> privateEventEntries.remove(privateEventId);
                case GroundTransferPlanned e -> putGroundTransfer(e);
                case GroundTransferChanged e -> putGroundTransfer(e);
                case GroundTransferCancelled e -> {
                    groundTransferEntries.remove(e.groundTransferId());
                    transferLegs.remove(e.groundTransferId());
                }
                default -> {}
            }
        });
    }

    /**
     * The earliest day on or after {@code date} that has an entry of its own. An ongoing stay is
     * not an entry: a day spent mid-stay has nothing on it to jump to.
     */
    public Optional<LocalDate> firstEntryDateOnOrAfter(LocalDate date) {
        return Stream.of(
                        flightEntries.values().stream().flatMap(List::stream),
                        trainEntries.values().stream().flatMap(List::stream),
                        hotelEntries.values().stream().flatMap(List::stream),
                        conferences.values().stream().flatMap(t -> t.entries().stream()),
                        gatheringEntries.values().stream(),
                        privateEventEntries.values().stream(),
                        groundTransferEntries.values().stream()
                )
                .flatMap(s -> s)
                .map(e -> e.anchorTime().toLocalDate())
                .filter(d -> !d.isBefore(date))
                .min(Comparator.naturalOrder());
    }

    /**
     * The stay covering {@code date} in full, for a day the itinerary would otherwise leave blank.
     * Check-in and check-out days are deliberately <em>not</em> covered: each already has its own
     * entry, which says where the traveler is more precisely than this line could.
     * <p>
     * Both booking intents count. The itinerary draws a tentative stay exactly as it draws a final
     * one, and a bed booked on spec still answers "where am I sleeping".
     */
    public Optional<OngoingStay> ongoingStayOn(LocalDate date) {
        return hotelEntries.values().stream()
                .filter(stay -> spansAllOf(stay, date))
                .flatMap(List::stream)
                .filter(entry -> entry.dayRole() == HotelDayRole.CHECK_IN)
                // Overlapping stays are a data problem /schedule-problems reports; pick the one
                // that started first so the answer is at least the same on every render.
                .min(Comparator.comparing(HotelItineraryEntry::anchorTime))
                .map(entry -> new OngoingStay(entry.hotelName(),
                        entry.address().city(), cityLabel.qualifier(entry.address())));
    }

    private static boolean spansAllOf(List<HotelItineraryEntry> stay, LocalDate date) {
        return stay.stream().anyMatch(entry -> entry.dayRole() == HotelDayRole.CHECK_IN
                                               && entry.anchorTime().toLocalDate().isBefore(date))
               && stay.stream().anyMatch(entry -> entry.dayRole() == HotelDayRole.CHECK_OUT
                                                  && entry.anchorTime().toLocalDate().isAfter(date));
    }

    public List<ItineraryEntry> entriesForDate(LocalDate date) {
        List<ItineraryEntry> result = new ArrayList<>();
        flightEntries.values().stream()
                .flatMap(List::stream)
                .filter(e -> e.anchorTime().toLocalDate().equals(date))
                .forEach(result::add);
        trainEntries.values().stream()
                .flatMap(List::stream)
                .filter(e -> e.anchorTime().toLocalDate().equals(date))
                .forEach(result::add);
        hotelEntries.values().stream()
                .flatMap(List::stream)
                .filter(e -> e.anchorTime().toLocalDate().equals(date))
                .forEach(result::add);
        conferences.values().stream()
                .flatMap(t -> t.entries().stream())
                .filter(e -> e.anchorDateTime().toLocalDate().equals(date))
                .forEach(result::add);
        gatheringEntries.values().stream()
                .filter(e -> e.anchorTime().toLocalDate().equals(date))
                .forEach(result::add);
        privateEventEntries.values().stream()
                .filter(e -> e.anchorTime().toLocalDate().equals(date))
                .forEach(result::add);
        groundTransferEntries.values().stream()
                .filter(e -> e.anchorTime().toLocalDate().equals(date))
                .forEach(result::add);
        result.sort(Comparator.comparing(this::sortTime)
                .thenComparing(entry -> isCheckOut(entry) ? 0 : 1));
        return Collections.unmodifiableList(result);
    }

    /**
     * Where an entry sits in its day: its own time, except that a hotel's time is the hotel's
     * official one, not Ted's, and the legs say when he is really there.
     * <ul>
     * <li>A <strong>check-out sits no later than the first leg leaving its city that day</strong>
     * (Ted, 2026-11-15; {@code docs/mockups/ItineraryCheckOutOrder.html}). A check-out time is the
     * latest he may leave, so an 11:00 check-out belongs above the 09:45 train he is obviously not
     * taking from the room.</li>
     * <li>A <strong>check-in sits no earlier than the last leg arriving in its city that
     * day</strong> (Ted, 2026-11-16). A check-in time is the earliest he may arrive, so a 15:00
     * check-in in Berlin belongs below the transfer from Potsdam that lands him there at 17:00 —
     * the same reason {@code ScheduleTimeline} keeps check-ins in the evening.</li>
     * </ul>
     * On a tie the check-out goes first: he leaves the room, then the town. A check-in needs no
     * tie-break of its own — a leg's entry sits at its departure, so the leg that moves a check-in
     * is always above it already.
     * <p>
     * Only a flight, train or ground transfer moves a hotel entry. An event in the same city does
     * not: he may go back to the room after breakfast, or drop his bags before the tour, and
     * nothing here can tell, so either is still said by editing the hotel's time.
     */
    private LocalDateTime sortTime(ItineraryEntry entry) {
        if (!(entry instanceof HotelItineraryEntry hotelEntry)) {
            return entry.anchorTime();
        }
        Place hotel = Place.of(hotelEntry.address());
        LocalDateTime hotelTime = hotelEntry.anchorTime();
        if (hotel.value().isBlank()) {
            return hotelTime;
        }
        Stream<Leg> legs = Stream.of(flightLegs.values(), trainLegs.values(), transferLegs.values())
                .flatMap(Collection::stream);
        return switch (hotelEntry.dayRole()) {
            case CHECK_OUT -> legs
                    .filter(leg -> leg.from().matches(hotel))
                    .map(leg -> leg.leaves().localDateTime())
                    .filter(leaves -> leaves.toLocalDate().equals(hotelTime.toLocalDate()))
                    .filter(leaves -> leaves.isBefore(hotelTime))
                    .min(Comparator.naturalOrder())
                    .orElse(hotelTime);
            case CHECK_IN -> legs
                    .filter(leg -> leg.to().matches(hotel))
                    .map(leg -> leg.arrives().localDateTime())
                    .filter(arrives -> arrives.toLocalDate().equals(hotelTime.toLocalDate()))
                    .filter(arrives -> arrives.isAfter(hotelTime))
                    .max(Comparator.naturalOrder())
                    .orElse(hotelTime);
        };
    }

    private static boolean isCheckOut(ItineraryEntry entry) {
        return entry instanceof HotelItineraryEntry hotel && hotel.dayRole() == HotelDayRole.CHECK_OUT;
    }

    private record Leg(Place from, ZonedTimestamp leaves, Place to, ZonedTimestamp arrives) {}

    private static List<FlightItineraryEntry> toFlightEntries(FlightBooked e) {
        return toFlightEntries(e.flightId(), e.airline(), e.flightNumber(),
                e.departureAirport().code(), e.departureDateTime(),
                e.arrivalAirport().code(), e.arrivalDateTime());
    }

    private static List<FlightItineraryEntry> toFlightEntries(FlightChanged e) {
        return toFlightEntries(e.flightId(), e.airline(), e.flightNumber(),
                e.departureAirport().code(), e.departureDateTime(),
                e.arrivalAirport().code(), e.arrivalDateTime());
    }

    /**
     * Each endpoint keeps its own {@link ZonedTimestamp} so the renderer can emit the UTC instant
     * alongside the airport-local wall-clock. Day bucketing stays local (decision 7): a flight
     * gets a second, ARRIVAL entry only when it lands on a different <em>local</em> day than it
     * left — which is exactly the case a traveler needs to see twice.
     */
    private static List<FlightItineraryEntry> toFlightEntries(
            FlightId flightId,
            String airline, String flightNumber,
            String depCode, ZonedTimestamp depDt,
            String arrCode, ZonedTimestamp arrDt) {
        FlightItineraryEntry departure = new FlightItineraryEntry(
                flightId, FlightDayRole.DEPARTURE, airline, flightNumber, depCode, depDt, arrCode, arrDt);
        LocalDateTime depLocal = depDt.localDateTime();
        LocalDateTime arrLocal = arrDt.localDateTime();
        if (depLocal.toLocalDate().equals(arrLocal.toLocalDate()) && !arrLocal.isBefore(depLocal)) {
            return List.of(departure);
        }
        return List.of(departure, new FlightItineraryEntry(
                flightId, FlightDayRole.ARRIVAL, airline, flightNumber, depCode, depDt, arrCode, arrDt));
    }

    private static List<TrainItineraryEntry> toTrainEntries(TrainBooked e) {
        // Bucket each endpoint on its own entry-zone local day (decision 7).
        return toTrainEntries(e.tripId(), e.serviceId(), e.departureStation(), e.departureDateTime(),
                e.arrivalStation(), e.arrivalDateTime());
    }

    private static List<TrainItineraryEntry> toTrainEntries(TrainChanged e) {
        return toTrainEntries(e.tripId(), e.serviceId(), e.departureStation(), e.departureDateTime(),
                e.arrivalStation(), e.arrivalDateTime());
    }

    private static List<TrainItineraryEntry> toTrainEntries(
            TrainTripId tripId,
            String serviceId,
            TrainStationAddress departureStation, ZonedTimestamp departureDateTime,
            TrainStationAddress arrivalStation, ZonedTimestamp arrivalDateTime) {
        TrainItineraryEntry departure = new TrainItineraryEntry(
                tripId, TrainDayRole.DEPARTURE, serviceId,
                departureStation.name(), departureStation.city(), departureStation.mapsUrl(),
                departureDateTime,
                arrivalStation.name(), arrivalStation.city(), arrivalStation.mapsUrl(),
                arrivalDateTime);
        if (departureDateTime.localDateTime().toLocalDate()
                .equals(arrivalDateTime.localDateTime().toLocalDate())) {
            return List.of(departure);
        }
        return List.of(departure, new TrainItineraryEntry(
                tripId, TrainDayRole.ARRIVAL, serviceId,
                departureStation.name(), departureStation.city(), departureStation.mapsUrl(),
                departureDateTime,
                arrivalStation.name(), arrivalStation.city(), arrivalStation.mapsUrl(),
                arrivalDateTime));
    }

    private static List<HotelItineraryEntry> toHotelEntries(HotelBooked e) {
        return toHotelEntries(e.hotelBookingId(), e.hotelName(), e.address(), e.bookingIntent(),
                e.checkIn(), e.checkOut(), e.mapsUrl());
    }

    private static List<HotelItineraryEntry> toHotelEntries(HotelChanged e) {
        return toHotelEntries(e.hotelBookingId(), e.hotelName(), e.address(), e.bookingIntent(),
                e.checkIn(), e.checkOut(), e.mapsUrl());
    }

    private static List<HotelItineraryEntry> toHotelEntries(
            HotelBookingId hotelBookingId, String hotelName, Address address, BookingIntent bookingIntent,
            ZonedTimestamp checkIn, ZonedTimestamp checkOut, String rawMapsUrl) {
        String mapsUrl = rawMapsUrl.isBlank()
                ? AddressRenderer.mapsUrl(hotelName, address)
                : rawMapsUrl;
        return List.of(
                new HotelItineraryEntry(hotelBookingId, hotelName, address, bookingIntent,
                        HotelDayRole.CHECK_IN, checkIn, mapsUrl),
                new HotelItineraryEntry(hotelBookingId, hotelName, address, bookingIntent,
                        HotelDayRole.CHECK_OUT, checkOut, mapsUrl));
    }

    private static GatheringItineraryEntry toGatheringEntry(GatheringId gatheringId,
                                                            String title,
                                                            String venueName,
                                                            Address location,
                                                            boolean speaking,
                                                            String infoUrl,
                                                            ZonedTimestamp startsAt,
                                                            ZonedTimestamp endsAt) {
        return new GatheringItineraryEntry(
                gatheringId,
                title, venueName,
                location.city(), new CityLabel().qualifier(location),
                speaking, infoUrl,
                startsAt, endsAt);
    }

    private static PrivateEventItineraryEntry toPrivateEventEntry(PrivateEventPlanned e) {
        return new PrivateEventItineraryEntry(
                e.privateEventId(),
                e.title(), e.venueName(),
                e.location().city(), new CityLabel().qualifier(e.location()),
                e.startsAt(), e.endsAt());
    }

    /**
     * Anchored on the departure alone: a transfer takes both ends' times from one zone and is a
     * short hop, so unlike a flight or a train it never needs a second, arrival-day entry.
     */
    private void putGroundTransfer(GroundTransferSnapshot e) {
        groundTransferEntries.put(e.groundTransferId(), toGroundTransferEntry(e));
        transferLegs.put(e.groundTransferId(), new Leg(
                Place.of(e.origin()), e.departsAt(),
                Place.of(e.destination()), e.arrivesAt()));
    }

    private GroundTransferItineraryEntry toGroundTransferEntry(GroundTransferSnapshot e) {
        return new GroundTransferItineraryEntry(
                e.groundTransferId(),
                transferLabel.ownerLabel(e.originAirportCode(), e.originName(), e.origin()),
                transferLabel.ownerLabel(e.destinationAirportCode(), e.destinationName(), e.destination()),
                e.departsAt(), e.arrivesAt(), e.mode());
    }

    /**
     * Moves one conference along its state machine, dropping it from the itinerary the moment it
     * leaves — a declined conference, and one an {@code ACCEPTANCE_REQUIRED} rejection or
     * withdrawal took with it. Both already left the calendar; before 2026-09-09 neither left here, so a conference Ted
     * had been rejected from stayed on the family itinerary.
     * <p>
     * An event naming a conference this projector has never seen is ignored, which is the same
     * thing {@code ConferenceCalendarProjector.update} does.
     */
    private void updateConference(ConferenceId conferenceId, UnaryOperator<ConferenceState> change) {
        TrackedConference tracked = conferences.get(conferenceId);
        if (tracked == null) {
            return;
        }
        ConferenceState moved = change.apply(tracked.state());
        if (moved.dropped()) {
            conferences.remove(conferenceId);
        } else {
            conferences.put(conferenceId, tracked.showing(moved));
        }
    }

    /**
     * One conference's itinerary days alongside where it stands. The days are rebuilt whenever the
     * state moves, because every {@link ConferenceItineraryEntry} carries the commitment and the
     * speaking flag — the same arrangement {@code ConferenceCalendarProjector.Tracked} uses, and for
     * the same reason: {@link ConferenceState} holds what the entries may not.
     * <p>
     * The dates are held apart from {@code planned} because a {@link ConferenceDatesChanged} moves
     * them; everything else is read off the plan, which nothing changes.
     */
    private record TrackedConference(ConferencePlanned planned,
                                     ZonedTimestamp startDate, ZonedTimestamp endDate,
                                     ConferenceState state,
                                     List<ConferenceItineraryEntry> entries) {

        static TrackedConference from(ConferencePlanned planned) {
            ConferenceState state = ConferenceState.planned(planned.format());
            return new TrackedConference(planned, planned.startDate(), planned.endDate(), state,
                    toConferenceEntries(planned, planned.startDate(), planned.endDate(), state));
        }

        TrackedConference showing(ConferenceState moved) {
            return new TrackedConference(planned, startDate, endDate, moved,
                    toConferenceEntries(planned, startDate, endDate, moved));
        }

        TrackedConference movedTo(ZonedTimestamp newStart, ZonedTimestamp newEnd) {
            return new TrackedConference(planned, newStart, newEnd, state,
                    toConferenceEntries(planned, newStart, newEnd, state));
        }
    }

    private static List<ConferenceItineraryEntry> toConferenceEntries(ConferencePlanned e,
                                                                     ZonedTimestamp startDate,
                                                                     ZonedTimestamp endDate,
                                                                     ConferenceState state) {
        // Itinerary days are venue-local days (see CalendarEntry), so the entry keeps the
        // wall-clock the traveler will actually read off a clock when they get there.
        LocalDateTime startDateTime = startDate.localDateTime();
        LocalDate start = startDateTime.toLocalDate();
        int totalDays = (int) ChronoUnit.DAYS.between(start, endDate.localDateTime().toLocalDate()) + 1;
        // Published only for a conference Ted is committed to: a "Maybe" entry wearing the badge
        // would say he was asked to speak somewhere he has not decided about.
        //
        // The commitment half of this test is belt-and-braces and today unreachable — verified by
        // mutation, which no test catches. ConferenceState.speaking() already answers false for
        // every uncommitted state (INVITED and NOT_SPEAKING both go through
        // committedOnASpeakingBasis), and the one status that answers true unconditionally,
        // ACCEPTED, is set by accepted(), which commits attendance in the same move. It stays for
        // the reason PublicCalendarProjector's identical repeat stays: the rule lives in
        // ConferenceState, and a read model that publishes the badge says out loud what it
        // requires rather than inheriting it silently.
        boolean speaking = state.commitment() == AttendanceCommitment.GOING && state.speaking();
        List<ConferenceItineraryEntry> entries = new ArrayList<>();
        for (int i = 0; i < totalDays; i++) {
            entries.add(new ConferenceItineraryEntry(
                    e.conferenceId(), e.name(), e.venueName(), e.venueAddress(),
                    i + 1, totalDays, start.plusDays(i).atTime(startDateTime.toLocalTime()),
                    e.infoUrl(), speaking, state.commitment()));
        }
        return entries;
    }
}
