package dev.ted.jittertravel.domain;

import java.time.Instant;
import java.util.stream.Stream;

/**
 * Dismisses a waiting booking email as not relevant (D4). Deleting its stored text is the
 * application service's job, after this has been recorded (D16).
 */
public record DismissBookingEmailCommand(
        BookingEmailId bookingEmailId,
        Instant dismissedAt
) implements DomainCommand<DismissBookingEmailContext> {

    public DismissBookingEmailCommand {
        if (bookingEmailId == null || dismissedAt == null) {
            throw new IllegalArgumentException("A dismissal needs an email and a time");
        }
    }

    @Override
    public Stream<BookingEmailDismissed> execute(DismissBookingEmailContext context) {
        if (!context.emailWaiting()) {
            throw new BookingEmailNotWaiting("This email is no longer waiting: " + bookingEmailId);
        }
        return Stream.of(new BookingEmailDismissed(bookingEmailId, dismissedAt));
    }
}
