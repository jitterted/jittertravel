package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.HotelBookingDetailsView;
import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.EmailMessageId;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.HotelEmailSender;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The confirmation number's Copy button ({@link HotelBookingDetailsRenderer#COPY_SCRIPT}). The
 * clipboard is stubbed after the page loads: init scripts do not run for {@code setContent}, and
 * the script reaches for the clipboard only when tapped.
 */
class HotelBookingDetailsCopyJsTest extends JsBehaviorTest {

    @Test
    void copyingWritesTheNumberAndSaysSo() {
        loadRendered(page());
        clipboard("text => { window.copied = text; return Promise.resolve(); }");

        page.locator("#details-copy").click();

        assertThat(page.evaluate("window.copied"))
                .isEqualTo("61234567");
        assertThat(page.locator("#details-copied").textContent())
                .isEqualTo("Copied");
        assertThat(page.locator("#details-copied").isVisible())
                .isTrue();
    }

    @Test
    void aRefusedCopySelectsTheNumberAndSaysSo() {
        loadRendered(page());
        clipboard("text => { window.refused = text; return Promise.reject(new Error('denied')); }");

        page.locator("#details-copy").click();

        assertThat(page.evaluate("window.refused"))
                .as("The stub was the clipboard the script met")
                .isEqualTo("61234567");
        assertThat(page.locator("#details-copied").textContent())
                .isEqualTo("Selected: copy it from the menu");
        assertThat(page.evaluate("window.getSelection().toString()"))
                .as("Ready to copy by hand")
                .isEqualTo("61234567");
    }

    private void clipboard(String writeText) {
        page.evaluate("Object.defineProperty(navigator, 'clipboard', {configurable: true, value: {writeText: "
                      + writeText + "}})");
    }

    private static String page() {
        ZoneId pacific = ZoneId.of("America/Los_Angeles");
        return HotelBookingDetailsRenderer.render(new HotelBookingDetailsView(
                HotelBookingId.of(UUID.randomUUID()), "Holiday Inn Lindenfeld - Bayside",
                new Address("1200 Harbor View Road", "Lindenfeld", "CA", "92000", "US", "Lindenfeld"),
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 12, 9, 15, 0), pacific),
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 12, 11, 11, 0), pacific),
                null, BookingIntent.FINAL, "https://maps.example/x", false, "",
                List.of(new HotelBookingDetailsView.LinkedEmail(new EmailMessageId("<m@mta.example>"),
                        "Holiday Inn Hotels & Resorts", "HolidayInn@tx.ihg.com", Instant.parse("2026-12-01T19:55:00Z"),
                        HotelEmailSender.IHG, "61234567", null))), "", pacific);
    }
}
