package dev.ted.jittertravel.application;

import dev.ted.jittertravel.application.RemindOfHotelEmails.Outcome;
import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.BookingEmailReceived;
import dev.ted.jittertravel.domain.EmailMessageId;
import dev.ted.jittertravel.domain.Event;
import dev.ted.jittertravel.domain.UnhandledBookingEmailReminderSent;
import dev.ted.jittertravel.infrastructure.BrevoEmailClient;
import dev.ted.jittertravel.infrastructure.DuplicateCommandException;
import dev.ted.jittertravel.infrastructure.EmailNotSent;
import dev.ted.jittertravel.infrastructure.EmailMessage;
import dev.ted.jittertravel.infrastructure.UnhandledBookingEmailReminderMessages;
import dev.ted.jittertravel.infrastructure.StoredEvent;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The shell around {@link UnhandledBookingEmailReminderDecider}: that it reads the decider's inputs, carries out
 * a send under the day's command id, records it, and turns each failure into its {@link Outcome}.
 * When the reminder is due and what it lists are the decider's, and tested there.
 * <p>
 * Two hand-written spies, no mocking library: an executor that records the command it was given
 * and the events the action returned, and a Brevo client with a real configuration that records
 * what it was asked to send. Either can be told to fail.
 */
class RemindOfHotelEmailsTest {

    private static final ZoneId PACIFIC = ZoneId.of("America/Los_Angeles");
    private static final LocalDate DEC_3 = LocalDate.of(2026, 12, 3);
    private static final Instant EIGHT_THIRTY = pacific(3, 8, 30);
    private static final BookingEmailId YESTERDAYS = BookingEmailId.of(UUID.fromString("11111111-1111-1111-1111-111111111111"));
    private static final BookingEmailId OLDER = BookingEmailId.of(UUID.fromString("22222222-2222-2222-2222-222222222222"));

    private final SpyCommandExecutor executor = new SpyCommandExecutor();
    private final HotelEmailsProjector hotelEmails = new HotelEmailsProjector();

    @Test
    void aSwitchedOffReminderWritesNothing() {
        received(YESTERDAYS, pacific(2, 10, 0));

        assertThat(service(false, new SpyBrevo("key", "ted@example.com")).remind(1, EIGHT_THIRTY))
                .isEqualTo(Outcome.NOT_ENABLED);
        assertThat(executor.commands)
                .isEmpty();
    }

    @Test
    void withNoKeyOrNoAddressForTedItWritesNothing() {
        received(YESTERDAYS, pacific(2, 10, 0));

        assertThat(service(true, new SpyBrevo("", "ted@example.com")).remind(1, EIGHT_THIRTY))
                .as("No key")
                .isEqualTo(Outcome.NOT_CONFIGURED);
        assertThat(service(true, new SpyBrevo("key", "")).remind(1, EIGHT_THIRTY))
                .as("No address for Ted")
                .isEqualTo(Outcome.NOT_CONFIGURED);
        assertThat(executor.commands)
                .isEmpty();
    }

    @Test
    void aDueReminderIsSentToTedUnderTheDaysIdAndRecorded() {
        received(YESTERDAYS, pacific(2, 10, 0));
        received(OLDER, pacific(1, 9, 0));
        SpyBrevo brevo = new SpyBrevo("key", "ted@example.com");

        assertThat(service(true, brevo).remind(1, EIGHT_THIRTY))
                .isEqualTo(Outcome.SENT);
        assertThat(executor.commands)
                .containsExactly(new Written(RemindOfHotelEmails.commandIdFor(DEC_3, 1),
                        new SendUnhandledBookingEmailReminderCommand(DEC_3, 1, List.of(OLDER, YESTERDAYS), EIGHT_THIRTY)));
        assertThat(brevo.addresses)
                .containsExactly("ted@example.com");
        assertThat(brevo.messages)
                .extracting(EmailMessage::subject)
                .containsExactly("(JitterTravel) 2 hotel emails waiting to be handled");
        assertThat(executor.appended)
                .containsExactly(new UnhandledBookingEmailReminderSent(DEC_3, List.of(OLDER, YESTERDAYS), EIGHT_THIRTY));
    }

    @Test
    void aLaterAttemptIsWrittenUnderAnIdOfItsOwn() {
        received(YESTERDAYS, pacific(2, 10, 0));

        service(true, new SpyBrevo("key", "ted@example.com")).remind(2, EIGHT_THIRTY);

        assertThat(executor.commands)
                .containsExactly(new Written(RemindOfHotelEmails.commandIdFor(DEC_3, 2),
                        new SendUnhandledBookingEmailReminderCommand(DEC_3, 2, List.of(YESTERDAYS), EIGHT_THIRTY)));
    }

    @Test
    void notYetDueWritesNothing() {
        received(YESTERDAYS, pacific(2, 10, 0));

        assertThat(service(true, new SpyBrevo("key", "ted@example.com")).remind(1, pacific(3, 8, 29)))
                .isEqualTo(Outcome.NOT_YET);
        assertThat(executor.commands)
                .isEmpty();
    }

    @Test
    void todaysReminderInTheLogWritesNothing() {
        received(YESTERDAYS, pacific(2, 10, 0));
        executor.history.add(new UnhandledBookingEmailReminderSent(DEC_3, List.of(YESTERDAYS), EIGHT_THIRTY));

        assertThat(service(true, new SpyBrevo("key", "ted@example.com")).remind(1, pacific(3, 9, 30)))
                .isEqualTo(Outcome.ALREADY_SENT);
        assertThat(executor.commands)
                .isEmpty();
    }

    @Test
    void nothingWaitingFromBeforeTodayWritesNothing() {
        received(YESTERDAYS, pacific(3, 1, 0));

        assertThat(service(true, new SpyBrevo("key", "ted@example.com")).remind(1, EIGHT_THIRTY))
                .isEqualTo(Outcome.NOTHING_WAITING);
        assertThat(executor.commands)
                .isEmpty();
    }

    @Test
    void aSendThatFailsIsReportedAsItsOutcomeAndRecordsNothing() {
        received(YESTERDAYS, pacific(2, 10, 0));
        SpyBrevo brevo = new SpyBrevo("key", "ted@example.com");
        brevo.failsWith(new EmailNotSent(true, new IllegalStateException("503 Service Unavailable")));

        assertThat(service(true, brevo).remind(1, EIGHT_THIRTY))
                .isEqualTo(Outcome.NOT_DELIVERED);
        assertThat(executor.appended)
                .isEmpty();
    }

    @Test
    void aClaimedIdSendsNothing() {
        received(YESTERDAYS, pacific(2, 10, 0));
        SpyBrevo brevo = new SpyBrevo("key", "ted@example.com");
        executor.refusesWith(new DuplicateCommandException(RemindOfHotelEmails.commandIdFor(DEC_3, 1), null));

        assertThat(service(true, brevo).remind(1, EIGHT_THIRTY))
                .isEqualTo(Outcome.CLAIMED);
        assertThat(brevo.addresses)
                .isEmpty();
    }

    @Test
    void aFailureThatIsNoOutcomeIsThrownForTheCallerToLog() {
        received(YESTERDAYS, pacific(2, 10, 0));
        SpyBrevo brevo = new SpyBrevo("key", "ted@example.com");
        brevo.failsWith(new IllegalStateException("a bug"));

        assertThatThrownBy(() -> service(true, brevo).remind(1, EIGHT_THIRTY))
                .hasMessage("a bug");
    }

    @Test
    void eachFailureMeansItsOwnOutcome() {
        IllegalStateException cause = new IllegalStateException("cause");

        assertThat(Outcome.after(new DuplicateCommandException(UUID.randomUUID(), cause)))
                .isEqualTo(Outcome.CLAIMED);
        assertThat(Outcome.after(new EmailNotSent(false, cause)))
                .as("Refused for good")
                .isEqualTo(Outcome.REFUSED);
        assertThat(Outcome.after(new EmailNotSent(true, cause)))
                .as("Worth another try")
                .isEqualTo(Outcome.NOT_DELIVERED);
        assertThat(Outcome.after(new ExternalActionOutcomeUnknown("Read timed out", cause)))
                .isEqualTo(Outcome.UNCONFIRMED);
        assertThat(Outcome.after(new ReadOnlyModeException("read-only")))
                .isEqualTo(Outcome.NOT_WRITTEN);
        assertThatThrownBy(() -> Outcome.after(cause))
                .isSameAs(cause);
    }

    @Test
    void eachAttemptHasAnIdOfItsOwnDerivedFromTheDay() {
        assertThat(RemindOfHotelEmails.commandIdFor(DEC_3, 1))
                .isEqualTo(UUID.nameUUIDFromBytes("hotel-email-reminder:2026-12-03".getBytes()));
        assertThat(RemindOfHotelEmails.commandIdFor(DEC_3, 2))
                .isEqualTo(UUID.nameUUIDFromBytes("hotel-email-reminder:2026-12-03:2".getBytes()));
    }

    private RemindOfHotelEmails service(boolean enabled, SpyBrevo brevo) {
        return new RemindOfHotelEmails(executor, brevo, hotelEmails, new UnhandledBookingEmailReminderMessages("", PACIFIC),
                new UnhandledBookingEmailReminderDecider(PACIFIC), enabled);
    }

    private void received(BookingEmailId id, Instant at) {
        Event event = new BookingEmailReceived(id, new EmailMessageId("<" + id.id() + "@hotel.example>"),
                "IHG", "", "Your reservation", at);
        executor.history.add(event);
        hotelEmails.handle(Stream.of(stored(event)));
    }

    private static StoredEvent stored(Event event) {
        return new StoredEvent(1, event.getClass(), UUID.randomUUID(), EIGHT_THIRTY, event, UUID.randomUUID());
    }

    private static Instant pacific(int decemberDay, int hour, int minute) {
        return LocalDateTime.of(2026, 12, decemberDay, hour, minute).atZone(PACIFIC).toInstant();
    }

    private record Written(UUID commandId, Object command) {
    }

    /**
     * Holds the history it is given, records each command written and the events its action
     * returned, and runs the action as the real one does. Told to refuse, it throws before the action.
     */
    private static final class SpyCommandExecutor extends CommandExecutor {
        final List<Event> history = new ArrayList<>();
        final List<Written> commands = new ArrayList<>();
        final List<Event> appended = new ArrayList<>();
        private RuntimeException refusal;

        SpyCommandExecutor() {
            super(null, null);
        }

        void refusesWith(RuntimeException refusal) {
            this.refusal = refusal;
        }

        @Override
        public Stream<StoredEvent> eventsForDecision() {
            return history.stream().map(RemindOfHotelEmailsTest::stored);
        }

        @Override
        public void executeExternalAction(UUID commandId, Object commandRecord, ExternalAction action) {
            if (refusal != null) {
                throw refusal;
            }
            commands.add(new Written(commandId, commandRecord));
            appended.addAll(action.perform().toList());
        }
    }

    /** A real client's configuration, recording what it is asked to send instead of sending it. */
    private static final class SpyBrevo extends BrevoEmailClient {
        final List<String> addresses = new ArrayList<>();
        final List<EmailMessage> messages = new ArrayList<>();
        private RuntimeException failure;

        SpyBrevo(String apiKey, String replyTo) {
            super(RestClient.builder(), apiKey, "", replyTo);
        }

        void failsWith(RuntimeException failure) {
            this.failure = failure;
        }

        @Override
        public void sendTo(String address, EmailMessage message) {
            if (failure != null) {
                throw failure;
            }
            addresses.add(address);
            messages.add(message);
        }
    }
}
