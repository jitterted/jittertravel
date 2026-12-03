package dev.ted.jittertravel.domain;

import java.util.stream.Stream;

/**
 * Records what today's handlers read from a waiting email that none recognized when it arrived
 * ({@code docs/BookingEmailReconciliationPlan.md}, slice 2: Read again). Re-reading the stored text
 * is the application service's job; this records only a reading that was found. An email still not
 * recognized records nothing, so the command is never built for one.
 * <p>
 * The event is the same {@link HotelConfirmationRead} or {@link HotelCancellationRead} that receiving
 * it would have recorded, so nothing downstream can tell a re-read email from one read on arrival.
 */
public record ReadBookingEmailAgainCommand(
        BookingEmailId bookingEmailId,
        HotelEmailReading reading
) implements DomainCommand<ReadBookingEmailAgainContext> {

    public ReadBookingEmailAgainCommand {
        if (bookingEmailId == null || reading == null) {
            throw new IllegalArgumentException("Reading an email again needs the email and what was read");
        }
    }

    @Override
    public Stream<Event> execute(ReadBookingEmailAgainContext context) {
        if (!context.emailWaiting()) {
            throw new BookingEmailNotWaiting("This email is no longer waiting: " + bookingEmailId);
        }
        if (context.alreadyRead()) {
            throw new BookingEmailAlreadyRead("This email has already been read: " + bookingEmailId);
        }
        return Stream.of(reading.readFrom(bookingEmailId));
    }
}
