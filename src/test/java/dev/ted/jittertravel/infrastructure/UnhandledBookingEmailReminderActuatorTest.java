package dev.ted.jittertravel.infrastructure;

import dev.ted.jittertravel.application.UnhandledBookingEmailReminderDecider;
import dev.ted.jittertravel.application.RemindOfHotelEmails;
import dev.ted.jittertravel.application.RemindOfHotelEmails.Outcome;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The day's retry state around the reminder ({@code docs/BookingEmailReconciliationPlan.md}, O9):
 * three attempts at most, 5 then 15 minutes apart, parked for the day on a refusal or an unknown
 * outcome, and a fresh start each day in the home zone.
 * <p>
 * Each tick is called with the time it happens at, as the scheduler's boundary would. The service
 * is a stub that answers from a script and records every time it was asked; asked beyond its
 * script, it says so by throwing (which the actuator logs and swallows) — so {@link
 * ScriptedReminder#askedAt} is the record of what the actuator actually asked, and a tick that
 * should have been skipped shows up there.
 */
class UnhandledBookingEmailReminderActuatorTest {

    private static final ZoneId PACIFIC = ZoneId.of("America/Los_Angeles");

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final ScriptedReminder reminder = new ScriptedReminder();
    private final UnhandledBookingEmailReminderActuator actuator = new UnhandledBookingEmailReminderActuator(reminder,
            new UnhandledBookingEmailReminderDecider(PACIFIC), meters);

    @Test
    void aSentReminderFinishesTheDay() {
        reminder.answers(Outcome.SENT);

        actuator.tick(pacific(3, 8, 30));
        actuator.tick(pacific(3, 8, 35));

        assertThat(reminder.askedAt)
                .as("Asked once; the second tick finds the day finished")
                .containsExactly(pacific(3, 8, 30));
        assertThat(actuator.last())
                .as("The last outcome, for Settings")
                .hasValue(new UnhandledBookingEmailReminderActuator.LastOutcome(Outcome.SENT, pacific(3, 8, 30), 1, false));
        assertThat(meters.counter("hotel.email.reminder.sent").count())
                .isEqualTo(1.0);
    }

    @Test
    void notDeliveredIsTriedThreeTimes5Then15MinutesApartThenParked() {
        reminder.answers(Outcome.NOT_DELIVERED, Outcome.NOT_DELIVERED, Outcome.NOT_DELIVERED);

        actuator.tick(pacific(3, 8, 30));
        actuator.tick(pacific(3, 8, 35));
        actuator.tick(pacific(3, 8, 49));
        actuator.tick(pacific(3, 8, 50));
        actuator.tick(pacific(3, 8, 55));

        assertThat(reminder.askedAt)
                .as("8:49 is before the third attempt is allowed, and after the third the day is parked")
                .containsExactly(pacific(3, 8, 30), pacific(3, 8, 35), pacific(3, 8, 50));
        assertThat(reminder.attempts)
                .containsExactly(1, 2, 3);
        assertThat(actuator.last())
                .hasValue(new UnhandledBookingEmailReminderActuator.LastOutcome(Outcome.NOT_DELIVERED, pacific(3, 8, 50), 3, true));
        assertThat(meters.counter("hotel.email.reminder.retried").count())
                .isEqualTo(2.0);
        assertThat(meters.counter("hotel.email.reminder.parked").count())
                .isEqualTo(1.0);
    }

    @Test
    void betweenAttemptsSettingsSaysItIsRetryingNotParked() {
        reminder.answers(Outcome.NOT_DELIVERED);

        actuator.tick(pacific(3, 8, 30));

        assertThat(actuator.last())
                .hasValue(new UnhandledBookingEmailReminderActuator.LastOutcome(Outcome.NOT_DELIVERED, pacific(3, 8, 30), 1, false));
    }

    @Test
    void aRetryThatGoesThroughFinishesTheDay() {
        reminder.answers(Outcome.NOT_DELIVERED, Outcome.SENT);

        actuator.tick(pacific(3, 8, 30));
        actuator.tick(pacific(3, 8, 35));
        actuator.tick(pacific(3, 8, 40));

        assertThat(reminder.attempts)
                .containsExactly(1, 2);
    }

    @Test
    void aRefusalParksTheDayAtOnce() {
        reminder.answers(Outcome.REFUSED);

        actuator.tick(pacific(3, 8, 30));
        actuator.tick(pacific(3, 8, 35));

        assertThat(reminder.askedAt)
                .containsExactly(pacific(3, 8, 30));
        assertThat(meters.counter("hotel.email.reminder.parked").count())
                .isEqualTo(1.0);
    }

    @Test
    void anUnknownOutcomeIsNeverRetried() {
        reminder.answers(Outcome.UNCONFIRMED);

        actuator.tick(pacific(3, 8, 30));
        actuator.tick(pacific(3, 8, 35));

        assertThat(reminder.askedAt)
                .as("A retry is the duplicate at-most-once rules out")
                .containsExactly(pacific(3, 8, 30));
        assertThat(actuator.last())
                .hasValue(new UnhandledBookingEmailReminderActuator.LastOutcome(Outcome.UNCONFIRMED, pacific(3, 8, 30), 1, true));
        assertThat(meters.counter("hotel.email.reminder.unconfirmed").count())
                .isEqualTo(1.0);
    }

    @Test
    void aClaimedIdStopsTheDayWithoutRecordingAnOutcome() {
        reminder.answers(Outcome.CLAIMED);

        actuator.tick(pacific(3, 8, 30));
        actuator.tick(pacific(3, 8, 35));

        assertThat(reminder.askedAt)
                .containsExactly(pacific(3, 8, 30));
        assertThat(actuator.last())
                .isEmpty();
    }

    @Test
    void nothingWrittenOrAnUnexpectedFailureTriesTheSameAttemptOnTheNextTick() {
        reminder.answers(Outcome.NOT_WRITTEN);
        reminder.throwsNext();
        reminder.answers(Outcome.SENT);

        actuator.tick(pacific(3, 8, 30));
        actuator.tick(pacific(3, 8, 35));
        actuator.tick(pacific(3, 8, 40));

        assertThat(reminder.attempts)
                .containsExactly(1, 1, 1);
    }

    @Test
    void beforeItIsDueItKeepsAsking() {
        reminder.answers(Outcome.NOT_YET, Outcome.SENT);

        actuator.tick(pacific(3, 8, 25));
        actuator.tick(pacific(3, 8, 30));

        assertThat(reminder.askedAt)
                .containsExactly(pacific(3, 8, 25), pacific(3, 8, 30));
    }

    @Test
    void aFinishedDayStartsAgainAtAttemptOneAfterMidnightInTheHomeZone() {
        reminder.answers(Outcome.REFUSED, Outcome.SENT);

        actuator.tick(pacific(3, 8, 30));
        actuator.tick(pacific(3, 23, 59));
        actuator.tick(pacific(4, 0, 0));

        assertThat(reminder.askedAt)
                .as("11:59 pm is still the parked day; midnight Pacific is a new one, though not in UTC")
                .containsExactly(pacific(3, 8, 30), pacific(4, 0, 0));
        assertThat(reminder.attempts)
                .containsExactly(1, 1);
    }

    private static Instant pacific(int decemberDay, int hour, int minute) {
        return LocalDateTime.of(2026, 12, decemberDay, hour, minute).atZone(PACIFIC).toInstant();
    }

    /**
     * Answers each call from a script, recording the attempt and the time it was asked with. Asked
     * once its script is used up, it throws: an unscripted answer is never a silent default.
     */
    private static final class ScriptedReminder extends RemindOfHotelEmails {
        private final Deque<Object> script = new ArrayDeque<>();
        final List<Integer> attempts = new ArrayList<>();
        final List<Instant> askedAt = new ArrayList<>();

        ScriptedReminder() {
            super(null, null, null, null, null, true);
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
            Object next = script.poll();
            if (next == null) {
                throw new IllegalStateException("Asked at " + now + " with nothing scripted");
            }
            if (next instanceof RuntimeException failure) {
                throw failure;
            }
            return (Outcome) next;
        }
    }
}
