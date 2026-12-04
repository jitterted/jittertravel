package dev.ted.jittertravel.application;

/**
 * An {@link ExternalAction} reached the outside system and no answer came back — a read timeout, or
 * a connection reset after the request went out — so the work <em>may</em> have happened.
 * <p>
 * {@link CommandExecutor#executeExternalAction} records it as {@code SEND_UNCONFIRMED}, not
 * {@code FAILED_SEND}, and appends no event: the event log never claims something went out that
 * was not confirmed, and the command row does not claim it failed when it may not have. Whoever
 * retries must treat it as possibly done (Ted, 2026-12-03; {@code docs/BookingEmailReconciliationPlan.md}, O9).
 */
public class ExternalActionOutcomeUnknown extends RuntimeException {

    public ExternalActionOutcomeUnknown(String message, Throwable cause) {
        super(message, cause);
    }
}
