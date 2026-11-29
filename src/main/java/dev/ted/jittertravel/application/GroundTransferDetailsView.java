package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.GroundTransferId;

import java.time.LocalDateTime;

/**
 * One planned ground transfer, as the cancel confirmation page shows it: which journey is about to
 * be removed, in the same words the itinerary card uses.
 * <p>
 * Both ends arrive already written by {@link TransferEndpointLabel} — an airport code or a hotel
 * name. The page is OWNER-only, so there is nothing to redact here; redaction is an
 * anonymous-calendar concern.
 * <p>
 * Times are the transfer-zone wall-clock (both ends share one zone), which is what the traveller
 * would read off a clock at either end.
 * <p>
 * {@code mode} is here because cancelling cannot be undone: two hops along the same route on the
 * same day are otherwise the same sentence, and "the 8:10 shuttle" is what tells them apart. Blank
 * when none was recorded.
 * <p>
 * It is also what the Change form opens from. {@code originToken} and {@code destinationToken} are
 * the tokens of the options each end was picked from, so the form's selects open on them; blank for
 * an end that points at nothing (a ride planned before endpoint sources), whose select opens empty.
 */
public record GroundTransferDetailsView(
        GroundTransferId groundTransferId,
        String origin,
        String destination,
        LocalDateTime departsAt,
        LocalDateTime arrivesAt,
        String mode,
        String originToken,
        String destinationToken
) {
    /** A view whose ends point at nothing, for the pages that never ask what they were picked from. */
    public GroundTransferDetailsView(GroundTransferId groundTransferId, String origin, String destination,
                                     LocalDateTime departsAt, LocalDateTime arrivesAt, String mode) {
        this(groundTransferId, origin, destination, departsAt, arrivesAt, mode, "", "");
    }
}
