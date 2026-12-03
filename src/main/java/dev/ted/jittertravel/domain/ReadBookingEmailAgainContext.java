package dev.ted.jittertravel.domain;

/**
 * Decision facts for {@link ReadBookingEmailAgainCommand}, folded from the event stream.
 *
 * @param emailWaiting whether the email was received and has not been matched or dismissed
 * @param alreadyRead  whether a handler's reading of it is already recorded
 */
public record ReadBookingEmailAgainContext(boolean emailWaiting, boolean alreadyRead) implements DecisionContext {
}
