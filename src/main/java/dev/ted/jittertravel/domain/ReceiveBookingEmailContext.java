package dev.ted.jittertravel.domain;

/**
 * Decision facts for {@link ReceiveBookingEmailCommand}, folded from the event stream.
 *
 * @param alreadyReceived whether an email with the same original {@code Message-ID} has already
 *                        been received, whatever has happened to it since
 */
public record ReceiveBookingEmailContext(boolean alreadyReceived) implements DecisionContext {
}
