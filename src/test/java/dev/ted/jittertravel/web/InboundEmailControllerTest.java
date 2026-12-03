package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.HotelEmails;
import dev.ted.jittertravel.application.InboundEmail;
import dev.ted.jittertravel.application.RecentDeliveries;
import dev.ted.jittertravel.application.ReadOnlyModeException;
import dev.ted.jittertravel.domain.BookingEmailId;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class InboundEmailControllerTest {

    private static final String TOKEN = "inbound-token-for-tests";
    private static final Instant NOW = Instant.parse("2026-12-01T19:55:35Z");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** What Brevo sends, trimmed to the fields the webhook reads, for a hand forward. */
    private static final String DELIVERY = """
            {"items": [{
              "MessageId": "<forward@mail.gmail.com>",
              "InReplyTo": "<original@res-marriott.com>",
              "From": {"Name": "Pat Example", "Address": "guest@example.com"},
              "Subject": "Fwd: Reservation Confirmation #0X1234ABCD for Fairfield Westbrook",
              "RawTextBody": "---------- Forwarded message ---------\\nbody",
              "RawHtmlBody": "<p>body</p>",
              "Headers": {"References": "<original@res-marriott.com>"}
            }]}
            """;

    private final ReceivedSpy hotelEmails = new ReceivedSpy();
    private final RecentDeliveries recentDeliveries = new RecentDeliveries();

    @Test
    void eachReceivedItemIsHeldForDownloadUnderItsOwnId() {
        controller(TOKEN).receive(TOKEN, DELIVERY);

        assertThat(recentDeliveries.find(hotelEmails.ids.getFirst()))
                .as("The item as Brevo sent it, not the whole envelope")
                .isPresent()
                .get()
                .asString()
                .contains("\"MessageId\" : \"<forward@mail.gmail.com>\"")
                .doesNotContain("\"items\"");
    }

    @Test
    void aRefusedDeliveryIsNotHeld() {
        hotelEmails.refuseAsReadOnly = true;

        controller(TOKEN).receive(TOKEN, DELIVERY);

        assertThat(recentDeliveries.held())
                .as("Nothing on the list to download it from")
                .isEmpty();
    }

    @Test
    void eachItemIsReceivedAsTheEmailBrevoDescribed() {
        InboundEmailController controller = controller(TOKEN);

        assertThat(controller.receive(TOKEN, DELIVERY).getStatusCode().value())
                .as("Accepted")
                .isEqualTo(200);
        assertThat(hotelEmails.received)
                .as("One email, its fields read from Brevo's names")
                .singleElement()
                .isEqualTo(new Received(new InboundEmail(
                        "<forward@mail.gmail.com>", "<original@res-marriott.com>", "<original@res-marriott.com>",
                        "Pat Example", "guest@example.com",
                        "Fwd: Reservation Confirmation #0X1234ABCD for Fairfield Westbrook",
                        "---------- Forwarded message ---------\nbody"), "<p>body</p>", NOW));
    }

    @Test
    void everyItemInOneDeliveryIsReceivedUnderItsOwnId() {
        String two = """
                {"items": [{"MessageId": "<a@x.example>", "Subject": "A"}, {"MessageId": "<b@x.example>", "Subject": "B"}]}
                """;

        controller(TOKEN).receive(TOKEN, two);

        assertThat(hotelEmails.ids)
                .as("Two emails, two ids minted at the boundary")
                .hasSize(2)
                .doesNotHaveDuplicates();
    }

    @Test
    void aWrongTokenIs404AndReceivesNothing() {
        assertThat(controller(TOKEN).receive("guessed", DELIVERY).getStatusCode().value())
                .as("Looks like no endpoint at all")
                .isEqualTo(404);
        assertThat(hotelEmails.received)
                .isEmpty();
    }

    @Test
    void withNoTokenConfiguredTheWebhookIsOff() {
        assertThat(controller("").receive("", DELIVERY).getStatusCode().value())
                .as("Not even an empty token gets in")
                .isEqualTo(404);
    }

    @Test
    void aBodyThatIsNotBrevosJsonIs400() {
        InboundEmailController controller = controller(TOKEN);

        assertThat(controller.receive(TOKEN, "not json").getStatusCode().value())
                .as("Not JSON")
                .isEqualTo(400);
        assertThat(controller.receive(TOKEN, "{\"something\": 1}").getStatusCode().value())
                .as("JSON with no items")
                .isEqualTo(400);
        assertThat(hotelEmails.received)
                .isEmpty();
    }

    @Test
    void readOnlyModeIs503SoBrevoMayTryAgain() {
        hotelEmails.refuseAsReadOnly = true;

        assertThat(controller(TOKEN).receive(TOKEN, DELIVERY).getStatusCode().value())
                .isEqualTo(503);
    }

    private InboundEmailController controller(String configuredToken) {
        return new InboundEmailController(hotelEmails, recentDeliveries, JSON, Clock.fixed(NOW, ZoneOffset.UTC),
                configuredToken);
    }

    private record Received(InboundEmail email, String htmlBody, Instant receivedAt) {
    }

    /** Records each email the webhook hands over; receives nothing itself. */
    private static final class ReceivedSpy extends HotelEmails {
        private final List<Received> received = new ArrayList<>();
        private final List<BookingEmailId> ids = new ArrayList<>();
        private boolean refuseAsReadOnly;

        ReceivedSpy() {
            super(null, null, null, List.of());
        }

        @Override
        public void receive(BookingEmailId bookingEmailId, InboundEmail delivered, String htmlBody, Instant receivedAt) {
            if (refuseAsReadOnly) {
                throw new ReadOnlyModeException("read-only");
            }
            ids.add(bookingEmailId);
            received.add(new Received(delivered, htmlBody, receivedAt));
        }
    }
}
