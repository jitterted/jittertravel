package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.BookingEmailDismissed;
import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.BookingEmailLinked;
import dev.ted.jittertravel.domain.BookingEmailReceived;
import dev.ted.jittertravel.domain.DismissBookingEmailCommand;
import dev.ted.jittertravel.domain.DismissBookingEmailContext;
import dev.ted.jittertravel.domain.EmailMessageId;
import dev.ted.jittertravel.domain.HotelBooked;
import dev.ted.jittertravel.domain.HotelBookingCancelled;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.HotelCancellationRead;
import dev.ted.jittertravel.domain.HotelChanged;
import dev.ted.jittertravel.domain.HotelConfirmationRead;
import dev.ted.jittertravel.domain.HotelEmailReading;
import dev.ted.jittertravel.domain.LinkBookingEmailCommand;
import dev.ted.jittertravel.domain.LinkBookingEmailContext;
import dev.ted.jittertravel.domain.MatchCancellationEmailCommand;
import dev.ted.jittertravel.domain.MatchCancellationEmailContext;
import dev.ted.jittertravel.domain.ReadBookingEmailAgainCommand;
import dev.ted.jittertravel.domain.ReadBookingEmailAgainContext;
import dev.ted.jittertravel.domain.ReceiveBookingEmailCommand;
import dev.ted.jittertravel.domain.ReceiveBookingEmailContext;
import dev.ted.jittertravel.infrastructure.StoredEvent;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Forwarded hotel emails: receiving one, and accounting for it by linking it to a stay or
 * dismissing it ({@code docs/BookingEmailReconciliationPlan.md}, slice 1).
 * <p>
 * Every decision folds its facts from the event stream (R1, R3). Ids and times arrive from the
 * boundary; this service reads no clock and mints nothing.
 */
public class HotelEmails {

    private final CommandExecutor commandExecutor;
    private final BookingEmailSources sources;
    private final RecentDeliveries recentDeliveries;
    private final List<HotelEmailHandler> handlers;

    public HotelEmails(CommandExecutor commandExecutor, BookingEmailSources sources,
                       RecentDeliveries recentDeliveries, List<HotelEmailHandler> handlers) {
        this.commandExecutor = commandExecutor;
        this.sources = sources;
        this.recentDeliveries = recentDeliveries;
        this.handlers = List.copyOf(handlers);
    }

    /**
     * Records a delivered email, read by the first handler that recognises it. An email none
     * recognises keeps its text in {@link BookingEmailSources}, for the prompt that writes its
     * handler. A second delivery of an email already received records nothing and keeps nothing.
     */
    public void receive(BookingEmailId bookingEmailId, InboundEmail delivered, String htmlBody, Instant receivedAt) {
        OriginalEmail original = delivered.original();
        HotelEmailReading reading = read(original).orElse(null);
        EmailMessageId messageId = messageIdOf(original, bookingEmailId);
        ReceiveBookingEmailContext context = new ReceiveBookingEmailContext(alreadyReceived(messageId));
        ReceiveBookingEmailCommand command = new ReceiveBookingEmailCommand(bookingEmailId, messageId,
                original.senderName(), original.senderAddress(), original.subject(), receivedAt, reading);

        commandExecutor.execute(bookingEmailId.id(), command, context, command);

        // After the event, so a refused or failed write keeps no text that nothing lists.
        if (!context.alreadyReceived() && reading == null) {
            sources.keep(bookingEmailId, new BookingEmailSources.Source(receivedAt, delivered.textBody(), htmlBody));
        }
    }

    public void link(UUID commandId, BookingEmailId bookingEmailId, HotelBookingId hotelBookingId, Instant now) {
        LinkBookingEmailCommand command = new LinkBookingEmailCommand(bookingEmailId, hotelBookingId, now);
        LinkBookingEmailContext context = new LinkBookingEmailContext(
                emailWaiting(bookingEmailId), stayBooked(hotelBookingId));
        commandExecutor.execute(commandId, command, context, command);
        // A linked email has been accounted for, so its text has served its purpose (D13), and so
        // has its held delivery (Ted, 2026-12-02).
        forget(bookingEmailId);
    }

    /**
     * Matches a cancellation email with the stay it names (D8): by its confirmation number, or a stay
     * with exactly its nights that Ted confirmed. The stay may already be cancelled; cancelling a
     * still-booked one is {@code CancelHotel}'s, run first by the page that does both.
     */
    public void matchCancellation(UUID commandId, BookingEmailId bookingEmailId, HotelBookingId hotelBookingId,
                                  Instant now) {
        CancellationStays facts = new CancellationStays();
        commandExecutor.eventsForDecision().map(StoredEvent::payload).forEach(facts::apply);
        MatchCancellationEmailCommand command = new MatchCancellationEmailCommand(bookingEmailId, hotelBookingId, now);
        MatchCancellationEmailContext context = new MatchCancellationEmailContext(
                emailWaiting(bookingEmailId),
                facts.matchFor(bookingEmailId).map(match -> match.allows(hotelBookingId)).orElse(false));
        commandExecutor.execute(commandId, command, context, command);
        forget(bookingEmailId);
    }

    /**
     * Deletes the stored text and the held delivery at once (D16): not destructive, since the email
     * is still in Gmail.
     */
    public void dismiss(UUID commandId, BookingEmailId bookingEmailId, Instant now) {
        DismissBookingEmailCommand command = new DismissBookingEmailCommand(bookingEmailId, now);
        DismissBookingEmailContext context = new DismissBookingEmailContext(emailWaiting(bookingEmailId));
        commandExecutor.execute(commandId, command, context, command);
        forget(bookingEmailId);
    }

    /** Everything kept of an email that has been dealt with: its stored text and its held delivery. */
    private void forget(BookingEmailId bookingEmailId) {
        sources.delete(bookingEmailId);
        recentDeliveries.forget(bookingEmailId);
    }

    /** What clicking Read again came to. */
    public enum ReadAgain {
        /** A handler read it now, and that is recorded; its stored text is deleted. */
        RECOGNISED,
        /** Still no handler reads it; nothing is recorded and the text is kept. */
        STILL_NOT_RECOGNISED,
        /** Its text is no longer kept (a restore, or it was already read), so there is nothing to read. */
        TEXT_GONE
    }

    /**
     * Reads a waiting email's stored text again with today's handlers (slice 2: Read again), for an
     * email that arrived before the handler that reads it existed. Recognised, it gains the reading
     * receiving it would have recorded, and its text goes, as a recognised email's never stays.
     * Still not recognised, nothing is recorded.
     * <p>
     * Ted's click, never automatic at boot: that would write to the log during startup.
     */
    public ReadAgain readAgain(UUID commandId, BookingEmailId bookingEmailId) {
        Optional<BookingEmailSources.Source> source = sources.find(bookingEmailId);
        Optional<BookingEmailReceived> received = received(bookingEmailId);
        if (source.isEmpty() || received.isEmpty()) {
            return ReadAgain.TEXT_GONE;
        }
        Optional<HotelEmailReading> reading = read(storedOriginal(received.get(), source.get()));
        if (reading.isEmpty()) {
            return ReadAgain.STILL_NOT_RECOGNISED;
        }
        ReadBookingEmailAgainCommand command = new ReadBookingEmailAgainCommand(bookingEmailId, reading.get());
        ReadBookingEmailAgainContext context = new ReadBookingEmailAgainContext(
                emailWaiting(bookingEmailId), alreadyRead(bookingEmailId));
        commandExecutor.execute(commandId, command, context, command);
        sources.delete(bookingEmailId);
        return ReadAgain.RECOGNISED;
    }

    /**
     * The email as the handlers saw it on arrival, rebuilt from what was kept: the sender, subject
     * and {@code Message-ID} recorded on {@link BookingEmailReceived}, which already describe the
     * original, and the delivered text. A hand forward's text still holds its forwarded block, so
     * {@link InboundEmail#original()} finds the hotel inside it exactly as it did then; with no
     * reply headers it falls back to the id given here, which is the original's.
     */
    private static OriginalEmail storedOriginal(BookingEmailReceived received, BookingEmailSources.Source source) {
        return new InboundEmail(received.messageId().value(), "", "", received.senderName(),
                received.senderAddress(), received.subject(), source.textBody()).original();
    }

    private Optional<HotelEmailReading> read(OriginalEmail original) {
        return handlers.stream()
                .<HotelEmailReading>flatMap(handler -> handler.read(original).stream())
                .findFirst();
    }

    /** The stored text of an email no handler recognised, while it waits. */
    public Optional<BookingEmailSources.Source> source(BookingEmailId bookingEmailId) {
        return sources.find(bookingEmailId);
    }

    /**
     * An email with no {@code Message-ID} at all is still received; it is named by its own id, so
     * it can never be mistaken for another and dedupes against nothing.
     */
    private static EmailMessageId messageIdOf(OriginalEmail original, BookingEmailId bookingEmailId) {
        return original.messageId().isBlank()
                ? new EmailMessageId("<no-message-id-" + bookingEmailId.id() + ">")
                : new EmailMessageId(original.messageId());
    }

    private boolean alreadyReceived(EmailMessageId messageId) {
        return commandExecutor.eventsForDecision()
                .map(StoredEvent::payload)
                .anyMatch(event -> event instanceof BookingEmailReceived received
                                   && received.messageId().equals(messageId));
    }

    private boolean emailWaiting(BookingEmailId wanted) {
        return commandExecutor.eventsForDecision()
                .map(StoredEvent::payload)
                .reduce(false, (waiting, event) -> switch (event) {
                    case BookingEmailReceived e when e.bookingEmailId().equals(wanted) -> true;
                    case BookingEmailLinked e when e.bookingEmailId().equals(wanted) -> false;
                    case BookingEmailDismissed e when e.bookingEmailId().equals(wanted) -> false;
                    default -> waiting;
                }, (first, second) -> second);
    }

    private Optional<BookingEmailReceived> received(BookingEmailId wanted) {
        return commandExecutor.eventsForDecision()
                .map(StoredEvent::payload)
                .flatMap(event -> event instanceof BookingEmailReceived received
                                  && received.bookingEmailId().equals(wanted)
                        ? Stream.of(received) : Stream.empty())
                .findFirst();
    }

    private boolean alreadyRead(BookingEmailId wanted) {
        return commandExecutor.eventsForDecision()
                .map(StoredEvent::payload)
                .anyMatch(event -> switch (event) {
                    case HotelConfirmationRead read -> read.bookingEmailId().equals(wanted);
                    case HotelCancellationRead read -> read.bookingEmailId().equals(wanted);
                    default -> false;
                });
    }

    private boolean stayBooked(HotelBookingId wanted) {
        return commandExecutor.eventsForDecision()
                .map(StoredEvent::payload)
                .reduce(false, (booked, event) -> switch (event) {
                    case HotelBooked e when e.hotelBookingId().equals(wanted) -> true;
                    case HotelChanged e when e.hotelBookingId().equals(wanted) -> true;
                    case HotelBookingCancelled e when e.hotelBookingId().equals(wanted) -> false;
                    default -> booked;
                }, (first, second) -> second);
    }
}
