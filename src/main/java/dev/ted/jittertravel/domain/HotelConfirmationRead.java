package dev.ted.jittertravel.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * A handler read a booking email as a hotel confirmation, and this is what it read
 * ({@code docs/BookingEmailReconciliationPlan.md} D11, D15). Recorded beside
 * {@link BookingEmailReceived} when the email arrives; a separate fact so that a handler written
 * later can read an email that arrived unrecognized without rewriting its arrival.
 * <p>
 * <strong>Wall-clock values, deliberately.</strong> The email states dates and times in the
 * hotel's own zone and never names the zone, so they are kept as written; nothing compares them
 * with an instant. They prefill {@code /book-hotel}, which reads its own times in the hotel's zone.
 * <p>
 * {@code address} is the hotel's address <strong>as one string, as the email wrote it</strong>.
 * Marriott's has no separator between street and city, so splitting it here would be a guess; it
 * goes into the form's address-paste box and Ted presses Parse. {@code checkInTime},
 * {@code checkOutTime} and {@code freeCancellationUntil} are {@code null} when the email does not
 * state them. The confirmation number is a booking reference: OWNER-only, and nothing public reads
 * this event.
 * <p>
 * {@code total} arrived 2026-12-01, additive at version 1 (R7): a row written before it has none,
 * and reads back {@code null}, as does an email that states no total.
 */
public record HotelConfirmationRead(
        BookingEmailId bookingEmailId,
        HotelEmailSender sender,
        String hotelName,
        String address,
        LocalDate checkIn,
        LocalDate checkOut,
        LocalTime checkInTime,
        LocalTime checkOutTime,
        String confirmationNumber,
        LocalDateTime freeCancellationUntil,
        StayTotal total
) implements Event {
    public HotelConfirmationRead {
        if (bookingEmailId == null || sender == null || checkIn == null || checkOut == null) {
            throw new IllegalArgumentException(
                    "A confirmation read from an email needs its email, its sender and its dates");
        }
        hotelName = hotelName == null ? "" : hotelName.trim();
        address = address == null ? "" : address.trim();
        confirmationNumber = confirmationNumber == null ? "" : confirmationNumber.trim();
    }

    /** For call sites that predate {@code total}. Not used by Jackson, which binds the canonical one. */
    public HotelConfirmationRead(BookingEmailId bookingEmailId, HotelEmailSender sender, String hotelName,
                                 String address, LocalDate checkIn, LocalDate checkOut, LocalTime checkInTime,
                                 LocalTime checkOutTime, String confirmationNumber,
                                 LocalDateTime freeCancellationUntil) {
        this(bookingEmailId, sender, hotelName, address, checkIn, checkOut, checkInTime, checkOutTime,
                confirmationNumber, freeCancellationUntil, null);
    }
}
