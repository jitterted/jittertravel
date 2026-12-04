package dev.ted.jittertravel.infrastructure;

import dev.ted.jittertravel.application.ExternalActionOutcomeUnknown;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.net.ConnectException;
import java.net.http.HttpTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class BrevoEmailClientTest {

    private static final FamilyMessage MESSAGE = new FamilyMessage("Ted booked a flight: SFO → LHR", "UA 195\nSFO → LHR");

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

    private BrevoEmailClient client(String apiKey, String recipient, String replyTo) {
        return new BrevoEmailClient(builder, apiKey, recipient, replyTo);
    }

    @Test
    void postsTheExactBodyWithTheApiKeyHeader() {
        server.expect(requestTo("https://api.brevo.com/v3/smtp/email"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("api-key", "secret-key"))
                .andExpect(content().json("""
                        {
                          "sender": {"name": "JitterTravel", "email": "notifications@jittertravel.com"},
                          "replyTo": {"email": "ted@example.com"},
                          "to": [{"email": "family@example.com"}],
                          "subject": "Ted booked a flight: SFO → LHR",
                          "textContent": "UA 195\\nSFO → LHR"
                        }
                        """, true))
                .andRespond(withSuccess());

        client("secret-key", "family@example.com", "ted@example.com").send(MESSAGE);

        server.verify();
    }

    @Test
    void aBlankReplyToOmitsTheObjectEntirelyRatherThanSendingAnEmptyAddress() {
        server.expect(requestTo("https://api.brevo.com/v3/smtp/email"))
                .andExpect(content().json("""
                        {
                          "sender": {"name": "JitterTravel", "email": "notifications@jittertravel.com"},
                          "to": [{"email": "family@example.com"}],
                          "subject": "Ted booked a flight: SFO → LHR",
                          "textContent": "UA 195\\nSFO → LHR"
                        }
                        """, true))
                .andRespond(withSuccess());

        client("secret-key", "family@example.com", "").send(MESSAGE);

        server.verify();
    }

    @Test
    void aNon2xxThrowsSoTheCommandCanBeMarkedFailed() {
        server.expect(requestTo("https://api.brevo.com/v3/smtp/email"))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        assertThatThrownBy(() -> client("secret-key", "family@example.com", "").send(MESSAGE))
                .isInstanceOf(EmailNotSent.class)
                .hasMessageContaining("502")
                .hasCauseInstanceOf(RestClientResponseException.class);
    }

    @ParameterizedTest(name = "{0} is worth another try: {1}")
    @CsvSource({
            "500, true",
            "502, true",
            "503, true",
            "429, true",
            "400, false",
            "401, false",
            "403, false",
    })
    void aRefusalSaysWhetherAnotherTryIsWorthIt(int status, boolean worthRetrying) {
        server.expect(requestTo("https://api.brevo.com/v3/smtp/email"))
                .andRespond(withStatus(HttpStatus.valueOf(status)));

        Throwable failure = catchThrowable(() -> client("secret-key", "family@example.com", "").send(MESSAGE));

        assertThat(failure)
                .isInstanceOf(EmailNotSent.class);
        assertThat(((EmailNotSent) failure).worthRetrying())
                .isEqualTo(worthRetrying);
    }

    @Test
    void aConnectionThatNeverOpenedIsCertainlyNotDeliveredAndWorthAnotherTry() {
        server.expect(requestTo("https://api.brevo.com/v3/smtp/email"))
                .andRespond(withException(new ConnectException("Connection refused")));

        Throwable failure = catchThrowable(() -> client("secret-key", "family@example.com", "").send(MESSAGE));

        assertThat(failure)
                .isInstanceOf(EmailNotSent.class);
        assertThat(((EmailNotSent) failure).worthRetrying())
                .isTrue();
    }

    @Test
    void noAnswerAfterTheRequestWentOutIsAnUnknownOutcome() {
        server.expect(requestTo("https://api.brevo.com/v3/smtp/email"))
                .andRespond(withException(new HttpTimeoutException("request timed out")));

        assertThatThrownBy(() -> client("secret-key", "family@example.com", "").send(MESSAGE))
                .as("It may have been delivered, so it must not read as a failure to send")
                .isInstanceOf(ExternalActionOutcomeUnknown.class)
                .hasMessageContaining("request timed out");
    }

    @Test
    void anUnconfiguredClientSendsNothingAndSaysSo() {
        assertThat(client("", "family@example.com", "").configured())
                .as("no key")
                .isFalse();
        assertThat(client("secret-key", "", "").configured())
                .as("no recipient")
                .isFalse();
        assertThat(client("  ", "family@example.com", "").configured())
                .as("a blank key is no key")
                .isFalse();
        assertThat(client("secret-key", "family@example.com", "").configured())
                .as("a reply-to is optional")
                .isTrue();

        assertThatThrownBy(() -> client("", "", "").send(MESSAGE))
                .isInstanceOf(IllegalStateException.class);
        server.verify();
    }

    @Test
    void sendToAddressesTheMailToTheGivenAddressAndNeverTheConfiguredRecipient() {
        server.expect(requestTo("https://api.brevo.com/v3/smtp/email"))
                .andExpect(content().json("""
                        {
                          "sender": {"name": "JitterTravel", "email": "notifications@jittertravel.com"},
                          "replyTo": {"email": "ted@example.com"},
                          "to": [{"email": "ted@example.com"}],
                          "subject": "Ted booked a flight: SFO → LHR",
                          "textContent": "UA 195\\nSFO → LHR"
                        }
                        """, true))
                .andRespond(withSuccess());

        client("secret-key", "family@example.com", "ted@example.com").sendTo("ted@example.com", MESSAGE);

        server.verify();
    }

    @Test
    void sendToNeedsAKeyAndAnAddressButNotAConfiguredRecipient() {
        assertThat(client("secret-key", "", "").hasKey()).isTrue();
        assertThat(client("", "family@example.com", "").hasKey()).isFalse();

        assertThatThrownBy(() -> client("", "family@example.com", "").sendTo("ted@example.com", MESSAGE))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> client("secret-key", "family@example.com", "").sendTo("  ", MESSAGE))
                .isInstanceOf(IllegalStateException.class);
        server.verify();
    }

    @Test
    void reportsTheRecipientItWillSendTo() {
        assertThat(client("secret-key", " family@example.com ", "").recipient())
                .isEqualTo("family@example.com");
    }
}
