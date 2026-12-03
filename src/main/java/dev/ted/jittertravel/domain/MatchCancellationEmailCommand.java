package dev.ted.jittertravel.domain;

import java.time.Instant;
import java.util.stream.Stream;

/**
 * Matches a cancellation email with the stay it cancels (D8). Unlike {@link LinkBookingEmailCommand},
 * the stay may already be cancelled, since that is what a cancellation is about, and it must be one
 * {@link CancellationMatch} allows: never a stay Ted merely picked.
 * <p>
 * Records the same {@link BookingEmailLinked} a confirmation's match does. Cancelling the stay is a
 * separate command, run first when the stay is still booked, so a refusal here leaves the stay
 * cancelled and the email still waiting, where its row then offers Match with cancelled stay.
 */
public record MatchCancellationEmailCommand(
        BookingEmailId bookingEmailId,
        HotelBookingId hotelBookingId,
        Instant matchedAt
) implements DomainCommand<MatchCancellationEmailContext> {

    public MatchCancellationEmailCommand {
        if (bookingEmailId == null || hotelBookingId == null || matchedAt == null) {
            throw new IllegalArgumentException("A match needs an email, a stay and a time");
        }
    }

    @Override
    public Stream<BookingEmailLinked> execute(MatchCancellationEmailContext context) {
        if (!context.emailWaiting()) {
            throw new BookingEmailNotWaiting("This email is no longer waiting: " + bookingEmailId);
        }
        if (!context.stayMatches()) {
            throw new NotThisCancellationsStay("Stay " + hotelBookingId
                                               + " is not the one this cancellation names: " + bookingEmailId);
        }
        return Stream.of(new BookingEmailLinked(bookingEmailId, hotelBookingId, matchedAt));
    }
}
