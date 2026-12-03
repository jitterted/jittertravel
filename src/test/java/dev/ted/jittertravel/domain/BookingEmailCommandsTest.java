package dev.ted.jittertravel.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BookingEmailCommandsTest {

    private static final BookingEmailId EMAIL = BookingEmailId.of(UUID.fromString("11111111-1111-1111-1111-111111111111"));
    private static final HotelBookingId STAY = HotelBookingId.of(UUID.fromString("22222222-2222-2222-2222-222222222222"));
    private static final EmailMessageId MESSAGE_ID = new EmailMessageId("<original@hotel.example>");
    private static final Instant NOW = Instant.parse("2026-12-01T20:00:00Z");
    private static final HotelConfirmation CONFIRMATION = new HotelConfirmation(HotelEmailSender.IHG,
            "Holiday Inn Lindenfeld - Bayside", "1200 Harbor View Road, Lindenfeld, CA 92000 United States",
            LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11), null, null, "61234567", null);

    @Test
    void aRecognizedEmailIsReceivedAndRead() {
        ReceiveBookingEmailCommand command = new ReceiveBookingEmailCommand(EMAIL, MESSAGE_ID,
                "Holiday Inn Hotels & Resorts", "HolidayInn@tx.ihg.com", "Your reservation", NOW, CONFIRMATION);

        assertThat(command.execute(new ReceiveBookingEmailContext(false)))
                .as("Arrival, then what the handler read")
                .containsExactly(
                        new BookingEmailReceived(EMAIL, MESSAGE_ID, "Holiday Inn Hotels & Resorts",
                                "HolidayInn@tx.ihg.com", "Your reservation", NOW),
                        new HotelConfirmationRead(EMAIL, HotelEmailSender.IHG, "Holiday Inn Lindenfeld - Bayside",
                                "1200 Harbor View Road, Lindenfeld, CA 92000 United States",
                                LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11), null, null, "61234567", null));
    }

    @Test
    void anUnrecognizedEmailIsOnlyReceived() {
        ReceiveBookingEmailCommand command = new ReceiveBookingEmailCommand(EMAIL, MESSAGE_ID,
                "Strandhotel", "booking@strandhotel.example", "Your Booking", NOW, null);

        assertThat(command.execute(new ReceiveBookingEmailContext(false)))
                .as("Nothing was read, so nothing but the arrival")
                .containsExactly(new BookingEmailReceived(EMAIL, MESSAGE_ID, "Strandhotel",
                        "booking@strandhotel.example", "Your Booking", NOW));
    }

    @Test
    void aSecondDeliveryRecordsNothingAndIsNotRefused() {
        ReceiveBookingEmailCommand command = new ReceiveBookingEmailCommand(EMAIL, MESSAGE_ID,
                "Holiday Inn Hotels & Resorts", "HolidayInn@tx.ihg.com", "Your reservation", NOW, CONFIRMATION);

        assertThat(command.execute(new ReceiveBookingEmailContext(true)))
                .as("A retry or a second forward of the same email")
                .isEmpty();
    }

    @Test
    void aReceivedEmailNeedsItsIdMessageIdAndTime() {
        assertThatThrownBy(() -> new BookingEmailReceived(null, MESSAGE_ID, "", "", "", NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BookingEmailReceived(EMAIL, null, "", "", "", NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BookingEmailReceived(EMAIL, MESSAGE_ID, "", "", "", null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aReceivedEmailsTextIsTrimmedAndNeverNull() {
        BookingEmailReceived received = new BookingEmailReceived(EMAIL, MESSAGE_ID, " Hotel ", null, " Subject ", NOW);

        assertThat(received.senderName()).isEqualTo("Hotel");
        assertThat(received.senderAddress()).isEqualTo("");
        assertThat(received.subject()).isEqualTo("Subject");
    }

    @Test
    void aConfirmationsTextIsTrimmedAndNeverNull() {
        HotelConfirmation confirmation = new HotelConfirmation(HotelEmailSender.IHG, " Holiday Inn ", null,
                LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11), null, null, " 61234567 ", null);

        assertThat(confirmation.hotelName()).isEqualTo("Holiday Inn");
        assertThat(confirmation.address()).isEqualTo("");
        assertThat(confirmation.confirmationNumber()).isEqualTo("61234567");
    }

    @Test
    void aConfirmationNeedsItsSenderAndDates() {
        LocalDate in = LocalDate.of(2026, 12, 9);
        LocalDate out = LocalDate.of(2026, 12, 11);
        assertThatThrownBy(() -> new HotelConfirmation(null, "", "", in, out, null, null, "", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HotelConfirmation(HotelEmailSender.IHG, "", "", null, out, null, null, "", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HotelConfirmation(HotelEmailSender.IHG, "", "", in, null, null, null, "", null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aWaitingEmailLinksToABookedStay() {
        assertThat(new LinkBookingEmailCommand(EMAIL, STAY, NOW).execute(new LinkBookingEmailContext(true, true)))
                .as("Linked")
                .containsExactly(new BookingEmailLinked(EMAIL, STAY, NOW));
    }

    @Test
    void anEmailAlreadyAccountedForIsNotLinkedAgain() {
        assertThatThrownBy(() -> new LinkBookingEmailCommand(EMAIL, STAY, NOW)
                .execute(new LinkBookingEmailContext(false, true)))
                .as("No Unlink yet, so no relinking either")
                .isInstanceOf(BookingEmailNotWaiting.class);
    }

    @Test
    void anEmailIsNotLinkedToAStayThatIsNotBooked() {
        assertThatThrownBy(() -> new LinkBookingEmailCommand(EMAIL, STAY, NOW)
                .execute(new LinkBookingEmailContext(true, false)))
                .as("Cancelled, or never booked")
                .isInstanceOf(HotelBookingNotFound.class);
    }

    @Test
    void aWaitingEmailIsDismissed() {
        assertThat(new DismissBookingEmailCommand(EMAIL, NOW).execute(new DismissBookingEmailContext(true)))
                .as("Dismissed")
                .containsExactly(new BookingEmailDismissed(EMAIL, NOW));
    }

    @Test
    void anEmailAlreadyAccountedForIsNotDismissed() {
        assertThatThrownBy(() -> new DismissBookingEmailCommand(EMAIL, NOW)
                .execute(new DismissBookingEmailContext(false)))
                .as("A second tap, or a page left open")
                .isInstanceOf(BookingEmailNotWaiting.class);
    }

    @Test
    void aWaitingEmailReadAgainRecordsWhatWasRead() {
        assertThat(new ReadBookingEmailAgainCommand(EMAIL, CONFIRMATION)
                .execute(new ReadBookingEmailAgainContext(true, false)))
                .as("The same event receiving it would have recorded, and nothing else")
                .containsExactly(new HotelConfirmationRead(EMAIL, HotelEmailSender.IHG, "Holiday Inn Lindenfeld - Bayside",
                        "1200 Harbor View Road, Lindenfeld, CA 92000 United States",
                        LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11), null, null, "61234567", null));
    }

    @Test
    void anEmailAccountedForIsNotReadAgain() {
        assertThatThrownBy(() -> new ReadBookingEmailAgainCommand(EMAIL, CONFIRMATION)
                .execute(new ReadBookingEmailAgainContext(false, false)))
                .as("Matched or dismissed in another tab")
                .isInstanceOf(BookingEmailNotWaiting.class);
    }

    @Test
    void anEmailAlreadyReadIsNotReadTwice() {
        assertThatThrownBy(() -> new ReadBookingEmailAgainCommand(EMAIL, CONFIRMATION)
                .execute(new ReadBookingEmailAgainContext(true, true)))
                .as("A second click: recording it twice would be two readings of one email")
                .isInstanceOf(BookingEmailAlreadyRead.class);
    }

    @Test
    void aWaitingCancellationIsMatchedWithItsStay() {
        assertThat(new MatchCancellationEmailCommand(EMAIL, STAY, NOW)
                .execute(new MatchCancellationEmailContext(true, true)))
                .as("The same fact a confirmation's match records")
                .containsExactly(new BookingEmailLinked(EMAIL, STAY, NOW));
    }

    @Test
    void aCancellationAccountedForIsNotMatchedAgain() {
        assertThatThrownBy(() -> new MatchCancellationEmailCommand(EMAIL, STAY, NOW)
                .execute(new MatchCancellationEmailContext(false, true)))
                .isInstanceOf(BookingEmailNotWaiting.class);
    }

    @Test
    void aCancellationIsNotMatchedWithAStayItDoesNotName() {
        assertThatThrownBy(() -> new MatchCancellationEmailCommand(EMAIL, STAY, NOW)
                .execute(new MatchCancellationEmailContext(true, false)))
                .as("Never by a pick")
                .isInstanceOf(NotThisCancellationsStay.class);
    }

    @Test
    void aCancellationMatchNeedsItsEmailStayAndTime() {
        assertThatThrownBy(() -> new MatchCancellationEmailCommand(null, STAY, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MatchCancellationEmailCommand(EMAIL, null, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MatchCancellationEmailCommand(EMAIL, STAY, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void readingAgainNeedsTheEmailAndWhatWasRead() {
        assertThatThrownBy(() -> new ReadBookingEmailAgainCommand(null, CONFIRMATION))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReadBookingEmailAgainCommand(EMAIL, null))
                .as("Still not recognized records nothing, so there is no command to build")
                .isInstanceOf(IllegalArgumentException.class);
    }
}
