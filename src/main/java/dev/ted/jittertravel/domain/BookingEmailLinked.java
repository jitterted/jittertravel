package dev.ted.jittertravel.domain;

import java.time.Instant;

/**
 * Ted said which stay a booking email belongs to (D4). The email is accounted for and leaves the
 * waiting list. Linking records nothing about the stay itself: a cancellation email linked to a
 * stay does not cancel it (D8).
 * <p>
 * {@code linkedAt} is captured at the boundary, for the All view's outcome line (R11).
 */
public record BookingEmailLinked(
        BookingEmailId bookingEmailId,
        HotelBookingId hotelBookingId,
        Instant linkedAt
) implements Event {
    public BookingEmailLinked {
        if (bookingEmailId == null || hotelBookingId == null || linkedAt == null) {
            throw new IllegalArgumentException("A link needs an email, a stay and a time");
        }
    }
}
