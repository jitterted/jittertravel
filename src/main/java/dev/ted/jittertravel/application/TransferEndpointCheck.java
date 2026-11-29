package dev.ted.jittertravel.application;

import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointDaysMoved;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointGone;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointPlaceMoved;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointTimeMoved;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.Reason;
import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.EndpointMove;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.GroundTransferSnapshot;
import dev.ted.jittertravel.domain.TransferEndpointWindow;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZonedTimestamp;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Whether each end of a planned ground transfer still fits what it was picked from, given what that
 * thing is now. {@link ScheduleGapProjector} does the folding and hands each end's current state in;
 * this class only decides, so the rules sit in one place and read top to bottom.
 * <p>
 * <strong>Every rule is the domain's, never a copy:</strong> {@link EndpointSource#excludesDay} and
 * {@link EndpointSource#isContradictedBy} are what the plan form refuses with, so an end is outdated
 * exactly when the form would refuse it if the ride were entered today. The two-hour move
 * ({@link EndpointSource#hasMovedTooFar}) is the one check the form cannot make, having no earlier
 * plan to compare with.
 */
final class TransferEndpointCheck {

    /** What the thing at one end is now. */
    sealed interface EndNow permits Present, Gone {
    }

    /**
     * Still there. {@code venue} is set only where a venue can move under the ride (a gathering, a
     * conference); {@code null} everywhere else.
     */
    record Present(String name, TransferEndpointWindow window, Venue venue) implements EndNow {
    }

    record Gone(String name, EndpointGone.How how) implements EndNow {
    }

    record Venue(String name, Address address) {
    }

    private final TransferEndpointLabel label = new TransferEndpointLabel();

    /**
     * Origin first, as the itinerary strips are (M3). An end with no source is never checked (D3).
     * Each end's time as planned is passed in rather than read off the ride, because a Still fine
     * (D2d) moves it without changing the ride.
     */
    List<OutdatedTransferEndpoint> check(GroundTransferSnapshot transfer,
                                         ZonedTimestamp originTimeAsPlanned,
                                         ZonedTimestamp destinationTimeAsPlanned,
                                         Function<EndpointSource, Optional<EndNow>> endNow) {
        String route = label.ownerLabel(transfer.originAirportCode(), transfer.originName(), transfer.origin())
                       + " → "
                       + label.ownerLabel(transfer.destinationAirportCode(), transfer.destinationName(),
                                          transfer.destination());
        List<OutdatedTransferEndpoint> outdated = new ArrayList<>();
        check(transfer, TransferSide.ORIGIN, transfer.originSource(), originTimeAsPlanned,
              new Venue(transfer.originName(), transfer.origin()), endNow)
                .map(reasoned -> reasoned.at(transfer, route, TransferSide.ORIGIN, transfer.originSource()))
                .ifPresent(outdated::add);
        check(transfer, TransferSide.DESTINATION, transfer.destinationSource(),
              destinationTimeAsPlanned,
              new Venue(transfer.destinationName(), transfer.destination()), endNow)
                .map(reasoned -> reasoned.at(transfer, route, TransferSide.DESTINATION,
                                             transfer.destinationSource()))
                .ifPresent(outdated::add);
        return outdated;
    }

    /** A reason and the name the thing goes by, before it is placed on its transfer. */
    private record Reasoned(String endpointName, Reason reason) {
        OutdatedTransferEndpoint at(GroundTransferSnapshot transfer, String route, TransferSide side,
                                    EndpointSource source) {
            return new OutdatedTransferEndpoint(transfer.groundTransferId(), route,
                    transfer.departsAt(), transfer.arrivesAt(), side, source.kind(), endpointName, reason);
        }
    }

    /** Gone, then days or time, then place (D2c): one reason per end, the most serious. */
    private Optional<Reasoned> check(GroundTransferSnapshot transfer, TransferSide side,
                                     EndpointSource source, ZonedTimestamp timeAsPlanned,
                                     Venue snapshot, Function<EndpointSource, Optional<EndNow>> endNow) {
        if (source.kind() == EndpointSource.Kind.NONE) {
            return Optional.empty();
        }
        return endNow.apply(source).flatMap(now -> switch (now) {
            case Gone gone -> Optional.of(new Reasoned(gone.name(), new EndpointGone(gone.how())));
            case Present present -> reasonFor(transfer, side, source, timeAsPlanned, snapshot, present)
                    .map(reason -> new Reasoned(present.name(), reason));
        });
    }

    private Optional<Reason> reasonFor(GroundTransferSnapshot transfer, TransferSide side,
                                       EndpointSource source, ZonedTimestamp timeAsPlanned,
                                       Venue snapshot, Present present) {
        // The ride's day as the plan form reads it: the departure, in the ride's own zone.
        LocalDate rideDay = transfer.departsAt().atEntryZone().toLocalDate();
        if (source.excludesDay(present.window(), rideDay)) {
            return Optional.of(new EndpointDaysMoved(
                    present.window().start().atEntryZone().toLocalDate(),
                    present.window().end().atEntryZone().toLocalDate()));
        }
        ZonedTimestamp moment = source.momentFor(side, present.window());
        EndpointMove move = source.moveOf(timeAsPlanned, moment, transfer.departsAt(), transfer.arrivesAt());
        if (move != EndpointMove.WITHIN_TWO_HOURS) {
            return Optional.of(new EndpointTimeMoved(timeAsPlanned, moment, move));
        }
        if (present.venue() != null && moved(snapshot, present.venue())) {
            return Optional.of(new EndpointPlaceMoved(snapshot.name(), snapshot.address(),
                                                      present.venue().name(), present.venue().address()));
        }
        return Optional.empty();
    }

    /**
     * M6: the venue's name, street or city differs from the ride's copy. A postal code or region
     * added later is not a move, and neither is a rename of the event itself, which is why only the
     * venue is compared. Trimmed and case-blind, like every other place comparison in the schedule,
     * so retyping "c-base" as "C-Base" does not send Ted to re-plan a ride to the same building.
     */
    private static boolean moved(Venue was, Venue now) {
        return !same(was.name(), now.name())
               || !same(was.address().street(), now.address().street())
               || !same(was.address().city(), now.address().city());
    }

    private static boolean same(String one, String other) {
        return one.trim().equalsIgnoreCase(other.trim());
    }
}
