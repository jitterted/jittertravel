package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.BookingEmailId;

import java.time.Instant;
import java.util.Optional;

/**
 * The text of booking emails no handler recognised, kept <strong>outside the event log</strong>
 * until the email is accounted for ({@code docs/BookingEmailReconciliationPlan.md} D13). It is what
 * the prompt for writing a handler carries, and nothing else reads it.
 * <p>
 * An input staging area, not a read model: it is not rebuilt from events, not in backups, and a
 * restore loses whatever was pending (Ted re-forwards those few). Reachable only from OWNER pages and
 * the inbound webhook.
 */
public interface BookingEmailSources {

    /** The email exactly as delivered: the forward's text body and HTML body, either may be blank. */
    record Source(Instant receivedAt, String textBody, String htmlBody) {
        public Source {
            textBody = textBody == null ? "" : textBody;
            htmlBody = htmlBody == null ? "" : htmlBody;
        }
    }

    void keep(BookingEmailId bookingEmailId, Source source);

    Optional<Source> find(BookingEmailId bookingEmailId);

    /** Deleting one that is not there is not an error. */
    void delete(BookingEmailId bookingEmailId);
}
