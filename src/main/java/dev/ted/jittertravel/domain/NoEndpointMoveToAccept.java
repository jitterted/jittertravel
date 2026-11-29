package dev.ted.jittertravel.domain;

/**
 * Still fine was asked for an end with no same-day move to accept: the ride is gone, the end is fine
 * again, or it moved onto another day or to the wrong side of the ride (D2d). Reached from a stale
 * tab or a hand-made POST, since the page offers Still fine only where it applies.
 */
public class NoEndpointMoveToAccept extends RuntimeException {
    public NoEndpointMoveToAccept(String message) {
        super(message);
    }
}
