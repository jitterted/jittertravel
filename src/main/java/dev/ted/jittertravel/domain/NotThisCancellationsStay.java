package dev.ted.jittertravel.domain;

/**
 * Refused: the stay is not one this cancellation email names, by its confirmation number or its
 * nights ({@link CancellationMatch}). Reached by a hand-made request, or by a stay changed in another
 * tab since the page was drawn.
 */
public class NotThisCancellationsStay extends RuntimeException {
    public NotThisCancellationsStay(String message) {
        super(message);
    }
}
