package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.BookingEmailReceived;
import dev.ted.jittertravel.domain.EmailMessageId;
import dev.ted.jittertravel.domain.Event;
import dev.ted.jittertravel.domain.HotelEmailReminderSent;
import dev.ted.jittertravel.infrastructure.BrevoEmailClient;
import dev.ted.jittertravel.infrastructure.DuplicateCommandException;
import dev.ted.jittertravel.infrastructure.EmailNotSent;
import dev.ted.jittertravel.infrastructure.EventStore;
import dev.ted.jittertravel.infrastructure.FamilyMessage;
import dev.ted.jittertravel.infrastructure.HotelEmailReminderMessages;
import dev.ted.jittertravel.infrastructure.PostgresPersister;
import dev.ted.jittertravel.infrastructure.StoredEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.client.RestClientResponseException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * When the morning reminder is due, what it lists, and what each way of not sending it means
 * ({@code docs/BookingEmailReconciliationPlan.md}, O9). The executor is the real one over a mocked
 * persister and store, so the write-ahead order is the real order; the Brevo client is a stub for its
 * configuration and its failures, and a spy for what was sent.
 */
@ExtendWith(MockitoExtension.class)
class RemindOfHotelEmailsTest {

    private static final ZoneId PACIFIC = ZoneId.of("America/Los_Angeles");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);
    /** 8:30 am Pacific on Dec 3. */
    private static final Instant EIGHT_THIRTY = Instant.parse("2026-12-03T16:30:00Z");
    private static final BookingEmailId YESTERDAYS = BookingEmailId.of(UUID.fromString("11111111-1111-1111-1111-111111111111"));
    private static final BookingEmailId OLDER = BookingEmailId.of(UUID.fromString("22222222-2222-2222-2222-222222222222"));
    private static final BookingEmailId TODAYS = BookingEmailId.of(UUID.fromString("33333333-3333-3333-3333-333333333333"));

    @Mock PostgresPersister persister;
    @Mock EventStore eventStore;
    @Mock BrevoEmailClient brevo;

    private final HotelEmailsProjector hotelEmails = new HotelEmailsProjector();
    private final List<Event> history = new ArrayList<>();

    private RemindOfHotelEmails service(boolean enabled) {
        return new RemindOfHotelEmails(new CommandExecutor(persister, eventStore), brevo, hotelEmails,
                new HotelEmailReminderMessages("", PACIFIC), PACIFIC, enabled);
    }

    private void configured() {
        given(brevo.hasKey()).willReturn(true);
        given(brevo.replyTo()).willReturn("ted@example.com");
    }

    private void received(BookingEmailId id, String at) {
        Event event = new BookingEmailReceived(id, new EmailMessageId("<" + id.id() + "@hotel.example>"),
                "IHG", "", "Your reservation", Instant.parse(at));
        history.add(event);
        hotelEmails.handle(Stream.of(stored(event)));
    }

    private void storeHoldsTheHistory() {
        given(eventStore.findAll()).willAnswer(_ -> history.stream().map(RemindOfHotelEmailsTest::stored));
    }

    private static StoredEvent stored(Event event) {
        return new StoredEvent(1, event.getClass(), UUID.randomUUID(), EIGHT_THIRTY, event, UUID.randomUUID());
    }

    @Test
    void aSwitchedOffReminderWritesNothing() {
        assertThat(service(false).remind(1, EIGHT_THIRTY))
                .isEqualTo(RemindOfHotelEmails.Outcome.NOT_ENABLED);
        verify(persister, never()).saveCommand(any(), any());
    }

    @Test
    void withNoKeyOrNoAddressForTedItWritesNothing() {
        given(brevo.replyTo()).willReturn("ted@example.com");
        given(brevo.hasKey()).willReturn(false);

        assertThat(service(true).remind(1, EIGHT_THIRTY))
                .isEqualTo(RemindOfHotelEmails.Outcome.NOT_CONFIGURED);

        given(brevo.hasKey()).willReturn(true);
        given(brevo.replyTo()).willReturn("");

        assertThat(service(true).remind(1, EIGHT_THIRTY))
                .isEqualTo(RemindOfHotelEmails.Outcome.NOT_CONFIGURED);
        verify(persister, never()).saveCommand(any(), any());
    }

    @Test
    void itIsNotDueBefore830InTheHomeZone() {
        configured();
        received(YESTERDAYS, "2026-12-02T18:00:00Z");

        assertThat(service(true).remind(1, EIGHT_THIRTY.minusSeconds(1)))
                .as("8:29:59 am Pacific, though 4:29 pm in UTC")
                .isEqualTo(RemindOfHotelEmails.Outcome.NOT_YET);
        verify(persister, never()).saveCommand(any(), any());
    }

    @Test
    void at830ItListsEveryEmailFromBeforeTodayOldestFirstThenRecordsTheSend() {
        configured();
        received(YESTERDAYS, "2026-12-02T18:00:00Z");
        received(OLDER, "2026-11-30T18:00:00Z");
        received(TODAYS, "2026-12-03T09:00:00Z");
        storeHoldsTheHistory();

        RemindOfHotelEmails.Outcome outcome = service(true).remind(1, EIGHT_THIRTY);

        assertThat(outcome)
                .isEqualTo(RemindOfHotelEmails.Outcome.SENT);
        InOrder inOrder = inOrder(persister, brevo, eventStore);
        inOrder.verify(persister).saveCommand(RemindOfHotelEmails.commandIdFor(TODAY, 1),
                new SendHotelEmailReminderCommand(TODAY, 1, List.of(OLDER, YESTERDAYS), EIGHT_THIRTY));
        ArgumentCaptor<FamilyMessage> sent = ArgumentCaptor.forClass(FamilyMessage.class);
        inOrder.verify(brevo).sendTo(eq("ted@example.com"), sent.capture());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Stream<? extends Event>> appended = ArgumentCaptor.forClass(Stream.class);
        inOrder.verify(eventStore).append(appended.capture(), eq(RemindOfHotelEmails.commandIdFor(TODAY, 1)));
        List<Event> recorded = List.copyOf(appended.getValue().toList());
        assertThat(recorded)
                .as("The send recorded once Brevo accepted it, naming the day and the emails listed")
                .containsExactly(new HotelEmailReminderSent(TODAY, List.of(OLDER, YESTERDAYS), EIGHT_THIRTY));
        assertThat(sent.getValue().subject())
                .as("1 a.m. Dec 3 Pacific arrived today, so it is not listed")
                .isEqualTo("(JitterTravel) 2 hotel emails waiting to be handled");
        assertThat(sent.getValue().textContent())
                .as("Oldest first")
                .contains("\nNov 30: ")
                .containsSubsequence("Nov 30: ", "Dec 2: ");
    }

    @Test
    void beforeTodayIsByTheHomeZonesCalendarNotUtcs() {
        configured();
        received(YESTERDAYS, "2026-12-03T07:30:00Z");
        storeHoldsTheHistory();

        assertThat(service(true).remind(1, EIGHT_THIRTY))
                .as("11:30 pm Dec 2 Pacific is yesterday, though it is Dec 3 in UTC")
                .isEqualTo(RemindOfHotelEmails.Outcome.SENT);
    }

    @Test
    void anEmailThatArrivedAfterMidnightInTheHomeZoneWaitsForTomorrow() {
        configured();
        received(TODAYS, "2026-12-03T08:30:00Z");
        storeHoldsTheHistory();

        assertThat(service(true).remind(1, EIGHT_THIRTY))
                .as("0:30 am Dec 3 Pacific arrived today")
                .isEqualTo(RemindOfHotelEmails.Outcome.NOTHING_WAITING);
        verify(persister, never()).saveCommand(any(), any());
    }

    @Test
    void aLateStartCatchesUpTheSameDay() {
        configured();
        received(YESTERDAYS, "2026-12-02T18:00:00Z");
        storeHoldsTheHistory();

        assertThat(service(true).remind(1, Instant.parse("2026-12-04T07:59:00Z")))
                .as("11:59 pm Dec 3 Pacific")
                .isEqualTo(RemindOfHotelEmails.Outcome.SENT);
        verify(persister).saveCommand(eq(RemindOfHotelEmails.commandIdFor(TODAY, 1)), any());
    }

    @Test
    void aDayWhoseReminderIsInTheLogIsDone() {
        configured();
        received(YESTERDAYS, "2026-12-02T18:00:00Z");
        history.add(new HotelEmailReminderSent(TODAY, List.of(YESTERDAYS), EIGHT_THIRTY));
        storeHoldsTheHistory();

        assertThat(service(true).remind(1, EIGHT_THIRTY.plusSeconds(3600)))
                .isEqualTo(RemindOfHotelEmails.Outcome.ALREADY_SENT);
        verify(persister, never()).saveCommand(any(), any());
    }

    @Test
    void yesterdaysReminderDoesNotStopTodays() {
        configured();
        received(YESTERDAYS, "2026-12-02T18:00:00Z");
        history.add(new HotelEmailReminderSent(TODAY.minusDays(1), List.of(OLDER), EIGHT_THIRTY.minusSeconds(86_400)));
        storeHoldsTheHistory();

        assertThat(service(true).remind(1, EIGHT_THIRTY))
                .isEqualTo(RemindOfHotelEmails.Outcome.SENT);
    }

    @Test
    void anIdAlreadyInTheLogMeansAnotherAttemptHasItAndNothingIsSent() {
        configured();
        received(YESTERDAYS, "2026-12-02T18:00:00Z");
        storeHoldsTheHistory();
        willThrow(new DuplicateCommandException(RemindOfHotelEmails.commandIdFor(TODAY, 1), null))
                .given(persister).saveCommand(any(), any());

        assertThat(service(true).remind(1, EIGHT_THIRTY))
                .isEqualTo(RemindOfHotelEmails.Outcome.CLAIMED);
        verify(brevo, never()).sendTo(any(), any());
    }

    @Test
    void eachWayBrevoCanFailHasItsOwnOutcomeAndAppendsNothing() {
        configured();
        received(YESTERDAYS, "2026-12-02T18:00:00Z");
        storeHoldsTheHistory();
        RestClientResponseException badKey = new RestClientResponseException("401 Unauthorized", 401, "Unauthorized",
                null, null, null);

        willThrow(new EmailNotSent(false, badKey)).given(brevo).sendTo(any(), any());
        assertThat(service(true).remind(1, EIGHT_THIRTY))
                .isEqualTo(RemindOfHotelEmails.Outcome.REFUSED);

        willThrow(new EmailNotSent(true, badKey)).given(brevo).sendTo(any(), any());
        assertThat(service(true).remind(1, EIGHT_THIRTY))
                .isEqualTo(RemindOfHotelEmails.Outcome.NOT_DELIVERED);

        willThrow(new ExternalActionOutcomeUnknown("Read timed out", null)).given(brevo).sendTo(any(), any());
        assertThat(service(true).remind(1, EIGHT_THIRTY))
                .isEqualTo(RemindOfHotelEmails.Outcome.UNCONFIRMED);

        verify(eventStore, never()).append(any(), any());
    }

    @Test
    void readOnlyModeWritesNothingAndIsTriedAgain() {
        configured();
        received(YESTERDAYS, "2026-12-02T18:00:00Z");
        storeHoldsTheHistory();
        given(eventStore.isReadOnly()).willReturn(true);

        assertThat(service(true).remind(1, EIGHT_THIRTY))
                .isEqualTo(RemindOfHotelEmails.Outcome.NOT_WRITTEN);
        verify(persister, never()).saveCommand(any(), any());
    }

    @Test
    void eachAttemptHasAnIdOfItsOwnDerivedFromTheDay() {
        assertThat(RemindOfHotelEmails.commandIdFor(TODAY, 1))
                .isEqualTo(UUID.nameUUIDFromBytes("hotel-email-reminder:2026-12-03".getBytes()));
        assertThat(RemindOfHotelEmails.commandIdFor(TODAY, 2))
                .isEqualTo(UUID.nameUUIDFromBytes("hotel-email-reminder:2026-12-03:2".getBytes()));
    }
}
