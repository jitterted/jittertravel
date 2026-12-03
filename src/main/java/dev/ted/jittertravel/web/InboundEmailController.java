package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.HotelEmails;
import dev.ted.jittertravel.application.InboundEmail;
import dev.ted.jittertravel.application.RecentDeliveries;
import dev.ted.jittertravel.application.ReadOnlyModeException;
import dev.ted.jittertravel.domain.BookingEmailId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Brevo's inbound-parsing webhook: every email forwarded to an address at
 * {@code inbound.jittertravel.com} arrives here as JSON and is received by {@link HotelEmails}
 * ({@code docs/BookingEmailReconciliationPlan.md} D5, slice 1). Replaced the slice-0 probe, which
 * only showed what arrived.
 * <p>
 * <strong>The URL token is the only credential.</strong> Brevo documents no signing for inbound
 * calls, so the webhook URL carries a configured secret ({@code jittertravel.inbound-email.token}),
 * compared in constant time, the same arrangement as {@link CalendarFeedController}. <strong>Absent
 * ⇒ the endpoint is off and every request 404s</strong>, as does a wrong token: a stranger learns
 * nothing about whether the endpoint exists. {@code SecurityConfig} permits the path and exempts it
 * from CSRF, because Brevo has neither a login session nor a token to send; the gate is here.
 * <p>
 * <strong>It renders nothing back.</strong> A status code only: 200 when every item was received
 * (a repeat of one already received counts), 400 for a body that is not Brevo's JSON, 503 in
 * read-only mode so Brevo may try again later.
 */
@Controller
public class InboundEmailController {

    private final HotelEmails hotelEmails;
    private final RecentDeliveries recentDeliveries;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final String configuredToken;

    public InboundEmailController(HotelEmails hotelEmails, RecentDeliveries recentDeliveries,
                                  JsonMapper jsonMapper, Clock clock,
                                  @Value("${jittertravel.inbound-email.token:}") String configuredToken) {
        this.hotelEmails = hotelEmails;
        this.recentDeliveries = recentDeliveries;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
        this.configuredToken = configuredToken;
    }

    @PostMapping("/inbound/brevo/{token}")
    public ResponseEntity<Void> receive(@PathVariable String token,
                                        @RequestBody(required = false) String body) {
        if (!tokenValid(token)) {
            return ResponseEntity.notFound().build();
        }
        JsonNode items;
        try {
            items = jsonMapper.readTree(body == null ? "" : body).path("items");
        } catch (JacksonException notJson) {
            return ResponseEntity.badRequest().build();
        }
        if (!items.isArray()) {
            return ResponseEntity.badRequest().build();
        }
        Instant receivedAt = clock.instant();
        try {
            for (JsonNode item : items) {
                // The id is minted here, at the boundary; the service mints nothing.
                BookingEmailId bookingEmailId = BookingEmailId.of(UUID.randomUUID());
                hotelEmails.receive(bookingEmailId, inboundEmail(item), text(item.path("RawHtmlBody")), receivedAt);
                // After the receive, so a refused delivery is not offered for download.
                recentDeliveries.keep(bookingEmailId, item.toPrettyString());
            }
        } catch (ReadOnlyModeException readOnly) {
            return ResponseEntity.status(503).build();
        }
        return ResponseEntity.ok().build();
    }

    /**
     * Brevo's item, field names as its payload spells them. {@code References} is only under
     * {@code Headers}, a flat map holding one string per header.
     */
    private static InboundEmail inboundEmail(JsonNode item) {
        return new InboundEmail(
                text(item.path("MessageId")),
                text(item.path("InReplyTo")),
                text(item.path("Headers").path("References")),
                text(item.path("From").path("Name")),
                text(item.path("From").path("Address")),
                text(item.path("Subject")),
                text(item.path("RawTextBody")));
    }

    private static String text(JsonNode value) {
        return value.isString() ? value.asString() : "";
    }

    private boolean tokenValid(String provided) {
        if (configuredToken.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(configuredToken.getBytes(StandardCharsets.UTF_8),
                provided.getBytes(StandardCharsets.UTF_8));
    }
}
