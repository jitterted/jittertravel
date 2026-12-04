package dev.ted.jittertravel.infrastructure;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

/**
 * The app's one timer: every 5 minutes, the first as soon as the app is up, it asks the morning
 * reminder whether anything is due ({@code docs/BookingEmailReconciliationPlan.md}, O9). A fixed
 * delay rather than a cron trigger, because cron fires off the server's clock where no test can
 * reach it. It reads the injected {@code Clock} once per tick and passes the time inward, so every
 * time-of-day decision below it is made from a {@code now} a test simply states.
 * <p>
 * Scheduling starts once the context is refreshed, so the boot replay has filled the event store
 * and the read models before the first tick.
 */
@Component
public class HotelEmailReminderTick {

    private final HotelEmailReminderActuator actuator;
    private final Clock clock;

    public HotelEmailReminderTick(HotelEmailReminderActuator actuator, Clock clock) {
        this.actuator = actuator;
        this.clock = clock;
    }

    /** The boundary: the one place the reminder reads the clock. Everything inward is given {@code now}. */
    @Scheduled(initialDelay = 0, fixedDelay = 5, timeUnit = TimeUnit.MINUTES)
    public void tick() {
        actuator.tick(Instant.now(clock));
    }
}
