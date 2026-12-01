package dev.ted.jittertravel.infrastructure;

import dev.ted.jittertravel.application.BookingEmailSources;
import dev.ted.jittertravel.domain.BookingEmailId;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("spring")
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JdbcBookingEmailSources.class)
class JdbcBookingEmailSourcesTest extends AbstractTestcontainerIntegrationTest {

    private static final BookingEmailId EMAIL = BookingEmailId.of(UUID.fromString("11111111-1111-1111-1111-111111111111"));
    private static final BookingEmailSources.Source SOURCE = new BookingEmailSources.Source(
            Instant.parse("2026-12-01T19:55:35Z"), "Arrival‌ 3 Mar 2027\r\n", "<p>Arrival</p>");

    @Autowired
    private JdbcBookingEmailSources sources;

    @Test
    void aKeptEmailReadsBackExactlyAsDelivered() {
        sources.keep(EMAIL, SOURCE);

        assertThat(sources.find(EMAIL))
                .as("Invisible characters and line endings intact, for the handler that will read it")
                .hasValue(SOURCE);
    }

    @Test
    void deletingRemovesItAndDeletingAgainIsNoError() {
        sources.keep(EMAIL, SOURCE);

        sources.delete(EMAIL);
        sources.delete(EMAIL);

        assertThat(sources.find(EMAIL))
                .as("Gone")
                .isEmpty();
    }

    @Test
    void keepingTheSameEmailTwiceKeepsTheFirst() {
        sources.keep(EMAIL, SOURCE);
        sources.keep(EMAIL, new BookingEmailSources.Source(Instant.parse("2026-12-02T00:00:00Z"), "later", ""));

        assertThat(sources.find(EMAIL))
                .as("An id is minted once per delivery, so a second keep is a retry, not new text")
                .hasValue(SOURCE);
    }
}
