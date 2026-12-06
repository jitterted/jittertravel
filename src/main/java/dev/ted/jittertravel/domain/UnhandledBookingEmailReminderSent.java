package dev.ted.jittertravel.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * The morning reminder about hotel emails still waiting went to Ted
 * ({@code docs/BookingEmailReconciliationPlan.md}, O9 and slice 3).
 * <p>
 * Recorded <strong>after</strong> Brevo accepted the email, so its presence means it went out; a
 * send that was refused, or whose outcome is unknown, leaves a command row and no event. That is
 * what lets a restart after 8:30 see that today's reminder is done.
 * <p>
 * {@code day} is the day it was the reminder for, in the home zone, which is the one its command id
 * is derived from; {@code bookingEmailIds} are the emails it listed, oldest first. No recipient and
 * no prose, as {@link FamilyNotified} carries neither: the address is configuration, and every
 * event goes into every backup. {@code sentAt} is captured at the boundary (R11).
 */
public record UnhandledBookingEmailReminderSent(
        LocalDate day,
        List<BookingEmailId> bookingEmailIds,
        Instant sentAt
) implements Event {
    public UnhandledBookingEmailReminderSent {
        if (day == null || bookingEmailIds == null || bookingEmailIds.isEmpty() || sentAt == null) {
            throw new IllegalArgumentException("A reminder needs its day, the emails it listed and a time");
        }
        bookingEmailIds = List.copyOf(bookingEmailIds);
    }
}
