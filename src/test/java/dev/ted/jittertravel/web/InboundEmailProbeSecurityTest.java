package dev.ted.jittertravel.web;

import dev.ted.jittertravel.infrastructure.SecurityConfig;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.security.web.authentication.rememberme.PersistentTokenRepository;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The webhook through the real security chain, the way Brevo calls it: anonymous, with no session,
 * no CSRF token and no {@code csrf()} shortcut. Each test sends its own marker and looks only for
 * that, because the log is shared by every test in this context and the methods run in any order.
 */
@Tag("spring")
@WebMvcTest(InboundEmailProbeController.class)
@Import({SecurityConfig.class, InboundEmailProbeLog.class})
@TestPropertySource(properties = {"TED_PASSWORD=testpass", "FAMILY_PASSWORD=testpass",
                                  "REMEMBER_ME_KEY=test-remember-me-key",
                                  "jittertravel.inbound-email.token=probe-token-for-tests"})
class InboundEmailProbeSecurityTest {

    @TestConfiguration
    static class TestBeans {
        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2026-11-24T09:30:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired
    MockMvcTester mockMvc;

    @Autowired
    InboundEmailProbeLog log;

    @MockitoBean
    PersistentTokenRepository persistentTokenRepository;

    private static String marker() {
        return "marker-" + UUID.randomUUID();
    }

    @Test
    void brevoCanDeliverWithNoSessionAndNoCsrfToken() {
        String marker = marker();

        assertThat(mockMvc.post().uri("/inbound/brevo/probe-token-for-tests")
                .with(SecurityMockMvcRequestPostProcessors.anonymous())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"items\":[{\"Subject\":\"" + marker + "\"}]}"))
                .as("Accepted, not bounced to /login or refused for a missing CSRF token")
                .hasStatusOk();
        assertThat(log.deliveries())
                .as("The delivery was recorded")
                .anyMatch(delivery -> delivery.body().contains(marker));
    }

    @Test
    void aWrongTokenIs404ThroughTheChainToo() {
        String marker = marker();

        assertThat(mockMvc.post().uri("/inbound/brevo/guessed")
                .with(SecurityMockMvcRequestPostProcessors.anonymous())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"items\":[{\"Subject\":\"" + marker + "\"}]}"))
                .as("A wrong token looks like no endpoint at all")
                .hasStatus(404);
        assertThat(log.deliveries())
                .as("Nothing recorded for a refused delivery")
                .noneMatch(delivery -> delivery.body().contains(marker));
    }

    @Test
    void theOwnerSeesWhatArrived() {
        String marker = marker();
        mockMvc.post().uri("/inbound/brevo/probe-token-for-tests")
                .with(SecurityMockMvcRequestPostProcessors.anonymous())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"items\":[{\"Subject\":\"" + marker + "\"}]}")
                .exchange();

        assertThat(mockMvc.get().uri(InboundEmailProbeController.PAGE)
                .with(SecurityMockMvcRequestPostProcessors.user("ted").roles("OWNER")))
                .as("The owner's page shows the delivery's body")
                .hasStatusOk()
                .bodyText()
                .contains("&quot;Subject&quot; : &quot;" + marker + "&quot;");
    }

    @Test
    void noOneButTheOwnerSeesWhatArrived() {
        assertThat(mockMvc.get().uri(InboundEmailProbeController.PAGE)
                .with(SecurityMockMvcRequestPostProcessors.anonymous()))
                .as("Anonymous is sent to log in")
                .hasStatus3xxRedirection()
                .hasHeader("Location", "/login");
        assertThat(mockMvc.get().uri(InboundEmailProbeController.PAGE)
                .with(SecurityMockMvcRequestPostProcessors.user("family").roles("FAMILY")))
                .as("Family is sent home")
                .hasStatus3xxRedirection()
                .hasHeader("Location", "/");
    }
}
