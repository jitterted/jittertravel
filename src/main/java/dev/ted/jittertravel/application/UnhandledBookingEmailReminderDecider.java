package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.Event;
import dev.ted.jittertravel.domain.UnhandledBookingEmailReminderSent;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Whether the morning reminder is due, and what it lists ({@code docs/BookingEmailReconciliationPlan.md},
 * O9 and slice 3). Pure: it is handed the time, the history and the waiting emails, and answers with a
 * {@link Decision}; {@link RemindOfHotelEmails} reads those inputs and carries out a {@link Decision.Send}.
 * <p>
 * <strong>Due</strong> means at or after 8:30 in the home zone and today's not yet sent. Catch-up
 * after a late start and skipping a missed day once midnight passes both fall out of that rule.
 * <p>
 * <strong>What it lists</strong> is every waiting email that arrived before today in the home zone,
 * oldest first — the Hotel Emails list, not the Schedule Problems one, which leaves out a
 * cancellation D8 reports and an email whose checkout has passed.
 */
public class UnhandledBookingEmailReminderDecider {

    /** When the reminder is due each day, in the home zone (Ted, 2026-12-03). */
    public static final LocalTime SEND_AT = LocalTime.of(8, 30);

    /** What one tick should do. */
    public sealed interface Decision {
    }

    /** Before 8:30 in the home zone. */
    public record NotYet() implements Decision {
    }

    /** Today's is in the history, sent by this instance or another. */
    public record AlreadySent() implements Decision {
    }

    /** Nothing that arrived before today is waiting. */
    public record NothingWaiting() implements Decision {
    }

    /** Send {@code day}'s reminder listing {@code emails}, oldest first. */
    public record Send(LocalDate day, List<HotelEmailView> emails) implements Decision {
        public Send {
            emails = List.copyOf(emails);
        }
    }

    private final ZoneId homeZone;

    public UnhandledBookingEmailReminderDecider(ZoneId homeZone) {
        this.homeZone = homeZone;
    }

    /** The day {@code now} falls on in the home zone: the day a reminder sent now is for. */
    public LocalDate dayOf(Instant now) {
        return now.atZone(homeZone).toLocalDate();
    }

    /**
     * @param history every event so far, to find whether today's reminder went out
     * @param waiting the emails still waiting, in any order and from any day
     */
    public Decision decide(Instant now, Stream<Event> history, List<HotelEmailView> waiting) {
        ZonedDateTime local = now.atZone(homeZone);
        if (local.toLocalTime().isBefore(SEND_AT)) {
            return new NotYet();
        }
        LocalDate today = local.toLocalDate();
        if (history.anyMatch(event -> event instanceof UnhandledBookingEmailReminderSent sent && sent.day().equals(today))) {
            return new AlreadySent();
        }
        List<HotelEmailView> listed = waiting.stream()
                .filter(email -> dayOf(email.receivedAt()).isBefore(today))
                .sorted(Comparator.comparing(HotelEmailView::receivedAt))
                .toList();
        if (listed.isEmpty()) {
            return new NothingWaiting();
        }
        return new Send(today, listed);
    }
}
