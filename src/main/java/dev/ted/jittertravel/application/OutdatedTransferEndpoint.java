package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.EndpointMove;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZonedTimestamp;

import java.time.Instant;
import java.time.LocalDate;

/**
 * One end of a planned ground transfer that no longer fits what it was picked from
 * ({@code docs/GroundTransferEndpointReferencesPlan.md}, D2 and D2a–D2e): the hotel, leg or event is
 * gone, its days or time have moved, or its venue has. One per end, so a ride with both ends outdated
 * is two of these, and each names one fix.
 * <p>
 * It carries facts, never sentences: the renderer says "Motel One Berlin-Alexanderplatz was
 * canceled" from {@code endpointName} and {@link EndpointGone}. Built from events alone by
 * {@link ScheduleGapProjector}.
 *
 * @param route        the ride as the itinerary names it, from the transfer's own snapshot
 * @param endpointName what the itinerary calls the thing at this end now (the last name it had, if
 *                     gone): a hotel's name, a flight's or train's label, an event's title
 */
public record OutdatedTransferEndpoint(
        GroundTransferId groundTransferId,
        String route,
        ZonedTimestamp departsAt,
        ZonedTimestamp arrivesAt,
        TransferSide side,
        EndpointSource.Kind kind,
        String endpointName,
        Reason reason
) implements ScheduleProblem {

    /** It stops mattering once the ride would have happened. */
    @Override
    public Instant relevantUntil() {
        return arrivesAt.utc();
    }

    /** Why the end no longer fits, most serious first when more than one applies (D2c). */
    public sealed interface Reason
            permits EndpointGone, EndpointDaysMoved, EndpointTimeMoved, EndpointPlaceMoved {
    }

    /** The thing no longer exists, and how it went: each reads differently (mockup M3). */
    public record EndpointGone(How how) implements Reason {
        public enum How {
            CANCELLED,
            /** A flight replaced by others through a rebooking: "was rebooked onto other flights". */
            REBOOKED,
            /** A conference declined, or dropped by a rejection: "is no longer on the schedule". */
            NO_LONGER_ON_THE_SCHEDULE
        }
    }

    /** The ride's day is no longer one of the hotel's or event's days, which are now these. */
    public record EndpointDaysMoved(LocalDate firstDay, LocalDate lastDay) implements Reason {
    }

    /**
     * The leg or event's moment is now {@code now}: on the wrong side of the ride, or more than two
     * hours from the one the ride was planned around (D2b). {@code move} says which, and only
     * {@link EndpointMove#canBeKeptAsItIs()} may be offered "Still fine" (D2d).
     *
     * @param asPlanned the moment the ride was planned around; {@code null} when the end is only on
     *                  the wrong side and the ride was recorded before D2b
     */
    public record EndpointTimeMoved(ZonedTimestamp asPlanned, ZonedTimestamp now, EndpointMove move)
            implements Reason {
    }

    /** The gathering or conference is now somewhere else than the building the ride goes to (M6). */
    public record EndpointPlaceMoved(String wasVenue, Address wasAddress, String nowVenue, Address nowAddress)
            implements Reason {
    }
}
