package dev.ted.jittertravel.application;

import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointTimeMoved;
import dev.ted.jittertravel.domain.AcceptTransferEndpointMoveCommand;
import dev.ted.jittertravel.domain.AcceptTransferEndpointMoveContext;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.web.AcceptTransferEndpointMoveRequest;

import java.util.Optional;
import java.util.UUID;

/**
 * "Still fine" (D2d of {@code docs/GroundTransferEndpointReferencesPlan.md}): keeps a ride as it is
 * after one of its endpoints moved more than two hours on the same day.
 * <p>
 * <strong>Its decision context comes from {@link ScheduleGapProjector}, not a fold of the stream.</strong>
 * The facts are where a flight, train or event stands now and what the ride was planned around,
 * Still fine included: re-folding every leg and event kind here would be a second copy of that
 * projector. It is registered synchronously (updated inside {@code append}, on one instance), which
 * R1 allows a decision to read. The rule itself is the command's.
 */
public class AcceptTransferEndpointMove {

    private final CommandExecutor commandExecutor;
    private final ScheduleGapProjector scheduleGapProjector;

    public AcceptTransferEndpointMove(CommandExecutor commandExecutor, ScheduleGapProjector scheduleGapProjector) {
        this.commandExecutor = commandExecutor;
        this.scheduleGapProjector = scheduleGapProjector;
    }

    public void accept(UUID commandId, AcceptTransferEndpointMoveRequest request) {
        GroundTransferId groundTransferId = GroundTransferId.of(request.groundTransferId());
        commandExecutor.execute(commandId, request, contextFor(groundTransferId, request.side()),
                new AcceptTransferEndpointMoveCommand(groundTransferId, request.side()));
    }

    /**
     * Only an end reported for its time has a move to accept. One reported as gone, off its days or
     * at a new venue is reported for that instead (D2c), and has nothing here.
     */
    private AcceptTransferEndpointMoveContext contextFor(GroundTransferId groundTransferId, TransferSide side) {
        Optional<EndpointSource> source = scheduleGapProjector.endpointSource(groundTransferId, side);
        Optional<OutdatedTransferEndpoint> outdated =
                scheduleGapProjector.outdatedTransferEndpoint(groundTransferId, side);
        if (source.isPresent() && outdated.isPresent()
            && outdated.get().reason() instanceof EndpointTimeMoved moved) {
            return new AcceptTransferEndpointMoveContext(source.get(), moved.asPlanned(), moved.now(),
                                                         outdated.get().departsAt(), outdated.get().arrivesAt());
        }
        return AcceptTransferEndpointMoveContext.nothingMoved();
    }
}
