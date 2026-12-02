package dev.ted.jittertravel.application;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * The redacted copies of real booking emails in {@code src/test/resources/booking-emails/}, each the
 * text body Brevo delivered for a hand forward (D14: every personal value replaced with a fake of
 * the same shape, the layout and its invisible characters left as they were).
 */
final class BookingEmailSamples {

    private BookingEmailSamples() {
    }

    static String text(String name) {
        try (InputStream in = BookingEmailSamples.class.getResourceAsStream("/booking-emails/" + name)) {
            if (in == null) {
                throw new IllegalArgumentException("No booking email sample named " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The IHG confirmation, as the hand forward Brevo delivered. */
    static InboundEmail ihgHandForward() {
        return new InboundEmail(
                "<forward-ihg@mail.gmail.com>",
                "<original-ihg@atl1s11mta0704.xt.local>",
                "<original-ihg@atl1s11mta0704.xt.local>",
                "Pat Example", "guest@example.com",
                "Fwd: Your reservation at Holiday Inn Lindenfeld - Bayside is confirmed. #61234567 - 9 Dec 2026",
                text("ihg-confirmation-hand-forwarded.txt"));
    }

    /**
     * The Marriott cancellation of the same stay, as the Gmail filter forward Brevo delivered: the
     * original sender and {@code Message-ID}, and no forwarded-message block.
     */
    static InboundEmail marriottCancellationFilterForward() {
        return new InboundEmail(
                "<original-cancellation@res-marriott.com>",
                "",
                "",
                "Fairfield Inn By Marriott Reservations", "reservations@res-marriott.com",
                "Reservation Cancellation #0C5678WXYZ for Fairfield by Marriott Inn & Suites Westbrook",
                text("marriott-cancellation-filter-forwarded.txt"));
    }

    /** The Marriott confirmation, as the hand forward Brevo delivered. */
    static InboundEmail marriottHandForward() {
        return new InboundEmail(
                "<forward-marriott@mail.gmail.com>",
                "<original-marriott@res-marriott.com>",
                "<original-marriott@res-marriott.com>",
                "Pat Example", "guest@example.com",
                "Fwd: Reservation Confirmation #0X1234ABCD for Fairfield by Marriott Inn & Suites Westbrook",
                text("marriott-confirmation-hand-forwarded.txt"));
    }
}
