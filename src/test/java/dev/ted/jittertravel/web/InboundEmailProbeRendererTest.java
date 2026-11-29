package dev.ted.jittertravel.web;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class InboundEmailProbeRendererTest {

    private final InboundEmailProbeRenderer renderer = new InboundEmailProbeRenderer(JsonMapper.builder().build());

    private static InboundEmailProbeLog.Delivery delivery(String body) {
        return new InboundEmailProbeLog.Delivery(Instant.parse("2026-11-24T09:30:00Z"),
                List.of(Map.entry("User-Agent", "Brevo-Inbound")), body);
    }

    @Test
    void showsArrivalTimeHeadersAndPrettyPrintedJson() {
        String html = renderer.render(true, List.of(delivery("{\"items\":[{\"Subject\":\"Booking confirmed\"}]}")));

        assertThat(html)
                .as("The arrival time, labelled as UTC")
                .contains("<h2>2026-11-24 09:30:00 UTC</h2>");
        assertThat(html)
                .as("Each header as a name/value row")
                .contains("<tr><td>User-Agent</td><td>Brevo-Inbound</td></tr>");
        assertThat(html)
                .as("JSON is indented, so a field sits on its own line")
                .contains("\n    &quot;Subject&quot; : &quot;Booking confirmed&quot;\n");
    }

    @Test
    void eachDeliveryLinksToItsBodyAsAFile() {
        String html = renderer.render(true, List.of(delivery("{}")));

        assertThat(html)
                .contains("<a class=\"download\" href=\"/admin/inbound-email-probe/1795512600000.json\""
                          + " download=\"brevo-delivery-2026-11-24T093000Z.json\">Download JSON</a>");
    }

    @Test
    void aBodyThatIsNotJsonIsShownVerbatimAndEscaped() {
        String html = renderer.render(true, List.of(delivery("<script>alert(1)</script> not json")));

        assertThat(html)
                .as("Email content is text, never markup")
                .contains("<pre>&lt;script&gt;alert(1)&lt;/script&gt; not json</pre>")
                .doesNotContain("<script>alert(1)</script>");
    }

    @Test
    void aDeliveryWithNoBodySaysSo() {
        String html = renderer.render(true, List.of(delivery("")));

        assertThat(html)
                .as("An empty body is named, not shown as an empty box")
                .contains("<pre>(empty)</pre>");
    }

    @Test
    void saysWhenTheWebhookIsOffAndNothingHasArrived() {
        String html = renderer.render(false, List.of());

        assertThat(html)
                .as("The off state names the variable that turns it on")
                .contains("<p>The webhook is off: JITTERTRAVEL_INBOUND_EMAIL_TOKEN is not set, so every delivery is refused.</p>");
        assertThat(html)
                .as("The empty state")
                .contains("<p>Nothing has arrived since the app started.</p>");
    }
}
