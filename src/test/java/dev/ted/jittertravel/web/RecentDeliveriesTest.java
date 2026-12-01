package dev.ted.jittertravel.web;

import dev.ted.jittertravel.domain.BookingEmailId;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RecentDeliveriesTest {

    @Test
    void onlyTheNewestTenAreHeld() {
        RecentDeliveries deliveries = new RecentDeliveries();
        BookingEmailId oldest = BookingEmailId.of(UUID.randomUUID());
        deliveries.keep(oldest, "{\"n\": 0}");
        BookingEmailId newest = null;
        for (int n = 1; n <= RecentDeliveries.CAPACITY; n++) {
            newest = BookingEmailId.of(UUID.randomUUID());
            deliveries.keep(newest, "{\"n\": " + n + "}");
        }

        assertThat(deliveries.find(oldest))
                .as("The eleventh delivery pushes out the first")
                .isEmpty();
        assertThat(deliveries.find(newest))
                .as("The newest is still there")
                .hasValue("{\"n\": 10}");
        assertThat(deliveries.held())
                .hasSize(RecentDeliveries.CAPACITY)
                .doesNotContain(oldest);
    }
}
