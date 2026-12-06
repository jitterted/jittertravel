package dev.ted.jittertravel.application;

import dev.ted.jittertravel.application.UnhandledBookingEmailReminderDecider.Decision;
import dev.ted.jittertravel.application.UnhandledBookingEmailReminderDecider.Send;
import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.UnhandledBookingEmailReminderSent;
import dev.ted.jittertravel.infrastructure.BrevoEmailClient;
import dev.ted.jittertravel.infrastructure.DuplicateCommandException;
import dev.ted.jittertravel.infrastructure.EmailNotSent;
import dev.ted.jittertravel.infrastructure.EmailMessage;
import dev.ted.jittertravel.infrastructure.UnhandledBookingEmailReminderMessages;
import dev.ted.jittertravel.infrastructure.StoredEvent;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * The morning reminder to Ted about hotel emails still waiting ({@code docs/BookingEmailReconciliationPlan.md},
 * O9 and slice 3). Asked on every tick, it reads what {@link UnhandledBookingEmailReminderDecider} needs, carries
 * out a {@link UnhandledBookingEmailReminderDecider.Send}, and says what happened; the caller —
 * {@code UnhandledBookingEmailReminderActuator} — keeps the day's retry state.
 * <p>
 * This is the shell around the decider: every rule about <em>when</em> and <em>what</em> is there,
 * and is tested there with plain values. Whether today's went out is read from the event stream
 * (R1), so a restart after 8:30 sees it; the waiting emails come from {@link HotelEmailsProjector},
 * a synchronous read model, so they are never behind the log.
 * <p>
 * <strong>At most once a day.</strong> The command id is a name-based UUID of the day
 * ({@code hotel-email-reminder:2026-12-03}, then {@code …:2026-12-03:2} for a second attempt), so
 * the write-ahead row is the claim, held by the database's primary key across the two instances a
 * deploy runs side by side. A collision is {@link Outcome#CLAIMED}: someone has it, stop.
 * <p>
 * Two things are checked before anything is read, and write nothing, as in {@link NotifyFamily}:
 * the switch, and the means to send.
 */
public class RemindOfHotelEmails {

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
        NOT_WRITTEN;

        /**
         * What a failed send means. A failure that is none of these is not an outcome but a fault,
         * and is thrown again for the caller to log.
         */
        public static Outcome after(RuntimeException failure) {
            return switch (failure) {
                case DuplicateCommandException _ -> CLAIMED;
                case EmailNotSent notSent -> notSent.worthRetrying() ? NOT_DELIVERED : REFUSED;
                case ExternalActionOutcomeUnknown _ -> UNCONFIRMED;
                case ReadOnlyModeException _ -> NOT_WRITTEN;
                default -> throw failure;
            };
        }
    }

    private final CommandExecutor commandExecutor;
    private final BrevoEmailClient brevo;
    private final HotelEmailsProjector hotelEmails;
    private final UnhandledBookingEmailReminderMessages messages;
    private final UnhandledBookingEmailReminderDecider decider;
    private final boolean enabled;

    public RemindOfHotelEmails(CommandExecutor commandExecutor, BrevoEmailClient brevo,
                               HotelEmailsProjector hotelEmails, UnhandledBookingEmailReminderMessages messages,
                               UnhandledBookingEmailReminderDecider decider, boolean enabled) {
        this.commandExecutor = commandExecutor;
        this.brevo = brevo;
        this.hotelEmails = hotelEmails;
        this.messages = messages;
        this.decider = decider;
        this.enabled = enabled;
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
        Decision decision = decider.decide(now,
                commandExecutor.eventsForDecision().map(StoredEvent::payload),
                hotelEmails.waiting());
        return switch (decision) {
            case UnhandledBookingEmailReminderDecider.NotYet _ -> Outcome.NOT_YET;
            case UnhandledBookingEmailReminderDecider.AlreadySent _ -> Outcome.ALREADY_SENT;
            case UnhandledBookingEmailReminderDecider.NothingWaiting _ -> Outcome.NOTHING_WAITING;
            case Send send -> send(send, attempt, address, now);
        };
    }

    /**
     * {@code hotel-email-reminder:2026-12-03} for the first attempt, {@code …:2026-12-03:2} after.
     * Name-based, so every instance derives the same id for the same attempt.
     */
    public static UUID commandIdFor(LocalDate day, int attempt) {
        String name = "hotel-email-reminder:" + day + (attempt > 1 ? ":" + attempt : "");
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
    }

    private Outcome send(Send send, int attempt, String address, Instant now) {
        List<BookingEmailId> listed = send.emails().stream().map(HotelEmailView::bookingEmailId).toList();
        EmailMessage message = messages.reminder(send.emails());
        try {
            commandExecutor.executeExternalAction(commandIdFor(send.day(), attempt),
                    new SendUnhandledBookingEmailReminderCommand(send.day(), attempt, listed, now), () -> {
                        brevo.sendTo(address, message);
                        return Stream.of(new UnhandledBookingEmailReminderSent(send.day(), listed, now));
                    });
            return Outcome.SENT;
        } catch (RuntimeException failure) {
            return Outcome.after(failure);
        }
    }
}
