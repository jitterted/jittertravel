package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZonedTimestamp;

import java.util.Set;

/**
 * A planned ground transfer that was picked from something about to be cancelled or moved: what a
 * cancel page lists so Ted knows what the cancel leaves behind
 * ({@code docs/GroundTransferEndpointReferencesPlan.md}, M2).
 *
 * @param route     the ride as the itinerary names it, origin first
 * @param departsAt when the ride leaves, in its own zone
 * @param sides     which of the ride's ends point at the thing: a ride to a hotel is
 *                  {@code DESTINATION}, one leaving it {@code ORIGIN}
 */
public record ReferencingTransfer(GroundTransferId groundTransferId,
                                  String route,
                                  ZonedTimestamp departsAt,
                                  Set<TransferSide> sides) {

    public ReferencingTransfer {
        sides = Set.copyOf(sides);
    }
}
