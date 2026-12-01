package dev.ted.jittertravel.application;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class InboundEmailTest {

    @Test
    void aHandForwardIsReadAsTheEmailThatWasForwarded() {
        OriginalEmail original = BookingEmailSamples.ihgHandForward().original();

        assertThat(original.senderName())
                .as("The hotel is the sender, not the person who forwarded it")
                .isEqualTo("Holiday Inn Hotels & Resorts");
        assertThat(original.senderAddress())
                .as("Sender address from the forwarded block")
                .isEqualTo("HolidayInn@tx.ihg.com");
        assertThat(original.subject())
                .as("Gmail wraps the forwarded subject over two lines; they are joined")
                .isEqualTo("Your reservation at Holiday Inn Lindenfeld - Bayside is confirmed. #61234567 - 9 Dec 2026");
        assertThat(original.messageId())
                .as("The original's Message-ID, from In-Reply-To")
                .isEqualTo("<original-ihg@atl1s11mta0704.xt.local>");
        assertThat(original.text())
                .as("The body starts after the forwarded block's To: line")
                .startsWith("Thank you for booking with Holiday Inn Lindenfeld - Bayside.")
                .doesNotContain("---------- Forwarded message ---------");
    }

    @Test
    void aFilterForwardIsTheOriginalAlready() {
        InboundEmail filtered = new InboundEmail(
                "<hotel-own-id@res-marriott.com>", "", "",
                "Fairfield Inn By Marriott Reservations", "reservations@res-marriott.com",
                "Reservation Confirmation #0X1234ABCD for Fairfield by Marriott Inn & Suites Westbrook",
                "Your reservation details\nCheck-In");

        OriginalEmail original = filtered.original();

        assertThat(original)
                .as("Nothing to unwrap: the delivered email is the hotel's own")
                .isEqualTo(new OriginalEmail(
                        "<hotel-own-id@res-marriott.com>",
                        "Fairfield Inn By Marriott Reservations", "reservations@res-marriott.com",
                        "Reservation Confirmation #0X1234ABCD for Fairfield by Marriott Inn & Suites Westbrook",
                        "Your reservation details\nCheck-In"));
    }

    @Test
    void withoutInReplyToTheOriginalIdIsTheLastReference() {
        InboundEmail forward = new InboundEmail(
                "<forward@mail.gmail.com>", "", "<older@x.example> <original@hotel.example>",
                "Pat Example", "guest@example.com", "Fwd: hello",
                "---------- Forwarded message ---------\nFrom: Hotel <h@hotel.example>\nSubject: hello\nTo: <guest@example.com>\nbody");

        assertThat(forward.original().messageId())
                .as("References lists ids oldest first; the forwarded email is the last")
                .isEqualTo("<original@hotel.example>");
    }

    @Test
    void aForwardWithNoOriginalIdFallsBackToItsOwn() {
        InboundEmail forward = new InboundEmail(
                "<forward@mail.gmail.com>", "", "",
                "Pat Example", "guest@example.com", "Fwd: hello",
                "---------- Forwarded message ---------\nFrom: h@hotel.example\nSubject: hello\nTo: <guest@example.com>\nbody");

        OriginalEmail original = forward.original();

        assertThat(original.messageId())
                .as("Still receivable; it dedupes only against itself")
                .isEqualTo("<forward@mail.gmail.com>");
        assertThat(original.senderAddress())
                .as("A From: line with a bare address")
                .isEqualTo("h@hotel.example");
    }

    @Test
    void aForwardedBlockWithNoToLineHasAnEmptyBodyRatherThanThrowing() {
        InboundEmail forward = new InboundEmail(
                "<forward@mail.gmail.com>", "<original@hotel.example>", "",
                "Pat Example", "guest@example.com", "Fwd: hello",
                "---------- Forwarded message ---------\nFrom: Hotel <h@hotel.example>\nSubject: hello");

        OriginalEmail original = forward.original();

        assertThat(original.senderAddress())
                .as("The sender is still read")
                .isEqualTo("h@hotel.example");
        assertThat(original.text())
                .as("No To: line, so nothing is taken as the body")
                .isEmpty();
    }

    @Test
    void crlfLineEndingsReadTheSameAsLf() {
        InboundEmail lf = BookingEmailSamples.ihgHandForward();
        InboundEmail crlf = new InboundEmail(lf.messageId(), lf.inReplyTo(), lf.references(),
                lf.fromName(), lf.fromAddress(), lf.subject(), lf.textBody().replace("\n", "\r\n"));

        assertThat(crlf.original())
                .as("Brevo delivered the real body with CRLF line endings")
                .isEqualTo(lf.original());
    }
}
