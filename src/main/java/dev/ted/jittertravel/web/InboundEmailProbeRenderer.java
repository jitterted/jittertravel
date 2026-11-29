package dev.ted.jittertravel.web;

import j2html.tags.DomContent;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

import static j2html.TagCreator.*;

/**
 * The OWNER-only readout of {@link InboundEmailProbeLog}: each delivery's arrival time, its request
 * headers and its body, the body pretty-printed when it is JSON and shown verbatim when it is not.
 * Nothing is interpreted, because the point of the page is to see what Brevo actually sends.
 */
class InboundEmailProbeRenderer {

    private static final DateTimeFormatter WHEN =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter FILE_WHEN =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    /* A body is one long line of JSON as sent; pre-wrap keeps it inside the page rather than
       scrolling sideways, and break-word is what wraps a long token or URL with no spaces in it. */
    private static final String CSS = """
            .delivery { margin-bottom: 2rem; }
            .delivery pre {
                white-space: pre-wrap;
                overflow-wrap: anywhere;
                background: var(--header-bg);
                border: 1px solid var(--border-color);
                padding: 0.75rem;
            }
            .delivery a.download { color: var(--accent-color); text-decoration: underline; }
            .delivery table { border-collapse: collapse; }
            .delivery td { padding: 0.15rem 0.75rem 0.15rem 0; vertical-align: top; overflow-wrap: anywhere; }
            """;

    private final JsonMapper prettyMapper;

    InboundEmailProbeRenderer(JsonMapper jsonMapper) {
        this.prettyMapper = jsonMapper.rebuild().enable(SerializationFeature.INDENT_OUTPUT).build();
    }

    String render(boolean enabled, List<InboundEmailProbeLog.Delivery> deliveries) {
        return "<!DOCTYPE html>\n" + html(
                Page.head("Inbound Email Probe", CSS),
                body(div().withClass("page").with(
                        Page.viewNav(Page.NavAudience.OWNER, InboundEmailProbeController.PAGE),
                        p(a("← Settings").withHref("/admin/settings")),
                        h1("Inbound Email Probe"),
                        p(enabled
                                ? "The webhook is on. The last " + InboundEmailProbeLog.CAPACITY
                                  + " deliveries since the app started are shown, newest first, and are"
                                  + " forgotten on restart."
                                : "The webhook is off: JITTERTRAVEL_INBOUND_EMAIL_TOKEN is not set, so every"
                                  + " delivery is refused."),
                        deliveries.isEmpty()
                                ? p("Nothing has arrived since the app started.")
                                : each(deliveries, this::delivery)
                ))
        ).render();
    }

    private DomContent delivery(InboundEmailProbeLog.Delivery delivery) {
        return section().withClass("delivery").with(
                h2(WHEN.format(delivery.receivedAt())),
                p(a("Download JSON").withClass("download")
                          .withHref(downloadHref(delivery))
                          .attr("download", fileName(delivery))),
                h3("Request headers"),
                table(tbody(each(delivery.headers(), header ->
                        tr(td(header.getKey()), td(header.getValue()))))),
                h3("Body"),
                pre(pretty(delivery.body())));
    }

    /** The body as sent, as a file: {@link InboundEmailProbeController#download}. */
    static String downloadHref(InboundEmailProbeLog.Delivery delivery) {
        return InboundEmailProbeController.PAGE + "/" + delivery.receivedAt().toEpochMilli() + ".json";
    }

    /** "brevo-delivery-2026-11-29T055038Z.json": sorts by arrival, and says what it is. */
    static String fileName(InboundEmailProbeLog.Delivery delivery) {
        return "brevo-delivery-" + FILE_WHEN.format(delivery.receivedAt()) + ".json";
    }

    private String pretty(String body) {
        if (body.isBlank()) {
            return "(empty)";
        }
        try {
            JsonNode tree = prettyMapper.readTree(body);
            return prettyMapper.writeValueAsString(tree);
        } catch (JacksonException notJson) {
            return body;
        }
    }
}
