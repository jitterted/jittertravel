package dev.ted.jittertravel.domain;

/**
 * The {@code Message-ID} header the <em>original</em> sender gave an email, angle brackets
 * included, e.g. {@code <HP2v7…@res-marriott.com>}. Not one of our ids: the hotel minted it.
 * <p>
 * It is what makes a delivery a duplicate. Brevo may retry a webhook, and a booking can arrive
 * twice (forwarded by hand, then again by a Gmail filter); both carry the same original id, so the
 * second is recorded as nothing. Trimmed here because it is compared (see CLAUDE.md, "Typed text is
 * normalized where it lands").
 */
public record EmailMessageId(String value) {
    public EmailMessageId {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("An email's Message-ID is required");
        }
        value = value.trim();
    }
}
