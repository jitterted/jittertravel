package dev.ted.jittertravel.domain;

import java.time.LocalDate;

/**
 * A handler read a booking email as a hotel cancellation, and this is what it read
 * ({@code docs/BookingEmailReconciliationPlan.md} D3, slice 2). Recorded beside
 * {@link BookingEmailReceived}, the same way {@link HotelConfirmationRead} is.
 * <p>
 * <strong>{@code confirmationNumber} is the match key</strong>: the number the stay's confirmation
 * email carried, which is how a cancellation finds its stay, never by Ted's pick (slice 2 decisions,
 * 2026-12-02). Marriott's subject carries the <em>cancellation</em> number, not this one, so a
 * handler reads it from the body. {@code cancellationNumber} is kept to quote to the hotel. The
 * dates say which stay in words, before it is matched; they are the hotel's own wall-clock dates.
 * <p>
 * No address and no timestamp of its own (Ted, 2026-12-02): the match is by number, not place, and
 * when it arrived is already on {@link BookingEmailReceived}. Both numbers are booking references:
 * OWNER-only, and nothing public reads this event.
 */
public record HotelCancellationRead(
        BookingEmailId bookingEmailId,
        HotelEmailSender sender,
        String hotelName,
        String confirmationNumber,
        String cancellationNumber,
        LocalDate checkIn,
        LocalDate checkOut
) implements Event {

    public HotelCancellationRead {
        if (bookingEmailId == null || sender == null || checkIn == null || checkOut == null) {
            throw new IllegalArgumentException(
                    "A cancellation read from an email needs its email, its sender and its dates");
        }
        hotelName = hotelName == null ? "" : hotelName.trim();
        confirmationNumber = confirmationNumber == null ? "" : confirmationNumber.trim();
        cancellationNumber = cancellationNumber == null ? "" : cancellationNumber.trim();
    }
}
