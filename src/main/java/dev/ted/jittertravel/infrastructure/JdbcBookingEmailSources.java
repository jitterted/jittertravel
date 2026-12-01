package dev.ted.jittertravel.infrastructure;

import dev.ted.jittertravel.application.BookingEmailSources;
import dev.ted.jittertravel.domain.BookingEmailId;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.Optional;

/**
 * {@link BookingEmailSources} in the {@code booking_email_source} table ({@code schema.sql}).
 * Outside the event log on purpose; see that interface.
 */
@Repository
public class JdbcBookingEmailSources implements BookingEmailSources {

    private final JdbcClient jdbcClient;

    public JdbcBookingEmailSources(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public void keep(BookingEmailId bookingEmailId, Source source) {
        jdbcClient.sql("""
                        INSERT INTO booking_email_source (booking_email_id, received_at, text_body, html_body)
                        VALUES (:id, :receivedAt, :textBody, :htmlBody)
                        ON CONFLICT (booking_email_id) DO NOTHING
                        """)
                .param("id", bookingEmailId.id())
                .param("receivedAt", Timestamp.from(source.receivedAt()))
                .param("textBody", source.textBody())
                .param("htmlBody", source.htmlBody())
                .update();
    }

    @Override
    public Optional<Source> find(BookingEmailId bookingEmailId) {
        return jdbcClient.sql("""
                        SELECT received_at, text_body, html_body FROM booking_email_source
                        WHERE booking_email_id = :id
                        """)
                .param("id", bookingEmailId.id())
                .query((row, rowNumber) -> new Source(
                        row.getTimestamp("received_at").toInstant(),
                        row.getString("text_body"),
                        row.getString("html_body")))
                .optional();
    }

    @Override
    public void delete(BookingEmailId bookingEmailId) {
        jdbcClient.sql("DELETE FROM booking_email_source WHERE booking_email_id = :id")
                .param("id", bookingEmailId.id())
                .update();
    }
}
