package dev.ted.jittertravel.domain;

import java.time.LocalDate;

/**
 * What a sender's handler read out of a hotel cancellation email; the fields of
 * {@link HotelCancellationRead} before the email has an id. See that event for what each means.
 */
public record HotelCancellation(
        HotelEmailSender sender,
        String hotelName,
        String confirmationNumber,
        String cancellationNumber,
        LocalDate checkIn,
        LocalDate checkOut
) implements HotelEmailReading {

    public HotelCancellation {
        if (sender == null || checkIn == null || checkOut == null) {
            throw new IllegalArgumentException("A cancellation needs its sender and its dates");
        }
        hotelName = hotelName == null ? "" : hotelName.trim();
        confirmationNumber = confirmationNumber == null ? "" : confirmationNumber.trim();
        cancellationNumber = cancellationNumber == null ? "" : cancellationNumber.trim();
    }

    @Override
    public HotelCancellationRead readFrom(BookingEmailId bookingEmailId) {
        return new HotelCancellationRead(bookingEmailId, sender, hotelName, confirmationNumber,
                cancellationNumber, checkIn, checkOut);
    }
}
