package dev.ted.jittertravel.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The token gate and what a delivery records, on the controller itself. The security chain (that
 * Brevo reaches the endpoint with no session and no CSRF token, and that only the owner sees what
 * arrived) is {@link InboundEmailProbeSecurityTest}.
 */
class InboundEmailProbeControllerTest {

    private static final Instant NOW = Instant.parse("2026-11-24T09:30:00Z");

    private final InboundEmailProbeLog log = new InboundEmailProbeLog();

    private InboundEmailProbeController controller(String configuredToken) {
        return new InboundEmailProbeController(log, Clock.fixed(NOW, ZoneOffset.UTC), JsonMapper.builder().build(),
                configuredToken);
    }

    private static HttpHeaders headers() {
        HttpHeaders headers = new HttpHeaders();
        headers.add("Content-Type", "application/json");
        headers.add("X-Test", "first");
        headers.add("X-Test", "second");
        return headers;
    }

    @Test
    void aDeliveryWithTheConfiguredTokenIsAcceptedAndRecorded() {
        ResponseEntity<Void> response = controller("s3cret-token-value")
                .receive("s3cret-token-value", headers(), "{\"items\":[]}");

        assertThat(response.getStatusCode())
                .as("Brevo is told the delivery arrived")
                .isEqualTo(HttpStatus.OK);
        assertThat(log.deliveries())
                .as("One delivery recorded")
                .hasSize(1);
        InboundEmailProbeLog.Delivery delivery = log.deliveries().getFirst();
        assertThat(delivery.receivedAt())
                .as("Arrival time comes from the injected clock")
                .isEqualTo(NOW);
        assertThat(delivery.body())
                .as("The body is kept exactly as sent")
                .isEqualTo("{\"items\":[]}");
        assertThat(delivery.headers())
                .as("Every header value is kept, a repeated header once per value")
                .extracting(entry -> entry.getKey() + "=" + entry.getValue())
                .contains("Content-Type=application/json", "X-Test=first", "X-Test=second");
    }

    @Test
    void aWrongTokenIs404AndRecordsNothing() {
        ResponseEntity<Void> response = controller("s3cret-token-value")
                .receive("guessed", headers(), "{\"items\":[]}");

        assertThat(response.getStatusCode())
                .as("A wrong token looks like no endpoint at all")
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(log.deliveries())
                .as("Nothing recorded for a refused delivery")
                .isEmpty();
    }

    @Test
    void withNoTokenConfiguredEveryDeliveryIs404EvenAnEmptyToken() {
        ResponseEntity<Void> response = controller("").receive("", headers(), "{\"items\":[]}");

        assertThat(response.getStatusCode())
                .as("An unset token switches the endpoint off rather than matching an empty one")
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(log.deliveries())
                .as("Nothing recorded while the endpoint is off")
                .isEmpty();
    }

    @Test
    void thePageSaysWhetherTheWebhookIsOn() {
        assertThat(controller("s3cret-token-value").page().getBody())
                .as("With a token configured")
                .contains("<p>The webhook is on.");
        assertThat(controller("").page().getBody())
                .as("With no token configured")
                .contains("<p>The webhook is off:");
    }

    @Test
    void aDeliveryDownloadsAsTheBodyExactlyAsSent() {
        controller("s3cret-token-value").receive("s3cret-token-value", headers(), "{\"items\":[ ]}");

        ResponseEntity<String> download = controller("s3cret-token-value").download(NOW.toEpochMilli());

        assertThat(download.getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(download.getBody())
                .as("byte for byte, not the page's pretty-printed copy")
                .isEqualTo("{\"items\":[ ]}");
        assertThat(download.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION))
                .as("saved as a file named for when it arrived")
                .isEqualTo("attachment; filename=\"brevo-delivery-2026-11-24T093000Z.json\"");
        assertThat(download.getHeaders().getContentType())
                .hasToString("application/json;charset=UTF-8");
    }

    @Test
    void aDeliveryNoLongerHeldIs404() {
        controller("s3cret-token-value").receive("s3cret-token-value", headers(), "{}");

        assertThat(controller("s3cret-token-value").download(NOW.toEpochMilli() + 1).getStatusCode())
                .as("forgotten on restart, or pushed out by newer ones")
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void aDeliveryWithNoBodyIsRecordedAsEmpty() {
        controller("s3cret-token-value").receive("s3cret-token-value", headers(), null);

        assertThat(log.deliveries())
                .as("One delivery recorded")
                .hasSize(1);
        assertThat(log.deliveries().getFirst().body())
                .as("A missing body is stored as empty, never null")
                .isEmpty();
    }
}
