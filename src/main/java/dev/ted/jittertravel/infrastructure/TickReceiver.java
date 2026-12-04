package dev.ted.jittertravel.infrastructure;

import java.time.Instant;

/**
 * Something run on a timer, handed the time it runs at. The scheduler is wired in
 * {@code EventSourcingConfig}, which reads the {@code Clock} on each tick, so whatever implements
 * this never reads it and is tested by stating the time.
 */
public interface TickReceiver {

    void tick(Instant now);
}
