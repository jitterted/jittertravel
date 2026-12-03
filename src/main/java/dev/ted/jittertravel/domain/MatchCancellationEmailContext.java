package dev.ted.jittertravel.domain;

/**
 * Decision facts for {@link MatchCancellationEmailCommand}, folded from the event stream.
 *
 * @param emailWaiting whether the email was received and has not been matched or dismissed
 * @param stayMatches  whether the email is a cancellation and {@link CancellationMatch} allows this stay
 */
public record MatchCancellationEmailContext(boolean emailWaiting, boolean stayMatches) implements DecisionContext {
}
