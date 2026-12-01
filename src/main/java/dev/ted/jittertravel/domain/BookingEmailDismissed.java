package dev.ted.jittertravel.domain;

import java.time.Instant;

/**
 * Ted said a booking email is not relevant (D4): a newsletter the filter caught, a booking for
 * someone else. The email is accounted for and leaves the waiting list; its stored text, if any,
 * is deleted (D16), which is not destructive because the email is still in Gmail.
 * <p>
 * {@code dismissedAt} is captured at the boundary, for the All view's outcome line (R11).
 */
public record BookingEmailDismissed(
        BookingEmailId bookingEmailId,
        Instant dismissedAt
) implements Event {
    public BookingEmailDismissed {
        if (bookingEmailId == null || dismissedAt == null) {
            throw new IllegalArgumentException("A dismissal needs an email and a time");
        }
    }
}
