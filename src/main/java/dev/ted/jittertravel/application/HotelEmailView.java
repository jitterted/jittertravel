package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.HotelConfirmationRead;

import java.time.Instant;
import java.util.Optional;

/**
 * One forwarded hotel email on {@code /hotel-emails}: who sent it, what a handler read from it when
 * one did, and what Ted has done with it.
 *
 * @param confirmation what a handler read, {@code null} when no handler recognised the email
 */
public record HotelEmailView(
        BookingEmailId bookingEmailId,
        String senderName,
        String senderAddress,
        String subject,
        Instant receivedAt,
        HotelConfirmationRead confirmation,
        Outcome outcome
) {

    /** What has been done with the email. Only a {@link Waiting} one offers Link, Record new and Dismiss. */
    public sealed interface Outcome {
    }

    public record Waiting() implements Outcome {
    }

    /** {@code stay} is the stay as it reads now, empty if it was never booked as far as this list knows. */
    public record Linked(Optional<StayChoice> stay, Instant linkedAt) implements Outcome {
    }

    public record Dismissed(Instant dismissedAt) implements Outcome {
    }

    public Optional<HotelConfirmationRead> reading() {
        return Optional.ofNullable(confirmation);
    }

    public boolean waiting() {
        return outcome instanceof Waiting;
    }

    HotelEmailView with(Outcome newOutcome) {
        return new HotelEmailView(bookingEmailId, senderName, senderAddress, subject, receivedAt,
                confirmation, newOutcome);
    }

    HotelEmailView read(HotelConfirmationRead read) {
        return new HotelEmailView(bookingEmailId, senderName, senderAddress, subject, receivedAt, read, outcome);
    }
}
