package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.BookingEmailLinked;
import dev.ted.jittertravel.domain.BookingEmailReceived;
import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.HotelBooked;
import dev.ted.jittertravel.domain.HotelBookingCancelled;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.HotelChanged;
import dev.ted.jittertravel.domain.HotelConfirmationRead;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import dev.ted.jittertravel.infrastructure.AddressRenderer;
import dev.ted.jittertravel.infrastructure.EventStreamConsumer;
import dev.ted.jittertravel.infrastructure.StoredEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * The read model behind {@code /booked-hotels/{id}/details}: every booked stay, cancelled ones
 * included, with the hotel emails linked to it. One projector for one page (H2), built from events
 * alone (R12): it folds the hotel and the hotel-email events itself rather than reading
 * {@link BookedHotelsProjector} or {@link HotelEmailsProjector}. OWNER-only; nothing here reaches
 * {@code PublicCalendarProjector}.
 */
public class HotelBookingDetailsProjector implements EventStreamConsumer {

    private final Map<HotelBookingId, HotelBookingDetailsView> stays = new ConcurrentHashMap<>();
    private final Map<BookingEmailId, HotelBookingDetailsView.LinkedEmail> emails = new ConcurrentHashMap<>();
    private final Map<HotelBookingId, List<BookingEmailId>> linksByStay = new ConcurrentHashMap<>();

    @Override
    public void handle(Stream<StoredEvent> eventStream) {
        eventStream.forEach(storedEvent -> {
            switch (storedEvent.payload()) {
                case HotelBooked e -> put(e.hotelBookingId(), e.hotelName(), e.address(), e.checkIn(),
                        e.checkOut(), e.cancelBy(), e.bookingIntent(), e.mapsUrl());
                case HotelChanged e -> put(e.hotelBookingId(), e.hotelName(), e.address(), e.checkIn(),
                        e.checkOut(), e.cancelBy(), e.bookingIntent(), e.mapsUrl());
                case HotelBookingCancelled e -> stays.computeIfPresent(e.hotelBookingId(),
                        (id, stay) -> stay.cancelledWith(e.reason()));
                case BookingEmailReceived e -> emails.put(e.bookingEmailId(), new HotelBookingDetailsView.LinkedEmail(
                        e.messageId(), e.senderName(), e.senderAddress(), e.receivedAt(), null, "", null));
                case HotelConfirmationRead e -> emails.computeIfPresent(e.bookingEmailId(),
                        (id, email) -> new HotelBookingDetailsView.LinkedEmail(email.messageId(), email.senderName(),
                                email.senderAddress(), email.receivedAt(), e.sender(), e.confirmationNumber(),
                                e.total()));
                case BookingEmailLinked e -> linksByStay
                        .computeIfAbsent(e.hotelBookingId(), id -> new ArrayList<>())
                        .add(e.bookingEmailId());
                default -> { /* not about a hotel booking */ }
            }
        });
    }

    private void put(HotelBookingId id, String hotelName, Address address, ZonedTimestamp checkIn,
                     ZonedTimestamp checkOut, ZonedTimestamp cancelBy, BookingIntent bookingIntent,
                     String rawMapsUrl) {
        String mapsUrl = rawMapsUrl == null || rawMapsUrl.isBlank()
                ? AddressRenderer.mapsUrl(hotelName, address)
                : rawMapsUrl;
        // A change replaces the booking's facts; a cancellation can only follow it, never precede it.
        stays.put(id, new HotelBookingDetailsView(id, hotelName, address, checkIn, checkOut, cancelBy,
                bookingIntent, mapsUrl, false, "", List.of()));
    }

    public Optional<HotelBookingDetailsView> find(HotelBookingId hotelBookingId) {
        return Optional.ofNullable(stays.get(hotelBookingId))
                .map(stay -> stay.withEmails(linkedEmails(hotelBookingId)));
    }

    /** Resolved when read, so an email read after its link still shows what it says. Newest first. */
    private List<HotelBookingDetailsView.LinkedEmail> linkedEmails(HotelBookingId hotelBookingId) {
        return linksByStay.getOrDefault(hotelBookingId, List.of()).stream()
                .map(emails::get)
                .filter(email -> email != null)
                .sorted(Comparator.comparing(HotelBookingDetailsView.LinkedEmail::receivedAt).reversed())
                .toList();
    }
}
