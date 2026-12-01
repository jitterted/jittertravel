package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.BookingEmailSources;
import dev.ted.jittertravel.application.HotelEmailView;

/**
 * The text Ted copies into Claude Code to write a handler for a sender no handler reads
 * ({@code docs/BookingEmailReconciliationPlan.md} D12). The app only assembles text; nothing here
 * calls an LLM, and Ted chooses each time whether to paste it (D14).
 * <p>
 * <strong>Its wording is Ted's to approve</strong>, like any text that leaves the app: approved
 * 2026-12-01 and pinned word for word by {@code HandlerPromptTest}, so a change goes back to him. It tells
 * Claude to commit only a redacted copy of the email, because the repo is public and the email
 * holds Ted's name, reservation numbers and links that log straight in.
 */
final class HandlerPrompt {

    private HandlerPrompt() {
    }

    static String text(HotelEmailView email, BookingEmailSources.Source source) {
        boolean textBodyPresent = !source.textBody().isBlank();
        String body = textBodyPresent ? source.textBody() : source.htmlBody();
        return """
                A booking email reached JitterTravel that no handler reads. Write a handler for it.

                Sender: %s
                Subject: %s

                Read docs/BookingEmailReconciliationPlan.md (D11, D14), and follow \
                IhgConfirmationHandler and MarriottConfirmationHandler:
                1. Add a constant to HotelEmailSender, and a class implementing HotelEmailHandler that \
                recognises this sender by its address and subject. Read the hotel name, address, \
                check-in and check-out dates and confirmation number, and the times and \
                free-cancellation deadline when the email states them. Return empty rather than guess.
                2. Register it in EventSourcingConfig.hotelEmails.
                3. Test it against a REDACTED copy of the email below, saved under \
                src/test/resources/booking-emails/. Replace the guest's name, email addresses, \
                confirmation and reservation numbers, PINs, phone numbers, card digits, loyalty \
                numbers and points, and every link with fakes of the same shape. If the stay has not \
                happened yet, replace the hotel's name and address with stand-ins too. Keep the layout, \
                line breaks and invisible characters the handler reads. Never write the unredacted \
                email into the working tree.
                4. Show me the redacted sample before committing.

                The email as Brevo delivered it (%s):
                ----------
                %s
                ----------
                """.formatted(
                sender(email),
                email.subject(),
                textBodyPresent ? "its text body" : "it had no text body, so this is the HTML",
                body);
    }

    private static String sender(HotelEmailView email) {
        if (email.senderName().isBlank()) {
            return email.senderAddress();
        }
        return email.senderName() + " <" + email.senderAddress() + ">";
    }
}
