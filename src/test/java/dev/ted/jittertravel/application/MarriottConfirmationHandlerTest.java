package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.HotelConfirmation;
import dev.ted.jittertravel.domain.HotelEmailSender;
import dev.ted.jittertravel.domain.StayTotal;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class MarriottConfirmationHandlerTest {

    private final MarriottConfirmationHandler handler = new MarriottConfirmationHandler();

    @Test
    void readsEveryFieldOfTheConfirmation() {
        Optional<HotelConfirmation> read = handler.read(BookingEmailSamples.marriottHandForward().original());

        assertThat(read)
                .as("The Marriott confirmation is recognised")
                .hasValue(new HotelConfirmation(
                        HotelEmailSender.MARRIOTT,
                        "Fairfield by Marriott Inn & Suites Westbrook",
                        "400 West Example Boulevard Westbrook, California 92001 USA",
                        LocalDate.of(2026, 12, 9),
                        LocalDate.of(2026, 12, 11),
                        LocalTime.of(15, 0),
                        LocalTime.of(12, 0),
                        "0X1234ABCD",
                        LocalDateTime.of(2026, 12, 7, 17, 59),
                        new StayTotal(new BigDecimal("397.40"), "USD")));
    }

    @Test
    void aConfirmationWithoutATotalIsStillRead() {
        OriginalEmail original = BookingEmailSamples.marriottHandForward().original();
        OriginalEmail noTotal = new OriginalEmail(original.messageId(), original.senderName(),
                original.senderAddress(), original.subject(), original.text().replace("Total for Stay", "Stay"));

        assertThat(handler.read(noTotal))
                .as("Recognised")
                .isPresent()
                .map(HotelConfirmation::total)
                .as("No total read, and none invented")
                .isEmpty();
    }

    @Test
    void anotherSendersEmailIsNotRead() {
        OriginalEmail original = BookingEmailSamples.marriottHandForward().original();
        OriginalEmail fromElsewhere = new OriginalEmail(original.messageId(), "Someone",
                "reservations@marriott.com.example", original.subject(), original.text());

        assertThat(handler.read(fromElsewhere))
                .as("A look-alike domain is not marriott.com")
                .isEmpty();
    }

    @Test
    void aMarketingEmailFromMarriottIsNotRead() {
        OriginalEmail original = BookingEmailSamples.marriottHandForward().original();
        OriginalEmail offer = new OriginalEmail(original.messageId(), original.senderName(),
                original.senderAddress(), "Your Bonvoy points are waiting", original.text());

        assertThat(handler.read(offer))
                .as("The subject is what tells a confirmation from marketing")
                .isEmpty();
    }

    @Test
    void anEmailCutOffRightAfterCheckOutIsNotReadAndDoesNotThrow() {
        OriginalEmail original = BookingEmailSamples.marriottHandForward().original();
        String text = original.text();
        OriginalEmail truncated = new OriginalEmail(original.messageId(), original.senderName(),
                original.senderAddress(), original.subject(), text.substring(0, text.indexOf("Check-Out") + "Check-Out".length()));

        assertThat(handler.read(truncated))
                .as("No check-out date to read; a throw here would fail the webhook")
                .isEmpty();
    }

    @Test
    void anEmailCutOffAfterTheCheckOutDateIsReadWithoutACheckOutTime() {
        OriginalEmail original = BookingEmailSamples.marriottHandForward().original();
        String text = original.text();
        int checkOutDate = text.indexOf("Fri, Dec 11, 2026");
        OriginalEmail truncated = new OriginalEmail(original.messageId(), original.senderName(),
                original.senderAddress(), original.subject(), text.substring(0, checkOutDate + "Fri, Dec 11, 2026".length()));

        assertThat(handler.read(truncated))
                .as("The dates are all that is required")
                .isPresent()
                .map(HotelConfirmation::checkOutTime)
                .as("No time line after the date, so no time")
                .isEmpty();
    }

    @Test
    void aChangedTemplateWithoutTheCheckInBlockIsNotRead() {
        OriginalEmail original = BookingEmailSamples.marriottHandForward().original();
        OriginalEmail changed = new OriginalEmail(original.messageId(), original.senderName(),
                original.senderAddress(), original.subject(), original.text().replace("Check-In", "Arrival"));

        assertThat(handler.read(changed))
                .as("No dates, no confirmation read")
                .isEmpty();
    }
}
