package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.BookedHotelView;
import dev.ted.jittertravel.application.CancelledView;
import dev.ted.jittertravel.application.TimeView;
import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.StayTotal;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BookedHotelsRendererTest {

    // Berlin is CEST (+02:00) on these July dates, so the UTC instants are two hours earlier.
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final ZonedTimestamp CHECK_IN =
            ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 7, 1, 15, 0), ZONE);
    private static final ZonedTimestamp CHECK_OUT =
            ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 7, 5, 11, 0), ZONE);
    private static final ZonedTimestamp CANCEL_BY =
            ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 6, 24, 12, 0), ZONE);

    @Test
    void emptyAllListRendersBookedYetMessage() {
        String html = BookedHotelsRenderer.render(List.of(), TimeView.ALL);

        assertThat(html).contains("No hotel bookings yet.");
    }

    @Test
    void emptyFutureListRendersNoUpcomingMessage() {
        String html = BookedHotelsRenderer.render(List.of(), TimeView.FUTURE);

        assertThat(html).contains("No upcoming hotel stays.");
    }

    @Test
    void createLinkGoesToTheBookHotelForm() {
        String html = BookedHotelsRenderer.render(List.of(), TimeView.ALL);

        assertThat(html)
                .contains("<a class=\"create-link\" href=\"/book-hotel\">Book another hotel</a>");
    }

    @Test
    void activeFilterMarkedOnToggleLink() {
        String html = BookedHotelsRenderer.render(List.of(), TimeView.ALL);

        assertThat(html)
                .contains("<a href=\"/booked-hotels?filter=all\" class=\"active\">All</a>")
                .contains("<a href=\"/booked-hotels?filter=future\">Upcoming</a>");
    }

    @Test
    void rowRendersEditLinkToBookingEditPage() {
        HotelBookingId id = HotelBookingId.random();
        BookedHotelView view = new BookedHotelView(
                id, "Grand Hotel", "Berlin", "Berlin", "Germany",
                CHECK_IN, CHECK_OUT, BookingIntent.FINAL, "https://maps.google.com/",
                null, false, false, "");

        String html = BookedHotelsRenderer.render(List.of(view), TimeView.FUTURE);

        assertThat(html)
                .contains("href=\"/booked-hotels/" + id.id() + "\"")
                .contains(">Edit</a>");
    }

    @Test
    void theNameOpensTheDetailsPageAndTheLocationOpensTheMap() {
        HotelBookingId id = HotelBookingId.random();
        BookedHotelView view = new BookedHotelView(
                id, "Grand Hotel", "Berlin", "Berlin", "Germany",
                CHECK_IN, CHECK_OUT, BookingIntent.FINAL, "https://maps.google.com/grand",
                null, false, false, "");

        String html = BookedHotelsRenderer.render(List.of(view), TimeView.FUTURE);

        assertThat(html)
                .as("The name goes to the booking's details, in the app")
                .contains("<td><a href=\"/booked-hotels/" + id.id() + "/details\" class=\"hotel-details-link\">Grand Hotel</a></td>")
                .as("The location goes to Google Maps, in a new tab, marked as leaving the app")
                .contains("<td><a href=\"https://maps.google.com/grand\" target=\"_blank\" rel=\"noopener\" class=\"hotel-map-link\">"
                          + "<span class=\"nowrap\">Berlin</span>, <span class=\"nowrap\">Germany</span> "
                          + "<span aria-hidden=\"true\">&#8599;</span></a></td>");
    }

    @Test
    void aCancelledStaysNameOpensItsDetailsButNothingElseIsALink() {
        BookedHotelView view = cancelledView("Grand Hotel", "found cheaper");

        String html = BookedHotelsRenderer.render(List.of(view), TimeView.FUTURE, CancelledView.SHOW, 1);

        assertThat(html)
                .contains("/details\" class=\"hotel-details-link\">Grand Hotel</a></td>")
                .as("No map for a stay that is not happening")
                .contains("<td><span class=\"nowrap\">Berlin</span>, <span class=\"nowrap\">Germany</span></td>")
                .doesNotContain("https://maps.google.com/grand");
    }

    @Test
    void theTotalSitsUnderTheCancelByDeadline() {
        BookedHotelView withTotal = hotelView("Grand Hotel", "https://maps.google.com/", BookingIntent.FINAL,
                CHECK_IN, false).withTotal(new StayTotal(new BigDecimal("334.92"), "USD"));

        assertThat(BookedHotelsRenderer.render(List.of(withTotal), TimeView.FUTURE))
                .as("Deadline, then the price, in one cell")
                .contains("</time><br><span class=\"stay-total\">334.92 USD</span></td>");
    }

    @Test
    void aTotalWithNoDeadlineStillShows() {
        BookedHotelView withTotal = hotelView("Grand Hotel", "https://maps.google.com/", BookingIntent.FINAL,
                null, false).withTotal(new StayTotal(new BigDecimal("1200"), "EUR"));

        assertThat(BookedHotelsRenderer.render(List.of(withTotal), TimeView.FUTURE))
                .contains("<td class=\"no-deadline\">&mdash;<br><span class=\"stay-total\">1200 EUR</span></td>");
    }

    @Test
    void noTotalMeansNoTotalLine() {
        assertThat(BookedHotelsRenderer.render(List.of(hotelView("Grand Hotel", "https://maps.google.com/",
                BookingIntent.FINAL, CHECK_IN, false)), TimeView.FUTURE))
                .doesNotContain("<span class=\"stay-total\">");
    }

    @Test
    void rowRendersCancelLinkToDedicatedCancelPage() {
        HotelBookingId id = HotelBookingId.random();
        BookedHotelView view = new BookedHotelView(
                id, "Grand Hotel", "Berlin", "Berlin", "Germany",
                CHECK_IN, CHECK_OUT, BookingIntent.FINAL, "https://maps.google.com/",
                null, false, false, "");

        String html = BookedHotelsRenderer.render(List.of(view), TimeView.FUTURE);

        assertThat(html)
                .contains("href=\"/booked-hotels/" + id.id() + "/cancel\"")
                .contains(">Cancel</a>");
    }

    @Test
    void hotelNameRendersAsLinkToMapsUrl() {
        String html = BookedHotelsRenderer.render(List.of(hotelView("Grand Hotel",
                "https://maps.google.com/grand", BookingIntent.TENTATIVE)), TimeView.FUTURE);

        assertThat(html)
                .contains("<a href=\"https://maps.google.com/grand\"")
                .contains("Grand Hotel");
    }

    @Test
    void locationShowsCityAndCountryAsSeparateNoBreakUnits() {
        // Two nowrap spans so a narrow column stacks City above Country rather than wrapping
        // mid-name; a wide column keeps them on one line, reading "Berlin, Germany".
        String html = BookedHotelsRenderer.render(List.of(hotelView("Any Hotel",
                "https://maps.google.com/", BookingIntent.FINAL)), TimeView.FUTURE);

        assertThat(html)
                .contains("<span class=\"nowrap\">Berlin</span>, <span class=\"nowrap\">Germany</span>");
    }

    @Test
    void checkInAndCheckOutDatesAndTimesAreFormatted() {
        String html = BookedHotelsRenderer.render(List.of(hotelView("Any Hotel",
                "https://maps.google.com/", BookingIntent.TENTATIVE)), TimeView.FUTURE);

        assertThat(html)
                .contains("Wed, Jul 1").contains("3:00 PM")
                .contains("Sun, Jul 5").contains("11:00 AM");
    }

    @Test
    void datesRenderAsTimeElementsSplittingDateAndTimeIntoNoBreakSpans() {
        // Baseline of the browser-zone display: visible text is entry-local, the datetime
        // attribute carries the UTC instant (Berlin CEST 15:00 -> 13:00Z), data-fmt records
        // the pattern a future viewer-zone script would reuse. The date and time are separate
        // nowrap spans so a narrow cell drops the time onto its own line.
        String html = BookedHotelsRenderer.render(List.of(hotelView("Any Hotel",
                "https://maps.google.com/", BookingIntent.TENTATIVE)), TimeView.FUTURE);

        assertThat(html)
                .contains("<time datetime=\"2026-07-01T13:00:00Z\" data-fmt=\"EEE, MMM d h:mm a\">"
                        + "<span class=\"nowrap\">Wed, Jul 1</span> <span class=\"nowrap\">3:00 PM</span></time>")
                .contains("<time datetime=\"2026-07-05T09:00:00Z\" data-fmt=\"EEE, MMM d h:mm a\">"
                        + "<span class=\"nowrap\">Sun, Jul 5</span> <span class=\"nowrap\">11:00 AM</span></time>");
    }

    @Test
    void tentativeStatusRendersTentativeBadge() {
        String html = BookedHotelsRenderer.render(List.of(hotelView("Any Hotel",
                "https://maps.google.com/", BookingIntent.TENTATIVE)), TimeView.FUTURE);

        assertThat(html)
                .contains("status-tentative")
                .contains("Tentative");
    }

    @Test
    void finalStatusRendersFinalBadge() {
        String html = BookedHotelsRenderer.render(List.of(hotelView("Any Hotel",
                "https://maps.google.com/", BookingIntent.FINAL)), TimeView.FUTURE);

        assertThat(html)
                .contains("status-final")
                .contains("Final");
    }

    @Test
    void cancelByColumnRendersDeadlineAsTimeElement() {
        String html = BookedHotelsRenderer.render(
                List.of(hotelView("Any Hotel", "https://maps.google.com/", BookingIntent.FINAL,
                        CANCEL_BY, false)), TimeView.FUTURE);

        assertThat(html)
                .contains("<th>Cancel By</th>")
                .contains("<time datetime=\"2026-06-24T10:00:00Z\" data-fmt=\"EEE, MMM d h:mm a\">"
                        + "<span class=\"nowrap\">Wed, Jun 24</span> <span class=\"nowrap\">12:00 PM</span></time>");
    }

    @Test
    void absentDeadlineRendersEmDashInsteadOfATime() {
        String html = BookedHotelsRenderer.render(
                List.of(hotelView("Any Hotel", "https://maps.google.com/", BookingIntent.FINAL,
                        null, false)), TimeView.FUTURE);

        // Note the cell, not the bare class name — the stylesheet always defines .deadline-passed.
        assertThat(html)
                .contains("<td class=\"no-deadline\">&mdash;</td>")
                .doesNotContain("<td class=\"deadline-passed\"");
    }

    @Test
    void passedDeadlineIsStyledButStillShown() {
        String html = BookedHotelsRenderer.render(
                List.of(hotelView("Any Hotel", "https://maps.google.com/", BookingIntent.FINAL,
                        CANCEL_BY, true)), TimeView.FUTURE);

        assertThat(html)
                .contains("<td class=\"deadline-passed\"")
                .contains("Wed, Jun 24").contains("12:00 PM");
    }

    @Test
    void cancelledRowIsMarkedCancelledAndBadgedCanceled() {
        String html = BookedHotelsRenderer.render(
                List.of(cancelledView("Grand Hotel", "")), TimeView.FUTURE);

        // Match the rendered badge, not the bare class name — the stylesheet always defines
        // .status-final and .status-tentative, so those strings are in every page.
        assertThat(html)
                .contains("<tr class=\"cancelled\">")
                .contains("<span class=\"status-badge status-canceled\">Canceled</span>")
                .doesNotContain("<span class=\"status-badge status-final\">")
                .doesNotContain("<span class=\"status-badge status-tentative\">");
    }

    @Test
    void cancelledRowRendersHotelNameAsPlainTextNotALink() {
        String html = BookedHotelsRenderer.render(
                List.of(cancelledView("Grand Hotel", "")), TimeView.FUTURE);

        assertThat(html)
                .contains("Grand Hotel")
                .doesNotContain("https://maps.google.com/grand");
    }

    @Test
    void cancelledRowOffersNoEditOrCancelAction() {
        String html = BookedHotelsRenderer.render(
                List.of(cancelledView("Grand Hotel", "")), TimeView.FUTURE);

        assertThat(html)
                .doesNotContain(">Edit</a>")
                .doesNotContain(">Cancel</a>")
                .doesNotContain("row-actions\">");
    }

    @Test
    void cancellationReasonRidesAlongAsATooltipOnTheBadge() {
        String html = BookedHotelsRenderer.render(
                List.of(cancelledView("Grand Hotel", "Trip called off")), TimeView.FUTURE);

        assertThat(html)
                .contains("title=\"Trip called off\"");
    }

    @Test
    void absentCancellationReasonLeavesTheBadgeWithoutATooltip() {
        String html = BookedHotelsRenderer.render(
                List.of(cancelledView("Grand Hotel", "")), TimeView.FUTURE);

        assertThat(html)
                .contains("<span class=\"status-badge status-canceled\">Canceled</span>");
    }

    @Test
    void cancelledAndLiveRowsRenderSideBySide() {
        String html = BookedHotelsRenderer.render(
                List.of(hotelView("Still Booked", "https://maps.google.com/still", BookingIntent.FINAL),
                        cancelledView("Grand Hotel", "")), TimeView.FUTURE);

        assertThat(html)
                .contains("<span class=\"status-badge status-final\">").contains(">Edit</a>")
                .contains("<span class=\"status-badge status-canceled\">")
                .contains("Still Booked").contains("Grand Hotel");
    }

    private static BookedHotelView hotelView(String name, String mapsUrl, BookingIntent status) {
        return hotelView(name, mapsUrl, status, null, false);
    }

    private static BookedHotelView hotelView(String name, String mapsUrl, BookingIntent status,
                                             ZonedTimestamp cancelBy, boolean deadlinePassed) {
        return new BookedHotelView(
                HotelBookingId.random(),
                name,
                "Berlin", "Berlin", "Germany",
                CHECK_IN, CHECK_OUT,
                status,
                mapsUrl,
                cancelBy,
                deadlinePassed,
                false,
                ""
        );
    }

    @Test
    void theCanceledSwitchWhileHiddenCountsWhatItLeavesOutAndLinksToShowingThem() {
        String html = BookedHotelsRenderer.render(List.of(), TimeView.FUTURE, CancelledView.HIDE, 2);

        assertThat(html)
                .contains("<a class=\"canceled-toggle\" role=\"button\" aria-pressed=\"false\" "
                        + "title=\"Canceled hotels are hidden. Click to show them.\" "
                        + "href=\"/booked-hotels?filter=future&amp;cancelled=show\">"
                        + "<span class=\"canceled-box\"></span>Show Canceled Hotels<b>2</b></a>");
    }

    @Test
    void theCanceledSwitchWhileShownLinksBackToHidingAndTheTimeToggleKeepsIt() {
        String html = BookedHotelsRenderer.render(List.of(), TimeView.ALL, CancelledView.SHOW, 2);

        assertThat(html)
                .contains("aria-pressed=\"true\"")
                .contains("<span class=\"canceled-box\">&#10003;</span>Show Canceled Hotels<b>2</b>")
                .contains("href=\"/booked-hotels?filter=all\">")
                .as("changing the time filter must not silently drop the canceled switch")
                .contains("<a href=\"/booked-hotels?filter=future&amp;cancelled=show\">Upcoming</a>");
    }

    @Test
    void theCanceledSwitchSitsInTheToolbarRowAfterTheTimeToggleAndBeforeTheCreateLink() {
        String html = BookedHotelsRenderer.render(List.of(), TimeView.FUTURE, CancelledView.HIDE, 0);

        assertThat(html)
                .as("one row of filters: the time toggle, then the switch, then the create link")
                .containsPattern("<div class=\"list-toolbar\"><div class=\"time-toggle\">.*?</div>"
                        + "<a class=\"canceled-toggle\"[^>]*>.*?</a><a class=\"create-link\"")
                .as("the switch's stylesheet is inlined with the page")
                .contains(".canceled-toggle {");
    }

    private static BookedHotelView cancelledView(String name, String reason) {
        return new BookedHotelView(
                HotelBookingId.random(),
                name,
                "Berlin", "Berlin", "Germany",
                CHECK_IN, CHECK_OUT,
                BookingIntent.FINAL,
                "https://maps.google.com/grand",
                null,
                false,
                true,
                reason
        );
    }
}
