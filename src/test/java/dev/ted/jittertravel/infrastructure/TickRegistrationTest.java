package dev.ted.jittertravel.infrastructure;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.Trigger;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ScheduledFuture;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The timer's boundary ({@code EventSourcingConfig.registerTicks}): once the app is ready, the
 * receiver is scheduled every 5 minutes, and each tick hands it the time the injected clock reads.
 * A spy scheduler keeps what it was given, and the test runs the task itself.
 */
class TickRegistrationTest {

    private static final Instant NOW = Instant.parse("2026-12-03T16:30:00Z");

    private final SpyTaskScheduler scheduler = new SpyTaskScheduler();
    private final List<Instant> ticks = new ArrayList<>();
    private final ApplicationListener<ApplicationReadyEvent> registration = new EventSourcingConfig()
            .registerTicks(scheduler, Clock.fixed(NOW, ZoneOffset.UTC), ticks::add);

    @Test
    void nothingIsScheduledUntilTheAppIsReady() {
        assertThat(scheduler.delays)
                .isEmpty();
    }

    @Test
    void onceReadyTheReceiverIsTickedEvery5MinutesWithTheClocksTime() {
        registration.onApplicationEvent(ready());

        assertThat(scheduler.delays)
                .as("One timer, a fixed delay of 5 minutes")
                .containsExactly(Duration.ofMinutes(5));
        assertThat(ticks)
                .as("Not ticked by registering")
                .isEmpty();

        scheduler.tasks.getFirst().run();

        assertThat(ticks)
                .containsExactly(NOW);
    }

    private static ApplicationReadyEvent ready() {
        return new ApplicationReadyEvent(new SpringApplication(), new String[0], null, Duration.ZERO);
    }

    /** Records each fixed-delay task and its delay; any other kind of scheduling is not expected. */
    private static final class SpyTaskScheduler implements TaskScheduler {
        final List<Runnable> tasks = new ArrayList<>();
        final List<Duration> delays = new ArrayList<>();

        @Override
        public ScheduledFuture<?> scheduleWithFixedDelay(Runnable task, Duration delay) {
            tasks.add(task);
            delays.add(delay);
            return null;
        }

        @Override
        public ScheduledFuture<?> schedule(Runnable task, Trigger trigger) {
            throw new UnsupportedOperationException("schedule with a trigger");
        }

        @Override
        public ScheduledFuture<?> schedule(Runnable task, Instant startTime) {
            throw new UnsupportedOperationException("schedule once");
        }

        @Override
        public ScheduledFuture<?> scheduleAtFixedRate(Runnable task, Instant startTime, Duration period) {
            throw new UnsupportedOperationException("fixed rate");
        }

        @Override
        public ScheduledFuture<?> scheduleAtFixedRate(Runnable task, Duration period) {
            throw new UnsupportedOperationException("fixed rate");
        }

        @Override
        public ScheduledFuture<?> scheduleWithFixedDelay(Runnable task, Instant startTime, Duration delay) {
            throw new UnsupportedOperationException("fixed delay from a start time");
        }
    }
}
