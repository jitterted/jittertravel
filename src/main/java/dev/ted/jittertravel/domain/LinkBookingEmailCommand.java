package dev.ted.jittertravel.domain;

import java.time.Instant;
import java.util.stream.Stream;

/**
 * Links a waiting booking email to the stay Ted chose (D4). Nothing is suggested and nothing is
 * linked automatically (D15): a wrong automatic link is the Potsdam/Mannheim mix-up made by the
 * app, silently.
 * <p>
 * The stay must be booked and not cancelled. A cancelled stay is not offered on the link page, so
 * only a page left open while the stay was cancelled elsewhere reaches that refusal.
 */
public record LinkBookingEmailCommand(
        BookingEmailId bookingEmailId,
        HotelBookingId hotelBookingId,
        Instant linkedAt
) implements DomainCommand<LinkBookingEmailContext> {

    public LinkBookingEmailCommand {
        if (bookingEmailId == null || hotelBookingId == null || linkedAt == null) {
            throw new IllegalArgumentException("A link needs an email, a stay and a time");
        }
    }

    @Override
    public Stream<BookingEmailLinked> execute(LinkBookingEmailContext context) {
        if (!context.emailWaiting()) {
            throw new BookingEmailNotWaiting("This email is no longer waiting: " + bookingEmailId);
        }
        if (!context.stayBooked()) {
            throw new HotelBookingNotFound("No booked stay to link this email to: " + hotelBookingId);
        }
        return Stream.of(new BookingEmailLinked(bookingEmailId, hotelBookingId, linkedAt));
    }
}
