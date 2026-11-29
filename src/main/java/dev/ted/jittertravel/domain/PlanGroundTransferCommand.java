package dev.ted.jittertravel.domain;

import java.util.stream.Stream;

/**
 * @param originSource      what the origin was picked from, carried onto the event so the transfer
 *                          can later be told the thing went away or moved; {@link EndpointSource#NONE}
 *                          for a bare airport
 * @param destinationSource the destination's source
 * @param originWindow      when the origin is "there" (a landing is a window of one moment; a stay
 *                          is check-in through check-out), or {@code null} when the token named a
 *                          place with none, such as a bare {@code airport:DEN}. Never stored: it
 *                          exists only so the date and time rules have something to compare against,
 *                          and {@link GroundTransferPlanned} does not carry it.
 * @param destinationWindow the destination's window, or {@code null}
 */
public record PlanGroundTransferCommand(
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
) implements DomainCommand<PlanGroundTransferContext> {

    /**
     * A transfer whose ends point at nothing and whose windows are not known, so neither the date
     * rule nor the time rule has anything to say.
     */
    public PlanGroundTransferCommand(
            GroundTransferId groundTransferId,
            String originAirportCode, String originName, Address origin,
            String destinationAirportCode, String destinationName, Address destination,
            ZonedTimestamp departsAt, ZonedTimestamp arrivesAt, String mode) {
        this(groundTransferId, originAirportCode, originName, origin,
                destinationAirportCode, destinationName, destination,
                departsAt, arrivesAt, mode, EndpointSource.NONE, EndpointSource.NONE, null, null);
    }

    /**
     * Every rule a transfer has is refused here, before the command exists, so none of them
     * reaches the command log: a command that was never valid is invalid data, not a domain
     * refusal (Ted, 2026-10-22; {@code docs/archived/ValidateBeforeTheWalPlan.md}). Nothing is left for
     * {@link #execute} to refuse, because nothing here needs state. The rules themselves are
     * {@link GroundTransferFit}'s, shared with {@link ChangeGroundTransferCommand}.
     */
    public PlanGroundTransferCommand {
        originSource = originSource == null ? EndpointSource.NONE : originSource;
        destinationSource = destinationSource == null ? EndpointSource.NONE : destinationSource;
        GroundTransferFit.require(departsAt, arrivesAt,
                originSource, originWindow, destinationSource, destinationWindow);
    }

    @Override
    public Stream<GroundTransferPlanned> execute(PlanGroundTransferContext context) {
        return Stream.of(new GroundTransferPlanned(
                groundTransferId,
                originAirportCode, originName, origin,
                destinationAirportCode, destinationName, destination,
                departsAt, arrivesAt, mode, originSource, destinationSource,
                // What the ride was planned around, written down so a later move can be measured
                // against it (D2b). The windows themselves are still never stored.
                originSource.momentFor(TransferSide.ORIGIN, originWindow),
                destinationSource.momentFor(TransferSide.DESTINATION, destinationWindow)));
    }
}
