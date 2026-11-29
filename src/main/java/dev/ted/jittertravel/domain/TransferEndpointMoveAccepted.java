package dev.ted.jittertravel.domain;

/**
 * Ted said "Still fine" to a ride whose endpoint moved more than two hours on the same day: the
 * longer wait is fine, and the ride stays as it is ({@code docs/GroundTransferEndpointReferencesPlan.md},
 * D2d). From here on that end is measured from {@code timeAsPlanned}, the endpoint's moment as it
 * stood when he accepted it, so the report goes away and a further move is measured from the new
 * moment rather than the original one.
 * <p>
 * <strong>Its own event, never a {@link GroundTransferChanged} that changes nothing</strong> (Ted,
 * 2026-11-27): accepting a moved endpoint is a different intention from editing the ride, and a no-op
 * change would put the wrong fact in the log for anyone tracing why the report went away.
 * <p>
 * No timestamp of its own (Ted, 2026-11-28): nothing displays when the tap happened. Private like the
 * ride's sources: no calendar reads it.
 *
 * @param side          the end whose move was accepted
 * @param timeAsPlanned the endpoint's moment that end is now planned around
 */
public record TransferEndpointMoveAccepted(
        GroundTransferId groundTransferId,
        TransferSide side,
        ZonedTimestamp timeAsPlanned
) implements Event {
}
