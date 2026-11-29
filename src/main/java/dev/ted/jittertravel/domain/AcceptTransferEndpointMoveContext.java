package dev.ted.jittertravel.domain;

/**
 * Decision facts for {@link AcceptTransferEndpointMoveCommand}: one end of a planned ride, as the
 * schedule measures it now. Folded by a synchronous read model, which R1 allows.
 *
 * @param source    what the end was picked from; {@link EndpointSource#NONE} when there is no
 *                  moved time to accept at this end (the ride is gone, the end is fine, or it is
 *                  reported for something more serious than its time, D2c)
 * @param asPlanned the moment the ride is planned around at this end
 * @param now       the end's moment as it stands
 * @param departsAt the ride's departure
 * @param arrivesAt the ride's arrival
 */
public record AcceptTransferEndpointMoveContext(
        EndpointSource source,
        ZonedTimestamp asPlanned,
        ZonedTimestamp now,
        ZonedTimestamp departsAt,
        ZonedTimestamp arrivesAt
) implements DecisionContext {

    /** No moved time at this end, so nothing to accept. */
    public static AcceptTransferEndpointMoveContext nothingMoved() {
        return new AcceptTransferEndpointMoveContext(EndpointSource.NONE, null, null, null, null);
    }

    public AcceptTransferEndpointMoveContext {
        source = source == null ? EndpointSource.NONE : source;
    }
}
