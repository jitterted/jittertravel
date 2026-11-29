package dev.ted.jittertravel.domain;

import java.util.stream.Stream;

/**
 * Changes a planned ground transfer in place, under the same id (plan D6), so the ride that was
 * reported as outdated is the ride that is fixed — not cancelled and re-planned as a stranger.
 * <p>
 * The components are {@link PlanGroundTransferCommand}'s, and so are the rules: the compact
 * constructor runs {@link GroundTransferFit} before the command exists. The one refusal left for
 * {@link #execute} is a transfer that is not planned, because that needs state.
 *
 * @param originWindow      when the origin is "there", or {@code null}; never stored
 * @param destinationWindow the destination's window, or {@code null}; never stored
 */
public record ChangeGroundTransferCommand(
        GroundTransferId groundTransferId,
        String originAirportCode,
        String originName,
        Address origin,
        String destinationAirportCode,
        String destinationName,
        Address destination,
        ZonedTimestamp departsAt,
        ZonedTimestamp arrivesAt,
        String mode,
        EndpointSource originSource,
        EndpointSource destinationSource,
        TransferEndpointWindow originWindow,
        TransferEndpointWindow destinationWindow
) implements DomainCommand<ChangeGroundTransferContext> {

    public ChangeGroundTransferCommand {
        originSource = originSource == null ? EndpointSource.NONE : originSource;
        destinationSource = destinationSource == null ? EndpointSource.NONE : destinationSource;
        GroundTransferFit.require(departsAt, arrivesAt,
                originSource, originWindow, destinationSource, destinationWindow);
    }

    @Override
    public Stream<GroundTransferChanged> execute(ChangeGroundTransferContext context) {
        if (!context.transferExists()) {
            throw new GroundTransferNotFound("No ground transfer found to change: " + groundTransferId);
        }
        return Stream.of(new GroundTransferChanged(
                groundTransferId,
                originAirportCode, originName, origin,
                destinationAirportCode, destinationName, destination,
                departsAt, arrivesAt, mode, originSource, destinationSource,
                // Re-read from the ends as they are now, so a ride kept through a change is
                // measured from what it was changed to (D2b).
                originSource.momentFor(TransferSide.ORIGIN, originWindow),
                destinationSource.momentFor(TransferSide.DESTINATION, destinationWindow)));
    }
}
