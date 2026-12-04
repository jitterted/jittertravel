package dev.ted.jittertravel.infrastructure;

/**
 * Brevo did not take the email, and it certainly was not delivered. {@link #worthRetrying()} says
 * which of the two ways (Ted, 2026-12-03; {@code docs/BookingEmailReconciliationPlan.md}, O9):
 * <ul>
 *   <li><strong>Refused for good</strong> — a 4xx other than 429: the key, the sender or the
 *       request is wrong, and sending it again gets the same answer.</li>
 *   <li><strong>Not delivered, worth another try</strong> — a 5xx, a 429, or a connection that never
 *       opened: nothing reached Brevo, or Brevo said "not now".</li>
 * </ul>
 * The third case, where the request went out and no answer came back, is not this type: it is
 * {@code ExternalActionOutcomeUnknown}, because the email may have gone.
 * <p>
 * The message is the underlying one, unchanged, so a page that shows why a send failed reads the
 * same as before this type existed.
 */
public class EmailNotSent extends RuntimeException {

    private final boolean worthRetrying;

    public EmailNotSent(boolean worthRetrying, Throwable cause) {
        super(cause.getMessage(), cause);
        this.worthRetrying = worthRetrying;
    }

    public boolean worthRetrying() {
        return worthRetrying;
    }
}
