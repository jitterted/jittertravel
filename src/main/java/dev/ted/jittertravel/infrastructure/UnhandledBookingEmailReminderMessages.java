package dev.ted.jittertravel.infrastructure;

import dev.ted.jittertravel.application.HotelEmailView;
import dev.ted.jittertravel.application.HotelEmailWords;
import dev.ted.jittertravel.domain.HotelCancellationRead;
import dev.ted.jittertravel.domain.HotelConfirmationRead;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The morning reminder's text, from {@code src/main/resources/email/hotel-email-reminder.txt}
 * (wording approved by Ted 2026-12-03; {@code docs/BookingEmailReconciliationPlan.md}, slice 3).
 * <p>
 * One line per email, in the order given: the day it arrived in the home zone, then its title in
 * the Schedule Problems card's own words ({@link HotelEmailWords}), then its nights in brackets when
 * a handler read any. A cancellation's stay state is left out (Ted): Hotel Emails, one click away,
 * shows it.
 * <p>
 * {@code hotelEmailsUrl} is absent, not a guess, when no {@code JITTERTRAVEL_BASE_URL} is set, and
 * the template then names the page instead of linking it.
 */
public class UnhandledBookingEmailReminderMessages {

    private static final DateTimeFormatter RECEIVED = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);

    private final EmailTemplates templates = new EmailTemplates();
    private final HotelEmailWords words = new HotelEmailWords();
    private final String baseUrl;
    private final ZoneId homeZone;

    public UnhandledBookingEmailReminderMessages(String baseUrl, ZoneId homeZone) {
        this.baseUrl = baseUrl == null ? "" : baseUrl.strip();
        this.homeZone = homeZone;
    }

    /** @param waiting the emails to list, oldest first; at least one */
    public EmailMessage reminder(List<HotelEmailView> waiting) {
        Map<String, Object> values = new HashMap<>();
        values.put("count", waiting.size());
        values.put("lines", waiting.stream().map(this::line).toList());
        hotelEmailsUrl().ifPresent(url -> values.put("hotelEmailsUrl", url));
        return templates.render("hotel-email-reminder", values);
    }

    /** "Dec 1: Fairfield Westbrook — confirmation from Marriott (for Wed, Dec 9 – Fri, Dec 11)". */
    private String line(HotelEmailView email) {
        return email.receivedAt().atZone(homeZone).format(RECEIVED) + ": " + named(email);
    }

    /** A cancellation is read before a confirmation, as the Hotel Emails row and the problem read it. */
    private String named(HotelEmailView email) {
        Optional<HotelCancellationRead> cancellation = email.cancellationRead();
        if (cancellation.isPresent()) {
            HotelCancellationRead read = cancellation.get();
            return words.cancellation(read.sender(), read.hotelName())
                   + " (for " + words.nights(read.checkIn(), read.checkOut()) + ")";
        }
        Optional<HotelConfirmationRead> confirmation = email.confirmationRead();
        if (confirmation.isPresent()) {
            HotelConfirmationRead read = confirmation.get();
            return words.confirmation(read.sender(), read.hotelName())
                   + " (for " + words.nights(read.checkIn(), read.checkOut()) + ")";
        }
        return words.notRecognized(email.subject(), email.senderName(), email.senderAddress());
    }

    private Optional<String> hotelEmailsUrl() {
        if (baseUrl.isEmpty()) {
            return Optional.empty();
        }
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        return Optional.of(base + "/hotel-emails");
    }
}
