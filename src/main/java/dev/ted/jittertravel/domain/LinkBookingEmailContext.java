package dev.ted.jittertravel.domain;

/**
 * Decision facts for {@link LinkBookingEmailCommand}, folded from the event stream.
 *
 * @param emailWaiting whether the email was received and has not been linked or dismissed
 * @param stayBooked   whether the stay was booked and has not been cancelled
 */
public record LinkBookingEmailContext(boolean emailWaiting, boolean stayBooked) implements DecisionContext {
}
