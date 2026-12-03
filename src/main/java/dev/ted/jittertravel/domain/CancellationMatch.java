package dev.ted.jittertravel.domain;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Which stay a cancellation email cancels ({@code docs/BookingEmailReconciliationPlan.md} D8,
 * decided 2026-12-02). One rule, used by both the list that offers the actions and the decision that
 * records the match, so the two cannot disagree.
 * <ol>
 *   <li><strong>By confirmation number</strong>: the stay that already carries the cancellation's
 *       confirmation number, because a confirmation email carrying it was matched with the stay.
 *       Certain.</li>
 *   <li>Failing that, <strong>by nights</strong>: every stay with exactly the cancellation's check-in
 *       and check-out dates and <em>no</em> confirmation number. A guess, which Ted confirms; a stay
 *       carrying a different number is never suggested, since it is known to be another booking.</li>
 *   <li>Otherwise <strong>none</strong>.</li>
 * </ol>
 * Booked and cancelled stays alike: whether the match cancels the stay or only records the email
 * against it is the caller's to say.
 */
public sealed interface CancellationMatch {

    /** A stay as this rule needs it. Dates are the hotel's own. */
    record StayOnRecord(HotelBookingId hotelBookingId, LocalDate checkIn, LocalDate checkOut,
                        Set<String> confirmationNumbers, boolean cancelled) {
        public StayOnRecord {
            confirmationNumbers = Set.copyOf(confirmationNumbers);
        }
    }

    record ByNumber(StayOnRecord stay) implements CancellationMatch {
        @Override
        public List<StayOnRecord> candidates() {
            return List.of(stay);
        }
    }

    /** One or more stays with the same nights; more than one is for Ted to choose between. */
    record ByNights(List<StayOnRecord> stays) implements CancellationMatch {
        public ByNights {
            stays = List.copyOf(stays);
        }

        @Override
        public List<StayOnRecord> candidates() {
            return stays;
        }
    }

    record None() implements CancellationMatch {
        @Override
        public List<StayOnRecord> candidates() {
            return List.of();
        }
    }

    /** The stays this cancellation may be matched with. */
    List<StayOnRecord> candidates();

    default boolean allows(HotelBookingId hotelBookingId) {
        return candidates().stream().anyMatch(stay -> stay.hotelBookingId().equals(hotelBookingId));
    }

    static CancellationMatch of(HotelCancellationRead cancellation, Collection<StayOnRecord> stays) {
        String number = cancellation.confirmationNumber();
        if (!number.isBlank()) {
            List<StayOnRecord> byNumber = stays.stream()
                    .filter(stay -> stay.confirmationNumbers().contains(number))
                    .toList();
            if (!byNumber.isEmpty()) {
                return new ByNumber(byNumber.getFirst());
            }
        }
        List<StayOnRecord> byNights = stays.stream()
                .filter(stay -> stay.confirmationNumbers().isEmpty())
                .filter(stay -> stay.checkIn().equals(cancellation.checkIn())
                                && stay.checkOut().equals(cancellation.checkOut()))
                // Booked first; then by id, so the order never depends on how the stays were held.
                // As text: UUID.compareTo is signed, which puts 9999… before 2222….
                .sorted(Comparator.comparing(StayOnRecord::cancelled)
                        .thenComparing(stay -> stay.hotelBookingId().id().toString()))
                .toList();
        return byNights.isEmpty() ? new None() : new ByNights(byNights);
    }
}
