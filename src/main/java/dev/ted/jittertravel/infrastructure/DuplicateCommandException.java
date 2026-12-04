package dev.ted.jittertravel.infrastructure;

import java.util.UUID;

/**
 * A command row with this id is already in {@code command_log}, so the write-ahead did not happen.
 * <p>
 * <strong>Its own type, because a collision and an outage call for opposite responses.</strong> An id
 * derived from its subject — the morning reminder's is a name-based UUID of the day — makes the
 * primary key the claim that the work is done or under way, possibly by another instance during a
 * deploy, so a collision means stop. A database that could not be reached leaves the id unused, so
 * the same work is tried again. {@link PostgresPersister#saveCommand} wrapped both in one
 * {@code RuntimeException} until 2026-12-03 ({@code docs/BookingEmailReconciliationPlan.md}, O9);
 * this keeps Spring's {@code DuplicateKeyException} out of {@code application} as well.
 */
public class DuplicateCommandException extends RuntimeException {

    public DuplicateCommandException(UUID commandId, Throwable cause) {
        super("A command with id " + commandId + " is already in the command log", cause);
    }
}
