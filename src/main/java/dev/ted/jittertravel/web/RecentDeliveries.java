package dev.ted.jittertravel.web;

import dev.ted.jittertravel.domain.BookingEmailId;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The last few emails exactly as Brevo delivered them, for the Download JSON link on
 * {@code /hotel-emails} (Ted, 2026-12-01, folding in the slice-0 probe's download). A file is how a
 * new sender's template is handed to whoever writes its handler.
 * <p>
 * <strong>Memory only, deliberately.</strong> Never logged, never in the database or a backup, and
 * forgotten on restart: a delivery holds Ted's name, reservation numbers and links that log
 * straight in, and the event log keeps none of that (D6, D13). Only the newest {@link #CAPACITY}
 * are kept. Reachable only from OWNER pages.
 */
@Component
public class RecentDeliveries {

    static final int CAPACITY = 10;

    private record Delivery(BookingEmailId bookingEmailId, String json) {
    }

    private final Deque<Delivery> deliveries = new ArrayDeque<>();

    /** {@code json} is the one Brevo item for this email, as it arrived. */
    public synchronized void keep(BookingEmailId bookingEmailId, String json) {
        deliveries.addFirst(new Delivery(bookingEmailId, json));
        while (deliveries.size() > CAPACITY) {
            deliveries.removeLast();
        }
    }

    public synchronized Optional<String> find(BookingEmailId bookingEmailId) {
        return deliveries.stream()
                .filter(delivery -> delivery.bookingEmailId().equals(bookingEmailId))
                .map(Delivery::json)
                .findFirst();
    }

    /** Which emails can still be downloaded, so the list offers the link only for those. */
    public synchronized Set<BookingEmailId> held() {
        return deliveries.stream().map(Delivery::bookingEmailId).collect(Collectors.toUnmodifiableSet());
    }
}
