package dev.ted.jittertravel.infrastructure;

import dev.ted.jittertravel.application.HotelEmailView;
import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.HotelCancellationRead;
import dev.ted.jittertravel.domain.HotelConfirmationRead;
import dev.ted.jittertravel.domain.HotelEmailSender;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The morning reminder's words, exactly as Ted approved them on 2026-12-03
 * ({@code docs/BookingEmailReconciliationPlan.md}, slice 3). These pin that the code matches what he
 * saw; they are not the approval.
 */
class UnhandledBookingEmailReminderMessagesTest {

    private static final ZoneId PACIFIC = ZoneId.of("America/Los_Angeles");
    private static final BookingEmailId UNREAD = BookingEmailId.of(UUID.fromString("44444444-4444-4444-4444-444444444444"));
    private static final BookingEmailId CANCELLATION = BookingEmailId.of(UUID.fromString("11111111-1111-1111-1111-111111111111"));
    private static final BookingEmailId CONFIRMATION = BookingEmailId.of(UUID.fromString("22222222-2222-2222-2222-222222222222"));

    private final UnhandledBookingEmailReminderMessages messages =
            new UnhandledBookingEmailReminderMessages("https://travel.example.com/", PACIFIC);

    @Test
    void twoEmailsReadAsApproved() {
        EmailMessage message = messages.reminder(List.of(unread(), cancellation()));

        assertThat(message.subject())
                .isEqualTo("(JitterTravel) 2 hotel emails waiting to be handled");
        assertThat(message.textContent())
                .isEqualTo("""
                        2 hotel emails that arrived yesterday or earlier are still waiting to be handled at: https://travel.example.com/hotel-emails

                        Nov 30: “Your reservation has been cancelled” — not recognized from IHG

                        Dec 1: Fairfield Westbrook — cancellation from Marriott (for Wed, Dec 9 – Fri, Dec 11)

                        (Note: this reminder gets sent every morning at 8:30 as long as there is a hotel email received before today that needs to be handled.)""");
    }

    @Test
    void oneEmailIsSingular() {
        EmailMessage message = messages.reminder(List.of(confirmation()));

        assertThat(message.subject())
                .isEqualTo("(JitterTravel) 1 hotel email waiting to be handled");
        assertThat(message.textContent())
                .startsWith("1 hotel email that arrived yesterday or earlier is still waiting to be handled at: "
                            + "https://travel.example.com/hotel-emails\n\n"
                            + "Dec 2: Fairfield Westbrook — confirmation from Marriott (for Wed, Dec 9 – Fri, Dec 11)\n\n");
    }

    @Test
    void withNoBaseUrlItNamesThePageInsteadOfLinkingIt() {
        EmailMessage message = new UnhandledBookingEmailReminderMessages("", PACIFIC).reminder(List.of(unread(), cancellation()));

        assertThat(message.textContent())
                .startsWith("2 hotel emails that arrived yesterday or earlier are still waiting to be handled at "
                            + "Hotel Emails in JitterTravel.\n\n")
                .doesNotContain("https://");
    }

    @Test
    void theReceivedDayIsTheHomeZones() {
        HotelEmailView lateEvening = new HotelEmailView(UNREAD, "IHG", "", "Your reservation has been cancelled",
                Instant.parse("2026-12-01T07:30:00Z"), null, null, new HotelEmailView.Waiting());

        assertThat(messages.reminder(List.of(lateEvening)).textContent())
                .as("11:30 pm Nov 30 in the home zone, though Dec 1 in UTC")
                .contains("\nNov 30: “Your reservation has been cancelled”");
    }

    private static HotelEmailView unread() {
        return new HotelEmailView(UNREAD, "IHG", "HolidayInn@tx.ihg.com", "Your reservation has been cancelled",
                Instant.parse("2026-11-30T17:00:00Z"), null, null, new HotelEmailView.Waiting());
    }

    private static HotelEmailView cancellation() {
        return new HotelEmailView(CANCELLATION, "Marriott", "", "Cancelled", Instant.parse("2026-12-01T17:00:00Z"),
                null, new HotelCancellationRead(CANCELLATION, HotelEmailSender.MARRIOTT, "Fairfield Westbrook", "", "",
                        LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11)),
                new HotelEmailView.Waiting());
    }

    private static HotelEmailView confirmation() {
        return new HotelEmailView(CONFIRMATION, "Marriott", "", "Confirmed", Instant.parse("2026-12-02T17:00:00Z"),
                new HotelConfirmationRead(CONFIRMATION, HotelEmailSender.MARRIOTT, "Fairfield Westbrook", "",
                        LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11), null, null, "", null),
                new HotelEmailView.Waiting());
    }
}
