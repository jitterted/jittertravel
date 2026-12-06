package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.BookingEmailId;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * The intent written ahead to {@code command_log} before the morning reminder is sent: the day it
 * is for, which attempt this is, and the emails it lists. No recipient and no prose, as
 * {@link NotifyFamilyCommand} has neither, so a {@code FAILED_SEND} or {@code SEND_UNCONFIRMED} row
 * still says which reminder it was. Its id, not its payload, is what makes it once a day.
 */
public record SendUnhandledBookingEmailReminderCommand(LocalDate day, int attempt, List<BookingEmailId> bookingEmailIds,
                                                       Instant requestedAt) {
}
