package dev.ted.jittertravel.domain;

/**
 * Refused: the booking email is not waiting to be accounted for. It was never received, or it has
 * already been linked or dismissed (a second tap, or a page left open in another tab). There is no
 * Unlink yet, so an accounted-for email stays as it is.
 */
public class BookingEmailNotWaiting extends RuntimeException {
    public BookingEmailNotWaiting(String message) {
        super(message);
    }
}
