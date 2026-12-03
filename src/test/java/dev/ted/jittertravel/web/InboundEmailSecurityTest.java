package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.HotelEmails;
import dev.ted.jittertravel.application.RecentDeliveries;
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
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

/**
 * The webhook through the real security chain: Brevo has no session and no CSRF token, so the path
 * must be open to it, and the URL token must still be the gate. The parsing itself is
 * {@link InboundEmailControllerTest}'s.
 */
@Tag("spring")
@WebMvcTest(InboundEmailController.class)
@Import({SecurityConfig.class, RecentDeliveries.class})
@TestPropertySource(properties = {"TED_PASSWORD=testpass", "FAMILY_PASSWORD=testpass",
                                  "REMEMBER_ME_KEY=test-remember-me-key",
                                  "jittertravel.inbound-email.token=inbound-token-for-tests"})
class InboundEmailSecurityTest {

    @TestConfiguration
    static class TestBeans {
        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2026-12-01T19:55:35Z"), ZoneOffset.UTC);
        }

        @Bean
        JsonMapper jsonMapper() {
            return JsonMapper.builder().build();
        }
    }

    @Autowired
    MockMvcTester mockMvc;

    @MockitoBean
    HotelEmails hotelEmails;

    @MockitoBean
    PersistentTokenRepository persistentTokenRepository;

    @Test
    void brevoCanDeliverWithNoSessionAndNoCsrfToken() {
        assertThat(mockMvc.post().uri("/inbound/brevo/inbound-token-for-tests")
                .with(SecurityMockMvcRequestPostProcessors.anonymous())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"items\":[{\"MessageId\":\"<m@hotel.example>\",\"Subject\":\"Your booking\"}]}"))
                .as("Accepted, not bounced to /login or refused for a missing CSRF token")
                .hasStatusOk();
        then(hotelEmails).should().receive(any(), any(), anyString(), any());
    }

    @Test
    void aWrongTokenIs404ThroughTheChainToo() {
        assertThat(mockMvc.post().uri("/inbound/brevo/guessed")
                .with(SecurityMockMvcRequestPostProcessors.anonymous())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"items\":[{\"MessageId\":\"<m@hotel.example>\"}]}"))
                .as("A wrong token looks like no endpoint at all")
                .hasStatus(404);
        then(hotelEmails).should(never()).receive(any(), any(), any(), any());
    }
}
