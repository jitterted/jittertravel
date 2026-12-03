package dev.ted.jittertravel.domain;

import java.time.Instant;

/**
 * A booking email reached JitterTravel, forwarded from Ted's mailbox
 * ({@code docs/BookingEmailReconciliationPlan.md}). From here it waits on {@code /hotel-emails}
 * until Ted links it to a stay or dismisses it.
 * <p>
 * Every field describes the <strong>original</strong> email, never the forward: on a hand forward
 * the sender and the {@code Message-ID} are read out of the forwarded copy, so the same booking
 * forwarded twice is recognized as one email. No body text is ever stored here (D6, D13): what a
 * handler read out of the body is {@link HotelConfirmationRead}, a separate fact, and an email no
 * handler reads keeps its text outside the event log until it is accounted for.
 * <p>
 * {@code receivedAt} is when it reached the app, captured at the boundary; a displayed time is a
 * payload field, never the store's envelope (R11).
 */
public record BookingEmailReceived(
        BookingEmailId bookingEmailId,
        EmailMessageId messageId,
        String senderName,
        String senderAddress,
        String subject,
        Instant receivedAt
) implements Event {
    public BookingEmailReceived {
        if (bookingEmailId == null || messageId == null || receivedAt == null) {
            throw new IllegalArgumentException("A received email needs an id, a Message-ID and a time");
        }
        senderName = senderName == null ? "" : senderName.trim();
        senderAddress = senderAddress == null ? "" : senderAddress.trim();
        subject = subject == null ? "" : subject.trim();
    }
}
