package dev.ted.jittertravel.domain;

import java.time.Duration;
import java.time.LocalDate;

/**
 * What one end of a ground transfer was picked from: the hotel booking, the flight or train leg, or
 * the event whose venue it is. The transfer keeps a <em>snapshot</em> of the end's name and address
 * as well, which answers "what did I plan"; this reference is what answers "is it still true", so a
 * transfer to a hotel that was since cancelled can say so. See
 * {@code docs/GroundTransferEndpointReferencesPlan.md}.
 * <p>
 * {@link #NONE} for a bare airport, which has nothing that can be cancelled or moved, and for every
 * transfer planned before this field existed.
 * <p>
 * <strong>Not the form's token.</strong> The plan form's {@code hotel:<id>} strings are a form
 * detail; a stored payload is a contract forever (R7), so the kind is an enum and the id is the id.
 * The leg's end is stored rather than implied by which side of the transfer the source is on: a
 * stored contract says what it means.
 * <p>
 * <strong>A sealed type, one variant per kind, each holding that kind's typed id</strong> (R14, Ted,
 * 2026-11-28). It was a {@code (Kind, String id)} pair until then, which let a flight's id be stored
 * under {@code HOTEL} and made every reader parse the string back. The stored JSON did not change: an
 * infrastructure serializer ({@code TypedReferenceJson}) writes each variant as the same
 * {@code {"kind", "id"}} pair, so this type needs no Jackson annotations.
 * <p>
 * {@link Kind} stays as the id-free name of the variant, for what is said about an end without
 * pointing at it: a refusal under the form, a line in the schedule report.
 */
public sealed interface EndpointSource {

    enum Kind {
        NONE, HOTEL, FLIGHT_ARRIVAL, FLIGHT_DEPARTURE,
        TRAIN_ARRIVAL, TRAIN_DEPARTURE, GATHERING, CONFERENCE, PRIVATE_EVENT
    }

    EndpointSource NONE = new None();

    /** A bare airport, or a transfer planned before the sources existed. */
    record None() implements EndpointSource {
    }

    record Hotel(HotelBookingId hotelBookingId) implements EndpointSource {
        public Hotel {
            requireId(hotelBookingId);
        }
    }

    /** The flight whose landing the ride leaves from. */
    record FlightArrival(FlightId flightId) implements EndpointSource {
        public FlightArrival {
            requireId(flightId);
        }
    }

    /** The flight whose departure the ride is going to. */
    record FlightDeparture(FlightId flightId) implements EndpointSource {
        public FlightDeparture {
            requireId(flightId);
        }
    }

    record TrainArrival(TrainTripId trainTripId) implements EndpointSource {
        public TrainArrival {
            requireId(trainTripId);
        }
    }

    record TrainDeparture(TrainTripId trainTripId) implements EndpointSource {
        public TrainDeparture {
            requireId(trainTripId);
        }
    }

    record Gathering(GatheringId gatheringId) implements EndpointSource {
        public Gathering {
            requireId(gatheringId);
        }
    }

    record Conference(ConferenceId conferenceId) implements EndpointSource {
        public Conference {
            requireId(conferenceId);
        }
    }

    record PrivateEvent(PrivateEventId privateEventId) implements EndpointSource {
        public PrivateEvent {
            requireId(privateEventId);
        }
    }

    private static void requireId(Object id) {
        if (id == null) {
            throw new IllegalArgumentException("An end picked from something names it");
        }
    }

    /** The variant's name without its id. */
    default Kind kind() {
        return switch (this) {
            case None _ -> Kind.NONE;
            case Hotel _ -> Kind.HOTEL;
            case FlightArrival _ -> Kind.FLIGHT_ARRIVAL;
            case FlightDeparture _ -> Kind.FLIGHT_DEPARTURE;
            case TrainArrival _ -> Kind.TRAIN_ARRIVAL;
            case TrainDeparture _ -> Kind.TRAIN_DEPARTURE;
            case Gathering _ -> Kind.GATHERING;
            case Conference _ -> Kind.CONFERENCE;
            case PrivateEvent _ -> Kind.PRIVATE_EVENT;
        };
    }

    /**
     * Whether a ride on {@code day} falls outside this end's own days: a hotel's check-in through
     * check-out, or an event's start through end, each read in its own zone. Exact, with no margin
     * (Ted, 2026-11-27): a ride the day before a conference goes to the hotel booked at the venue,
     * not to the conference, so the conference is the wrong end to pick and the form refuses it.
     * <p>
     * Flights and trains are never held to a day here: they are held to their time instead, and an
     * overnight landing is legitimately ridden from on the next day. A bare airport has no days.
     * <p>
     * One rule for two callers: the plan and change commands refuse such a ride, and the schedule
     * reports a planned one as no longer valid once its end moves, so "no longer valid" always means
     * "the form would refuse this ride if it were entered today".
     *
     * @param window the end's days as they stand, or {@code null} when nothing is known about them
     */
    default boolean excludesDay(TransferEndpointWindow window, LocalDate day) {
        return switch (kind()) {
            case HOTEL, GATHERING, CONFERENCE, PRIVATE_EVENT -> window != null && !window.coversDay(day);
            case NONE, FLIGHT_ARRIVAL, FLIGHT_DEPARTURE, TRAIN_ARRIVAL, TRAIN_DEPARTURE -> false;
        };
    }

    /**
     * The moment of this end a ride on {@code side} is planned around (D2b): a leg's own moment (its
     * arrival when ridden from, its departure when ridden to), an event's end when ridden from and its
     * start when ridden to. {@code null} for a hotel, which is held to its days and never to a time,
     * for a bare airport, and when the end's window is not known.
     */
    default ZonedTimestamp momentFor(TransferSide side, TransferEndpointWindow window) {
        if (window == null) {
            return null;
        }
        return switch (kind()) {
            case FLIGHT_ARRIVAL, FLIGHT_DEPARTURE, TRAIN_ARRIVAL, TRAIN_DEPARTURE -> window.start();
            case GATHERING, CONFERENCE, PRIVATE_EVENT -> side == TransferSide.ORIGIN ? window.end() : window.start();
            case NONE, HOTEL -> null;
        };
    }

    /**
     * D5 (Ted, 2026-11-17): whether the ride's times put it on the wrong side of this leg's moment —
     * it leaves before the leg it is picked up from has landed, or reaches the leg it is dropped at
     * after that leg has left. Strict: leaving exactly as the leg lands is allowed. Only a flight or
     * train is held to its time this way.
     * <p>
     * One rule for two callers, like {@link #excludesDay}: the commands refuse such a ride, and the
     * schedule reports a planned one whose leg has since moved to the wrong side of it.
     */
    default boolean isContradictedBy(ZonedTimestamp legMoment, ZonedTimestamp departsAt, ZonedTimestamp arrivesAt) {
        if (legMoment == null) {
            return false;
        }
        return switch (kind()) {
            case FLIGHT_ARRIVAL, TRAIN_ARRIVAL -> departsAt.utc().isBefore(legMoment.utc());
            case FLIGHT_DEPARTURE, TRAIN_DEPARTURE -> arrivesAt.utc().isAfter(legMoment.utc());
            case NONE, HOTEL, GATHERING, CONFERENCE, PRIVATE_EVENT -> false;
        };
    }

    /**
     * Whether this end's moment has moved more than two hours, earlier or later, from the one the
     * ride was planned around (D2b, Ted, 2026-11-27): "I would probably take a different transfer."
     * Exactly two hours is still the same ride. A hotel never moves this way, being held to its days,
     * and an end with no moment as planned (one recorded before D2b) is never checked.
     */
    default boolean hasMovedTooFar(ZonedTimestamp asPlanned, ZonedTimestamp now) {
        if (asPlanned == null || now == null) {
            return false;
        }
        // More than this, either way, and Ted would probably take a different ride (D2b).
        Duration movedAtMost = Duration.ofHours(2);
        return switch (kind()) {
            case FLIGHT_ARRIVAL, FLIGHT_DEPARTURE, TRAIN_ARRIVAL, TRAIN_DEPARTURE,
                 GATHERING, CONFERENCE, PRIVATE_EVENT ->
                    Duration.between(asPlanned.utc(), now.utc()).abs().compareTo(movedAtMost) > 0;
            case NONE, HOTEL -> false;
        };
    }

    /**
     * How this end's moment has moved against the ride, for the schedule's report and for the "Still
     * fine" command, which must refuse what the page would not offer (D2d). The wrong side comes
     * first, because it holds however small the move. The day is read in the end's own zone.
     */
    default EndpointMove moveOf(ZonedTimestamp asPlanned, ZonedTimestamp now,
                                ZonedTimestamp departsAt, ZonedTimestamp arrivesAt) {
        if (isContradictedBy(now, departsAt, arrivesAt)) {
            return EndpointMove.NO_LONGER_FITS_THE_RIDE;
        }
        if (!hasMovedTooFar(asPlanned, now)) {
            return EndpointMove.WITHIN_TWO_HOURS;
        }
        return asPlanned.atEntryZone().toLocalDate().equals(now.atEntryZone().toLocalDate())
                ? EndpointMove.MOVED_THE_SAME_DAY
                : EndpointMove.MOVED_TO_ANOTHER_DAY;
    }
}
