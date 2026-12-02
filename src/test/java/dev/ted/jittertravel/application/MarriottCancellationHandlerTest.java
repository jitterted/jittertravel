package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.HotelCancellation;
import dev.ted.jittertravel.domain.HotelConfirmation;
import dev.ted.jittertravel.domain.HotelEmailSender;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class MarriottCancellationHandlerTest {

    private final MarriottCancellationHandler handler = new MarriottCancellationHandler();

    @Test
    void readsEveryFieldOfTheCancellation() {
        assertThat(handler.read(BookingEmailSamples.marriottCancellationFilterForward().original()))
                .as("The Marriott cancellation is recognised")
                .hasValue(new HotelCancellation(
                        HotelEmailSender.MARRIOTT,
                        "Fairfield by Marriott Inn & Suites Westbrook",
                        "0X1234ABCD",
                        "0C5678WXYZ",
                        LocalDate.of(2026, 12, 9),
                        LocalDate.of(2026, 12, 11)));
    }

    @Test
    void itsConfirmationNumberIsTheOneTheConfirmationEmailCarried() {
        HotelConfirmation confirmation = new MarriottConfirmationHandler()
                .read(BookingEmailSamples.marriottHandForward().original())
                .orElseThrow();

        assertThat(handler.read(BookingEmailSamples.marriottCancellationFilterForward().original()))
                .as("Recognised")
                .isPresent()
                .map(HotelCancellation::confirmationNumber)
                .as("The match key: the body's confirmation number, not the subject's cancellation number")
                .hasValue(confirmation.confirmationNumber());
    }

    @Test
    void theConfirmationHandlerDoesNotReadACancellation() {
        assertThat(new MarriottConfirmationHandler().read(BookingEmailSamples.marriottCancellationFilterForward().original()))
                .as("A cancellation is never mistaken for a booking")
                .isEmpty();
    }

    @Test
    void theCancellationHandlerDoesNotReadAConfirmation() {
        assertThat(handler.read(BookingEmailSamples.marriottHandForward().original()))
                .isEmpty();
    }

    @Test
    void anotherSendersEmailIsNotRead() {
        OriginalEmail original = BookingEmailSamples.marriottCancellationFilterForward().original();
        OriginalEmail fromElsewhere = new OriginalEmail(original.messageId(), "Someone",
                "reservations@marriott.com.example", original.subject(), original.text());

        assertThat(handler.read(fromElsewhere))
                .as("A look-alike domain is not marriott.com")
                .isEmpty();
    }

    @Test
    void aCancellationWithoutItsConfirmationNumberIsNotRead() {
        OriginalEmail original = BookingEmailSamples.marriottCancellationFilterForward().original();
        OriginalEmail noKey = new OriginalEmail(original.messageId(), original.senderName(),
                original.senderAddress(), original.subject(),
                original.text().replace("Confirmation Number:", "Reference:"));

        assertThat(handler.read(noKey))
                .as("Without the match key it cannot be matched, so it is not recognised rather than guessed")
                .isEmpty();
    }

    @Test
    void anEmailCutOffAfterItsLastLabelIsNotRead() {
        OriginalEmail original = BookingEmailSamples.marriottCancellationFilterForward().original();
        String text = original.text();
        OriginalEmail cutOff = new OriginalEmail(original.messageId(), original.senderName(),
                original.senderAddress(), original.subject(),
                text.substring(0, text.indexOf("Check-Out") + "Check-Out".length()));

        assertThat(handler.read(cutOff))
                .as("Check-Out is the last line, with no date after it")
                .isEmpty();
    }

    @Test
    void anUnreadableDateIsNotRead() {
        OriginalEmail original = BookingEmailSamples.marriottCancellationFilterForward().original();
        OriginalEmail badDate = new OriginalEmail(original.messageId(), original.senderName(),
                original.senderAddress(), original.subject(),
                original.text().replace("Wed, Dec 09, 2026", "Wednesday the ninth"));

        assertThat(handler.read(badDate))
                .isEmpty();
    }
}
