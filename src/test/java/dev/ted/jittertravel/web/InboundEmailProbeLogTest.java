package dev.ted.jittertravel.web;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class InboundEmailProbeLogTest {

    private static InboundEmailProbeLog.Delivery delivery(int n) {
        return new InboundEmailProbeLog.Delivery(Instant.EPOCH.plusSeconds(n), List.of(), "body " + n);
    }

    @Test
    void keepsOnlyTheNewestDeliveriesNewestFirst() {
        InboundEmailProbeLog log = new InboundEmailProbeLog();
        for (int n = 1; n <= InboundEmailProbeLog.CAPACITY + 2; n++) {
            log.record(delivery(n));
        }

        assertThat(log.deliveries())
                .as("Capped at the capacity")
                .hasSize(InboundEmailProbeLog.CAPACITY);
        assertThat(log.deliveries().getFirst().body())
                .as("Newest first")
                .isEqualTo("body " + (InboundEmailProbeLog.CAPACITY + 2));
        assertThat(log.deliveries().getLast().body())
                .as("The two oldest were dropped")
                .isEqualTo("body 3");
    }
}
