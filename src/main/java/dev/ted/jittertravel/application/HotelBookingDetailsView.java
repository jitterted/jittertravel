package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.EmailMessageId;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.HotelEmailSender;
import dev.ted.jittertravel.domain.StayTotal;
import dev.ted.jittertravel.domain.ZonedTimestamp;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * One hotel booking on its read-only details page, {@code /booked-hotels/{id}/details}
 * (mockup {@code docs/mockups/HotelBookingDetails.html}): the stay as booked, and the hotel emails
 * linked to it, newest first. What the emails read (total, confirmation number, who it was booked
 * through) is taken from the newest linked email that states it.
 *
 * @param cancelBy the free-cancellation deadline, {@code null} when none was recorded
 */
public record HotelBookingDetailsView(
        HotelBookingId hotelBookingId,
        String hotelName,
        Address address,
        ZonedTimestamp checkIn,
        ZonedTimestamp checkOut,
        ZonedTimestamp cancelBy,
        BookingIntent bookingIntent,
        String mapsUrl,
        boolean cancelled,
        String cancellationReason,
        List<LinkedEmail> emails
) {

    public HotelBookingDetailsView {
        emails = List.copyOf(emails);
        cancellationReason = cancellationReason == null ? "" : cancellationReason;
    }

    /**
     * A hotel email linked to this stay.
     *
     * @param sender             the handler that read it, {@code null} when none did
     * @param confirmationNumber {@code ""} when nothing was read
     * @param total              {@code null} when the email stated none or nothing was read
     */
    public record LinkedEmail(
            EmailMessageId messageId,
            String senderName,
            String senderAddress,
            Instant receivedAt,
            HotelEmailSender sender,
            String confirmationNumber,
            StayTotal total
    ) {
    }

    public Optional<StayTotal> total() {
        return emails.stream().map(LinkedEmail::total).filter(total -> total != null).findFirst();
    }

    public Optional<LinkedEmail> confirmation() {
        return emails.stream().filter(email -> !email.confirmationNumber().isBlank()).findFirst();
    }

    public Optional<HotelEmailSender> bookedVia() {
        return emails.stream().map(LinkedEmail::sender).filter(sender -> sender != null).findFirst();
    }

    HotelBookingDetailsView withEmails(List<LinkedEmail> newEmails) {
        return new HotelBookingDetailsView(hotelBookingId, hotelName, address, checkIn, checkOut, cancelBy,
                bookingIntent, mapsUrl, cancelled, cancellationReason, newEmails);
    }

    HotelBookingDetailsView cancelledWith(String reason) {
        return new HotelBookingDetailsView(hotelBookingId, hotelName, address, checkIn, checkOut, cancelBy,
                bookingIntent, mapsUrl, true, reason, emails);
    }
}
