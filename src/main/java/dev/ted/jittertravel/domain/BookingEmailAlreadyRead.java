package dev.ted.jittertravel.domain;

/**
 * Refused: what a handler read from this booking email is already recorded, so reading it again
 * would record it twice. Reached by a second click, or a page left open in another tab.
 */
public class BookingEmailAlreadyRead extends RuntimeException {
    public BookingEmailAlreadyRead(String message) {
        super(message);
    }
}
