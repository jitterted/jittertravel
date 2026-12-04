package dev.ted.jittertravel.infrastructure;

import dev.ted.jittertravel.application.RemindOfHotelEmails;
import dev.ted.jittertravel.application.RemindOfHotelEmails.Outcome;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The day's retry state around the reminder ({@code docs/BookingEmailReconciliationPlan.md}, O9):
 * three attempts at most, 5 then 15 minutes apart, parked for the day on a refusal or an unknown
 * outcome, and a fresh start each day. The service is a stub that answers each tick from a script
 * and records the attempt and time it was asked with.
 */
class HotelEmailReminderActuatorTest {

    private static final Instant EIGHT_THIRTY = Instant.parse("2026-12-03T16:30:00Z");
    private static final Duration TICK = Duration.ofMinutes(5);

    private final MutableClock clock = new MutableClock(EIGHT_THIRTY);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final ScriptedReminder reminder = new ScriptedReminder();
    private final HotelEmailReminderActuator actuator = new HotelEmailReminderActuator(reminder, clock, meters);

    @Test
    void aSentReminderFinishesTheDay() {
        reminder.answers(Outcome.SENT);

        tickEvery5MinutesFor(Duration.ofHours(2));

        assertThat(reminder.attempts)
                .containsExactly(1);
        assertThat(actuator.last())
                .as("The last outcome, for Settings")
                .isPresent()
                .map(HotelEmailReminderActuator.LastOutcome::outcome)
                .as("Sent")
                .hasValue(Outcome.SENT);
        assertThat(meters.counter("hotel.email.reminder.sent").count())
                .isEqualTo(1.0);
    }

    @Test
    void notDeliveredIsTriedThreeTimes5Then15MinutesApartThenParked() {
        reminder.answers(Outcome.NOT_DELIVERED, Outcome.NOT_DELIVERED, Outcome.NOT_DELIVERED);

        tickEvery5MinutesFor(Duration.ofHours(2));

        assertThat(reminder.attempts)
                .containsExactly(1, 2, 3);
        assertThat(reminder.askedAt)
                .containsExactly(EIGHT_THIRTY, EIGHT_THIRTY.plus(Duration.ofMinutes(5)),
                        EIGHT_THIRTY.plus(Duration.ofMinutes(20)));
        assertThat(actuator.last())
                .isPresent()
                .map(HotelEmailReminderActuator.LastOutcome::parked)
                .as("Parked after the third")
                .hasValue(true);
        assertThat(meters.counter("hotel.email.reminder.retried").count())
                .isEqualTo(2.0);
        assertThat(meters.counter("hotel.email.reminder.parked").count())
                .isEqualTo(1.0);
    }

    @Test
    void aRetryThatGoesThroughFinishesTheDay() {
        reminder.answers(Outcome.NOT_DELIVERED, Outcome.SENT);

        tickEvery5MinutesFor(Duration.ofHours(2));

        assertThat(reminder.attempts)
                .containsExactly(1, 2);
    }

    @Test
    void betweenAttemptsSettingsSaysItIsRetryingNotParked() {
        reminder.answers(Outcome.NOT_DELIVERED);

        actuator.tick();

        assertThat(actuator.last())
                .as("A last outcome after the first attempt")
                .isPresent()
                .hasValue(new HotelEmailReminderActuator.LastOutcome(Outcome.NOT_DELIVERED, EIGHT_THIRTY, 1, false));
    }

    @Test
    void aRefusalOrAnUnknownOutcomeParksTheDayAtOnce() {
        reminder.answers(Outcome.REFUSED);
        tickEvery5MinutesFor(Duration.ofHours(2));
        assertThat(reminder.attempts)
                .as("Refused")
                .containsExactly(1);

        HotelEmailReminderActuator other = new HotelEmailReminderActuator(reminder, clock, meters);
        reminder.attempts.clear();
        reminder.answers(Outcome.UNCONFIRMED);
        for (int tick = 0; tick < 24; tick++) {
            other.tick();
            clock.advance(TICK);
        }
        assertThat(reminder.attempts)
                .as("Unconfirmed: a retry is the duplicate at-most-once rules out")
                .containsExactly(1);
        assertThat(meters.counter("hotel.email.reminder.unconfirmed").count())
                .isEqualTo(1.0);
        assertThat(other.last())
                .as("Settings shows the unconfirmed send")
                .isPresent()
                .map(HotelEmailReminderActuator.LastOutcome::outcome)
                .as("Unconfirmed")
                .hasValue(Outcome.UNCONFIRMED);
    }

    @Test
    void aClaimedIdStopsTheDayWithoutCountingAnything() {
        reminder.answers(Outcome.CLAIMED);

        tickEvery5MinutesFor(Duration.ofHours(1));

        assertThat(reminder.attempts)
                .containsExactly(1);
        assertThat(actuator.last())
                .isEmpty();
    }

    @Test
    void nothingWrittenOrAnUnexpectedFailureTriesTheSameAttemptOnTheNextTick() {
        reminder.answers(Outcome.NOT_WRITTEN);
        reminder.throwsNext();
        reminder.answers(Outcome.SENT);

        tickEvery5MinutesFor(Duration.ofMinutes(30));

        assertThat(reminder.attempts)
                .containsExactly(1, 1, 1);
    }

    @Test
    void beforeItIsDueItKeepsAsking() {
        reminder.answers(Outcome.NOT_YET, Outcome.NOT_YET, Outcome.SENT);

        tickEvery5MinutesFor(Duration.ofMinutes(30));

        assertThat(reminder.attempts)
                .containsExactly(1, 1, 1);
    }

    @Test
    void aParkedDayStartsAgainAtAttemptOneTheNextDay() {
        reminder.answers(Outcome.REFUSED);
        tickEvery5MinutesFor(Duration.ofHours(1));

        clock.set(EIGHT_THIRTY.plus(Duration.ofDays(1)));
        reminder.answers(Outcome.SENT);
        actuator.tick();

        assertThat(reminder.attempts)
                .containsExactly(1, 1);
    }

    private void tickEvery5MinutesFor(Duration span) {
        Instant end = clock.instant().plus(span);
        while (clock.instant().isBefore(end)) {
            actuator.tick();
            clock.advance(TICK);
        }
    }

    /** Answers each call from a script, then {@code NOT_YET} once the script runs out. */
    private static final class ScriptedReminder extends RemindOfHotelEmails {
        private final Deque<Object> script = new ArrayDeque<>();
        final List<Integer> attempts = new ArrayList<>();
        final List<Instant> askedAt = new ArrayList<>();

        ScriptedReminder() {
            super(null, null, null, null, ZoneId.of("America/Los_Angeles"), true);
        }

        void answers(Outcome... outcomes) {
            script.addAll(List.of(outcomes));
        }

        void throwsNext() {
            script.add(new IllegalStateException("database unreachable"));
        }

        @Override
        public Outcome remind(int attempt, Instant now) {
            attempts.add(attempt);
            askedAt.add(now);
            Object next = script.isEmpty() ? Outcome.NOT_YET : script.poll();
            if (next instanceof RuntimeException failure) {
                throw failure;
            }
            return (Outcome) next;
        }
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant start) {
            this.now = start;
        }

        void advance(Duration by) {
            now = now.plus(by);
        }

        void set(Instant to) {
            now = to;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
