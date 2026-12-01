package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.GroundTransferCancelled;
import dev.ted.jittertravel.domain.GroundTransferChanged;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.GroundTransferPlanned;
import dev.ted.jittertravel.domain.GroundTransferSnapshot;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import dev.ted.jittertravel.infrastructure.EventStreamConsumer;
import dev.ted.jittertravel.infrastructure.StoredEvent;

import java.time.Instant;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Which planned ground transfers point at a given hotel, leg or event: what the cancel pages say a
 * cancel leaves behind ({@code docs/GroundTransferEndpointReferencesPlan.md}, D7, M2).
 * <p>
 * A projector of its own rather than a method on {@link ScheduleGapProjector}, so the cancel
 * controllers depend on one narrow question instead of a class they otherwise never use. The cost is
 * a second fold of the three ground-transfer events, which the propagation tests guard.
 * <p>
 * It knows nothing about whether the thing pointed at is still there: "which rides point here" is all
 * a page about to cancel it needs. A ride with no source (planned before references, D3) points at
 * nothing and is never listed.
 */
public class TransfersByEndpointProjector implements EventStreamConsumer {

    private final Map<GroundTransferId, Ride> rides = new ConcurrentHashMap<>();
    private final TransferEndpointLabel label = new TransferEndpointLabel();

    /** Relevant until it arrives, as an outdated end on Schedule Problems is. */
    private record Ride(GroundTransferId groundTransferId, String route, ZonedTimestamp departsAt,
                        Instant arrivesAt, EndpointSource originSource, EndpointSource destinationSource)
            implements TemporalView {
        @Override
        public Instant relevantUntil() {
            return arrivesAt;
        }
    }

    @Override
    public void handle(Stream<StoredEvent> eventStream) {
        eventStream.forEach(stored -> {
            switch (stored.payload()) {
                case GroundTransferPlanned e -> rides.put(e.groundTransferId(), rideOf(e));
                case GroundTransferChanged e -> rides.put(e.groundTransferId(), rideOf(e));
                case GroundTransferCancelled e -> rides.remove(e.groundTransferId());
                default -> { /* not a ground-transfer event */ }
            }
        });
    }

    /**
     * The rides with an end picked from any of {@code sources}, soonest first. A ride that has already
     * arrived by {@code now} is left out: Schedule Problems no longer lists it, so a cancel page
     * saying it will would be wrong, and it can no longer be changed anyway. Both filter with
     * {@link TimeView#FUTURE} on the arrival, so the two cannot disagree.
     */
    public List<ReferencingTransfer> transfersReferencing(Set<EndpointSource> sources, Instant now) {
        return rides.values().stream()
                .filter(ride -> TimeView.FUTURE.includes(ride, now))
                .map(ride -> new ReferencingTransfer(ride.groundTransferId(), ride.route(), ride.departsAt(),
                        sidesPointingAt(ride, sources)))
                .filter(listed -> !listed.sides().isEmpty())
                .sorted(Comparator.comparing((ReferencingTransfer listed) -> listed.departsAt().utc())
                                .thenComparing(listed -> listed.groundTransferId().id()))
                .toList();
    }

    private static Set<TransferSide> sidesPointingAt(Ride ride, Set<EndpointSource> sources) {
        Set<TransferSide> sides = EnumSet.noneOf(TransferSide.class);
        if (sources.contains(ride.originSource())) {
            sides.add(TransferSide.ORIGIN);
        }
        if (sources.contains(ride.destinationSource())) {
            sides.add(TransferSide.DESTINATION);
        }
        return sides;
    }

    private Ride rideOf(GroundTransferSnapshot e) {
        return new Ride(e.groundTransferId(), label.ownerRoute(e), e.departsAt(), e.arrivesAt().utc(),
                e.originSource(), e.destinationSource());
    }
}
