package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.BookingEmailLinked;
import dev.ted.jittertravel.domain.CancellationMatch;
import dev.ted.jittertravel.domain.CancellationMatch.StayOnRecord;
import dev.ted.jittertravel.domain.Event;
import dev.ted.jittertravel.domain.HotelBooked;
import dev.ted.jittertravel.domain.HotelBookingCancelled;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.HotelCancellationRead;
import dev.ted.jittertravel.domain.HotelChanged;
import dev.ted.jittertravel.domain.HotelConfirmationRead;
import dev.ted.jittertravel.domain.ZonedTimestamp;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The facts {@link CancellationMatch} needs, folded from events: every stay's nights and whether it
 * is cancelled, the confirmation numbers it carries through the emails matched with it, and what
 * each cancellation email read. One fold for both {@link HotelEmailsProjector}, which offers the
 * actions, and {@link HotelEmails}, which decides the match from the event stream (R1), so the list
 * can never offer a match the decision would refuse.
 * <p>
 * Synchronized, because the projector applies events on one thread while pages read it on others.
 */
class CancellationStays {

    private record Nights(LocalDate checkIn, LocalDate checkOut, boolean cancelled) {
    }

    private final Map<HotelBookingId, Nights> stays = new HashMap<>();
    private final Map<BookingEmailId, String> numbers = new HashMap<>();
    private final Map<BookingEmailId, HotelBookingId> matchedWith = new HashMap<>();
    // In the order read, so foundByNumber lists them the same way on every replay.
    private final Map<BookingEmailId, HotelCancellationRead> cancellations = new LinkedHashMap<>();

    synchronized void apply(Event event) {
        switch (event) {
            case HotelBooked e -> stays.put(e.hotelBookingId(), nights(e.checkIn(), e.checkOut(), false));
            case HotelChanged e -> stays.put(e.hotelBookingId(), nights(e.checkIn(), e.checkOut(),
                    Optional.ofNullable(stays.get(e.hotelBookingId())).map(Nights::cancelled).orElse(false)));
            case HotelBookingCancelled e -> stays.computeIfPresent(e.hotelBookingId(),
                    (id, nights) -> new Nights(nights.checkIn(), nights.checkOut(), true));
            case HotelConfirmationRead e -> numbers.put(e.bookingEmailId(), e.confirmationNumber());
            case HotelCancellationRead e -> {
                numbers.put(e.bookingEmailId(), e.confirmationNumber());
                cancellations.put(e.bookingEmailId(), e);
            }
            case BookingEmailLinked e -> matchedWith.put(e.bookingEmailId(), e.hotelBookingId());
            default -> { /* not about which stay a cancellation names */ }
        }
    }

    /** What the cancellation email names, or nothing when the email is not a cancellation. */
    synchronized Optional<CancellationMatch> matchFor(BookingEmailId bookingEmailId) {
        return Optional.ofNullable(cancellations.get(bookingEmailId))
                .map(cancellation -> CancellationMatch.of(cancellation, stays()));
    }

    /** A cancellation email and the stay its confirmation number names. */
    record FoundByNumber(HotelCancellationRead cancellation, StayOnRecord stay) {
    }

    /**
     * Every cancellation email that names its stay by confirmation number, booked or cancelled
     * alike, in the order they were read, which a replay repeats. For {@link ScheduleGapProjector}'s
     * "cancelled by email" problem (D8), which is raised for no other kind of match.
     */
    synchronized List<FoundByNumber> foundByNumber() {
        List<StayOnRecord> stays = stays();
        return cancellations.values().stream()
                .<FoundByNumber>mapMulti((cancellation, found) -> {
                    if (CancellationMatch.of(cancellation, stays) instanceof CancellationMatch.ByNumber(StayOnRecord stay)) {
                        found.accept(new FoundByNumber(cancellation, stay));
                    }
                })
                .toList();
    }

    private List<StayOnRecord> stays() {
        Map<HotelBookingId, Set<String>> carried = new HashMap<>();
        matchedWith.forEach((email, stay) -> {
            String number = numbers.getOrDefault(email, "");
            if (!number.isBlank()) {
                carried.computeIfAbsent(stay, id -> new HashSet<>()).add(number);
            }
        });
        return stays.entrySet().stream()
                .map(entry -> new StayOnRecord(entry.getKey(), entry.getValue().checkIn(),
                        entry.getValue().checkOut(), carried.getOrDefault(entry.getKey(), Set.of()),
                        entry.getValue().cancelled()))
                .toList();
    }

    private static Nights nights(ZonedTimestamp checkIn, ZonedTimestamp checkOut, boolean cancelled) {
        return new Nights(checkIn.atEntryZone().toLocalDate(), checkOut.atEntryZone().toLocalDate(), cancelled);
    }
}
