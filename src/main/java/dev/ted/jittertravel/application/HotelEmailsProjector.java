package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.BookingEmailDismissed;
import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.BookingEmailLinked;
import dev.ted.jittertravel.domain.BookingEmailReceived;
import dev.ted.jittertravel.domain.CancellationMatch;
import dev.ted.jittertravel.domain.HotelBooked;
import dev.ted.jittertravel.domain.HotelBookingCancelled;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.HotelChanged;
import dev.ted.jittertravel.domain.HotelCancellationRead;
import dev.ted.jittertravel.domain.HotelConfirmationRead;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import dev.ted.jittertravel.infrastructure.EventStreamConsumer;
import dev.ted.jittertravel.infrastructure.StoredEvent;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * The read model behind {@code /hotel-emails} and the pages that account for an email: every
 * forwarded email with its outcome, and the stays an email can be linked to.
 * <p>
 * Built from events alone (R12): it folds the hotel events itself rather than reading
 * {@code BookedHotelsProjector}, so the stays it offers cannot change when that page's read model
 * does. Owner-only; nothing here may reach {@code PublicCalendarProjector}.
 */
public class HotelEmailsProjector implements EventStreamConsumer {

    private static final Comparator<HotelEmailView> NEWEST_FIRST =
            Comparator.comparing(HotelEmailView::receivedAt).reversed();

    private final Map<BookingEmailId, HotelEmailView> emails = new ConcurrentHashMap<>();
    private final Map<BookingEmailId, BookingEmailLinked> links = new ConcurrentHashMap<>();
    private final Map<HotelBookingId, StayChoice> stays = new ConcurrentHashMap<>();

    private final CancellationStays cancellationStays = new CancellationStays();

    @Override
    public void handle(Stream<StoredEvent> eventStream) {
        eventStream.forEach(storedEvent -> {
            cancellationStays.apply(storedEvent.payload());
            switch (storedEvent.payload()) {
                case BookingEmailReceived e -> emails.put(e.bookingEmailId(), new HotelEmailView(
                        e.bookingEmailId(), e.senderName(), e.senderAddress(), e.subject(), e.receivedAt(),
                        null, new HotelEmailView.Waiting()));
                case HotelConfirmationRead e -> emails.computeIfPresent(e.bookingEmailId(),
                        (id, view) -> view.read(e));
                case HotelCancellationRead e -> emails.computeIfPresent(e.bookingEmailId(),
                        (id, view) -> view.read(e));
                case BookingEmailLinked e -> links.put(e.bookingEmailId(), e);
                case BookingEmailDismissed e -> emails.computeIfPresent(e.bookingEmailId(),
                        (id, view) -> view.with(new HotelEmailView.Dismissed(e.dismissedAt())));
                case HotelBooked e -> putStay(e.hotelBookingId(), e.hotelName(), e.address(), e.checkIn(), e.checkOut());
                case HotelChanged e -> putStay(e.hotelBookingId(), e.hotelName(), e.address(), e.checkIn(), e.checkOut());
                case HotelBookingCancelled e -> stays.computeIfPresent(e.hotelBookingId(),
                        (id, stay) -> stay.asCancelled());
                default -> { /* not about hotel emails */ }
            }
        });
    }

    private void putStay(HotelBookingId id, String hotelName, Address address,
                         ZonedTimestamp checkIn, ZonedTimestamp checkOut) {
        stays.put(id, new StayChoice(id, hotelName, address.city(), address.country(),
                checkIn.atEntryZone().toLocalDate(), checkOut.atEntryZone().toLocalDate(),
                checkOut.utc(), false));
    }

    /** Emails still to be accounted for, newest first. */
    public List<HotelEmailView> waiting() {
        return views().filter(HotelEmailView::waiting).sorted(NEWEST_FIRST).toList();
    }

    /** Every email, accounted for or not, newest first. */
    public List<HotelEmailView> all() {
        return views().sorted(NEWEST_FIRST).toList();
    }

    public int waitingCount() {
        return (int) views().filter(HotelEmailView::waiting).count();
    }

    public Optional<HotelEmailView> find(BookingEmailId bookingEmailId) {
        return Optional.ofNullable(emails.get(bookingEmailId)).map(this::withLink);
    }

    /**
     * The stays a cancellation email names (D8), for its row to offer; nothing when the email is not
     * a cancellation. The same rule {@link HotelEmails#matchCancellation} decides by.
     */
    public Optional<CancellationOffer> cancellationOffer(BookingEmailId bookingEmailId) {
        return cancellationStays.matchFor(bookingEmailId).map(match -> new CancellationOffer(
                match instanceof CancellationMatch.ByNumber,
                match.candidates().stream()
                        .flatMap(candidate -> Optional.ofNullable(stays.get(candidate.hotelBookingId())).stream())
                        .toList()));
    }

    /** Stays an email can be linked to: booked, not cancelled, not yet over, by check-in date (D3). */
    public List<StayChoice> upcomingStays(Instant now) {
        return stays.values().stream()
                .filter(stay -> !stay.cancelled())
                .filter(stay -> stay.checkOutAt().isAfter(now))
                .sorted(Comparator.comparing(StayChoice::checkIn).thenComparing(StayChoice::hotelName))
                .toList();
    }

    private Stream<HotelEmailView> views() {
        return emails.values().stream().map(this::withLink);
    }

    /**
     * A link is resolved when read, not when it happened, so the outcome names the stay as it is
     * now: a stay changed after the link shows its new dates.
     */
    private HotelEmailView withLink(HotelEmailView view) {
        BookingEmailLinked link = links.get(view.bookingEmailId());
        if (link == null) {
            return view;
        }
        return view.with(new HotelEmailView.Linked(
                Optional.ofNullable(stays.get(link.hotelBookingId())), link.linkedAt()));
    }
}
