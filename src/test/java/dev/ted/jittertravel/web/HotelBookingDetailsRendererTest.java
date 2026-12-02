package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.HotelBookingDetailsView;
import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.EmailMessageId;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.HotelEmailSender;
import dev.ted.jittertravel.domain.StayTotal;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class HotelBookingDetailsRendererTest {

    private static final ZoneId PACIFIC = ZoneId.of("America/Los_Angeles");
    private static final HotelBookingId STAY = HotelBookingId.of(UUID.fromString("33333333-3333-3333-3333-333333333333"));
    private static final String GMAIL = "pat@example.com";
    private static final HotelBookingDetailsView.LinkedEmail IHG_EMAIL = new HotelBookingDetailsView.LinkedEmail(
            new EmailMessageId("<6f8b-original@mta.example>"), "Holiday Inn Hotels & Resorts",
            "HolidayInn@tx.ihg.com", Instant.parse("2026-12-01T19:55:00Z"), HotelEmailSender.IHG, "61234567",
            new StayTotal(new BigDecimal("334.92"), "USD"));

    @Test
    void showsTheStayAsBooked() {
        String html = HotelBookingDetailsRenderer.render(stay(false, List.of()), GMAIL, PACIFIC);

        assertThat(html)
                .contains("<h1>Holiday Inn Lindenfeld - Bayside<span class=\"details-badge final\">Final</span></h1>")
                .contains("<p class=\"details-sub\">2 nights · Wed, Dec 9 – Fri, Dec 11, 2026</p>")
                .as("The address, and the map leaving the app")
                .contains("<dd>1200 Harbor View Road<br>Lindenfeld, CA 92000, US<br><a href=\"https://maps.example/x\" "
                          + "target=\"_blank\" rel=\"noopener\" class=\"details-link\">Open in Google Maps "
                          + "<span aria-hidden=\"true\">&#8599;</span></a></dd>")
                .as("The reading width is on the content, so the nav bar spans the window like every page's")
                .contains("<div class=\"page\"><nav class=\"view-nav\">")
                .contains("<div class=\"details-body\"><h1>")
                .doesNotContain(".page { max-width")
                .as("Times in the hotel's zone, which is named")
                .contains("<dd>Wed, Dec 9, 2026, 3:00 PM <span class=\"details-zone\">PST</span></dd>")
                .contains("<dd>until Thu, Dec 3, 6:00 PM</dd>")
                .as("The actions name the booking, so Cancel cannot read as 'close this page'")
                .containsPattern("<a href=\"/booked-hotels/33333333-3333-3333-3333-333333333333\" class=\"details-edit\">"
                                 + "<svg [^>]*>.*?</svg>Edit booking</a>")
                .containsPattern("<a href=\"/booked-hotels/33333333-3333-3333-3333-333333333333/cancel\" class=\"details-cancel\">"
                                 + "<svg [^>]*>.*?</svg>Cancel booking</a>")
                .as("Nothing linked, so nothing from an email: absent, not empty")
                .doesNotContain("<dt>Total</dt>")
                .doesNotContain("<dt>Confirmation</dt>")
                .doesNotContain("<h2 class=\"details-emails-title\">")
                .as("No number, so no copy script")
                .doesNotContain("document.getElementById('details-copy')");
    }

    @Test
    void aLinkedConfirmationAddsTotalSenderNumberAndTheWayToTheEmail() {
        String html = HotelBookingDetailsRenderer.render(stay(false, List.of(IHG_EMAIL)), GMAIL, PACIFIC);

        assertThat(html)
                .contains("<dt>Total</dt><dd>334.92 USD</dd>")
                .contains("<dt>Booked via</dt><dd>IHG</dd>")
                .as("The number with its Copy button, for the Gmail app's search on the iPad")
                .contains("<span id=\"details-confirmation\">61234567</span>"
                          + "<button id=\"details-copy\" type=\"button\" class=\"details-copy\">Copy</button>")
                .as("Its live region is in the page from the start, empty, never `hidden`")
                .contains("<span id=\"details-copied\" class=\"details-copied\" role=\"status\"></span>")
                .as("And the email itself, for the Mac")
                .contains("<a href=\"https://mail.google.com/mail/?authuser=pat%40example.com#search/rfc822msgid%3A"
                          + "6f8b-original%40mta.example\" target=\"_blank\" rel=\"noopener\" class=\"details-link\">"
                          + "Open the IHG email in Gmail <span aria-hidden=\"true\">&#8599;</span></a>")
                .contains("<h2 class=\"details-emails-title\">Hotel emails</h2>")
                .contains("<span class=\"details-chip\">Confirmation</span>via IHG · received 1 Dec, 11:55")
                .contains("document.getElementById('details-copy')");
    }

    @Test
    void withNoGmailAccountConfiguredThereAreNoGmailLinksButTheCopyStays() {
        String html = HotelBookingDetailsRenderer.render(stay(false, List.of(IHG_EMAIL)), "", PACIFIC);

        assertThat(html)
                .doesNotContain("mail.google.com")
                .contains("<button id=\"details-copy\"");
    }

    @Test
    void aCancelledStayHasItsReasonAndNoActionsOrMap() {
        String html = HotelBookingDetailsRenderer.render(stay(true, List.of()), GMAIL, PACIFIC);

        assertThat(html)
                .contains("<span class=\"details-badge canceled\">Canceled</span>")
                .contains("<dt>Canceled</dt><dd>found cheaper</dd>")
                .doesNotContain("<div class=\"details-actions\">")
                .doesNotContain("Open in Google Maps");
    }

    @Test
    void theGmailLinkSearchesByTheOriginalMessageIdWithoutItsBrackets() {
        assertThat(HotelBookingDetailsRenderer.gmailUrl(new EmailMessageId("<HP2v7@res-marriott.com>"), "pat@example.com"))
                .isEqualTo("https://mail.google.com/mail/?authuser=pat%40example.com#search/rfc822msgid%3AHP2v7%40res-marriott.com");
    }

    private static HotelBookingDetailsView stay(boolean cancelled, List<HotelBookingDetailsView.LinkedEmail> emails) {
        return new HotelBookingDetailsView(STAY, "Holiday Inn Lindenfeld - Bayside",
                new Address("1200 Harbor View Road", "Lindenfeld", "CA", "92000", "US", "Lindenfeld"),
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 12, 9, 15, 0), PACIFIC),
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 12, 11, 11, 0), PACIFIC),
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 12, 3, 18, 0), PACIFIC),
                BookingIntent.FINAL, "https://maps.example/x", cancelled, cancelled ? "found cheaper" : "", emails);
    }
}
