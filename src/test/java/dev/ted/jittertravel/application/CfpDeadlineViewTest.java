package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.ZonedTimestamp;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The one rule both conference pages ask — the dashboard and the detail page — so its boundaries
 * are pinned here rather than through either page.
 */
class CfpDeadlineViewTest {

    private static final Instant DEADLINE = Instant.parse("2026-09-12T21:59:00Z");
    private static final ZoneId ZONE = ZoneId.of("Europe/Amsterdam");

    private final CfpDeadlineView view = () -> new ZonedTimestamp(DEADLINE, ZONE);

    @Test
    void isOpenBeforeTheDeadline() {
        assertThat(view.cfpOpenAt(DEADLINE.minus(Duration.ofSeconds(1))))
                .as("one second before the deadline")
                .isTrue();
    }

    @Test
    void isClosedAtTheDeadlineItself() {
        assertThat(view.cfpOpenAt(DEADLINE))
                .as("at the deadline instant")
                .isFalse();
    }

    @Test
    void isClosedAfterTheDeadline() {
        assertThat(view.cfpOpenAt(DEADLINE.plus(Duration.ofDays(1))))
                .as("a day after the deadline")
                .isFalse();
    }

    /**
     * Submitted stops being offered a day after {@link CfpDeadlineView#cfpOpenAt} says closed: the
     * closing day is still the day Ted might have submitted on, in the deadline's own zone. The
     * deadline is 23:59 on Sep 12 in Amsterdam, so midnight there is the first moment it passes.
     */
    @Test
    void theClosingDayPassesAtMidnightInTheDeadlinesOwnZone() {
        Instant lastMinuteOfTheClosingDay = Instant.parse("2026-09-12T21:59:59Z");
        Instant midnightInAmsterdam = Instant.parse("2026-09-12T22:00:00Z");

        assertThat(view.cfpClosingDayPassed(DEADLINE.minus(Duration.ofHours(12))))
                .as("earlier on the closing day")
                .isFalse();
        assertThat(view.cfpClosingDayPassed(lastMinuteOfTheClosingDay))
                .as("closed, but still the closing day in Amsterdam")
                .isFalse();
        assertThat(view.cfpClosingDayPassed(midnightInAmsterdam))
                .as("midnight in Amsterdam, though it is still Sep 12 in UTC")
                .isTrue();
    }

    @Test
    void anUnrecordedDeadlineHasNoClosingDayToPass() {
        CfpDeadlineView unrecorded = () -> null;

        assertThat(unrecorded.cfpClosingDayPassed(DEADLINE.plus(Duration.ofDays(30))))
                .as("no deadline recorded, so nothing says submitting is over")
                .isFalse();
    }

    @Test
    void anUnrecordedDeadlineIsNotOpen() {
        CfpDeadlineView unrecorded = () -> null;

        assertThat(unrecorded.cfpOpenAt(DEADLINE))
                .as("no deadline recorded")
                .isFalse();
    }
}
