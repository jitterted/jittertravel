package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.HotelEmailView;
import dev.ted.jittertravel.application.ScheduleProblem;
import dev.ted.jittertravel.application.StayChoice;
import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.HotelCancellationRead;
import dev.ted.jittertravel.domain.HotelConfirmationRead;
import dev.ted.jittertravel.domain.HotelEmailSender;
import dev.ted.jittertravel.domain.ZonedTimestamp;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

/** Hotel emails as the read model hands them to the web layer. Stand-in hotels and places. */
final class HotelEmailFixtures {

    static final BookingEmailId IHG_EMAIL = BookingEmailId.of(UUID.fromString("11111111-1111-1111-1111-111111111111"));
    static final BookingEmailId UNKNOWN_EMAIL = BookingEmailId.of(UUID.fromString("22222222-2222-2222-2222-222222222222"));
    static final HotelBookingId STAY = HotelBookingId.of(UUID.fromString("33333333-3333-3333-3333-333333333333"));
    static final Instant RECEIVED = Instant.parse("2026-12-01T19:55:00Z");

    private HotelEmailFixtures() {
    }

    static HotelEmailView ihgWaiting() {
        return new HotelEmailView(IHG_EMAIL, "Holiday Inn Hotels & Resorts", "HolidayInn@tx.ihg.com",
                "Your reservation at Holiday Inn Lindenfeld - Bayside is confirmed.", RECEIVED,
                new HotelConfirmationRead(IHG_EMAIL, HotelEmailSender.IHG, "Holiday Inn Lindenfeld - Bayside",
                        "1200 Harbor View Road, Lindenfeld, CA 92000 United States",
                        LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11),
                        LocalTime.of(15, 0), LocalTime.of(11, 0), "61234567",
                        LocalDateTime.of(2026, 12, 3, 18, 0)),
                new HotelEmailView.Waiting());
    }

    static HotelEmailView unknownWaiting() {
        return new HotelEmailView(UNKNOWN_EMAIL, "Strandhotel Möwe", "booking@strandhotel-moewe.example",
                "Your Booking at Strandhotel Möwe from 3 Mar 2027 - 6 Mar 2027", RECEIVED, null,
                new HotelEmailView.Waiting());
    }

    static final BookingEmailId CANCELLATION_EMAIL = BookingEmailId.of(UUID.fromString("44444444-4444-4444-4444-444444444444"));

    static HotelEmailView marriottCancellationWaiting() {
        return new HotelEmailView(CANCELLATION_EMAIL, "Fairfield Inn By Marriott Reservations",
                "reservations@res-marriott.com",
                "Reservation Cancellation #0C5678WXYZ for Fairfield by Marriott Inn & Suites Westbrook", RECEIVED,
                null,
                new HotelCancellationRead(CANCELLATION_EMAIL, HotelEmailSender.MARRIOTT,
                        "Fairfield by Marriott Inn & Suites Westbrook", "0X1234ABCD", "0C5678WXYZ",
                        LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11)),
                new HotelEmailView.Waiting());
    }

    static StayChoice westbrook() {
        return new StayChoice(STAY, "Fairfield Westbrook", "Westbrook", "US",
                LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11),
                Instant.parse("2026-12-11T20:00:00Z"), false);
    }

    /** The Marriott cancellation above, naming the Westbrook stay by number while it is still booked (D8). */
    static ScheduleProblem.CancelledByEmail westbrookCancelledByEmail() {
        return new ScheduleProblem.CancelledByEmail(STAY, "Fairfield Westbrook", "Westbrook",
                LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11), CANCELLATION_EMAIL, HotelEmailSender.MARRIOTT,
                new ZonedTimestamp(RECEIVED, ZoneId.of("America/Los_Angeles")), "0X1234ABCD");
    }

    /** D7: a waiting confirmation, Fairfield Westbrook Dec 9–11, arriving Dec 1 Pacific. */
    static ScheduleProblem.EmailWaiting westbrookConfirmationWaiting() {
        return new ScheduleProblem.EmailWaiting(IHG_EMAIL, new ZonedTimestamp(RECEIVED, ZoneId.of("America/Los_Angeles")),
                new ScheduleProblem.EmailWaiting.Confirmation(HotelEmailSender.MARRIOTT, "Fairfield Westbrook",
                        LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11)));
    }

    /** D7: a waiting cancellation naming {@code names}, Fairfield Westbrook Dec 9–11. */
    static ScheduleProblem.EmailWaiting westbrookCancellationWaiting(ScheduleProblem.EmailWaiting.NamedStay names) {
        return new ScheduleProblem.EmailWaiting(CANCELLATION_EMAIL,
                new ZonedTimestamp(RECEIVED, ZoneId.of("America/Los_Angeles")),
                new ScheduleProblem.EmailWaiting.Cancellation(HotelEmailSender.MARRIOTT, "Fairfield Westbrook",
                        LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11), names));
    }

    /** D7: a waiting email no handler read. */
    static ScheduleProblem.EmailWaiting unrecognizedWaiting() {
        return new ScheduleProblem.EmailWaiting(UNKNOWN_EMAIL, new ZonedTimestamp(RECEIVED, ZoneId.of("America/Los_Angeles")),
                new ScheduleProblem.EmailWaiting.NotRecognized("Your reservation has been cancelled", "IHG",
                        "HolidayInn@tx.ihg.com"));
    }

    static HotelEmailView ihgLinked() {
        HotelEmailView waiting = ihgWaiting();
        return new HotelEmailView(waiting.bookingEmailId(), waiting.senderName(), waiting.senderAddress(),
                waiting.subject(), waiting.receivedAt(), waiting.confirmation(),
                new HotelEmailView.Linked(Optional.of(westbrook()), Instant.parse("2026-12-01T20:10:00Z")));
    }

    static HotelEmailView unknownDismissed() {
        HotelEmailView waiting = unknownWaiting();
        return new HotelEmailView(waiting.bookingEmailId(), waiting.senderName(), waiting.senderAddress(),
                waiting.subject(), waiting.receivedAt(), null,
                new HotelEmailView.Dismissed(Instant.parse("2026-12-01T20:12:00Z")));
    }
}
