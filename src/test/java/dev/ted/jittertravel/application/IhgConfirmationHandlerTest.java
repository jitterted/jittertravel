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

class IhgConfirmationHandlerTest {

    private final IhgConfirmationHandler handler = new IhgConfirmationHandler();

    @Test
    void readsEveryFieldOfTheConfirmation() {
        Optional<HotelConfirmation> read = handler.read(BookingEmailSamples.ihgHandForward().original());

        assertThat(read)
                .as("The IHG confirmation is recognised")
                .hasValue(new HotelConfirmation(
                        HotelEmailSender.IHG,
                        "Holiday Inn Lindenfeld - Bayside",
                        "1200 Harbor View Road, Lindenfeld, CA 92000 United States",
                        LocalDate.of(2026, 12, 9),
                        LocalDate.of(2026, 12, 11),
                        LocalTime.of(15, 0),
                        LocalTime.of(11, 0),
                        "61234567",
                        LocalDateTime.of(2026, 12, 3, 18, 0),
                        new StayTotal(new BigDecimal("334.92"), "USD")));
    }

    @Test
    void aConfirmationWithoutATotalIsStillRead() {
        OriginalEmail original = BookingEmailSamples.ihgHandForward().original();
        OriginalEmail noTotal = new OriginalEmail(original.messageId(), original.senderName(),
                original.senderAddress(), original.subject(), original.text().replace("Total charges", "Charges"));

        assertThat(handler.read(noTotal))
                .as("Recognised")
                .isPresent()
                .map(HotelConfirmation::total)
                .as("No total read, and none invented")
                .isEmpty();
    }

    @Test
    void aTotalWithAThousandsSeparatorIsReadWhole() {
        OriginalEmail original = BookingEmailSamples.ihgHandForward().original();
        OriginalEmail pricey = new OriginalEmail(original.messageId(), original.senderName(),
                original.senderAddress(), original.subject(), original.text().replace("334.92 USD", "1,334.92 EUR"));

        assertThat(handler.read(pricey))
                .as("Recognised")
                .isPresent()
                .map(HotelConfirmation::total)
                .as("Comma dropped, currency as written")
                .hasValue(new StayTotal(new BigDecimal("1334.92"), "EUR"));
    }

    @Test
    void anotherSendersEmailIsNotRead() {
        OriginalEmail original = BookingEmailSamples.ihgHandForward().original();
        OriginalEmail fromElsewhere = new OriginalEmail(original.messageId(), "Someone",
                "reservations@notihg.com", original.subject(), original.text());

        assertThat(handler.read(fromElsewhere))
                .as("Same text, but not from ihg.com")
                .isEmpty();
    }

    @Test
    void aMarketingEmailFromIhgIsNotRead() {
        OriginalEmail original = BookingEmailSamples.ihgHandForward().original();
        OriginalEmail offer = new OriginalEmail(original.messageId(), original.senderName(),
                original.senderAddress(), "Your Cyber Sale offers are here", original.text());

        assertThat(handler.read(offer))
                .as("IHG sends marketing from the same domain; the subject tells them apart")
                .isEmpty();
    }

    @Test
    void aChangedTemplateWithoutTheAddressEndIsNotGuessedAt() {
        OriginalEmail original = BookingEmailSamples.ihgHandForward().original();
        OriginalEmail changed = new OriginalEmail(original.messageId(), original.senderName(),
                original.senderAddress(), original.subject(), original.text().replace("Front Desk:", "Call us:"));

        assertThat(handler.read(changed))
                .as("Without its end marker the address could run on; not recognised beats a wrong address")
                .isEmpty();
    }

    @Test
    void aMissingCancellationSentenceLeavesOnlyTheDeadlineEmpty() {
        OriginalEmail original = BookingEmailSamples.ihgHandForward().original();
        OriginalEmail nonRefundable = new OriginalEmail(original.messageId(), original.senderName(),
                original.senderAddress(), original.subject(),
                original.text().replace("Canceling your reservation before", "Changing your reservation before"));

        assertThat(handler.read(nonRefundable))
                .as("Still recognised")
                .isPresent()
                .map(HotelConfirmation::freeCancellationUntil)
                .as("No deadline read, and none invented")
                .isEmpty();
    }
}
