package dev.ted.jittertravel.infrastructure;

/**
 * An email the app sends: a subject and a plain-text body, and nothing else (no HTML part). Who it
 * goes to is the sender's business — the family, or Ted for the email preview and the hotel email
 * reminder.
 */
public record EmailMessage(String subject, String textContent) {
}
