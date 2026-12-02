package dev.ted.jittertravel.domain;

/**
 * What a sender's handler read out of a hotel email, before the email has an id: a confirmation or a
 * cancellation ({@code docs/BookingEmailReconciliationPlan.md} D3, D11). Each becomes its own event
 * beside {@link BookingEmailReceived} when the email is recorded.
 */
public sealed interface HotelEmailReading permits HotelConfirmation, HotelCancellation {

    HotelEmailSender sender();

    /** The event that records this reading of the email {@code bookingEmailId}. */
    Event readFrom(BookingEmailId bookingEmailId);
}
