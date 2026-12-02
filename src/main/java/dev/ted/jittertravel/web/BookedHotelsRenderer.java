package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.BookedHotelView;
import dev.ted.jittertravel.application.CancelledView;
import dev.ted.jittertravel.application.TimeView;
import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.StayTotal;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import j2html.tags.DomContent;
import j2html.tags.specialized.SpanTag;

import java.util.List;

import static j2html.TagCreator.*;

public class BookedHotelsRenderer {

    private static final String DATE_PATTERN = "EEE, MMM d";
    private static final String TIME_PATTERN = "h:mm a";

    // No .page max-width: the page fills the available space and is never wider than it. Cells wrap
    // at controlled points instead (City/Country, date/time, Edit/Cancel are each two no-break
    // units with a break allowed between them), so a narrow viewport — e.g. iPad portrait — stacks
    // them onto two lines rather than forcing a horizontal scrollbar. The table is never scrolled.
    private static final String CSS = """
            .hotel-table {
                width: 100%; border-collapse: collapse;
                background: var(--surface, #fff);
                border-radius: 8px; overflow: hidden;
                box-shadow: 0 1px 3px rgba(0,0,0,0.1);
            }
            .hotel-table th {
                background: var(--header-bg); color: var(--muted-text);
                font-weight: 600; text-transform: uppercase;
                font-size: 0.75rem; letter-spacing: 0.5px;
                padding: 10px 16px; text-align: left;
                border-bottom: 1px solid var(--border-color);
            }
            .hotel-table td {
                padding: 10px 16px;
                border-bottom: 1px solid var(--border-color);
                font-size: 0.9rem;
                vertical-align: top;
            }
            .hotel-table tr:last-child td { border-bottom: none; }
            .hotel-table tr:hover td { background: var(--hover-bg); }
            .status-badge {
                display: inline-block; font-size: 0.72rem; font-weight: 600;
                text-transform: uppercase; letter-spacing: 0.05em;
                padding: 2px 8px; border-radius: 999px;
            }
            .status-tentative { background: #fef3c7; color: #92400e; }
            .status-final { background: #dcfce7; color: #166534; }
            .status-canceled { background: #f1f1f1; color: #6b7280; }
            /* A cancelled stay stays on the list as a record, muted so it reads as inactive: no
               hotel link, no row actions, nothing left to click. */
            .hotel-table tr.cancelled td { color: var(--muted-text); }
            .hotel-table tr.cancelled:hover td { background: transparent; }
            /* Edit and Cancel are each a no-break word with a space between, so a narrow Actions
               column drops Cancel onto its own line. */
            .row-actions a { display: inline-block; font-size: 0.85rem; text-decoration: none; }
            .row-actions a:hover { text-decoration: underline; }
            .hotel-edit-link { color: var(--accent-color); margin-right: 0.85rem; }
            .hotel-cancel-link { color: #b00; }
            .no-deadline { color: var(--muted-text); }
            /* Neutral, not alarming: a passed deadline costs nothing here, it just means free
               cancellation is over. The stay stays cancellable regardless. */
            .deadline-passed { color: var(--muted-text); text-decoration: line-through; }
            /* inline-block, so a passed deadline's line-through does not run through the price,
               which is still what the stay costs. */
            .stay-total { display: inline-block; margin-top: 2px; color: var(--text-color); font-weight: 600; white-space: nowrap; }
            /* Both links are visible at rest (never a hover-only affordance): the name in the accent,
               the location underlined with an arrow saying it leaves the app. */
            .hotel-details-link { color: var(--accent-color); text-decoration: none; font-weight: 600; }
            .hotel-table tr.cancelled .hotel-details-link { color: var(--muted-text); font-weight: 400; text-decoration: underline; }
            .hotel-map-link { color: var(--accent-color); text-decoration: underline; }
            /* A link to the hotel emails, visible at rest; the count beside it in problem amber. */
            .hotel-emails-line { display: flex; flex-wrap: wrap; gap: 0.35rem 0.75rem; align-items: center;
                                 margin: -0.25rem 0 0.75rem; font-size: 0.95rem; }
            .hotel-emails-link { color: var(--accent-color); text-decoration: underline; font-weight: 600; }
            .hotel-emails-waiting {
                padding: 1px 10px; border-radius: 999px; font-size: 0.85rem; font-weight: 600;
                background: #fef3c7; color: #422006; border: 1px solid #d97706;
            }
            """;

    /** The default view, canceled stays hidden and none to count. */
    public static String render(List<BookedHotelView> hotels, TimeView activeFilter) {
        return render(hotels, activeFilter, CancelledView.HIDE, 0);
    }

    /**
     * The page under both of its filters, each control carrying the other's value through so
     * changing one never resets the other.
     *
     * @param cancelledCount how many canceled stays the time filter admits, which the switch
     *                       reports even while they are hidden.
     */
    public static String render(List<BookedHotelView> hotels, TimeView activeFilter,
                                CancelledView activeCancelled, int cancelledCount) {
        return render(hotels, activeFilter, activeCancelled, cancelledCount, 0);
    }

    /**
     * @param hotelEmailsWaiting forwarded hotel emails not yet matched or dismissed, shown beside the
     *                           link to them so a waiting one is noticed where stays are looked at
     */
    public static String render(List<BookedHotelView> hotels, TimeView activeFilter,
                                CancelledView activeCancelled, int cancelledCount, int hotelEmailsWaiting) {
        return "<!DOCTYPE html>\n" + html(
                Page.head("Booked Hotels", CSS + ListToolbar.CSS + CanceledSwitch.CSS),
                body(
                        div().withClass("page").with(
                                Page.viewNav(Page.NavAudience.OWNER, "/booked-hotels"),
                                h1("Booked Hotels"),
                                hotelEmailsLine(hotelEmailsWaiting),
                                ListToolbar.render("Book another hotel", "/book-hotel",
                                        TimeFilterToggle.render("/booked-hotels", activeFilter,
                                                CanceledSwitch.keptQuery(activeCancelled)),
                                        CanceledSwitch.render("/booked-hotels", "Hotels", activeFilter,
                                                activeCancelled, cancelledCount)),
                                hotels.isEmpty()
                                        ? renderEmptyState(activeFilter)
                                        : renderTable(hotels)
                        )
                )
        ).withLang("en").render();
    }

    /**
     * The way to /hotel-emails from the stays it reconciles (Ted, 2026-12-02), with how many wait.
     * The count is in problem amber because a waiting email is the forgotten booking this exists to
     * catch; with none waiting the link stays, plain.
     */
    private static DomContent hotelEmailsLine(int waiting) {
        return p(a("Hotel Emails").withHref(HotelEmailsController.PAGE).withClass("hotel-emails-link"),
                iff(waiting > 0, span(waiting + " waiting to be matched").withClass("hotel-emails-waiting")))
                .withClass("hotel-emails-line");
    }

    private static DomContent renderEmptyState(TimeView activeFilter) {
        String message = activeFilter == TimeView.FUTURE
                ? "No upcoming hotel stays."
                : "No hotel bookings yet.";
        return p(message).withClass("empty-state");
    }

    private static DomContent renderTable(List<BookedHotelView> hotels) {
        return table().withClass("hotel-table").with(
                thead(
                        tr(
                                th("Hotel"),
                                th("Location"),
                                th("Check-In"),
                                th("Check-Out"),
                                th("Cancel By"),
                                th("Status"),
                                th()
                        )
                ),
                tbody(
                        each(hotels, BookedHotelsRenderer::renderRow)
                )
        );
    }

    private static DomContent renderRow(BookedHotelView hotel) {
        return hotel.cancelled()
                ? renderCancelledRow(hotel)
                : renderLiveRow(hotel);
    }

    /**
     * The name opens the booking's details page; the location opens Google Maps, which the name used
     * to (Ted, 2026-12-01, mockup {@code HotelBookingDetails.html}).
     */
    private static DomContent renderLiveRow(BookedHotelView hotel) {
        String base = "/booked-hotels/" + hotel.hotelBookingId().id();
        return tr(
                td(a(hotel.hotelName()).withHref(base + "/details").withClass("hotel-details-link")),
                // The arrow is decorative: without aria-hidden a screen reader says "north east arrow".
                td(a(locationText(hotel), text(" "), span(rawHtml("&#8599;")).attr("aria-hidden", "true"))
                        .withHref(hotel.mapsUrl())
                        .withTarget("_blank").withRel("noopener").withClass("hotel-map-link")),
                td(dateTime(hotel.checkIn())),
                td(dateTime(hotel.checkOut())),
                cancelByCell(hotel),
                td(statusBadge(hotel.status())),
                td(
                        a("Edit").withClass("hotel-edit-link").withHref(base),
                        a("Cancel").withClass("hotel-cancel-link").withHref(base + "/cancel")
                ).withClass("row-actions")
        );
    }

    /**
     * A cancelled stay is a record, not something to act on: the name is plain text (the maps link
     * would invite a click on a hotel you are not staying at), and the actions cell is empty —
     * there is nothing to edit, and the edit page 404s anyway because
     * {@code HotelDetailsViewProjector} drops cancelled bookings. Undo Cancel, when it exists, is
     * the one action that belongs here (see {@code docs/Backlog.md}).
     */
    /**
     * Still inactive: the name opens the read-only details page (D2), and nothing else is a link, not
     * even the map, since the stay is not happening.
     */
    private static DomContent renderCancelledRow(BookedHotelView hotel) {
        return tr(
                td(a(hotel.hotelName()).withHref("/booked-hotels/" + hotel.hotelBookingId().id() + "/details")
                        .withClass("hotel-details-link")),
                td(locationText(hotel)),
                td(dateTime(hotel.checkIn())),
                td(dateTime(hotel.checkOut())),
                cancelByCell(hotel),
                td(cancelledBadge(hotel.cancellationReason())),
                td()
        ).withClass("cancelled");
    }

    /** City and country as separate no-break units so a narrow cell stacks them onto two lines. */
    private static DomContent locationText(BookedHotelView hotel) {
        return each(
                span(hotel.city()).withClass("nowrap"),
                rawHtml(", "),
                span(hotel.qualifier()).withClass("nowrap")
        );
    }

    private static DomContent dateTime(ZonedTimestamp when) {
        return ZonedTimeTag.renderDateTimeStacking(when, DATE_PATTERN, TIME_PATTERN);
    }

    /**
     * ZonedTimeTag is safe here: {@code /booked-hotels} is OWNER-only, so the UTC instant it writes
     * into the {@code datetime} attribute is not a redaction concern. The deadline must never reach
     * {@code CalendarEntry}, which anonymous visitors can see.
     */
    /**
     * The deadline, and under it the stay's total when a linked hotel email stated one: the two facts
     * behind "which of these do I cancel, and by when" (mockup {@code HotelBookingDetails.html}, D3).
     */
    private static DomContent cancelByCell(BookedHotelView hotel) {
        DomContent total = hotel.total() == null
                ? text("")
                : each(br(), span(total(hotel.total())).withClass("stay-total"));
        if (hotel.cancelBy() == null) {
            return td(rawHtml("&mdash;"), total).withClass("no-deadline");
        }
        DomContent deadline = dateTime(hotel.cancelBy());
        return hotel.cancelDeadlinePassed()
                ? td(deadline, total).withClass("deadline-passed").withTitle("Free cancellation has ended")
                : td(deadline, total);
    }

    /** {@code 334.92 USD}: the amount and currency exactly as the email stated them. */
    static String total(StayTotal total) {
        return total.amount().toPlainString() + " " + total.currency();
    }

    private static DomContent statusBadge(BookingIntent status) {
        if (status == BookingIntent.TENTATIVE) {
            return span("Tentative").withClass("status-badge status-tentative");
        }
        return span("Final").withClass("status-badge status-final");
    }

    /**
     * Replaces the Tentative/Final badge outright — once cancelled, which of the two it had been is
     * no longer the interesting fact. The reason rides along as a tooltip when one was given.
     */
    private static DomContent cancelledBadge(String reason) {
        SpanTag badge = span("Canceled").withClass("status-badge status-canceled");
        return reason.isBlank() ? badge : badge.withTitle(reason);
    }
}
