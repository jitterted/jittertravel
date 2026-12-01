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
import dev.ted.jittertravel.domain.HotelChanged;
import dev.ted.jittertravel.domain.HotelConfirmation;
import dev.ted.jittertravel.domain.LinkBookingEmailCommand;
import dev.ted.jittertravel.domain.LinkBookingEmailContext;
import dev.ted.jittertravel.domain.ReceiveBookingEmailCommand;
import dev.ted.jittertravel.domain.ReceiveBookingEmailContext;
import dev.ted.jittertravel.infrastructure.StoredEvent;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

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
    private final List<HotelEmailHandler> handlers;

    public HotelEmails(CommandExecutor commandExecutor, BookingEmailSources sources,
                       List<HotelEmailHandler> handlers) {
        this.commandExecutor = commandExecutor;
        this.sources = sources;
        this.handlers = List.copyOf(handlers);
    }

    /**
     * Records a delivered email, read by the first handler that recognises it. An email none
     * recognises keeps its text in {@link BookingEmailSources}, for the prompt that writes its
     * handler. A second delivery of an email already received records nothing and keeps nothing.
     */
    public void receive(BookingEmailId bookingEmailId, InboundEmail delivered, String htmlBody, Instant receivedAt) {
        OriginalEmail original = delivered.original();
        HotelConfirmation confirmation = handlers.stream()
                .map(handler -> handler.read(original))
                .flatMap(Optional::stream)
                .findFirst()
                .orElse(null);
        EmailMessageId messageId = messageIdOf(original, bookingEmailId);
        ReceiveBookingEmailContext context = new ReceiveBookingEmailContext(alreadyReceived(messageId));
        ReceiveBookingEmailCommand command = new ReceiveBookingEmailCommand(bookingEmailId, messageId,
                original.senderName(), original.senderAddress(), original.subject(), receivedAt, confirmation);

        commandExecutor.execute(bookingEmailId.id(), command, context, command);

        // After the event, so a refused or failed write keeps no text that nothing lists.
        if (!context.alreadyReceived() && confirmation == null) {
            sources.keep(bookingEmailId, new BookingEmailSources.Source(receivedAt, delivered.textBody(), htmlBody));
        }
    }

    public void link(UUID commandId, BookingEmailId bookingEmailId, HotelBookingId hotelBookingId, Instant now) {
        LinkBookingEmailCommand command = new LinkBookingEmailCommand(bookingEmailId, hotelBookingId, now);
        LinkBookingEmailContext context = new LinkBookingEmailContext(
                emailWaiting(bookingEmailId), stayBooked(hotelBookingId));
        commandExecutor.execute(commandId, command, context, command);
        // A linked email has been accounted for, so its text has served its purpose (D13).
        sources.delete(bookingEmailId);
    }

    /** Deletes the stored text at once (D16): not destructive, since the email is still in Gmail. */
    public void dismiss(UUID commandId, BookingEmailId bookingEmailId, Instant now) {
        DismissBookingEmailCommand command = new DismissBookingEmailCommand(bookingEmailId, now);
        DismissBookingEmailContext context = new DismissBookingEmailContext(emailWaiting(bookingEmailId));
        commandExecutor.execute(commandId, command, context, command);
        sources.delete(bookingEmailId);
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
