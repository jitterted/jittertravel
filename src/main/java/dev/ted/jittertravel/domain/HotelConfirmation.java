package dev.ted.jittertravel.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * What a sender's handler read out of a hotel confirmation email; the fields of
 * {@link HotelConfirmationRead} before the email has an id. See that event for what each means
 * and which may be {@code null}.
 */
public record HotelConfirmation(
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
) implements HotelEmailReading {
    public HotelConfirmation {
        if (sender == null || checkIn == null || checkOut == null) {
            throw new IllegalArgumentException("A confirmation needs its sender and its dates");
        }
        hotelName = hotelName == null ? "" : hotelName.trim();
        address = address == null ? "" : address.trim();
        confirmationNumber = confirmationNumber == null ? "" : confirmationNumber.trim();
    }

    /** No total stated. */
    public HotelConfirmation(HotelEmailSender sender, String hotelName, String address, LocalDate checkIn,
                             LocalDate checkOut, LocalTime checkInTime, LocalTime checkOutTime,
                             String confirmationNumber, LocalDateTime freeCancellationUntil) {
        this(sender, hotelName, address, checkIn, checkOut, checkInTime, checkOutTime, confirmationNumber,
                freeCancellationUntil, null);
    }

    @Override
    public HotelConfirmationRead readFrom(BookingEmailId bookingEmailId) {
        return new HotelConfirmationRead(bookingEmailId, sender, hotelName, address, checkIn, checkOut,
                checkInTime, checkOutTime, confirmationNumber, freeCancellationUntil, total);
    }
}
