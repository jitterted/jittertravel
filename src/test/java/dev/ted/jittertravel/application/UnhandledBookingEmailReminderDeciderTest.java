package dev.ted.jittertravel.application;

import dev.ted.jittertravel.application.UnhandledBookingEmailReminderDecider.AlreadySent;
import dev.ted.jittertravel.application.UnhandledBookingEmailReminderDecider.NotYet;
import dev.ted.jittertravel.application.UnhandledBookingEmailReminderDecider.NothingWaiting;
import dev.ted.jittertravel.application.UnhandledBookingEmailReminderDecider.Send;
import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.Event;
import dev.ted.jittertravel.domain.UnhandledBookingEmailReminderSent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * When the morning reminder is due and what it lists ({@code docs/BookingEmailReconciliationPlan.md},
 * O9): plain values in, a decision out. Times are written in the home zone, Pacific, where the rule
 * is stated; where UTC would answer differently, the assertion says so.
 */
class UnhandledBookingEmailReminderDeciderTest {

    private static final ZoneId PACIFIC = ZoneId.of("America/Los_Angeles");
    private static final LocalDate DEC_3 = LocalDate.of(2026, 12, 3);

    private final UnhandledBookingEmailReminderDecider decider = new UnhandledBookingEmailReminderDecider(PACIFIC);

    @Test
    void itIsDueFrom830InTheHomeZone() {
        List<HotelEmailView> waiting = List.of(waiting(1, pacific(2, 10, 0)));

        assertThat(decider.decide(pacific(3, 8, 29, 59), noHistory(), waiting))
                .as("8:29:59 am Pacific, though 4:29 pm in UTC")
                .isEqualTo(new NotYet());
        assertThat(decider.decide(pacific(3, 8, 30, 0), noHistory(), waiting))
                .as("8:30:00 am Pacific")
                .isEqualTo(new Send(DEC_3, waiting));
    }

    @Test
    void itListsEveryEmailFromBeforeTodayOldestFirst() {
        HotelEmailView yesterdays = waiting(1, pacific(2, 10, 0));
        HotelEmailView older = waiting(2, pacific(1, 9, 0));
        HotelEmailView todays = waiting(3, pacific(3, 1, 0));

        assertThat(decider.decide(pacific(3, 8, 30), noHistory(), List.of(yesterdays, older, todays)))
                .as("1 am today is not listed")
                .isEqualTo(new Send(DEC_3, List.of(older, yesterdays)));
    }

    @Test
    void beforeTodayIsByTheHomeZonesCalendarNotUtcs() {
        HotelEmailView lateLastNight = waiting(1, pacific(2, 23, 30));

        assertThat(decider.decide(pacific(3, 8, 30), noHistory(), List.of(lateLastNight)))
                .as("11:30 pm Dec 2 Pacific is yesterday, though it is Dec 3 in UTC")
                .isEqualTo(new Send(DEC_3, List.of(lateLastNight)));
    }

    @Test
    void anEmailFromAfterMidnightInTheHomeZoneWaitsForTomorrow() {
        assertThat(decider.decide(pacific(3, 8, 30), noHistory(), List.of(waiting(1, pacific(3, 0, 30)))))
                .as("12:30 am Dec 3 Pacific arrived today, though it is Dec 3 in UTC too")
                .isEqualTo(new NothingWaiting());
    }

    @Test
    void withNothingWaitingThereIsNothingToSend() {
        assertThat(decider.decide(pacific(3, 8, 30), noHistory(), List.of()))
                .isEqualTo(new NothingWaiting());
    }

    @Test
    void aLateStartCatchesUpTheSameDay() {
        HotelEmailView yesterdays = waiting(1, pacific(2, 10, 0));

        assertThat(decider.decide(pacific(3, 23, 59), noHistory(), List.of(yesterdays)))
                .as("11:59 pm Dec 3 Pacific, which is Dec 4 in UTC")
                .isEqualTo(new Send(DEC_3, List.of(yesterdays)));
    }

    @Test
    void aDayWhoseReminderIsInTheHistoryIsDone() {
        HotelEmailView yesterdays = waiting(1, pacific(2, 10, 0));
        Stream<Event> history = Stream.of(
                new UnhandledBookingEmailReminderSent(DEC_3, List.of(yesterdays.bookingEmailId()), pacific(3, 8, 30)));

        assertThat(decider.decide(pacific(3, 9, 30), history, List.of(yesterdays)))
                .isEqualTo(new AlreadySent());
    }

    @Test
    void yesterdaysReminderDoesNotStopTodays() {
        HotelEmailView yesterdays = waiting(1, pacific(2, 10, 0));
        Stream<Event> history = Stream.of(
                new UnhandledBookingEmailReminderSent(DEC_3.minusDays(1), List.of(yesterdays.bookingEmailId()), pacific(2, 8, 30)));

        assertThat(decider.decide(pacific(3, 8, 30), history, List.of(yesterdays)))
                .isEqualTo(new Send(DEC_3, List.of(yesterdays)));
    }

    @Test
    void theDayIsTheHomeZonesDay() {
        assertThat(decider.dayOf(pacific(3, 23, 59)))
                .as("Dec 4 in UTC")
                .isEqualTo(DEC_3);
    }

    private static Stream<Event> noHistory() {
        return Stream.empty();
    }

    private static HotelEmailView waiting(int id, Instant receivedAt) {
        BookingEmailId bookingEmailId = BookingEmailId.of(UUID.fromString("00000000-0000-0000-0000-00000000000" + id));
        return new HotelEmailView(bookingEmailId, "IHG", "", "Your reservation", receivedAt, null,
                new HotelEmailView.Waiting());
    }

    private static Instant pacific(int decemberDay, int hour, int minute) {
        return pacific(decemberDay, hour, minute, 0);
    }

    private static Instant pacific(int decemberDay, int hour, int minute, int second) {
        return LocalDateTime.of(2026, 12, decemberDay, hour, minute, second).atZone(PACIFIC).toInstant();
    }
}
