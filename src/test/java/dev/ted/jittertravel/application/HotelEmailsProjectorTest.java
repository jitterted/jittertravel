package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.BookingEmailDismissed;
import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.BookingEmailLinked;
import dev.ted.jittertravel.domain.BookingEmailReceived;
import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.EmailMessageId;
import dev.ted.jittertravel.domain.Event;
import dev.ted.jittertravel.domain.HotelBooked;
import dev.ted.jittertravel.domain.HotelBookingCancelled;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.HotelChanged;
import dev.ted.jittertravel.domain.HotelCancellationRead;
import dev.ted.jittertravel.domain.HotelConfirmationRead;
import dev.ted.jittertravel.domain.HotelEmailSender;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import dev.ted.jittertravel.infrastructure.StoredEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class HotelEmailsProjectorTest {

    private static final ZoneId PACIFIC = ZoneId.of("America/Los_Angeles");
    private static final Instant NOW = Instant.parse("2026-12-01T20:00:00Z");
    private static final BookingEmailId OLDER = BookingEmailId.of(UUID.fromString("11111111-1111-1111-1111-111111111111"));
    private static final BookingEmailId NEWER = BookingEmailId.of(UUID.fromString("22222222-2222-2222-2222-222222222222"));
    private static final HotelBookingId STAY = HotelBookingId.of(UUID.fromString("33333333-3333-3333-3333-333333333333"));

    private final HotelEmailsProjector projector = new HotelEmailsProjector();
    private final AtomicLong sequence = new AtomicLong();

    @Test
    void waitingListsEmailsNotYetAccountedForNewestFirst() {
        apply(received(OLDER, NOW.minusSeconds(3600)), received(NEWER, NOW));

        assertThat(projector.waiting())
                .as("Newest first")
                .extracting(HotelEmailView::bookingEmailId)
                .containsExactly(NEWER, OLDER);
        assertThat(projector.waitingCount())
                .as("The nav card's count")
                .isEqualTo(2);
    }

    @Test
    void aDismissedEmailLeavesWaitingButStaysInAll() {
        apply(received(OLDER, NOW.minusSeconds(3600)), received(NEWER, NOW),
                new BookingEmailDismissed(OLDER, NOW));

        assertThat(projector.waiting())
                .as("Dismissed is accounted for")
                .extracting(HotelEmailView::bookingEmailId)
                .containsExactly(NEWER);
        assertThat(projector.find(OLDER))
                .as("Still listed under All, with its outcome")
                .isPresent()
                .map(HotelEmailView::outcome)
                .as("Dismissed, and when")
                .hasValue(new HotelEmailView.Dismissed(NOW));
    }

    @Test
    void aLinkedEmailNamesItsStayAsItIsNow() {
        apply(received(OLDER, NOW), booked(STAY, "Fairfield Westbrook", 9, 11),
                new BookingEmailLinked(OLDER, STAY, NOW),
                changed(STAY, "Fairfield Westbrook", 10, 12));

        assertThat(projector.find(OLDER))
                .as("Linked email is found")
                .isPresent()
                .map(HotelEmailView::outcome)
                .as("The stay's dates after the change, not at the time of the link")
                .hasValue(new HotelEmailView.Linked(Optional.of(new StayChoice(STAY, "Fairfield Westbrook",
                        "Westbrook", "US", LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 12),
                        Instant.parse("2026-12-12T20:00:00Z"), false)), NOW));
        assertThat(projector.waitingCount())
                .as("Linked is accounted for")
                .isZero();
    }

    @Test
    void aStayCancelledAfterTheLinkIsStillNamedInTheOutcome() {
        apply(received(OLDER, NOW), booked(STAY, "Fairfield Westbrook", 9, 11),
                new BookingEmailLinked(OLDER, STAY, NOW),
                new HotelBookingCancelled(STAY, "plans changed"));

        assertThat(projector.find(OLDER))
                .as("Found")
                .isPresent()
                .map(HotelEmailView::outcome)
                .as("The link still says which stay, now marked cancelled")
                .hasValue(new HotelEmailView.Linked(Optional.of(new StayChoice(STAY, "Fairfield Westbrook",
                        "Westbrook", "US", LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11),
                        Instant.parse("2026-12-11T20:00:00Z"), true)), NOW));
    }

    @Test
    void allListsEveryEmailNewestFirstWhateverItsOutcome() {
        apply(received(OLDER, NOW.minusSeconds(3600)), received(NEWER, NOW),
                new BookingEmailDismissed(NEWER, NOW));

        assertThat(projector.all())
                .as("Dismissed and waiting alike")
                .extracting(HotelEmailView::bookingEmailId)
                .containsExactly(NEWER, OLDER);
    }

    @Test
    void whatAHandlerReadIsOnTheView() {
        HotelConfirmationRead read = new HotelConfirmationRead(OLDER, HotelEmailSender.MARRIOTT,
                "Fairfield Westbrook", "400 West Example Boulevard Westbrook, California 92001 USA",
                LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11), null, null, "0X1234ABCD", null);
        apply(received(OLDER, NOW), read);

        assertThat(projector.find(OLDER))
                .as("Found")
                .isPresent()
                .flatMap(HotelEmailView::confirmationRead)
                .as("The reading rides on the view")
                .hasValue(read);
    }

    @Test
    void aCancellationReadIsOnTheViewAndIsNotMatchedByPick() {
        HotelCancellationRead read = new HotelCancellationRead(OLDER, HotelEmailSender.MARRIOTT,
                "Fairfield Westbrook", "0X1234ABCD", "0C5678WXYZ",
                LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11));
        apply(received(OLDER, NOW), read);

        assertThat(projector.find(OLDER))
                .as("Found")
                .isPresent()
                .flatMap(HotelEmailView::cancellationRead)
                .as("The cancellation rides on the view")
                .hasValue(read);
        assertThat(projector.find(OLDER))
                .as("Found")
                .isPresent()
                .map(HotelEmailView::matchableByPick)
                .as("Waiting, but matched by confirmation number, never by a pick")
                .hasValue(false);
        assertThat(projector.waitingCount())
                .as("Still waiting to be accounted for")
                .isEqualTo(1);
    }

    @Test
    void aWaitingConfirmationIsMatchedByPickAndAHandledOneIsNot() {
        apply(received(OLDER, NOW), received(NEWER, NOW), new BookingEmailDismissed(NEWER, NOW));

        assertThat(projector.find(OLDER))
                .as("Found")
                .isPresent()
                .map(HotelEmailView::matchableByPick)
                .as("Waiting and not a cancellation")
                .hasValue(true);
        assertThat(projector.find(NEWER))
                .as("Found")
                .isPresent()
                .map(HotelEmailView::matchableByPick)
                .as("Dismissed already")
                .hasValue(false);
    }

    @Test
    void onlyUpcomingStaysThatAreStillBookedCanBeLinked() {
        HotelBookingId past = HotelBookingId.of(UUID.fromString("44444444-4444-4444-4444-444444444444"));
        HotelBookingId cancelled = HotelBookingId.of(UUID.fromString("55555555-5555-5555-5555-555555555555"));
        HotelBookingId later = HotelBookingId.of(UUID.fromString("66666666-6666-6666-6666-666666666666"));
        apply(booked(later, "Later Hotel", 20, 22),
                booked(STAY, "Fairfield Westbrook", 9, 11),
                booked(past, "Past Hotel", -5, -3),
                booked(cancelled, "Cancelled Hotel", 9, 11),
                new HotelBookingCancelled(cancelled, "double"));

        assertThat(projector.upcomingStays(NOW))
                .as("By check-in date; past and cancelled stays are not offered (D3)")
                .extracting(StayChoice::hotelName)
                .containsExactly("Fairfield Westbrook", "Later Hotel");
    }

    private static HotelCancellationRead cancellation(BookingEmailId id, String confirmationNumber) {
        return new HotelCancellationRead(id, HotelEmailSender.MARRIOTT, "Fairfield by Marriott Inn & Suites Westbrook",
                confirmationNumber, "0C5678WXYZ", LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11));
    }

    @Test
    void aCancellationIsOfferedTheStayItsConfirmationWasMatchedWith() {
        HotelBookingId sameNights = HotelBookingId.of(UUID.fromString("55555555-5555-5555-5555-555555555555"));
        apply(booked(STAY, "Fairfield Westbrook", 20, 22),
                booked(sameNights, "Same Nights Hotel", 9, 11),
                received(OLDER, NOW),
                new HotelConfirmationRead(OLDER, HotelEmailSender.MARRIOTT, "Fairfield", "",
                        LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 22), null, null, "0X1234ABCD", null, null),
                new BookingEmailLinked(OLDER, STAY, NOW),
                received(NEWER, NOW),
                cancellation(NEWER, "0X1234ABCD"));

        assertThat(projector.cancellationOffer(NEWER))
                .as("By number, over a stay that only shares the nights")
                .isPresent()
                .map(CancellationOffer::byNumber)
                .as("Certain")
                .hasValue(true);
        assertThat(projector.cancellationOffer(NEWER))
                .isPresent()
                .map(offer -> offer.stays().stream().map(StayChoice::hotelName).toList())
                .as("The stay as the list shows it")
                .hasValue(List.of("Fairfield Westbrook"));
    }

    @Test
    void aCancellationWithoutItsNumberIsOfferedStaysByNightsCancelledOnesIncluded() {
        apply(booked(STAY, "Fairfield Westbrook", 9, 11),
                new HotelBookingCancelled(STAY, "by phone"),
                received(NEWER, NOW),
                cancellation(NEWER, "0X1234ABCD"));

        assertThat(projector.cancellationOffer(NEWER))
                .isPresent()
                .hasValue(new CancellationOffer(false, List.of(new StayChoice(STAY, "Fairfield Westbrook",
                        "Westbrook", "US", LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11),
                        at(11, 12).utc(), true))));
    }

    @Test
    void anEmailThatIsNotACancellationIsOfferedNothing() {
        apply(received(OLDER, NOW));

        assertThat(projector.cancellationOffer(OLDER))
                .isEmpty();
    }

    private void apply(Event... events) {
        projector.handle(Stream.of(events).map(event -> new StoredEvent(sequence.incrementAndGet(),
                event.getClass(), UUID.randomUUID(), NOW, event, UUID.randomUUID())));
    }

    private static BookingEmailReceived received(BookingEmailId id, Instant at) {
        return new BookingEmailReceived(id, new EmailMessageId("<" + id.id() + "@hotel.example>"),
                "Hotel", "booking@hotel.example", "Your booking", at);
    }

    /** A stay in December 2026, days counted from 1 Dec (negative is November). */
    private static HotelBooked booked(HotelBookingId id, String name, int checkInDay, int checkOutDay) {
        return new HotelBooked(id, name, address(), at(checkInDay, 15), at(checkOutDay, 12),
                BookingIntent.FINAL, "", null);
    }

    private static HotelChanged changed(HotelBookingId id, String name, int checkInDay, int checkOutDay) {
        return new HotelChanged(id, name, address(), at(checkInDay, 15), at(checkOutDay, 12),
                BookingIntent.FINAL, "", null);
    }

    private static Address address() {
        return new Address("400 West Example Boulevard", "Westbrook", "CA", "92001", "US", "Westbrook");
    }

    private static ZonedTimestamp at(int dayOfDecember, int hour) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 12, 1, hour, 0).plusDays(dayOfDecember - 1), PACIFIC);
    }
}
