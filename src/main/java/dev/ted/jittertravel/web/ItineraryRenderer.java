package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.*;
import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.GroundTransferId;
import j2html.tags.DomContent;
import j2html.tags.Text;
import j2html.tags.specialized.DivTag;
import j2html.tags.specialized.SpanTag;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import static dev.ted.jittertravel.web.ActionIcons.cancelBin;
import static dev.ted.jittertravel.web.ActionIcons.editPencil;
import static j2html.TagCreator.*;

public class ItineraryRenderer {

    private static final String TIME_FORMAT = "h:mm a";
    private static final DateTimeFormatter DAY_HEADER_FMT = DateTimeFormatter.ofPattern("EEE, MMM d");

    private static final String FLIGHT_SVG = "<svg viewBox=\"0 0 24 24\" fill=\"none\" stroke=\"#075985\" stroke-width=\"1.8\" stroke-linecap=\"round\" stroke-linejoin=\"round\" aria-hidden=\"true\"><path d=\"M2 16l20-7-9 13-2-6-9 0z\"/></svg>";
    private static final String TRAIN_SVG = "<svg viewBox=\"0 0 24 24\" fill=\"none\" stroke=\"#9a3412\" stroke-width=\"1.8\" stroke-linecap=\"round\" stroke-linejoin=\"round\" aria-hidden=\"true\"><rect x=\"4\" y=\"3\" width=\"16\" height=\"14\" rx=\"3\"/><path d=\"M4 11h16M8 3v8M16 3v8M7 17l-2 4M17 17l2 4\"/><circle cx=\"8.5\" cy=\"14.5\" r=\"1\" fill=\"#9a3412\" stroke=\"none\"/><circle cx=\"15.5\" cy=\"14.5\" r=\"1\" fill=\"#9a3412\" stroke=\"none\"/></svg>";
    private static final String HOTEL_SVG = "<svg viewBox=\"0 0 24 24\" fill=\"none\" stroke=\"#166534\" stroke-width=\"1.8\" stroke-linecap=\"round\" stroke-linejoin=\"round\" aria-hidden=\"true\"><path d=\"M2 4v16M2 8h18a2 2 0 0 1 2 2v10M2 17h20\"/><path d=\"M6 8a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2\"/></svg>";
    // Taxi, from the travel-icons row on the home page — a ground transfer is whatever comes next,
    // so the taxi stands for the whole category. Package-private: an outdated transfer's card on
    // Schedule Problems wears this same icon, so the two are recognized as one thing.
    static final String TRANSFER_SVG = "<svg viewBox=\"0 0 24 24\" fill=\"none\" stroke=\"#854d0e\" stroke-width=\"1.8\" stroke-linecap=\"round\" stroke-linejoin=\"round\" aria-hidden=\"true\"><path d=\"M5 11l1.6-4.2A2 2 0 0 1 8.5 5.5h7a2 2 0 0 1 1.9 1.3L19 11\"/><path d=\"M3 11h18v5H3zM6 16v2M18 16v2M9 5.5V3.5h6v2\"/><circle cx=\"7\" cy=\"13.5\" r=\"1\" fill=\"#854d0e\" stroke=\"none\"/><circle cx=\"17\" cy=\"13.5\" r=\"1\" fill=\"#854d0e\" stroke=\"none\"/></svg>";
    // Home, in the same hand and the same lodging green as the hotel: both rows answer "where do
    // you sleep tonight", and only the answer differs.
    // The same hotel, drawn in amber: the row still means lodging, it just means the missing kind.
    private static final String HOTEL_MISSING_SVG = "<svg viewBox=\"0 0 24 24\" fill=\"none\" stroke=\"#b45309\" stroke-width=\"1.8\" stroke-linecap=\"round\" stroke-linejoin=\"round\" aria-hidden=\"true\"><path d=\"M2 4v16M2 8h18a2 2 0 0 1 2 2v10M2 17h20\"/><path d=\"M6 8a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2\"/></svg>";
    // A warning triangle in the problem amber, for the strip on a ride whose end is no longer valid.
    private static final String WARNING_SVG = "<svg viewBox=\"0 0 24 24\" fill=\"none\" stroke=\"#b45309\" stroke-width=\"2\" stroke-linecap=\"round\" stroke-linejoin=\"round\" aria-hidden=\"true\"><path d=\"M12 3l10 18H2z\"/><path d=\"M12 10v5M12 18v.5\"/></svg>";
    private static final String HOME_SVG = "<svg viewBox=\"0 0 24 24\" fill=\"none\" stroke=\"#166534\" stroke-width=\"1.8\" stroke-linecap=\"round\" stroke-linejoin=\"round\" aria-hidden=\"true\"><path d=\"M3 10.5 12 3l9 7.5\"/><path d=\"M5.5 9.5V20h13V9.5\"/><path d=\"M10 20v-5h4v5\"/></svg>";

    private static final String CSS = """
                .page { max-width: 1200px; }
                .date-nav { display: flex; align-items: center; gap: 1.25rem; margin-bottom: 1.25rem; font-size: 0.95rem; }
                .date-nav a { color: var(--accent-color); text-decoration: none; font-weight: 600; }
                .date-nav a:hover { text-decoration: underline; }
                .today-link--current { font-weight: 400; color: var(--muted-text); cursor: default; }
                .next-entry-link--none { font-weight: 400; color: var(--muted-text); cursor: default; }
                .itinerary-grid { display: grid; grid-template-columns: 1fr 1fr 1fr; gap: 1rem; align-items: start; }
                .day-header { font-weight: 700; font-size: 1rem; padding-bottom: 0.4rem; border-bottom: 2px solid var(--border-color); margin-bottom: 0.6rem; color: var(--text-color); }
                .empty-day { font-size: 0.85rem; color: var(--muted-text); font-style: italic; }
                /* Where he is on a day nothing happens. Not an entry card — no left border, and
                   a tint far lighter than the lodging card's, so it reads as context rather than
                   as something scheduled. Two lines, because the one-liner wrapped in a
                   third-of-a-column: where first, then which hotel. */
                .whereabouts { background: #f0fdf4; border-radius: 6px; padding: 0.45rem 0.6rem; font-size: 0.85rem; }
                .whereabouts-where { display: flex; align-items: center; gap: 0.35rem; font-weight: 600; color: #166534; }
                .whereabouts-where svg { width: 13px; height: 13px; flex-shrink: 0; }
                .whereabouts-detail { padding-left: 1.2rem; color: var(--muted-text); line-height: 1.3; }
                /* Where he is with no bed under him: amber, because a schedule problem to look at
                   is work waiting and recoverable — never the green of a night that is sorted.
                   (/schedule-problems colours its own cards by problem *kind*, blue for hotel;
                   here the row's whole job is to stand out from the settled days around it.) */
                .whereabouts--unbooked { background: #fffbeb; }
                .whereabouts--unbooked .whereabouts-where { color: #b45309; }
                .whereabouts--unbooked .whereabouts-detail { color: #92400e; }
                .whereabouts-fix { padding-left: 1.2rem; margin-top: 0.2rem; }
                .whereabouts-fix a { color: #b45309; font-weight: 600; text-decoration: none; }
                .whereabouts-fix a:hover { text-decoration: underline; }
                .entry-card { border-left: 4px solid transparent; border-radius: 0 6px 6px 0; padding: 0.55rem 0.75rem; margin-bottom: 0.6rem; }
                .entry-card--conference { border-left-color: #4f46e5; background: #e0e7ff; }
                .entry-card--flight     { border-left-color: #075985; background: #cfeafd; }
                .entry-card--train      { border-left-color: #9a3412; background: #ffedd5; }
                .entry-card--lodging    { border-left-color: #166534; background: #dcfce7; }
                .entry-card--gathering  { border-left-color: #7c3aed; background: #f5f3ff; }
                .entry-card--private-event { border-left-color: #475569; background: #f1f5f9; }
                .entry-card--ground-transfer { border-left-color: #854d0e; background: #fef9c3; }
                .entry-header { display: flex; align-items: center; gap: 0.3rem; margin-bottom: 0.2rem; }
                .entry-header svg { width: 13px; height: 13px; flex-shrink: 0; }
                .entry-kind { font-size: 0.68rem; font-weight: 700; text-transform: uppercase; letter-spacing: 0.08em; }
                .entry-kind--conference { color: #4f46e5; }
                .entry-kind--flight     { color: #075985; }
                .entry-kind--train      { color: #9a3412; }
                .entry-kind--lodging    { color: #166534; }
                .entry-kind--gathering  { color: #7c3aed; }
                .entry-kind--private-event { color: #475569; }
                .entry-kind--ground-transfer { color: #854d0e; }
                .entry-title { font-weight: 600; font-size: 0.9rem; margin-bottom: 0.2rem; line-height: 1.3; }
                .entry-detail { font-size: 0.82rem; color: #374151; line-height: 1.4; }
                /* The pencil and the bin are excluded: they take the control colour from site.css,
                   and this rule outranks it, which left them grey on the itinerary alone. */
                .entry-detail a:not(.edit-pencil):not(.cancel-bin) { color: inherit; text-decoration: underline; }
                .entry-location { font-weight: 700; }
                .speaking-badge { display: inline-block; font-size: 0.65rem; font-weight: 700; text-transform: uppercase; letter-spacing: 0.06em; background: #7c3aed; color: #fff; border-radius: 4px; padding: 0.1rem 0.4rem; margin-top: 0.25rem; }
                /* "Maybe" on a speculative conference. Yellow rather than the speaking chip's
                   colour so the two read as different statements, and solid rather than muted:
                   muted conventionally reads as *cancelled*. Not amber, which the missing-hotel
                   marker above wears — an undecided conference is not a problem. Same reasoning,
                   and the same colours, as .entry-maybe-badge on the calendar. */
                /* Colours are site.css's --chip-maybe-* tokens, shared with .entry-maybe-badge on
                   /calendar and .conf-commitment--watching on /conferences — see CalendarRenderer
                   for why yellow and not amber. */
                /* A ride whose end is no longer valid (mockup StaleGroundTransfer M3, design A): a
                   white strip inside the card, outlined in the problem amber, so it is not lost in
                   the card's own yellow. The links are permanently underlined in a colour of their
                   own: the strip's sentence is amber text too, and hover is never the affordance. */
                .outdated-strip { display: flex; align-items: flex-start; gap: 0.35rem; margin-top: 0.4rem; background: #ffffff; border: 1px solid #d97706; border-radius: 5px; padding: 0.3rem 0.5rem; font-size: 0.8rem; color: #92400e; line-height: 1.35; }
                .outdated-strip svg { width: 13px; height: 13px; flex-shrink: 0; margin-top: 0.1rem; }
                .outdated-strip a { color: #b45309; font-weight: 600; text-decoration: underline; white-space: nowrap; }
                /* Wraps under the sentence on a narrow card; nothing else on the card moves. */
                .strip-actions { display: inline-flex; flex-wrap: wrap; align-items: center; gap: 0.4rem; }
                /* After Still fine the green line takes the strip's place, inside the card. */
                .entry-card .kept-note { margin: 0.4rem 0 0; font-size: 0.8rem; }
                .maybe-badge { display: inline-block; font-size: 0.65rem; font-weight: 700; text-transform: uppercase; letter-spacing: 0.06em; background: var(--chip-maybe-bg); color: var(--chip-maybe-fg); box-shadow: inset 0 0 0 1px var(--chip-maybe-edge); border-radius: 4px; padding: 0.1rem 0.4rem; margin-top: 0.25rem; }
            """;

    /**
     * The ride a Still fine was just tapped for, and the green line saying what was kept (mockup
     * M7, 4a): drawn on that ride's card where its strip was, once.
     */
    record KeptRide(GroundTransferId groundTransferId, String sentence) {
    }

    public static String render(List<ItineraryDay> days, LocalDate prevDate, LocalDate nextDate,
                                LocalDate today, Optional<LocalDate> nextEntryDate,
                                boolean isOwner, ZoneDisplay zoneDisplay) {
        return render(days, prevDate, nextDate, today, nextEntryDate, isOwner, zoneDisplay, List.of(),
                Optional.empty());
    }

    /**
     * As above, with the ride ends the schedule reports as no longer valid (mockup M3): each is drawn
     * as a strip on its own ride's card, so an end whose ride is not on these days is never drawn.
     */
    static String render(List<ItineraryDay> days, LocalDate prevDate, LocalDate nextDate,
                         LocalDate today, Optional<LocalDate> nextEntryDate,
                         boolean isOwner, ZoneDisplay zoneDisplay,
                         List<OutdatedTransferEndpoint> outdatedEnds, Optional<KeptRide> kept) {
        return "<!DOCTYPE html>\n" + BrowserZoneScript.markRoot(html(
                Page.head("Itinerary", CSS + KeptNote.CSS),
                body(
                        div().withClass("page").with(
                                Page.viewNav(isOwner ? Page.NavAudience.OWNER : Page.NavAudience.FAMILY,
                                        "/itinerary"),
                                h1("Itinerary"),
                                ZoneToggle.render(zoneDisplay),
                                renderDateNav(days, prevDate, nextDate, today, nextEntryDate),
                                div().withClass("itinerary-grid").with(
                                        days.stream()
                                                .map(day -> renderDay(day, isOwner, windowStart(days),
                                                        outdatedEnds, kept))
                                                .toList()
                                )
                        ),
                        BrowserZoneScript.render(zoneDisplay)
                )
        ), zoneDisplay).withLang("en").render();
    }

    private static DivTag renderDateNav(List<ItineraryDay> days, LocalDate prevDate, LocalDate nextDate,
                                        LocalDate today, Optional<LocalDate> nextEntryDate) {
        DivTag dateNav = div().withClass("date-nav").with(
                a().withHref("/itinerary?date=" + prevDate).with(rawHtml("&larr; Previous"))
        );
        LocalDate firstDay = days.get(0).date();
        LocalDate lastDay = days.get(days.size() - 1).date();
        boolean todayDisplayed = !today.isBefore(firstDay) && !today.isAfter(lastDay);
        if (todayDisplayed) {
            dateNav.with(span("Today").withClass("today-link today-link--current"));
        } else {
            dateNav.with(a("Today").withClass("today-link").withHref("/itinerary?date=" + today));
        }
        dateNav.with(a().withHref("/itinerary?date=" + nextDate).with(rawHtml("Next &rarr;")));
        // Greyed rather than dropped when nothing is booked further out, so the slot never empties.
        // A double arrow, so a jump past empty days is not mistaken for the one-day step beside it.
        dateNav.with(nextEntryDate
                .<DomContent>map(date -> a().withClass("next-entry-link")
                        .withHref("/itinerary?date=" + date)
                        .with(rawHtml("Next entry &rArr;")))
                .orElseGet(() -> span().withClass("next-entry-link next-entry-link--none")
                        .withTitle("Nothing booked after these days")
                        .with(rawHtml("Next entry &rArr;"))));
        return dateNav;
    }

    /**
     * The page's first column, which is what {@code ?date=} names. Every bin carries it, whichever
     * column it sits in, so coming back from a cancel page redraws the same three days rather than
     * a window starting at the bin's own day (Ted, 2026-11-16: the columns moved though nothing had
     * changed).
     */
    private static LocalDate windowStart(List<ItineraryDay> days) {
        return days.getFirst().date();
    }

    private static DivTag renderDay(ItineraryDay day, boolean isOwner, LocalDate windowStart,
                                    List<OutdatedTransferEndpoint> outdatedEnds, Optional<KeptRide> kept) {
        DivTag dayDiv = div(
                div(day.date().format(DAY_HEADER_FMT)).withClass("day-header")
        );
        if (!day.hasEntries()) {
            // A day with nothing on it still has an answer to "where am I" whenever the schedule
            // holds one. The stay wins over home: a hotel in a home city is still the hotel.
            dayDiv.with(renderWhereabouts(day, isOwner, windowStart));
        } else {
            day.entries().stream()
                    .map(entry -> renderEntry(entry, isOwner, windowStart, outdatedEnds, kept))
                    .forEach(dayDiv::with);
        }
        return dayDiv;
    }

    private static DivTag renderWhereabouts(ItineraryDay day, boolean isOwner, LocalDate windowStart) {
        if (day.ongoingStay().isPresent()) {
            return renderOngoingStay(day.ongoingStay().get());
        }
        if (day.nightWithoutABed().isPresent()) {
            return renderNightWithoutABed(day.nightWithoutABed().get(), isOwner, windowStart);
        }
        if (day.atHome()) {
            return div().withClass("whereabouts").with(
                    div().withClass("whereabouts-where").with(
                            rawHtml(HOME_SVG),
                            span(rawHtml("You&rsquo;re Home"))
                    )
            );
        }
        return div("Nothing scheduled").withClass("empty-day");
    }

    /**
     * Where he is on a night with no bed booked. The city comes from the same
     * {@code MissingHotel} the report is built on, and the fix links come from {@link ProblemFix},
     * so this row and {@code /schedule-problems} can never offer different dates or a different
     * destination for the same gap. Rendered as plain links rather than a disclosure menu: a
     * missing hotel has two fixes, Book hotel and Home area (docs/HomeAreaPlan.md Q8), and the
     * dropdown rule keeps up to three as links.
     * <p>
     * The links are OWNER-only. Family sees the row — they can see the whole itinerary — but
     * {@code /book-hotel} is a form they could never submit, and CLAUDE.md's split says a control
     * a viewer can <em>never</em> trigger is rendered not at all, rather than disabled.
     */
    private static DivTag renderNightWithoutABed(ScheduleProblem.MissingHotel gap, boolean isOwner,
                                                 LocalDate windowStart) {
        DivTag row = div().withClass("whereabouts whereabouts--unbooked").with(
                div().withClass("whereabouts-where").with(
                        rawHtml(HOTEL_MISSING_SVG),
                        span("In " + gap.city())
                ),
                div("No hotel booked").withClass("whereabouts-detail")
        );
        if (isOwner) {
            // The window's first day, as a bin carries, so the way back redraws these three days.
            ProblemFix.forProblem(gap, LinkOrigin.ITINERARY, windowStart).forEach(fix -> row.with(
                    div().withClass("whereabouts-fix").with(
                            a().withHref(fix.href()).with(text(fix.label()), rawHtml(" &rarr;")))));
        }
        return row;
    }

    private static DivTag renderOngoingStay(OngoingStay stay) {
        DivTag row = div().withClass("whereabouts").with(
                div().withClass("whereabouts-where").with(
                        rawHtml(HOTEL_SVG),
                        span(stay.locationLabel())
                )
        );
        if (!stay.hotelName().isBlank()) {
            row.with(div(stay.hotelName()).withClass("whereabouts-detail"));
        }
        return row;
    }

    /**
     * {@code day} is the window's first day ({@link #windowStart}), which each bin carries so the
     * cancel page comes back to the same three columns.
     */
    private static DomContent renderEntry(ItineraryEntry entry, boolean isOwner, LocalDate day,
                                          List<OutdatedTransferEndpoint> outdatedEnds,
                                          Optional<KeptRide> kept) {
        return switch (entry) {
            case FlightItineraryEntry e -> renderFlight(e, isOwner, day);
            case TrainItineraryEntry e -> renderTrain(e, isOwner, day);
            case HotelItineraryEntry e -> renderHotel(e, isOwner, day);
            case GatheringItineraryEntry e -> renderGathering(e, isOwner, day);
            case ConferenceItineraryEntry e -> renderConference(e, isOwner);
            case PrivateEventItineraryEntry e -> renderPrivateEvent(e, isOwner, day);
            case GroundTransferItineraryEntry e -> renderGroundTransfer(e, isOwner, day, outdatedEnds, kept);
        };
    }

    private static DomContent bin(String cancelPath, String label, LocalDate day) {
        return cancelBin(LinkOrigin.ITINERARY.linkFrom(cancelPath, day), label);
    }

    /** Like the bin, the pencil names this surface and day, so a saved change comes back here. */
    private static DomContent pencil(String editPath, String label, LocalDate day) {
        return editPencil(LinkOrigin.ITINERARY.linkFrom(editPath, day), label);
    }

    private static DivTag renderFlight(FlightItineraryEntry e, boolean isOwner, LocalDate day) {
        String kindLabel = e.role() == FlightDayRole.ARRIVAL ? "Arriving" : "Flight";
        DivTag title = div().withClass("entry-title").with(span(e.airline() + " " + e.flightNumber()));
        if (isOwner) {
            title.with(pencil("/booked-flights/" + e.flightId().id(), "Edit flight", day));
            title.with(bin("/booked-flights/" + e.flightId().id() + "/cancel", "Cancel flight", day));
        }
        return div().withClass("entry-card entry-card--flight").with(
                div().withClass("entry-header").with(
                        rawHtml(FLIGHT_SVG),
                        span(kindLabel).withClass("entry-kind entry-kind--flight")
                ),
                title,
                div().withClass("entry-detail").with(
                        strong(e.departureAirportCode()),
                        text(" "),
                        ZonedTimeTag.render(e.departureDateTime(), TIME_FORMAT),
                        rawHtml("&nbsp;&rarr;&nbsp;"),
                        strong(e.arrivalAirportCode()),
                        text(" "),
                        ZonedTimeTag.render(e.arrivalDateTime(), TIME_FORMAT)
                )
        );
    }

    private static DivTag renderTrain(TrainItineraryEntry e, boolean isOwner, LocalDate day) {
        String kindLabel = e.role() == TrainDayRole.ARRIVAL ? "Arriving" : "Train";
        DivTag card = div().withClass("entry-card entry-card--train").with(
                div().withClass("entry-header").with(
                        rawHtml(TRAIN_SVG),
                        span(kindLabel).withClass("entry-kind entry-kind--train")
                ),
                // Station -> station moved to the top of the entry; stations keep their maps links.
                div().withClass("entry-title").with(
                        stationContent(e.departureStationName(), e.departureMapsUrl()),
                        rawHtml("&nbsp;&rarr;&nbsp;"),
                        stationContent(e.arrivalStationName(), e.arrivalMapsUrl())
                )
        );
        // Service-ID line carries the OWNER edit pencil at its end; when there is no service id
        // the pencil still appears on its own (owner only).
        boolean hasService = !e.serviceId().isBlank();
        if (hasService || isOwner) {
            DivTag serviceLine = div().withClass("entry-detail");
            if (hasService) {
                serviceLine.with(span(e.serviceId()));
            }
            if (isOwner) {
                serviceLine.with(pencil("/booked-trains/" + e.tripId().id(), "Edit train", day));
                serviceLine.with(bin("/booked-trains/" + e.tripId().id() + "/cancel",
                        "Cancel train", day));
            }
            card.with(serviceLine);
        }
        card.with(
                div().withClass("entry-detail").with(
                        ZonedTimeTag.render(e.departureDateTime(), TIME_FORMAT),
                        rawHtml("&nbsp;&rarr;&nbsp;"),
                        ZonedTimeTag.render(e.arrivalDateTime(), TIME_FORMAT)
                )
        );
        return card;
    }

    private static DomContent stationContent(String name, String mapsUrl) {
        if (mapsUrl.isBlank()) {
            return span(name);
        }
        return a(name).withHref(mapsUrl).withTarget("_blank").withRel("noopener");
    }

    private static DivTag renderHotel(HotelItineraryEntry e, boolean isOwner, LocalDate day) {
        String kindLabel = e.dayRole() == HotelDayRole.CHECK_IN ? "Check-In" : "Check-Out";
        Address addr = e.address();
        String cityLine = addr.city()
                + (addr.region().isEmpty() ? "" : ", " + addr.region())
                + " " + addr.postalCode();
        DivTag title = div().withClass("entry-title").with(
                a(e.hotelName()).withHref(e.mapsUrl()).withTarget("_blank").withRel("noopener"));
        if (isOwner) {
            title.with(pencil("/booked-hotels/" + e.hotelBookingId().id(), "Edit hotel", day));
            title.with(bin("/booked-hotels/" + e.hotelBookingId().id() + "/cancel", "Cancel hotel", day));
        }
        return div().withClass("entry-card entry-card--lodging").with(
                div().withClass("entry-header").with(
                        rawHtml(HOTEL_SVG),
                        span(kindLabel).withClass("entry-kind entry-kind--lodging")
                ),
                title,
                div(addr.street()).withClass("entry-detail"),
                div(cityLine).withClass("entry-detail entry-location"),
                div(new CityLabel().countryName(addr.country())).withClass("entry-detail entry-location"),
                checkOutOrCheckInTime(e)
        );
    }

    /**
     * A check-out reads "by 11:00 AM" — on every check-out, moved or not (Ted, 2026-11-15, option A
     * of {@code docs/mockups/ItineraryCheckOutOrder.html}). The time is the latest he may leave,
     * and the projector sorts a check-out above an earlier train out of town, so a bare "11:00 AM"
     * there would read as the day being out of order.
     */
    private static DivTag checkOutOrCheckInTime(HotelItineraryEntry e) {
        DivTag line = div().withClass("entry-detail");
        if (e.dayRole() == HotelDayRole.CHECK_OUT) {
            line.with(text("by "));
        }
        return line.with(ZonedTimeTag.render(e.anchorDateTime(), TIME_FORMAT));
    }

    private static DivTag renderGathering(GatheringItineraryEntry e, boolean isOwner, LocalDate day) {
        DomContent titleContent = e.infoUrl().isBlank()
                ? new Text(e.title())
                : a(e.title()).withHref(e.infoUrl()).withTarget("_blank").withRel("noopener");
        DivTag title = div().withClass("entry-title").with(titleContent);
        if (isOwner) {
            title.with(pencil("/planned-gatherings/" + e.gatheringId().id(), "Edit gathering", day));
        }
        DivTag card = div().withClass("entry-card entry-card--gathering").with(
                div("Gathering").withClass("entry-kind entry-kind--gathering"),
                title,
                div(e.venueLocation()).withClass("entry-detail"),
                div().withClass("entry-detail").with(
                        ZonedTimeTag.render(e.anchorDateTime(), TIME_FORMAT),
                        rawHtml(" &ndash; "),
                        ZonedTimeTag.render(e.endDateTime(), TIME_FORMAT)
                )
        );
        if (e.speaking()) {
            card.with(div("Speaking").withClass("speaking-badge"));
        }
        return card;
    }

    /**
     * <strong>The owner's title opens the conference's page in this app</strong>; a family viewer
     * still gets the conference's own site, and with neither the title stays plain text rather than
     * becoming a link to nowhere (Ted, 2026-09-04).
     * <p>
     * <strong>No pencil</strong>, unlike the gathering card beside it: there is no change form for
     * a conference, and a pencil that opened a read-only page would be the app's first lying
     * affordance — a pencil means edit and nothing else. The title carries it instead.
     */
    private static DivTag renderConference(ConferenceItineraryEntry e, boolean isOwner) {
        String kindLabel = e.totalDays() > 1
                ? "Day " + e.dayNumber() + " of " + e.totalDays()
                : "Conference";
        String location = new CityLabel().label(e.venueAddress());
        DomContent titleContent = conferenceTitle(e, isOwner);
        DivTag card = div().withClass("entry-card entry-card--conference").with(
                div(kindLabel).withClass("entry-kind entry-kind--conference"),
                div().withClass("entry-title").with(titleContent),
                div(e.venueName()).withClass("entry-detail"),
                div(location).withClass("entry-detail entry-location")
        );
        conferenceBadge(e).ifPresent(card::with);
        return card;
    }

    /**
     * <strong>At most one chip, and never both</strong> — the rule
     * {@code CalendarViewBuilder.conferenceBadges} holds, repeated here rather than reinvented:
     * "Maybe" while the conference is still speculative, "Speaking" once Ted is committed and
     * speaking. They cannot co-occur, because {@code ItineraryProjector} sets the speaking flag
     * only on a committed conference — so a pair saying "he was asked to speak somewhere he has
     * not decided about" is not constructible. A committed conference he merely attends wears
     * nothing, which is the right default reading of an itinerary card.
     * <p>
     * The word is "Speaking" rather than the calendar's "A Ted Talk" because that is what the
     * gathering card beside it already says; the two pages disagreeing on wording is noted in
     * {@code docs/Cleanup_Tasks.md} rather than settled here.
     */
    private static Optional<DivTag> conferenceBadge(ConferenceItineraryEntry e) {
        if (e.commitment() == AttendanceCommitment.WATCHING) {
            return Optional.of(div("Maybe").withClass("maybe-badge"));
        }
        return e.speaking()
                ? Optional.of(div("Speaking").withClass("speaking-badge"))
                : Optional.empty();
    }

    private static DomContent conferenceTitle(ConferenceItineraryEntry e, boolean isOwner) {
        if (isOwner) {
            return a(e.name()).withHref("/conferences/" + e.conferenceId().id())
                              .withTitle("Open this conference's details");
        }
        return e.infoUrl().isBlank()
                ? new Text(e.name())
                : a(e.name()).withHref(e.infoUrl()).withTarget("_blank").withRel("noopener");
    }

    /**
     * A short hop with no booking, so there is no service id to show: both ends and the
     * (approximate) times, and nothing else — the airport code or hotel name already says where
     * each end is, so a cities line only repeated the journey (Ted, 2026-08-20).
     * <p>
     * When Ted recorded how the hop is made — a bus, a subway line, "taxi" — that is the title,
     * because it is what he acts on, and the route drops under the times (Ted, 2026-10-10). With no
     * mode the route stays the title, as it was before the field existed. The itinerary is
     * OWNER/FAMILY only, so the mode is safe in full here.
     * <p>
     * The owner gets the pencil, then the bin, as on a flight (mockup ChangeGroundTransfer A): the
     * pencil opens Change Ground Transfer, which since slice 5 is how a wrong or outdated ride is
     * corrected, and the bin removes a ride that is not happening at all.
     * <p>
     * An end that is no longer valid gets a strip at the foot of the card (mockup StaleGroundTransfer
     * M3), one per end, origin first: the sentence Schedule Problems uses, then the owner's fixes.
     * Family sees the sentence alone, with no greyed control in the links' place. After a Still fine
     * the green line stands where the strip was.
     */
    private static DivTag renderGroundTransfer(GroundTransferItineraryEntry e, boolean isOwner, LocalDate day,
                                               List<OutdatedTransferEndpoint> outdatedEnds,
                                               Optional<KeptRide> kept) {
        boolean hasMode = !e.mode().isBlank();
        DivTag route = div().with(
                span(e.origin()),
                rawHtml("&nbsp;&rarr;&nbsp;"),
                span(e.destination())
        );
        DivTag title = hasMode
                ? div().withClass("entry-title").with(span(e.mode()))
                : route.withClass("entry-title");
        if (isOwner) {
            title.with(pencil("/ground-transfers/" + e.groundTransferId().id() + "/change",
                            "Change ground transfer", day),
                    bin("/ground-transfers/" + e.groundTransferId().id() + "/cancel",
                            "Cancel ground transfer", day));
        }
        DivTag card = div().withClass("entry-card entry-card--ground-transfer").with(
                div().withClass("entry-header").with(
                        rawHtml(TRANSFER_SVG),
                        span("Ground transfer").withClass("entry-kind entry-kind--ground-transfer")
                ),
                title,
                div().withClass("entry-detail").with(
                        ZonedTimeTag.render(e.departsAt(), TIME_FORMAT),
                        rawHtml("&nbsp;&rarr;&nbsp;"),
                        ZonedTimeTag.render(e.arrivesAt(), TIME_FORMAT)
                )
        );
        if (hasMode) {
            card.with(route.withClass("entry-detail"));
        }
        outdatedEnds.stream()
                .filter(outdated -> outdated.groundTransferId().equals(e.groundTransferId()))
                .sorted(Comparator.comparing(OutdatedTransferEndpoint::side))
                .map(outdated -> outdatedStrip(outdated, isOwner, day))
                .forEach(card::with);
        kept.filter(keptRide -> keptRide.groundTransferId().equals(e.groundTransferId()))
                .map(keptRide -> KeptNote.render(Optional.of(keptRide.sentence())))
                .ifPresent(card::with);
        return card;
    }

    /** "Motel One Berlin-Alexanderplatz was canceled. Change transfer →", in the problem amber. */
    private static DivTag outdatedStrip(OutdatedTransferEndpoint outdated, boolean isOwner, LocalDate day) {
        SpanTag sentence = span(OutdatedEndpointSentence.of(outdated) + ".");
        if (isOwner) {
            sentence.with(text(" "), span().withClass("strip-actions").with(
                    ProblemFix.forItineraryStrip(outdated, day).stream()
                            .map(fix -> a().withHref(fix.href()).with(text(fix.label()), rawHtml(" &rarr;")))
                            .toList()));
        }
        return div().withClass("outdated-strip").with(rawHtml(WARNING_SVG), sentence);
    }

    /**
     * There is no edit page yet, so the owner's action in the pencil's slot is a cancel — as on a
     * ground transfer, and for a related reason: a wrong private event keeps asserting that Ted is
     * in that city, which shapes away days and hides the night it appears to account for.
     * <p>
     * The bin is OWNER-only, and for a family viewer it is <em>absent</em> rather than greyed:
     * greying says "this exists but not for you now", and family will never cancel Ted's dinner.
     */
    private static DivTag renderPrivateEvent(PrivateEventItineraryEntry e, boolean isOwner, LocalDate day) {
        // Itinerary is OWNER/FAMILY only, so full detail is fine here — redaction is an
        // anonymous-calendar concern. No title link: a private event has no public info URL.
        DivTag title = div().withClass("entry-title").with(span(e.title()));
        if (isOwner) {
            title.with(bin("/planned-private-events/" + e.privateEventId().id() + "/cancel",
                    "Cancel private event", day));
        }
        return div().withClass("entry-card entry-card--private-event").with(
                div("Private").withClass("entry-kind entry-kind--private-event"),
                title,
                div(e.venueLocation()).withClass("entry-detail"),
                div().withClass("entry-detail").with(
                        ZonedTimeTag.render(e.anchorDateTime(), TIME_FORMAT),
                        rawHtml(" &ndash; "),
                        ZonedTimeTag.render(e.endDateTime(), TIME_FORMAT)
                )
        );
    }
}
