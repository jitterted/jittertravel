package dev.ted.jittertravel.domain;

import java.time.Instant;
import java.util.stream.Stream;

/**
 * Records that a forwarded booking email arrived, and what its handler read when one did.
 * <p>
 * <strong>A second delivery of the same email records nothing, and is not a refusal.</strong>
 * Brevo may retry, and Ted may forward an email a Gmail filter already sent; both carry the
 * original {@code Message-ID}. Throwing would mark the command FAILED and send the webhook a 500
 * for a delivery that is perfectly fine, so the duplicate is answered with no events.
 *
 * @param reading what a handler read, a confirmation or a cancellation, or {@code null} when no
 *                handler recognised the email
 */
public record ReceiveBookingEmailCommand(
        BookingEmailId bookingEmailId,
        EmailMessageId messageId,
        String senderName,
        String senderAddress,
        String subject,
        Instant receivedAt,
        HotelEmailReading reading
) implements DomainCommand<ReceiveBookingEmailContext> {

    public ReceiveBookingEmailCommand {
        if (bookingEmailId == null || messageId == null || receivedAt == null) {
            throw new IllegalArgumentException("A received email needs an id, a Message-ID and a time");
        }
    }

    @Override
    public Stream<Event> execute(ReceiveBookingEmailContext context) {
        if (context.alreadyReceived()) {
            return Stream.empty();
        }
        BookingEmailReceived received = new BookingEmailReceived(
                bookingEmailId, messageId, senderName, senderAddress, subject, receivedAt);
        if (reading == null) {
            return Stream.of(received);
        }
        return Stream.of(received, reading.readFrom(bookingEmailId));
    }
}
