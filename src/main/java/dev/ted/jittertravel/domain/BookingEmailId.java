package dev.ted.jittertravel.domain;

import java.util.UUID;

/**
 * One forwarded booking email, as JitterTravel knows it. Minted at the boundary when the email
 * arrives; the email's own {@link EmailMessageId} is a different thing, named by whoever sent it.
 */
public record BookingEmailId(UUID id) {
    public BookingEmailId {
        if (id == null) {
            throw new IllegalArgumentException("Booking email id is required");
        }
    }

    public static BookingEmailId of(UUID id) {
        return new BookingEmailId(id);
    }
}
