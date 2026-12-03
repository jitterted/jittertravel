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
 * "Cancelled by email but still booked" on {@code /schedule-problems}
 * ({@code docs/BookingEmailReconciliationPlan.md} D8): raised for a stay a cancellation email names by
 * its confirmation number, and for nothing else.
 */
class CancelledByEmailProblemTest {

    private static final ZoneId PACIFIC = ZoneId.of("America/Los_Angeles");
    private static final Instant NOW = Instant.parse("2026-12-01T20:00:00Z");
    private static final BookingEmailId CONFIRMATION = BookingEmailId.of(UUID.fromString("11111111-1111-1111-1111-111111111111"));
    private static final BookingEmailId CANCELLATION = BookingEmailId.of(UUID.fromString("22222222-2222-2222-2222-222222222222"));
    private static final HotelBookingId STAY = HotelBookingId.of(UUID.fromString("33333333-3333-3333-3333-333333333333"));

    private final ScheduleGapProjector projector = new ScheduleGapProjector(new StaticAirportCityResolver());
    private final AtomicLong sequence = new AtomicLong();

    @Test
    void aStayACancellationNamesByNumberWhileStillBookedIsAProblem() {
        apply(booked(), received(CONFIRMATION), confirmationRead(), confirmationLinked(), cancellationReceived(),
                cancellation("0X1234ABCD"));

        assertThat(cancelledByEmail())
                .containsExactly(new ScheduleProblem.CancelledByEmail(STAY, "Fairfield Westbrook", "Westbrook",
                        LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11), CANCELLATION,
                        HotelEmailSender.MARRIOTT, new ZonedTimestamp(NOW, PACIFIC), "0X1234ABCD"));
    }

    @Test
    void cancellingTheStayClearsIt() {
        apply(booked(), received(CONFIRMATION), confirmationRead(), confirmationLinked(), cancellationReceived(),
                cancellation("0X1234ABCD"), new HotelBookingCancelled(STAY, "by email"));

        assertThat(cancelledByEmail())
                .isEmpty();
    }

    @Test
    void dismissingTheEmailClearsIt() {
        apply(booked(), received(CONFIRMATION), confirmationRead(), confirmationLinked(), cancellationReceived(),
                cancellation("0X1234ABCD"), new BookingEmailDismissed(CANCELLATION, NOW));

        assertThat(cancelledByEmail())
                .as("Ted said the email is about no stay")
                .isEmpty();
    }

    @Test
    void aStayOnlySharingTheNightsIsNoProblem() {
        apply(booked(), cancellationReceived(), cancellation("0X1234ABCD"));

        assertThat(cancelledByEmail())
                .as("A guess is the Hotel Emails row's to offer (Ted, 2026-12-02)")
                .isEmpty();
    }

    @Test
    void itIsDroppedOnceTheStayIsOver() {
        apply(booked(), received(CONFIRMATION), confirmationRead(), confirmationLinked(), cancellationReceived(),
                cancellation("0X1234ABCD"));

        assertThat(projector.problems(Instant.parse("2026-12-11T12:01:00Z")))
                .as("Checkout morning has arrived even Anywhere on Earth")
                .noneMatch(ScheduleProblem.CancelledByEmail.class::isInstance);
        assertThat(projector.problems(Instant.parse("2026-12-11T11:59:00Z")))
                .as("Not yet at UTC-12")
                .anyMatch(ScheduleProblem.CancelledByEmail.class::isInstance);
    }

    private List<ScheduleProblem> cancelledByEmail() {
        return projector.problems().stream()
                .filter(ScheduleProblem.CancelledByEmail.class::isInstance)
                .toList();
    }

    private void apply(Event... events) {
        projector.handle(Stream.of(events).map(event -> new StoredEvent(sequence.incrementAndGet(),
                event.getClass(), UUID.randomUUID(), NOW, event, UUID.randomUUID())));
    }

    private static HotelBooked booked() {
        return new HotelBooked(STAY, "Fairfield Westbrook",
                new Address("400 West Example Boulevard", "Westbrook", "CA", "92001", "US", "Westbrook"),
                at(9, 15), at(11, 12), BookingIntent.FINAL, "", null);
    }

    /** The stay's confirmation email, whose number the stay carries once it is matched with it. */
    private static HotelConfirmationRead confirmationRead() {
        return new HotelConfirmationRead(CONFIRMATION, HotelEmailSender.MARRIOTT, "Fairfield", "",
                LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11), null, null, "0X1234ABCD", null, null);
    }

    private static Event confirmationLinked() {
        return new BookingEmailLinked(CONFIRMATION, STAY, NOW);
    }

    private static BookingEmailReceived cancellationReceived() {
        return received(CANCELLATION);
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
