package dev.ted.jittertravel.infrastructure;

import dev.ted.jittertravel.application.UnhandledBookingEmailReminderDecider;
import dev.ted.jittertravel.application.RemindOfHotelEmails;
import dev.ted.jittertravel.application.RemindOfHotelEmails.Outcome;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Runs the morning reminder on a tick and keeps the day's state: which attempt is next, when it may
 * run, and whether the day is finished ({@code docs/BookingEmailReconciliationPlan.md}, O9).
 * <p>
 * <strong>The state is in memory on purpose.</strong> Whether today's reminder went out is in the
 * event log, and whether an attempt was claimed is in {@code command_log}; what is held here is only
 * the retry schedule, and a restart forgetting it is the agreed cost: a restart ends that day's
 * retries, and a claimed id stops the day on the next tick. A new day starts from attempt 1.
 * <ul>
 *   <li><strong>Not delivered</strong> (5xx, 429, no connection): up to three attempts in all, 5
 *       then 15 minutes apart, each under its own id, then parked.</li>
 *   <li><strong>Refused for good</strong> or <strong>unconfirmed</strong>: parked for the day. An
 *       unconfirmed send is never retried, because a retry is the duplicate at-most-once rules out.</li>
 *   <li><strong>Claimed</strong>: stop for the day; the row may be another instance mid-send.</li>
 *   <li><strong>Nothing written</strong>, or an unexpected failure such as the database being
 *       unreachable: the same attempt again on the next tick, since its id is still unused — or, if
 *       it was used after all, the next tick collides and stops.</li>
 * </ul>
 * The last outcome that mattered is kept for the settings page, and counted as
 * {@code hotel.email.reminder.sent}, {@code .retried}, {@code .parked} and {@code .unconfirmed}.
 * Nothing escapes {@link #tick}: a scheduler thread that dies stops every later morning.
 */
public class UnhandledBookingEmailReminderActuator implements TickReceiver {

    private static final Logger log = LoggerFactory.getLogger(UnhandledBookingEmailReminderActuator.class);

    static final int MAX_ATTEMPTS = 3;
    private static final Duration SECOND_ATTEMPT_AFTER = Duration.ofMinutes(5);
    private static final Duration THIRD_ATTEMPT_AFTER = Duration.ofMinutes(15);

    /**
     * The last outcome worth showing, when it happened, the attempt it was, and whether the day was
     * given up on. Forgotten when the app restarts.
     */
    public record LastOutcome(Outcome outcome, Instant at, int attempt, boolean parked) {
    }

    private final RemindOfHotelEmails remind;
    /** For the day a tick falls on, in the home zone: the same rule the reminder itself is decided by. */
    private final UnhandledBookingEmailReminderDecider decider;
    private final MeterRegistry meterRegistry;

    private LocalDate day;
    private int attempt = 1;
    private Instant notBefore;
    private boolean finished;
    private volatile LastOutcome last;

    public UnhandledBookingEmailReminderActuator(RemindOfHotelEmails remind, UnhandledBookingEmailReminderDecider decider,
                                                 MeterRegistry meterRegistry) {
        this.remind = remind;
        this.decider = decider;
        this.meterRegistry = meterRegistry;
    }

    /**
     * @param now the time of this tick, read from the clock by the caller: the boundary captures
     *            it and passes it inward, so a test states each tick's time where it calls this
     */
    @Override
    public synchronized void tick(Instant now) {
        startTheDayFor(now);
        if (finished || (notBefore != null && now.isBefore(notBefore))) {
            return;
        }
        Outcome outcome;
        try {
            outcome = remind.remind(attempt, now);
        } catch (RuntimeException unexpected) {
            log.warn("Hotel email reminder attempt {} for {} was not made; trying again on the next tick",
                    attempt, day, unexpected);
            return;
        }
        handle(outcome, now);
    }

    public Optional<LastOutcome> last() {
        return Optional.ofNullable(last);
    }

    private void startTheDayFor(Instant now) {
        LocalDate today = decider.dayOf(now);
        if (!today.equals(day)) {
            day = today;
            attempt = 1;
            notBefore = null;
            finished = false;
        }
    }

    private void handle(Outcome outcome, Instant now) {
        switch (outcome) {
            case NOT_ENABLED, NOT_CONFIGURED, NOT_YET, NOT_WRITTEN -> { /* nothing happened; ask again */ }
            case ALREADY_SENT, NOTHING_WAITING -> finished = true;
            case SENT -> {
                finished = true;
                remember(outcome, now, false);
                meterRegistry.counter("hotel.email.reminder.sent").increment();
            }
            case CLAIMED -> {
                finished = true;
                log.info("Hotel email reminder attempt {} for {} is already in the command log; stopping for the day",
                        attempt, day);
            }
            case NOT_DELIVERED -> {
                if (attempt < MAX_ATTEMPTS) {
                    notBefore = now.plus(attempt == 1 ? SECOND_ATTEMPT_AFTER : THIRD_ATTEMPT_AFTER);
                    remember(outcome, now, false);
                    attempt++;
                    meterRegistry.counter("hotel.email.reminder.retried").increment();
                } else {
                    park(outcome, now);
                }
            }
            case REFUSED -> park(outcome, now);
            case UNCONFIRMED -> {
                finished = true;
                remember(outcome, now, true);
                meterRegistry.counter("hotel.email.reminder.unconfirmed").increment();
                log.warn("Hotel email reminder for {} may or may not have gone out; not retrying", day);
            }
        }
    }

    private void park(Outcome outcome, Instant now) {
        finished = true;
        remember(outcome, now, true);
        meterRegistry.counter("hotel.email.reminder.parked").increment();
        log.warn("Hotel email reminder for {} parked for the day after attempt {}: {}", day, attempt, outcome);
    }

    private void remember(Outcome outcome, Instant now, boolean parked) {
        last = new LastOutcome(outcome, now, attempt, parked);
    }
}
