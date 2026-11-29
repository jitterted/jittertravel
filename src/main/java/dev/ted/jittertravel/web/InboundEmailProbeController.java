package dev.ted.jittertravel.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.List;
import java.util.Map;

/**
 * A probe for Brevo's inbound parsing webhook: it accepts whatever Brevo POSTs and shows it,
 * unprocessed, on {@code /admin/inbound-email-probe}, so the payload's real shape, the headers that
 * arrive with it and whether the original {@code Message-ID} survives Gmail's forwarding can be read
 * off a real delivery ({@code docs/BookingEmailReconciliationPlan.md} D5, slice 0).
 * <p>
 * <strong>The URL token is the only credential.</strong> Brevo documents no signing for inbound
 * calls, so the webhook URL carries a configured secret ({@code jittertravel.inbound-email.token}),
 * compared in constant time, the same arrangement as {@link CalendarFeedController}. <strong>Absent
 * ⇒ the endpoint is off and every request 404s</strong>, as does a wrong token: a stranger learns
 * nothing about whether the endpoint exists. {@code SecurityConfig} permits the path and exempts it
 * from CSRF, because Brevo has neither a login session nor a token to send; the gate is here.
 */
@Controller
public class InboundEmailProbeController {

    static final String PAGE = "/admin/inbound-email-probe";

    private static final MediaType HTML = new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8);

    private final InboundEmailProbeLog log;
    private final InboundEmailProbeRenderer renderer;
    private final Clock clock;
    private final String configuredToken;

    public InboundEmailProbeController(InboundEmailProbeLog log, Clock clock, JsonMapper jsonMapper,
                                       @Value("${jittertravel.inbound-email.token:}") String configuredToken) {
        this.log = log;
        this.renderer = new InboundEmailProbeRenderer(jsonMapper);
        this.clock = clock;
        this.configuredToken = configuredToken;
    }

    @PostMapping("/inbound/brevo/{token}")
    public ResponseEntity<Void> receive(@PathVariable String token,
                                        @RequestHeader HttpHeaders headers,
                                        @RequestBody(required = false) String body) {
        if (!tokenValid(token)) {
            return ResponseEntity.notFound().build();
        }
        log.record(new InboundEmailProbeLog.Delivery(clock.instant(), headerList(headers),
                body == null ? "" : body));
        return ResponseEntity.ok().build();
    }

    @GetMapping(PAGE)
    public ResponseEntity<String> page() {
        return ResponseEntity.ok().contentType(HTML)
                .body(renderer.render(!configuredToken.isBlank(), log.deliveries()));
    }

    /**
     * One delivery's body exactly as Brevo sent it, as a file to save (Ted, 2026-11-28): copying it
     * off the page loses nothing but is clumsy for a 60 KB body, and a file can be handed to whoever
     * writes the parser. Named by its arrival instant rather than its place in the list, because the
     * list shifts each time another delivery arrives. A delivery forgotten since (a restart, or ten
     * newer ones) is 404. Under {@code /admin/**}, so OWNER-only like the page.
     */
    @GetMapping(PAGE + "/{receivedAtMillis}.json")
    public ResponseEntity<String> download(@PathVariable long receivedAtMillis) {
        return log.deliveries().stream()
                .filter(delivery -> delivery.receivedAt().toEpochMilli() == receivedAtMillis)
                .findFirst()
                .map(delivery -> ResponseEntity.ok()
                        .contentType(new MediaType(MediaType.APPLICATION_JSON, StandardCharsets.UTF_8))
                        .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                                .filename(InboundEmailProbeRenderer.fileName(delivery))
                                .build().toString())
                        .body(delivery.body()))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    private static List<Map.Entry<String, String>> headerList(HttpHeaders headers) {
        return headers.headerSet().stream()
                .flatMap(header -> header.getValue().stream().map(value -> Map.entry(header.getKey(), value)))
                .toList();
    }

    private boolean tokenValid(String provided) {
        if (configuredToken.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(configuredToken.getBytes(StandardCharsets.UTF_8),
                provided.getBytes(StandardCharsets.UTF_8));
    }
}
