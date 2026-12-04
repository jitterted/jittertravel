package dev.ted.jittertravel.infrastructure;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * An unconfirmed send is listed with the failures but never called one: the email may have gone
 * ({@code docs/BookingEmailReconciliationPlan.md}, O9).
 */
class TimelineCommandTest {

    @Test
    void anUnconfirmedSendIsNotAFailureButStillStandsOut() {
        TimelineCommand unconfirmed = command("SEND_UNCONFIRMED");

        assertThat(unconfirmed.failed())
                .isFalse();
        assertThat(unconfirmed.unconfirmed())
                .isTrue();
        assertThat(unconfirmed.notSucceeded())
                .isTrue();
        assertThat(unconfirmed.statusLabel())
                .isEqualTo("Unconfirmed: send");
    }

    @Test
    void aFailedSendIsAFailure() {
        TimelineCommand failed = command("FAILED_SEND");

        assertThat(failed.failed())
                .isTrue();
        assertThat(failed.unconfirmed())
                .isFalse();
        assertThat(failed.notSucceeded())
                .isTrue();
        assertThat(command("SUCCEEDED").notSucceeded())
                .isFalse();
    }

    private static TimelineCommand command(String status) {
        return new TimelineCommand(UUID.randomUUID(), OffsetDateTime.parse("2026-12-03T16:30:00Z"), "Type", "{}",
                status);
    }
}
