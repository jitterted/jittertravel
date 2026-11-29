package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.ChangeGroundTransferCommand;
import dev.ted.jittertravel.domain.ChangeGroundTransferContext;
import dev.ted.jittertravel.domain.GroundTransferCancelled;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.GroundTransferPlanned;
import dev.ted.jittertravel.infrastructure.StoredEvent;
import dev.ted.jittertravel.web.ChangeGroundTransferRequest;

import java.util.UUID;

/**
 * Changes a planned ground transfer in place (plan D6), so an outdated ride is fixed rather than
 * cancelled and re-planned as a stranger.
 * <p>
 * Like {@link CancelGroundTransfer}, it folds whether the ride is still planned from the
 * authoritative event stream rather than a projector (R1 in {@code EventSourcingRulesHeuristics.md}),
 * and goes through {@link CommandExecutor}. The command id is captured at the boundary; there is no
 * {@code now}, because a transfer has no time gate (D6 of the ground transfer plan).
 */
public class ChangeGroundTransfer {
    private final CommandExecutor commandExecutor;
    private final GroundTransferEndpointResolver endpoints;

    public ChangeGroundTransfer(CommandExecutor commandExecutor, GroundTransferEndpointResolver endpoints) {
        this.commandExecutor = commandExecutor;
        this.endpoints = endpoints;
    }

    /**
     * {@code groundTransferId} arrives from the path rather than on the request: which ride is being
     * changed is not something the form submits.
     */
    public void changeGroundTransfer(UUID commandId, String groundTransferId,
                                     ChangeGroundTransferRequest request) {
        ChangeGroundTransferCommand command =
                new ChangeGroundTransferHandler(endpoints).handle(groundTransferId, request);
        commandExecutor.execute(commandId, request, contextFor(command.groundTransferId()), command);
    }

    /** A change keeps the ride planned, so only a cancellation clears the fact. */
    private ChangeGroundTransferContext contextFor(GroundTransferId groundTransferId) {
        boolean exists = commandExecutor.eventsForDecision()
                .map(StoredEvent::payload)
                .reduce(false,
                        (current, event) -> stillPlanned(current, groundTransferId, event),
                        (first, second) -> second);
        return new ChangeGroundTransferContext(exists);
    }

    private boolean stillPlanned(boolean current, GroundTransferId wanted, Object event) {
        return switch (event) {
            case GroundTransferPlanned e when e.groundTransferId().equals(wanted) -> true;
            case GroundTransferCancelled e when e.groundTransferId().equals(wanted) -> false;
            default -> current;
        };
    }
}
