package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.BookingEmailAlreadyRead;
import dev.ted.jittertravel.domain.BookingEmailDismissed;
import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.BookingEmailLinked;
import dev.ted.jittertravel.domain.BookingEmailNotWaiting;
import dev.ted.jittertravel.domain.BookingEmailReceived;
import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.DecisionContext;
import dev.ted.jittertravel.domain.DomainCommand;
import dev.ted.jittertravel.domain.EmailMessageId;
import dev.ted.jittertravel.domain.Event;
import dev.ted.jittertravel.domain.HotelBooked;
import dev.ted.jittertravel.domain.HotelBookingCancelled;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.HotelBookingNotFound;
import dev.ted.jittertravel.domain.HotelChanged;
import dev.ted.jittertravel.domain.NotThisCancellationsStay;
import dev.ted.jittertravel.domain.HotelCancellationRead;
import dev.ted.jittertravel.domain.HotelConfirmation;
import dev.ted.jittertravel.domain.HotelConfirmationRead;
import dev.ted.jittertravel.domain.HotelEmailSender;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import dev.ted.jittertravel.infrastructure.StoredEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HotelEmailsTest {

    private static final Instant NOW = Instant.parse("2026-12-01T20:00:00Z");
    private static final BookingEmailId FIRST = BookingEmailId.of(UUID.fromString("11111111-1111-1111-1111-111111111111"));
    private static final BookingEmailId SECOND = BookingEmailId.of(UUID.fromString("22222222-2222-2222-2222-222222222222"));
    private static final HotelBookingId STAY = HotelBookingId.of(UUID.fromString("33333333-3333-3333-3333-333333333333"));

    private final SpyCommandExecutor commandExecutor = new SpyCommandExecutor();
    private final SourcesSpy sources = new SourcesSpy();
    private final RecentDeliveries deliveries = new RecentDeliveries();
    private final HotelEmails hotelEmails = new HotelEmails(commandExecutor, sources, deliveries,
            List.of(new IhgConfirmationHandler(), new MarriottConfirmationHandler(),
                    new MarriottCancellationHandler()));

    @Test
    void aRecognisedEmailIsReadAndItsTextIsNotKept() {
        hotelEmails.receive(FIRST, BookingEmailSamples.ihgHandForward(), "<html/>", NOW);

        assertThat(commandExecutor.emitted)
                .as("Received under the original's Message-ID, then read")
                .hasSize(2)
                .first()
                .isEqualTo(new BookingEmailReceived(FIRST, new EmailMessageId("<original-ihg@atl1s11mta0704.xt.local>"),
                        "Holiday Inn Hotels & Resorts", "HolidayInn@tx.ihg.com",
                        "Your reservation at Holiday Inn Lindenfeld - Bayside is confirmed. #61234567 - 9 Dec 2026",
                        NOW));
        assertThat(commandExecutor.emitted.get(1))
                .as("What the IHG handler read")
                .isInstanceOf(HotelConfirmationRead.class);
        assertThat(sources.kept)
                .as("A recognised email's body is read once and discarded (D6)")
                .isEmpty();
    }

    @Test
    void aCancellationIsReadAsOneAndItsTextIsNotKept() {
        hotelEmails.receive(FIRST, BookingEmailSamples.marriottCancellationFilterForward(), "<html/>", NOW);

        assertThat(commandExecutor.emitted)
                .as("Received, then read as a cancellation")
                .containsExactly(
                        new BookingEmailReceived(FIRST, new EmailMessageId("<original-cancellation@res-marriott.com>"),
                                "Fairfield Inn By Marriott Reservations", "reservations@res-marriott.com",
                                "Reservation Cancellation #0C5678WXYZ for Fairfield by Marriott Inn & Suites Westbrook",
                                NOW),
                        new HotelCancellationRead(FIRST, HotelEmailSender.MARRIOTT,
                                "Fairfield by Marriott Inn & Suites Westbrook", "0X1234ABCD", "0C5678WXYZ",
                                LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11)));
        assertThat(sources.kept)
                .as("Recognised, so its body is not kept")
                .isEmpty();
    }

    @Test
    void anUnrecognisedEmailKeepsItsTextForThePrompt() {
        InboundEmail strange = new InboundEmail("<s@strandhotel.example>", "", "", "Strandhotel",
                "booking@strandhotel.example", "Your Booking at Strandhotel", "Arrival 3 Mar 2027");

        hotelEmails.receive(FIRST, strange, "<p>Arrival</p>", NOW);

        assertThat(commandExecutor.emitted)
                .as("Received and nothing read")
                .containsExactly(new BookingEmailReceived(FIRST, new EmailMessageId("<s@strandhotel.example>"),
                        "Strandhotel", "booking@strandhotel.example", "Your Booking at Strandhotel", NOW));
        assertThat(sources.kept)
                .as("Kept outside the event log until it is accounted for (D13)")
                .containsExactly(Map.entry(FIRST,
                        new BookingEmailSources.Source(NOW, "Arrival 3 Mar 2027", "<p>Arrival</p>")));
        assertThat(hotelEmails.source(FIRST))
                .as("And handed back for the prompt")
                .hasValue(new BookingEmailSources.Source(NOW, "Arrival 3 Mar 2027", "<p>Arrival</p>"));
    }

    @Test
    void theSameEmailDeliveredTwiceIsRecordedOnce() {
        InboundEmail strange = new InboundEmail("<s@strandhotel.example>", "", "", "Strandhotel",
                "booking@strandhotel.example", "Your Booking at Strandhotel", "Arrival 3 Mar 2027");

        hotelEmails.receive(FIRST, strange, "", NOW);
        hotelEmails.receive(SECOND, strange, "", NOW.plusSeconds(60));

        assertThat(commandExecutor.emitted)
                .as("The retry records nothing")
                .hasSize(1);
        assertThat(sources.kept)
                .as("And keeps nothing")
                .containsOnlyKeys(FIRST);
    }

    @Test
    void anotherEmailAlreadyInTheLogIsNotADuplicate() {
        receiveUnrecognised(FIRST);

        receiveUnrecognised(SECOND);

        assertThat(commandExecutor.emitted)
                .as("Two emails, two arrivals: only the same original Message-ID is a repeat")
                .hasSize(2);
    }

    @Test
    void linkingAWaitingEmailToABookedStayDeletesItsTextAndForgetsItsDelivery() {
        receiveUnrecognised(FIRST);
        deliveries.keep(FIRST, "{}");
        deliveries.keep(SECOND, "{}");
        commandExecutor.emitted.add(hotelBooked(STAY));

        hotelEmails.link(UUID.randomUUID(), FIRST, STAY, NOW);

        assertThat(commandExecutor.emitted)
                .as("Linked")
                .last()
                .isEqualTo(new BookingEmailLinked(FIRST, STAY, NOW));
        assertThat(sources.kept)
                .as("Accounted for, so the text has served its purpose")
                .isEmpty();
        assertThat(deliveries.held())
                .as("And so has its delivery; another email's stays")
                .containsExactly(SECOND);
    }

    @Test
    void aCancelledStayIsNotLinked() {
        receiveUnrecognised(FIRST);
        deliveries.keep(FIRST, "{}");
        commandExecutor.emitted.add(hotelBooked(STAY));
        commandExecutor.emitted.add(new HotelBookingCancelled(STAY, "plans changed"));

        assertThatThrownBy(() -> hotelEmails.link(UUID.randomUUID(), FIRST, STAY, NOW))
                .as("The stay was cancelled in another tab")
                .isInstanceOf(HotelBookingNotFound.class);
        assertThat(sources.kept)
                .as("A refused link keeps the text")
                .containsOnlyKeys(FIRST);
        assertThat(deliveries.held())
                .as("And the delivery")
                .containsExactly(FIRST);
    }

    private static final HotelBookingId OTHER_STAY = HotelBookingId.of(UUID.fromString("55555555-5555-5555-5555-555555555555"));

    private void cancellationRead(BookingEmailId id, String confirmationNumber) {
        receiveUnrecognised(id);
        commandExecutor.emitted.add(new HotelCancellationRead(id, HotelEmailSender.MARRIOTT,
                "Fairfield by Marriott Inn & Suites Westbrook", confirmationNumber, "0C5678WXYZ",
                LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11)));
    }

    @Test
    void aCancellationIsMatchedWithAStayAlreadyCancelledAndForgotten() {
        commandExecutor.emitted.add(hotelBooked(STAY));
        commandExecutor.emitted.add(new HotelBookingCancelled(STAY, "plans changed"));
        cancellationRead(FIRST, "0X1234ABCD");
        deliveries.keep(FIRST, "{}");

        hotelEmails.matchCancellation(UUID.randomUUID(), FIRST, STAY, NOW);

        assertThat(commandExecutor.emitted)
                .as("Matched by its nights, cancelled or not")
                .last()
                .isEqualTo(new BookingEmailLinked(FIRST, STAY, NOW));
        assertThat(sources.kept)
                .isEmpty();
        assertThat(deliveries.held())
                .isEmpty();
    }

    @Test
    void aCancellationIsMatchedByTheNumberAConfirmationCarriedToTheStay() {
        commandExecutor.emitted.add(hotelBooked(STAY));
        commandExecutor.emitted.add(new HotelChanged(STAY, "Fairfield Westbrook",
                new Address("400 West Example Boulevard", "Westbrook", "CA", "92001", "US", "Westbrook"),
                ZonedTimestamp.fromLocal(LocalDateTime.of(2027, 1, 5, 15, 0), ZoneId.of("America/Los_Angeles")),
                ZonedTimestamp.fromLocal(LocalDateTime.of(2027, 1, 7, 12, 0), ZoneId.of("America/Los_Angeles")),
                BookingIntent.FINAL, "", null));
        commandExecutor.emitted.add(new HotelConfirmationRead(SECOND, HotelEmailSender.MARRIOTT,
                "Fairfield", "", LocalDate.of(2027, 1, 5), LocalDate.of(2027, 1, 7), null, null,
                "0X1234ABCD", null, null));
        commandExecutor.emitted.add(new BookingEmailLinked(SECOND, STAY, NOW));
        cancellationRead(FIRST, "0X1234ABCD");

        hotelEmails.matchCancellation(UUID.randomUUID(), FIRST, STAY, NOW);

        assertThat(commandExecutor.emitted)
                .as("Its nights moved, but it carries the number")
                .last()
                .isEqualTo(new BookingEmailLinked(FIRST, STAY, NOW));
    }

    @Test
    void aCancellationIsNotMatchedWithAStayItDoesNotNameAndKeepsItsDelivery() {
        commandExecutor.emitted.add(hotelBooked(STAY));
        cancellationRead(FIRST, "0X1234ABCD");
        deliveries.keep(FIRST, "{}");

        assertThatThrownBy(() -> hotelEmails.matchCancellation(UUID.randomUUID(), FIRST, OTHER_STAY, NOW))
                .isInstanceOf(NotThisCancellationsStay.class);
        assertThat(deliveries.held())
                .containsExactly(FIRST);
    }

    @Test
    void anEmailThatIsNotACancellationIsNotMatchedAsOne() {
        commandExecutor.emitted.add(hotelBooked(STAY));
        receiveUnrecognised(FIRST);

        assertThatThrownBy(() -> hotelEmails.matchCancellation(UUID.randomUUID(), FIRST, STAY, NOW))
                .isInstanceOf(NotThisCancellationsStay.class);
    }

    @Test
    void aCancellationAlreadyMatchedIsNotMatchedAgain() {
        commandExecutor.emitted.add(hotelBooked(STAY));
        cancellationRead(FIRST, "0X1234ABCD");
        hotelEmails.matchCancellation(UUID.randomUUID(), FIRST, STAY, NOW);

        assertThatThrownBy(() -> hotelEmails.matchCancellation(UUID.randomUUID(), FIRST, STAY, NOW))
                .isInstanceOf(BookingEmailNotWaiting.class);
    }

    @Test
    void aDismissedEmailIsNotLinked() {
        receiveUnrecognised(FIRST);
        commandExecutor.emitted.add(hotelBooked(STAY));
        hotelEmails.dismiss(UUID.randomUUID(), FIRST, NOW);

        assertThatThrownBy(() -> hotelEmails.link(UUID.randomUUID(), FIRST, STAY, NOW))
                .as("Already accounted for")
                .isInstanceOf(BookingEmailNotWaiting.class);
    }

    @Test
    void dismissingDeletesTheTextAndForgetsTheDeliveryAtOnce() {
        receiveUnrecognised(FIRST);
        deliveries.keep(FIRST, "{}");

        hotelEmails.dismiss(UUID.randomUUID(), FIRST, NOW);

        assertThat(commandExecutor.emitted)
                .as("Dismissed")
                .last()
                .isEqualTo(new BookingEmailDismissed(FIRST, NOW));
        assertThat(sources.kept)
                .as("D16: deleted at once")
                .isEmpty();
        assertThat(deliveries.held())
                .as("Dealt with, so no longer downloadable")
                .isEmpty();
    }

    @Test
    void anEmailReadAgainButStillWaitingKeepsItsDelivery() {
        beforeMarriottHandlers().receive(FIRST, BookingEmailSamples.marriottCancellationFilterForward(), "", NOW);
        deliveries.keep(FIRST, "{}");

        hotelEmails.readAgain(UUID.randomUUID(), FIRST);

        assertThat(deliveries.held())
                .as("Recognised now, but not yet matched or dismissed")
                .containsExactly(FIRST);
    }

    @Test
    void anEmailNeverReceivedIsNotDismissed() {
        assertThatThrownBy(() -> hotelEmails.dismiss(UUID.randomUUID(), FIRST, NOW))
                .as("Nothing to dismiss")
                .isInstanceOf(BookingEmailNotWaiting.class);
    }

    /** The service as it was before Marriott's handlers existed, sharing the same log and store. */
    private HotelEmails beforeMarriottHandlers() {
        return new HotelEmails(commandExecutor, sources, deliveries, List.of(new IhgConfirmationHandler()));
    }

    @Test
    void aCancellationThatArrivedBeforeItsHandlerIsReadAgainAndItsTextGoes() {
        beforeMarriottHandlers().receive(FIRST, BookingEmailSamples.marriottCancellationFilterForward(), "<html/>", NOW);

        assertThat(hotelEmails.readAgain(UUID.randomUUID(), FIRST))
                .isEqualTo(HotelEmails.ReadAgain.RECOGNISED);
        assertThat(commandExecutor.emitted)
                .as("Received on arrival; read now, exactly as it would have been then")
                .hasSize(2)
                .last()
                .isEqualTo(new HotelCancellationRead(FIRST, HotelEmailSender.MARRIOTT,
                        "Fairfield by Marriott Inn & Suites Westbrook", "0X1234ABCD", "0C5678WXYZ",
                        LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11)));
        assertThat(sources.kept)
                .as("Recognised now, so its text goes, as a recognised email's never stays")
                .isEmpty();
    }

    @Test
    void aHandForwardIsReadAgainFromInsideItsForwardedBlock() {
        beforeMarriottHandlers().receive(FIRST, BookingEmailSamples.marriottHandForward(), "", NOW);

        assertThat(hotelEmails.readAgain(UUID.randomUUID(), FIRST))
                .isEqualTo(HotelEmails.ReadAgain.RECOGNISED);
        assertThat(commandExecutor.emitted.getLast())
                .as("The hotel, found in the forwarded block of the kept text, not Ted as the sender")
                .isInstanceOf(HotelConfirmationRead.class);
        HotelConfirmationRead read = (HotelConfirmationRead) commandExecutor.emitted.getLast();
        assertThat(read.sender())
                .isEqualTo(HotelEmailSender.MARRIOTT);
        assertThat(read.confirmationNumber())
                .as("The same reading the handler gives the delivery itself")
                .isEqualTo(new MarriottConfirmationHandler()
                        .read(BookingEmailSamples.marriottHandForward().original())
                        .map(HotelConfirmation::confirmationNumber)
                        .orElse("not read"));
    }

    @Test
    void anEmailStillNotRecognisedRecordsNothingAndKeepsItsText() {
        receiveUnrecognised(FIRST);

        assertThat(hotelEmails.readAgain(UUID.randomUUID(), FIRST))
                .isEqualTo(HotelEmails.ReadAgain.STILL_NOT_RECOGNISED);
        assertThat(commandExecutor.emitted)
                .as("Only its arrival")
                .hasSize(1);
        assertThat(sources.kept)
                .as("Still waiting for its handler, so the prompt still needs it")
                .containsOnlyKeys(FIRST);
    }

    @Test
    void withItsTextGoneThereIsNothingToReadAgain() {
        beforeMarriottHandlers().receive(FIRST, BookingEmailSamples.marriottCancellationFilterForward(), "", NOW);
        sources.delete(FIRST);

        assertThat(hotelEmails.readAgain(UUID.randomUUID(), FIRST))
                .as("A restore loses the store; Ted forwards it again")
                .isEqualTo(HotelEmails.ReadAgain.TEXT_GONE);
        assertThat(commandExecutor.emitted)
                .hasSize(1);
    }

    @Test
    void anEmailNeverReceivedHasNothingToReadAgain() {
        sources.keep(FIRST, new BookingEmailSources.Source(NOW, "text", ""));

        assertThat(hotelEmails.readAgain(UUID.randomUUID(), FIRST))
                .isEqualTo(HotelEmails.ReadAgain.TEXT_GONE);
        assertThat(commandExecutor.emitted)
                .isEmpty();
    }

    @Test
    void anEmailAccountedForIsNotReadAgainEvenWithItsTextStillThere() {
        beforeMarriottHandlers().receive(FIRST, BookingEmailSamples.marriottCancellationFilterForward(), "", NOW);
        BookingEmailSources.Source text = sources.kept.get(FIRST);
        hotelEmails.dismiss(UUID.randomUUID(), FIRST, NOW);
        sources.keep(FIRST, text);

        assertThatThrownBy(() -> hotelEmails.readAgain(UUID.randomUUID(), FIRST))
                .as("Dismissed in another tab")
                .isInstanceOf(BookingEmailNotWaiting.class);
    }

    @Test
    void anEmailAlreadyReadIsNotReadTwice() {
        beforeMarriottHandlers().receive(FIRST, BookingEmailSamples.marriottCancellationFilterForward(), "", NOW);
        BookingEmailSources.Source text = sources.kept.get(FIRST);
        hotelEmails.readAgain(UUID.randomUUID(), FIRST);
        sources.keep(FIRST, text);

        assertThatThrownBy(() -> hotelEmails.readAgain(UUID.randomUUID(), FIRST))
                .as("A second click from a page left open")
                .isInstanceOf(BookingEmailAlreadyRead.class);
    }

    private void receiveUnrecognised(BookingEmailId id) {
        hotelEmails.receive(id, new InboundEmail("<" + id.id() + "@strandhotel.example>", "", "", "Strandhotel",
                "booking@strandhotel.example", "Your Booking at Strandhotel", "Arrival 3 Mar 2027"), "", NOW);
    }

    private static HotelBooked hotelBooked(HotelBookingId id) {
        ZoneId zone = ZoneId.of("America/Los_Angeles");
        return new HotelBooked(id, "Fairfield Westbrook",
                new Address("400 West Example Boulevard", "Westbrook", "CA", "92001", "US", "Westbrook"),
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 12, 9, 15, 0), zone),
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 12, 11, 12, 0), zone),
                BookingIntent.FINAL, "", null);
    }

    /** Records what each command emitted, and replays it as the stream the next decision folds. */
    private static final class SpyCommandExecutor extends CommandExecutor {
        private final List<Event> emitted = new ArrayList<>();

        SpyCommandExecutor() {
            super(null, null);
        }

        @Override
        public Stream<StoredEvent> eventsForDecision() {
            List<StoredEvent> stored = new ArrayList<>();
            for (int i = 0; i < emitted.size(); i++) {
                stored.add(new StoredEvent(i + 1, emitted.get(i).getClass(), UUID.randomUUID(),
                        NOW, emitted.get(i), UUID.randomUUID()));
            }
            return stored.stream();
        }

        @Override
        public <C extends DecisionContext> void execute(UUID commandId, Object request, C context,
                                                        DomainCommand<C> command) {
            emitted.addAll(command.execute(context).toList());
        }
    }

    /** Records what is kept and deleted, for the tests to inspect. */
    private static final class SourcesSpy implements BookingEmailSources {
        private final Map<BookingEmailId, Source> kept = new HashMap<>();

        @Override
        public void keep(BookingEmailId bookingEmailId, Source source) {
            kept.put(bookingEmailId, source);
        }

        @Override
        public Optional<Source> find(BookingEmailId bookingEmailId) {
            return Optional.ofNullable(kept.get(bookingEmailId));
        }

        @Override
        public void delete(BookingEmailId bookingEmailId) {
            kept.remove(bookingEmailId);
        }
    }
}
