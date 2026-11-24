package dev.ted.jittertravel.web;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;

/**
 * The last few deliveries Brevo's inbound parsing made to {@link InboundEmailProbeController}, held
 * in memory so Ted can read exactly what Brevo sends before anything is designed around it
 * ({@code docs/BookingEmailReconciliationPlan.md}, slice 0).
 * <p>
 * <strong>In memory on purpose, and forgotten on restart.</strong> A delivery is a real booking email
 * — Ted's name, a reservation number, a manage-booking link — so it is never logged and never
 * written to the database or the event log. A restart is the way back to a known state, which is
 * acceptable only because this is a probe: the real feature keeps its source in a table of its own
 * (D13) and its facts in events.
 */
@Component
public class InboundEmailProbeLog {

    static final int CAPACITY = 10;

    /** One delivery: when it arrived, the request headers in arrival order, and the body as sent. */
    public record Delivery(Instant receivedAt, List<Map.Entry<String, String>> headers, String body) {
    }

    private final Deque<Delivery> deliveries = new ArrayDeque<>();

    public synchronized void record(Delivery delivery) {
        deliveries.addFirst(delivery);
        while (deliveries.size() > CAPACITY) {
            deliveries.removeLast();
        }
    }

    /** Newest first. */
    public synchronized List<Delivery> deliveries() {
        return List.copyOf(deliveries);
    }
}
