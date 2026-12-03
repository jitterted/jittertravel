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
import dev.ted.jittertravel.domain.HotelCancellationRead;
import dev.ted.jittertravel.domain.HotelConfirmationRead;
import dev.ted.jittertravel.domain.HotelEmailSender;
import dev.ted.jittertravel.domain.StaticAirportCityResolver;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import dev.ted.jittertravel.infrastructure.StoredEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * "Hotel email waiting to be handled" on {@code /schedule-problems}
 * ({@code docs/BookingEmailReconciliationPlan.md} D7, decided 2026-12-02): raised the moment an email
 * arrives, cleared by any of the three outcomes, dropped after checkout, and never alongside D8.
 */
class EmailWaitingProblemTest {

    private static final ZoneId PACIFIC = ZoneId.of("America/Los_Angeles");
    // 7 pm Pacific on Dec 1 is already Dec 2 in UTC: the zone the projector is given decides the day.
    private static final Instant NOW = Instant.parse("2026-12-02T03:00:00Z");
    private static final BookingEmailId CONFIRMATION = BookingEmailId.of(UUID.fromString("11111111-1111-1111-1111-111111111111"));
    private static final BookingEmailId CANCELLATION = BookingEmailId.of(UUID.fromString("22222222-2222-2222-2222-222222222222"));
    private static final HotelBookingId STAY = HotelBookingId.of(UUID.fromString("33333333-3333-3333-3333-333333333333"));
    private static final HotelBookingId OTHER_STAY = HotelBookingId.of(UUID.fromString("44444444-4444-4444-4444-444444444444"));

    private final ScheduleGapProjector projector =
            new ScheduleGapProjector(new StaticAirportCityResolver(), new HomeCities(List.of()), PACIFIC);
    private final AtomicLong sequence = new AtomicLong();

    @Test
    void aConfirmationIsAProblemTheMomentItArrives() {
        apply(received(CONFIRMATION), confirmationRead());

        assertThat(waiting())
                .containsExactly(new ScheduleProblem.EmailWaiting(CONFIRMATION, new ZonedTimestamp(NOW, PACIFIC),
                        new ScheduleProblem.EmailWaiting.Confirmation(HotelEmailSender.MARRIOTT,
                                "Fairfield Westbrook", LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11))));
        assertThat(waiting().getFirst().receivedAt().localDateTime().toLocalDate())
                .as("Received on Dec 1 in the home zone, though it is Dec 2 in UTC")
                .isEqualTo(LocalDate.of(2026, 12, 1));
    }

    @Test
    void matchingItClearsIt() {
        apply(booked(STAY), received(CONFIRMATION), confirmationRead(), new BookingEmailLinked(CONFIRMATION, STAY, NOW));

        assertThat(waiting())
                .as("Matched with a stay, and recorded as new, both link it")
                .isEmpty();
    }

    @Test
    void dismissingItClearsIt() {
        apply(received(CONFIRMATION), confirmationRead(), new BookingEmailDismissed(CONFIRMATION, NOW));

        assertThat(waiting())
                .isEmpty();
    }

    @Test
    void anEmailNoHandlerReadWaitsWithWhatItsEnvelopeSays() {
        apply(received(CONFIRMATION));

        assertThat(waiting())
                .containsExactly(new ScheduleProblem.EmailWaiting(CONFIRMATION, new ZonedTimestamp(NOW, PACIFIC),
                        new ScheduleProblem.EmailWaiting.NotRecognized("Your booking", "Hotel", "booking@hotel.example")));
    }

    @Test
    void readAgainItBecomesWhatItWasReadAs() {
        apply(received(CONFIRMATION));
        apply(confirmationRead());

        assertThat(waiting())
                .extracting(ScheduleProblem.EmailWaiting::reading)
                .singleElement()
                .isInstanceOf(ScheduleProblem.EmailWaiting.Confirmation.class);
    }

    @Test
    void anEmailWithDatesIsDroppedOnceItsStayIsOver() {
        apply(received(CONFIRMATION), confirmationRead());

        assertThat(projector.problems(Instant.parse("2026-12-11T12:01:00Z")))
                .as("Checkout morning has arrived even Anywhere on Earth")
                .noneMatch(ScheduleProblem.EmailWaiting.class::isInstance);
        assertThat(projector.problems(Instant.parse("2026-12-11T11:59:00Z")))
                .as("Not yet at UTC-12")
                .anyMatch(ScheduleProblem.EmailWaiting.class::isInstance);
    }

    @Test
    void anEmailWithNoDatesStaysUntilItIsHandled() {
        apply(received(CONFIRMATION));

        assertThat(projector.problems(Instant.parse("2036-01-01T00:00:00Z")))
                .anyMatch(ScheduleProblem.EmailWaiting.class::isInstance);
    }

    @Test
    void aCancellationAlreadyReportedAsCancelledByEmailIsNotReportedTwice() {
        apply(booked(STAY), received(CONFIRMATION), confirmationRead(), new BookingEmailLinked(CONFIRMATION, STAY, NOW),
                received(CANCELLATION), cancellation("0X1234ABCD"));

        assertThat(projector.problems())
                .as("D8 wins (Ted, 2026-12-02): the email shows once")
                .anyMatch(ScheduleProblem.CancelledByEmail.class::isInstance)
                .noneMatch(ScheduleProblem.EmailWaiting.class::isInstance);
    }

    @Test
    void aCancellationForAStayAlreadyCancelledNamesItAsCancelled() {
        apply(booked(STAY), received(CONFIRMATION), confirmationRead(), new BookingEmailLinked(CONFIRMATION, STAY, NOW),
                new HotelBookingCancelled(STAY, "by phone"), received(CANCELLATION), cancellation("0X1234ABCD"));

        assertThat(namesOf(CANCELLATION))
                .isEqualTo(new ScheduleProblem.EmailWaiting.OneCancelled(STAY));
    }

    @Test
    void aCancellationSharingItsNightsWithOneBookedStayNamesIt() {
        apply(booked(STAY), received(CANCELLATION), cancellation("0X1234ABCD"));

        assertThat(namesOf(CANCELLATION))
                .as("Found by nights alone, so it is a guess and not D8")
                .isEqualTo(new ScheduleProblem.EmailWaiting.OneBooked(STAY));
    }

    @Test
    void aCancellationSharingItsNightsWithTwoStaysAsksWhich() {
        apply(booked(STAY), booked(OTHER_STAY), received(CANCELLATION), cancellation("0X1234ABCD"));

        assertThat(namesOf(CANCELLATION))
                .isEqualTo(new ScheduleProblem.EmailWaiting.SeveralStays(2));
    }

    @Test
    void aCancellationNamingNoStaySaysSo() {
        apply(received(CANCELLATION), cancellation("0X1234ABCD"));

        assertThat(namesOf(CANCELLATION))
                .isEqualTo(new ScheduleProblem.EmailWaiting.NoStay());
    }

    private ScheduleProblem.EmailWaiting.NamedStay namesOf(BookingEmailId id) {
        List<ScheduleProblem.EmailWaiting> found = waiting().stream()
                .filter(problem -> problem.bookingEmailId().equals(id))
                .toList();
        assertThat(found)
                .as("The cancellation is waiting")
                .hasSize(1);
        assertThat(found.getFirst().reading())
                .isInstanceOf(ScheduleProblem.EmailWaiting.Cancellation.class);
        return ((ScheduleProblem.EmailWaiting.Cancellation) found.getFirst().reading()).names();
    }

    private List<ScheduleProblem.EmailWaiting> waiting() {
        return projector.problems().stream()
                .filter(ScheduleProblem.EmailWaiting.class::isInstance)
                .map(ScheduleProblem.EmailWaiting.class::cast)
                .toList();
    }

    private void apply(Event... events) {
        projector.handle(Stream.of(events).map(event -> new StoredEvent(sequence.incrementAndGet(),
                event.getClass(), UUID.randomUUID(), NOW, event, UUID.randomUUID())));
    }

    private static HotelBooked booked(HotelBookingId id) {
        return new HotelBooked(id, "Fairfield Westbrook",
                new Address("400 West Example Boulevard", "Westbrook", "CA", "92001", "US", "Westbrook"),
                at(9, 15), at(11, 12), BookingIntent.FINAL, "", null);
    }

    private static HotelConfirmationRead confirmationRead() {
        return new HotelConfirmationRead(CONFIRMATION, HotelEmailSender.MARRIOTT, "Fairfield Westbrook", "",
                LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11), null, null, "0X1234ABCD", null, null);
    }

    private static BookingEmailReceived received(BookingEmailId id) {
        return new BookingEmailReceived(id, new EmailMessageId("<" + id.id() + "@hotel.example>"),
                "Hotel", "booking@hotel.example", "Your booking", NOW);
    }

    private static HotelCancellationRead cancellation(String confirmationNumber) {
        return new HotelCancellationRead(CANCELLATION, HotelEmailSender.MARRIOTT,
                "Fairfield by Marriott Inn & Suites Westbrook", confirmationNumber, "0C5678WXYZ",
                LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11));
    }

    private static ZonedTimestamp at(int dayOfDecember, int hour) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 12, dayOfDecember, hour, 0), PACIFIC);
    }
}
