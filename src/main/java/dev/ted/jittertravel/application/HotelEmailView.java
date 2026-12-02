package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.HotelCancellationRead;
import dev.ted.jittertravel.domain.HotelConfirmationRead;

import java.time.Instant;
import java.util.Optional;

/**
 * One forwarded hotel email on {@code /hotel-emails}: who sent it, what a handler read from it when
 * one did, and what Ted has done with it.
 *
 * @param confirmation what a handler read when it read a confirmation, otherwise {@code null}
 * @param cancellation what a handler read when it read a cancellation, otherwise {@code null}; at
 *                     most one of the two is set, since one handler reads an email
 */
public record HotelEmailView(
        BookingEmailId bookingEmailId,
        String senderName,
        String senderAddress,
        String subject,
        Instant receivedAt,
        HotelConfirmationRead confirmation,
        HotelCancellationRead cancellation,
        Outcome outcome
) {

    /** What has been done with the email. Only a {@link Waiting} one offers its actions. */
    public sealed interface Outcome {
    }

    public record Waiting() implements Outcome {
    }

    /** {@code stay} is the stay as it reads now, empty if it was never booked as far as this list knows. */
    public record Linked(Optional<StayChoice> stay, Instant linkedAt) implements Outcome {
    }

    public record Dismissed(Instant dismissedAt) implements Outcome {
    }

    /** Neither read: for call sites from before cancellations were. */
    public HotelEmailView(BookingEmailId bookingEmailId, String senderName, String senderAddress, String subject,
                          Instant receivedAt, HotelConfirmationRead confirmation, Outcome outcome) {
        this(bookingEmailId, senderName, senderAddress, subject, receivedAt, confirmation, null, outcome);
    }

    public Optional<HotelConfirmationRead> confirmationRead() {
        return Optional.ofNullable(confirmation);
    }

    public Optional<HotelCancellationRead> cancellationRead() {
        return Optional.ofNullable(cancellation);
    }

    public boolean waiting() {
        return outcome instanceof Waiting;
    }

    /**
     * Whether Ted may pick the stay this email goes with, on the Match page or by recording a new
     * one: a waiting email that is not a cancellation. A cancellation is matched by confirmation
     * number, never by a pick (slice 2 decisions, 2026-12-02).
     */
    public boolean matchableByPick() {
        return waiting() && cancellation == null;
    }

    HotelEmailView with(Outcome newOutcome) {
        return new HotelEmailView(bookingEmailId, senderName, senderAddress, subject, receivedAt,
                confirmation, cancellation, newOutcome);
    }

    HotelEmailView read(HotelConfirmationRead read) {
        return new HotelEmailView(bookingEmailId, senderName, senderAddress, subject, receivedAt,
                read, cancellation, outcome);
    }

    HotelEmailView read(HotelCancellationRead read) {
        return new HotelEmailView(bookingEmailId, senderName, senderAddress, subject, receivedAt,
                confirmation, read, outcome);
    }
}
