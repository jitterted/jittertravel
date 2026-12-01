package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.HotelBookingId;

import java.time.Instant;
import java.time.LocalDate;

/**
 * A booked stay as the hotel-emails pages show it: enough to tell one stay from another when
 * choosing which one an email belongs to. Dates are the hotel's own.
 *
 * @param checkOutAt when the stay ends, which decides whether it is still upcoming
 */
public record StayChoice(
        HotelBookingId hotelBookingId,
        String hotelName,
        String city,
        String country,
        LocalDate checkIn,
        LocalDate checkOut,
        Instant checkOutAt,
        boolean cancelled
) {
    StayChoice asCancelled() {
        return new StayChoice(hotelBookingId, hotelName, city, country, checkIn, checkOut, checkOutAt, true);
    }
}
