package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.HotelEmailReminderSent;
import dev.ted.jittertravel.infrastructure.BrevoEmailClient;
import dev.ted.jittertravel.infrastructure.DuplicateCommandException;
import dev.ted.jittertravel.infrastructure.EmailNotSent;
import dev.ted.jittertravel.infrastructure.FamilyMessage;
import dev.ted.jittertravel.infrastructure.HotelEmailReminderMessages;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * The morning reminder to Ted about hotel emails still waiting ({@code docs/BookingEmailReconciliationPlan.md},
 * O9 and slice 3). Asked on every tick; it decides whether one is due, sends it, and says what
 * happened, and the caller — {@code HotelEmailReminderActuator} — keeps the day's retry state.
 * <p>
 * <strong>Due</strong> means at or after 8:30 in the home zone and today's not yet sent. Catch-up
 * after a late start and skipping a missed day once midnight passes both fall out of that rule.
 * Whether today's went out is folded from the event stream (R1), so a restart after 8:30 sees it.
 * <p>
 * <strong>What it lists</strong> is every email still waiting that arrived before today in the home
 * zone, oldest first — the Hotel Emails list, not the Schedule Problems one, which leaves out a
 * cancellation D8 reports and an email whose checkout has passed. Read from
 * {@link HotelEmailsProjector}, a synchronous read model, so it is never behind the log.
 * <p>
 * <strong>At most once a day.</strong> The command id is a name-based UUID of the day
 * ({@code hotel-email-reminder:2026-12-03}, then {@code …:2026-12-03:2} for a second attempt), so
 * the write-ahead row is the claim, held by the database's primary key across the two instances a
 * deploy runs side by side. A collision is {@link Outcome#CLAIMED}: someone has it, stop.
 * <p>
 * Three things happen before a command exists and write nothing, as in {@link NotifyFamily}: the
 * switch, the means to send, and there being nothing to say.
 */
public class RemindOfHotelEmails {

    /** When the reminder is due each day, in the home zone (Ted, 2026-12-03). */
    public static final LocalTime SEND_AT = LocalTime.of(8, 30);

    /** What happened on one tick, so the caller can keep the day's state and count. */
    public enum Outcome {
        NOT_ENABLED, NOT_CONFIGURED,
        /** Before 8:30 in the home zone. */
        NOT_YET,
        /** Today's went out, by this instance or another. */
        ALREADY_SENT,
        /** Nothing that arrived before today is waiting. */
        NOTHING_WAITING,
        SENT,
        /** Brevo refused it for good: park for the day. */
        REFUSED,
        /** Certainly not delivered, and worth another attempt. */
        NOT_DELIVERED,
        /** The request went out and no answer came back: park, never retry. */
        UNCONFIRMED,
        /** The command id is already in the log: another attempt has it. Stop for the day. */
        CLAIMED,
        /** Nothing was written — read-only mode, or the database could not be reached — so try again. */
        NOT_WRITTEN
    }

    private final CommandExecutor commandExecutor;
    private final BrevoEmailClient brevo;
    private final HotelEmailsProjector hotelEmails;
    private final HotelEmailReminderMessages messages;
    private final ZoneId homeZone;
    private final boolean enabled;

    public RemindOfHotelEmails(CommandExecutor commandExecutor, BrevoEmailClient brevo,
                               HotelEmailsProjector hotelEmails, HotelEmailReminderMessages messages,
                               ZoneId homeZone, boolean enabled) {
        this.commandExecutor = commandExecutor;
        this.brevo = brevo;
        this.hotelEmails = hotelEmails;
        this.messages = messages;
        this.homeZone = homeZone;
        this.enabled = enabled;
    }

    /** The day {@code now} falls on in the home zone: the day a reminder sent now is for. */
    public LocalDate dayOf(Instant now) {
        return now.atZone(homeZone).toLocalDate();
    }

    /** @param attempt 1 for the day's first, then 2 and 3, each under an id of its own */
    public Outcome remind(int attempt, Instant now) {
        if (!enabled) {
            return Outcome.NOT_ENABLED;
        }
        String address = brevo.replyTo();
        if (!brevo.hasKey() || address.isBlank()) {
            return Outcome.NOT_CONFIGURED;
        }
        ZonedDateTime local = now.atZone(homeZone);
        if (local.toLocalTime().isBefore(SEND_AT)) {
            return Outcome.NOT_YET;
        }
        LocalDate today = local.toLocalDate();
        if (sentFor(today)) {
            return Outcome.ALREADY_SENT;
        }
        List<HotelEmailView> waiting = waitingFromBefore(today);
        if (waiting.isEmpty()) {
            return Outcome.NOTHING_WAITING;
        }
        return send(commandIdFor(today, attempt), today, attempt, waiting, address, now);
    }

    /**
     * {@code hotel-email-reminder:2026-12-03} for the first attempt, {@code …:2026-12-03:2} after.
     * Name-based, so every instance derives the same id for the same attempt.
     */
    public static UUID commandIdFor(LocalDate day, int attempt) {
        String name = "hotel-email-reminder:" + day + (attempt > 1 ? ":" + attempt : "");
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
    }

    private Outcome send(UUID commandId, LocalDate today, int attempt, List<HotelEmailView> waiting, String address,
                         Instant now) {
        List<BookingEmailId> listed = waiting.stream().map(HotelEmailView::bookingEmailId).toList();
        FamilyMessage message = messages.reminder(waiting);
        try {
            commandExecutor.executeExternalAction(commandId,
                    new SendHotelEmailReminderCommand(today, attempt, listed, now), () -> {
                        brevo.sendTo(address, message);
                        return Stream.of(new HotelEmailReminderSent(today, listed, now));
                    });
            return Outcome.SENT;
        } catch (DuplicateCommandException claimed) {
            return Outcome.CLAIMED;
        } catch (EmailNotSent notSent) {
            return notSent.worthRetrying() ? Outcome.NOT_DELIVERED : Outcome.REFUSED;
        } catch (ExternalActionOutcomeUnknown unknown) {
            return Outcome.UNCONFIRMED;
        } catch (ReadOnlyModeException readOnly) {
            return Outcome.NOT_WRITTEN;
        }
    }

    private boolean sentFor(LocalDate day) {
        return commandExecutor.eventsForDecision()
                .anyMatch(stored -> stored.payload() instanceof HotelEmailReminderSent sent && sent.day().equals(day));
    }

    private List<HotelEmailView> waitingFromBefore(LocalDate today) {
        return hotelEmails.waiting().stream()
                .filter(email -> email.receivedAt().atZone(homeZone).toLocalDate().isBefore(today))
                .sorted(Comparator.comparing(HotelEmailView::receivedAt))
                .toList();
    }
}
