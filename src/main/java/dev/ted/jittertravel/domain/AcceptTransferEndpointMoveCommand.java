package dev.ted.jittertravel.domain;

import java.util.stream.Stream;

/**
 * "Still fine": keeps a ride as it is after the endpoint at one end moved more than two hours on the
 * same day ({@code docs/GroundTransferEndpointReferencesPlan.md}, D2d).
 * <p>
 * <strong>It refuses what the page would not offer.</strong> The rule is
 * {@link EndpointSource#moveOf} → {@link EndpointMove#canBeKeptAsItIs()}, the same one the schedule
 * uses to decide whether to offer Still fine, so a hand-made POST cannot keep a ride whose endpoint
 * moved onto another day, or to the wrong side of the ride. The refusal needs state, so it is made
 * in {@link #execute} and recorded (H4).
 */
public record AcceptTransferEndpointMoveCommand(
        GroundTransferId groundTransferId,
        TransferSide side
) implements DomainCommand<AcceptTransferEndpointMoveContext> {

    public AcceptTransferEndpointMoveCommand {
        if (groundTransferId == null || side == null) {
            throw new IllegalArgumentException("Still fine names a ride and one of its ends");
        }
    }

    @Override
    public Stream<TransferEndpointMoveAccepted> execute(AcceptTransferEndpointMoveContext context) {
        if (context.now() == null
            || !context.source().moveOf(context.asPlanned(), context.now(),
                                        context.departsAt(), context.arrivesAt()).canBeKeptAsItIs()) {
            throw new NoEndpointMoveToAccept("Nothing at the " + side + " of " + groundTransferId
                                             + " can be kept as it is");
        }
        return Stream.of(new TransferEndpointMoveAccepted(groundTransferId, side, context.now()));
    }
}
