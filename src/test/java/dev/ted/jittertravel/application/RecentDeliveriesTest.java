package dev.ted.jittertravel.application;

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

    @Test
    void aForgottenDeliveryIsGoneAndTheOthersStay() {
        RecentDeliveries deliveries = new RecentDeliveries();
        BookingEmailId dealtWith = BookingEmailId.of(UUID.randomUUID());
        BookingEmailId waiting = BookingEmailId.of(UUID.randomUUID());
        deliveries.keep(dealtWith, "{\"n\": 1}");
        deliveries.keep(waiting, "{\"n\": 2}");

        deliveries.forget(dealtWith);
        deliveries.forget(BookingEmailId.of(UUID.randomUUID()));

        assertThat(deliveries.find(dealtWith))
                .as("Matched or dismissed: no longer downloadable")
                .isEmpty();
        assertThat(deliveries.held())
                .as("Forgetting one never held changes nothing")
                .containsExactly(waiting);
    }
}
