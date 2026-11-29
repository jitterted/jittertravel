package dev.ted.jittertravel.web;

import dev.ted.jittertravel.domain.TransferSide;

import java.util.UUID;

/**
 * What a "Still fine" POST asks for, as recorded in the command log: which ride, and which of its
 * ends. Both come from the path and the {@code ?end=} the fix link carried; the page submits nothing
 * of its own.
 */
public record AcceptTransferEndpointMoveRequest(UUID groundTransferId, TransferSide side) {
}
