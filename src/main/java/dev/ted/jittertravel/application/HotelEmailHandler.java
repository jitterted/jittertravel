package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.HotelConfirmation;

import java.util.Optional;

/**
 * Reads one sender's hotel emails ({@code docs/BookingEmailReconciliationPlan.md} D11). One
 * implementation per sender, each tested against a redacted copy of a real email of that sender's
 * (D14).
 * <p>
 * <strong>Empty unless the whole thing was read.</strong> An email from another sender, a subject
 * this handler does not know, or a template that has changed so that a required field is missing
 * all give empty, and the email is listed as not recognised. A handler never returns a guess: a
 * wrong hotel on the list is worse than "not recognised" (D6).
 */
public interface HotelEmailHandler {
    Optional<HotelConfirmation> read(OriginalEmail email);
}
