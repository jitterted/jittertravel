package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.HotelEmailReading;

import java.util.Optional;

/**
 * Reads one kind of one sender's hotel emails ({@code docs/BookingEmailReconciliationPlan.md} D11):
 * a confirmation or a cancellation. One implementation per sender and kind, each tested against a
 * redacted copy of a real email of that sender's (D14). An implementation may narrow the return type
 * to the kind it reads, which keeps its own tests about that kind.
 * <p>
 * <strong>Empty unless the whole thing was read.</strong> An email from another sender, a subject
 * this handler does not know, or a template that has changed so that a required field is missing
 * all give empty, and the email is listed as not recognised. A handler never returns a guess: a
 * wrong hotel on the list is worse than "not recognised" (D6).
 */
public interface HotelEmailHandler {
    Optional<? extends HotelEmailReading> read(OriginalEmail email);
}
