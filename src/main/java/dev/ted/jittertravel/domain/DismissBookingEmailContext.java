package dev.ted.jittertravel.domain;

/**
 * Decision facts for {@link DismissBookingEmailCommand}, folded from the event stream.
 *
 * @param emailWaiting whether the email was received and has not been linked or dismissed
 */
public record DismissBookingEmailContext(boolean emailWaiting) implements DecisionContext {
}
