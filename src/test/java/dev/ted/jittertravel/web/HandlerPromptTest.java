package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.BookingEmailSources;
import dev.ted.jittertravel.application.HotelEmailView;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * How the prompt is assembled, and its exact words. The wording was approved by Ted on 2026-12-01
 * (plan O10); this pins that it matches what he saw, and is not itself approval of a change.
 */
class HandlerPromptTest {

    private static final BookingEmailSources.Source TEXT =
            new BookingEmailSources.Source(HotelEmailFixtures.RECEIVED, "Arrival 3 Mar 2027", "<p>Arrival</p>");

    @Test
    void theWordingIsExactlyWhatTedApproved() {
        assertThat(HandlerPrompt.text(HotelEmailFixtures.unknownWaiting(), TEXT))
                .isEqualTo("""
                        A booking email reached JitterTravel that no handler reads. Write a handler for it.

                        Sender: Strandhotel Möwe <booking@strandhotel-moewe.example>
                        Subject: Your Booking at Strandhotel Möwe from 3 Mar 2027 - 6 Mar 2027

                        Read docs/BookingEmailReconciliationPlan.md (D11, D14), and follow \
                        IhgConfirmationHandler and MarriottConfirmationHandler:
                        1. Add a constant to HotelEmailSender, and a class implementing HotelEmailHandler \
                        that recognises this sender by its address and subject. Read the hotel name, \
                        address, check-in and check-out dates and confirmation number, and the times and \
                        free-cancellation deadline when the email states them. Return empty rather than guess.
                        2. Register it in EventSourcingConfig.hotelEmails.
                        3. Test it against a REDACTED copy of the email below, saved under \
                        src/test/resources/booking-emails/. Replace the guest's name, email addresses, \
                        confirmation and reservation numbers, PINs, phone numbers, card digits, loyalty \
                        numbers and points, and every link with fakes of the same shape. If the stay has \
                        not happened yet, replace the hotel's name and address with stand-ins too. Keep \
                        the layout, line breaks and invisible characters the handler reads. Never write \
                        the unredacted email into the working tree.
                        4. Show me the redacted sample before committing.

                        The email as Brevo delivered it (its text body):
                        ----------
                        Arrival 3 Mar 2027
                        ----------
                        """);
    }

    @Test
    void carriesTheSenderSubjectAndTextBody() {
        String prompt = HandlerPrompt.text(HotelEmailFixtures.unknownWaiting(), TEXT);

        assertThat(prompt)
                .contains("Sender: Strandhotel Möwe <booking@strandhotel-moewe.example>\n")
                .contains("Subject: Your Booking at Strandhotel Möwe from 3 Mar 2027 - 6 Mar 2027\n")
                .contains("The email as Brevo delivered it (its text body):\n----------\nArrival 3 Mar 2027\n----------")
                .doesNotContain("<p>Arrival</p>");
    }

    @Test
    void anEmailWithNoTextBodyCarriesItsHtmlAndSaysSo() {
        String prompt = HandlerPrompt.text(HotelEmailFixtures.unknownWaiting(),
                new BookingEmailSources.Source(HotelEmailFixtures.RECEIVED, " ", "<p>Arrival</p>"));

        assertThat(prompt)
                .contains("(it had no text body, so this is the HTML):\n----------\n<p>Arrival</p>\n----------");
    }

    @Test
    void aSenderWithNoNameIsItsAddressAlone() {
        HotelEmailView unnamed = new HotelEmailView(HotelEmailFixtures.UNKNOWN_EMAIL, "",
                "booking@strandhotel-moewe.example", "Your Booking", HotelEmailFixtures.RECEIVED, null,
                new HotelEmailView.Waiting());

        assertThat(HandlerPrompt.text(unnamed, TEXT))
                .contains("Sender: booking@strandhotel-moewe.example\n");
    }

    @Test
    void thePageIsTitledByTheSendersDomain() {
        assertThat(HandlerPromptRenderer.render("booking@strandhotel-moewe.example", "prompt"))
                .contains("<h1>Write a handler for strandhotel-moewe.example</h1>")
                .contains(">prompt</textarea>");
        assertThat(HandlerPromptRenderer.renderMissing(""))
                .as("No address to take a domain from")
                .contains("<h1>Write a handler for this sender</h1>")
                .contains("<a href=\"/hotel-emails\">Back to Hotel Emails</a>");
    }
}
