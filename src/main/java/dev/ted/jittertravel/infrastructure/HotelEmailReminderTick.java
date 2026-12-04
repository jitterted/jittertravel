package dev.ted.jittertravel.infrastructure;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * The app's one timer: every 5 minutes, the first as soon as the app is up, it asks the morning
 * reminder whether anything is due ({@code docs/BookingEmailReconciliationPlan.md}, O9). A fixed
 * delay rather than a cron trigger, because cron fires off the server's clock where no test can
 * reach it; every time-of-day decision is made from the injected {@code Clock} inside
 * {@link HotelEmailReminderActuator}, which a fixed clock pins.
 * <p>
 * Scheduling starts once the context is refreshed, so the boot replay has filled the event store
 * and the read models before the first tick.
 */
@Component
public class HotelEmailReminderTick {

    private final HotelEmailReminderActuator actuator;

    public HotelEmailReminderTick(HotelEmailReminderActuator actuator) {
        this.actuator = actuator;
    }

    @Scheduled(initialDelay = 0, fixedDelay = 5, timeUnit = TimeUnit.MINUTES)
    public void tick() {
        actuator.tick();
    }
}
