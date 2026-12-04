package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.HotelEmailWords;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint;
import dev.ted.jittertravel.application.ScheduleProblem;
import j2html.tags.DomContent;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Locale;

import static j2html.TagCreator.*;

public class ScheduleProblemsRenderer {

    private static final String DATE_TIME_FORMAT = "MMM d, h:mm a";
    private static final String DAY_DATE_TIME_FORMAT = "EEE, MMM d, h:mm a";
    private static final String TIME_FORMAT = "h:mm a";
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH);
    private static final HotelEmailWords WORDS = new HotelEmailWords();

    /**
     * Why a scheduling clash has no link: neither side carries an id to edit. Specified as F6 of
     * {@code docs/archived/ProblemCalendarPlan.md}; the gap itself is now owned by
     * {@code docs/ProblemCauseLinkingPlan.md}, which is what "cause-linking" here names.
     * <p>
     * The wording stays as it is — it is a rendered {@code title} and pinned by
     * {@code ScheduleProblemsRendererTest} — and it stays honest only while this really is the
     * only unlinkable problem. Build the plan and this constant goes, rather than being reworded.
     */
    private static final String NO_FIX_REASON =
            "Editing a gathering from here arrives with cause-linking";

    private static final String CSS = """
            .page { max-width: 1100px; }
            .no-problems { color: var(--muted-text); font-style: italic; font-size: 0.95rem; padding: 2rem 0; }
            .problem-columns { display: grid; grid-template-columns: 1fr 1fr; gap: 2rem; align-items: start; }
            .column-heading {
                font-size: 0.75rem; font-weight: 700; text-transform: uppercase;
                letter-spacing: 0.1em; margin: 0 0 0.6rem;
            }
            .column-heading--travel    { color: #92400e; }
            .column-heading--hotel     { color: #1e40af; }
            .column-heading--scheduling { color: #991b1b; }
            .column-heading--duplicate { color: #9a3412; }
            .problem-list { display: flex; flex-direction: column; gap: 0.6rem; }
            .problem-card { border-left: 4px solid transparent; border-radius: 0 6px 6px 0; padding: 0.6rem 0.85rem; }
            .problem-card--missing-travel   { border-left-color: #b45309; background: #fef3c7; }
            .problem-card--missing-hotel    { border-left-color: #1d4ed8; background: #dbeafe; }
            .problem-card--scheduling-conflict { border-left-color: #dc2626; background: #fee2e2; }
            .problem-card--city-conflict { border-left-color: #7c3aed; background: #ede9fe; }
            /* Amber, not red: a second booking costs money, but Ted can cancel it. */
            .problem-card--duplicate-hotel { border-left-color: #c2410c; background: #ffedd5; }
            .problem-card--overlapping-travel { border-left-color: #a16207; background: #fef9c3; }
            .column-heading--overlap { color: #854d0e; }
            /* A permanent underline, never a hover-only one: the iPad has no pointer, so a link
               that only announces itself on :hover is invisible there. */
            .overlap-leg-link { color: #854d0e; text-decoration: underline; }
            .problem-title  { font-weight: 600; font-size: 0.9rem; color: #1f2937; }
            .problem-detail { font-size: 0.82rem; color: #374151; margin-top: 0.15rem; }
            .empty-column   { color: var(--muted-text); font-style: italic; font-size: 0.85rem; }
            /* Every card keeps its actions in this one place. What goes in it follows the
               dropdown rule (Ted, 2026-08-21): up to three choices are links, above three a menu.
               Wrapping, never scrolling — a card narrowed to a phone stacks its links instead of
               pushing the page sideways. */
            .fix-slot { margin-top: 0.4rem; display: flex; flex-wrap: wrap; gap: 0.35rem; }
            .fix-summary {
                display: inline-block; font-size: 0.78rem; font-weight: 600;
                color: #1f2937; background: rgba(255, 255, 255, 0.75);
                border: 1px solid rgba(0, 0, 0, 0.15); border-radius: 5px;
                padding: 0.15rem 0.5rem;
            }
            .fix-summary:hover { background: #ffffff; }
            /* The one-answer control is a link in the chip, so it looks the same as the menu's
               summary and lands a click sooner. */
            a.fix-summary { color: #1f2937; text-decoration: none; }
            a.fix-summary:hover { text-decoration: none; }
            /* A problem with nothing to link to keeps the slot and says why, rather than leaving
               a card with no vocabulary at all. */
            .fix-summary--disabled { color: var(--muted-text); cursor: default; opacity: 0.75; }
            .fix-summary--disabled:hover { background: rgba(255, 255, 255, 0.75); }
            /* Outdated ground transfers (docs/mockups/StaleGroundTransfer.html, M1): the problem
               amber like Missing Travel, and the itinerary's own taxi and GROUND TRANSFER label,
               so the card is recognized as the transfer it is on both pages. */
            .column-heading--outdated { color: #92400e; }
            .outdated-section { margin-bottom: 2rem; }
            .problem-card--outdated-transfer { border-left-color: #b45309; background: #fef3c7; }
            .problem-kind {
                display: flex; align-items: center; gap: 0.3rem; margin-top: 0.3rem;
                font-size: 0.68rem; font-weight: 700; text-transform: uppercase;
                letter-spacing: 0.08em; color: #854d0e;
            }
            .problem-kind svg { width: 13px; height: 13px; flex-shrink: 0; }
            /* Room between the List/Calendar toggle and whichever section comes first: a heading
               set right under the buttons read as their caption (Ted, 2026-12-02). */
            .view-toggle { margin-bottom: 1.25rem; }
            /* A stay a hotel emailed is cancelled but is still booked here (D8,
               docs/mockups/CancelledByEmailProblem.html): the amber of a duplicate stay, which is
               the same question, "which room am I still paying for?". */
            .cancelled-by-email-section { margin-bottom: 2rem; }
            /* A hotel email waiting to be handled (D7, docs/mockups/UnhandledEmailProblem.html):
               the same stay amber, beside the D8 section, both being about what a hotel emailed. */
            .email-waiting-section { margin-bottom: 2rem; }
            """;

    public static String render(List<ScheduleProblem> problems) {
        return render(problems, Optional.empty());
    }

    /** As above, with the green "Kept …" line a Still fine leaves behind (M7), when there is one. */
    public static String render(List<ScheduleProblem> problems, Optional<String> kept) {
        Sections sections = Sections.of(problems);
        List<ScheduleProblem.MissingTravel> travel = sections.travel();
        List<ScheduleProblem.MissingHotel> hotel = sections.hotel();
        List<ScheduleProblem.DuplicateHotel> duplicates = sections.duplicates();
        List<ScheduleProblem.OverlappingTravel> overlaps = sections.overlaps();
        List<ScheduleProblem.SchedulingConflict> scheduling = sections.scheduling();
        List<ScheduleProblem.DifferentCityConflict> cityConflicts = sections.cityConflicts();
        List<OutdatedTransferEndpoint> outdated = sections.outdated();
        List<ScheduleProblem.CancelledByEmail> cancelledByEmail = sections.cancelledByEmail();
        List<ScheduleProblem.EmailWaiting> emailsWaiting = sections.emailsWaiting();

        return "<!DOCTYPE html>\n" + html(
                Page.head("Schedule Problems", CSS + DisclosureMenu.CSS + KeptNote.CSS),
                body(
                        div().withClass("page").with(
                                Page.viewNav(Page.NavAudience.OWNER, "/schedule-problems"),
                                h1("Schedule Problems"),
                                ProblemViewToggle.render(ProblemView.LIST),
                                KeptNote.render(kept),
                                problems.isEmpty()
                                        ? renderNoProblems()
                                        : renderProblems(outdated, cancelledByEmail, emailsWaiting, travel, hotel,
                                                         duplicates, overlaps, scheduling, cityConflicts)
                        ),
                        rawHtml("<script>" + DisclosureMenu.SCRIPT + "</script>")
                )
        ).withLang("en").render();
    }

    private static DomContent renderNoProblems() {
        return p("No problems found — your schedule looks complete.").withClass("no-problems");
    }

    private static DomContent renderProblems(
            List<OutdatedTransferEndpoint> outdated,
            List<ScheduleProblem.CancelledByEmail> cancelledByEmail,
            List<ScheduleProblem.EmailWaiting> emailsWaiting,
            List<ScheduleProblem.MissingTravel> travel,
            List<ScheduleProblem.MissingHotel> hotel,
            List<ScheduleProblem.DuplicateHotel> duplicates,
            List<ScheduleProblem.OverlappingTravel> overlaps,
            List<ScheduleProblem.SchedulingConflict> scheduling,
            List<ScheduleProblem.DifferentCityConflict> cityConflicts) {
        return div().with(
                // First, above the columns (Ted, 2026-11-27): a ride already planned that is now
                // wrong sits on the itinerary as if it were fine, which makes it the most urgent.
                outdated.isEmpty()
                        ? span()
                        : renderOutdatedTransfersSection(outdated),
                // Above the columns too, for the same reason: the stay looks fine everywhere else.
                cancelledByEmail.isEmpty()
                        ? span()
                        : renderCancelledByEmailSection(cancelledByEmail),
                // Beside it: the other thing a hotel emailed that the app has not been told (D7).
                emailsWaiting.isEmpty()
                        ? span()
                        : renderEmailsWaitingSection(emailsWaiting),
                div().withClass("problem-columns").with(
                        renderTravelColumn(travel),
                        renderHotelColumn(hotel)
                ),
                duplicates.isEmpty()
                        ? span()
                        : renderDuplicatesSection(duplicates),
                overlaps.isEmpty()
                        ? span()
                        : renderOverlappingTravelSection(overlaps),
                scheduling.isEmpty()
                        ? span()
                        : renderSchedulingSection(scheduling),
                cityConflicts.isEmpty()
                        ? span()
                        : renderCityConflictsSection(cityConflicts)
        );
    }

    private static DomContent renderTravelColumn(List<ScheduleProblem.MissingTravel> travel) {
        return div().with(
                p("Missing Travel").withClass("column-heading column-heading--travel"),
                travel.isEmpty()
                        ? p("None").withClass("empty-column")
                        : div().withClass("problem-list").with(
                                each(travel, p -> div().withClass("problem-card problem-card--missing-travel").with(
                                        div(ProblemBand.route(p)).withClass("problem-title"),
                                        travelDetail(p),
                                        fixSlot(p)
                                ))
                        )
        );
    }

    /**
     * A gap out of home has no stranded stretch to report — its window is the single moment he has
     * to be somewhere else (see {@code ScheduleTimeline.gapLeaving}). "Arrive Nov 11 — next leg
     * departs Nov 11" would be true and useless; what he needs is the one date.
     */
    private static DomContent travelDetail(ScheduleProblem.MissingTravel gap) {
        if (gap.arrivedAt().equals(gap.nextDepartureAt())) {
            return div().withClass("problem-detail").with(
                    text("Nothing booked — needed by "),
                    ZonedTimeTag.render(gap.nextDepartureAt(), DATE_TIME_FORMAT)
            );
        }
        return div().withClass("problem-detail").with(
                text("Arrive "),
                ZonedTimeTag.render(gap.arrivedAt(), DATE_TIME_FORMAT),
                text(" — next leg departs "),
                ZonedTimeTag.render(gap.nextDepartureAt(), DATE_TIME_FORMAT)
        );
    }

    private static DomContent renderHotelColumn(List<ScheduleProblem.MissingHotel> hotel) {
        return div().with(
                p("Missing Hotel").withClass("column-heading column-heading--hotel"),
                hotel.isEmpty()
                        ? p("None").withClass("empty-column")
                        : div().withClass("problem-list").with(
                                each(hotel, p -> div().withClass("problem-card problem-card--missing-hotel").with(
                                        div().withClass("problem-title").with(
                                                text(p.city()),
                                                p.conferenceName().isBlank()
                                                        ? span()
                                                        : text(" — for " + p.conferenceName())
                                        ),
                                        div("No hotel covering checking in on "
                                            + p.checkIn().format(DATE)
                                            + " through check out on "
                                            + p.checkOut().format(DATE))
                                                .withClass("problem-detail"),
                                        fixSlot(p)
                                ))
                        )
        );
    }

    /**
     * Every doubly-booked stay is named with its city and its booking intent, because the question
     * this row raises is "which one do I cancel?" — and the tentative one is usually the answer.
     */
    private static DomContent renderDuplicatesSection(List<ScheduleProblem.DuplicateHotel> duplicates) {
        return div().withStyle("margin-top: 2rem;").with(
                p("Duplicate Hotels").withClass("column-heading column-heading--duplicate"),
                div().withClass("problem-list").with(
                        each(duplicates, p -> div().withClass("problem-card problem-card--duplicate-hotel").with(
                                div(p.stays().size() + " hotels booked for the same nights")
                                        .withClass("problem-title"),
                                div("Nights of " + p.firstNight().format(DATE)
                                    + " through " + p.lastNight().format(DATE)
                                    + " — check out " + p.checkOut().format(DATE))
                                        .withClass("problem-detail"),
                                each(p.stays(), stay -> div(stay.hotelName() + ", " + stay.city()
                                                            + " (" + intentLabel(stay) + ")")
                                        .withClass("problem-detail")),
                                fixSlot(p)
                        ))
                )
        );
    }

    private static String intentLabel(ScheduleProblem.DuplicateStay stay) {
        return stay.bookingIntent().name().toLowerCase(Locale.ENGLISH);
    }

    /**
     * Two booked legs at once. Each leg's name links to its own page — its edit page today, a
     * detail page if one ever ships (Ted, 2026-09-06) — because the first thing to do about the
     * pair is to go and look at one of them. That is a text link and not a pencil, so it does not
     * touch the "an icon means one thing" rule; the whole surface is OWNER-only.
     */
    /**
     * M1 of {@code docs/mockups/StaleGroundTransfer.html}: the change leads, as the card's title in
     * the same sentence the band and the itinerary strip use; then the taxi and GROUND TRANSFER,
     * the route and the ride's day and times.
     */
    private static DomContent renderOutdatedTransfersSection(List<OutdatedTransferEndpoint> outdated) {
        return div().withClass("outdated-section").with(
                p("Outdated Ground Transfers").withClass("column-heading column-heading--outdated"),
                div().withClass("problem-list").with(
                        each(outdated, problem -> div().withClass("problem-card problem-card--outdated-transfer").with(
                                div(OutdatedEndpointSentence.of(problem)).withClass("problem-title"),
                                div().withClass("problem-kind").with(
                                        rawHtml(ItineraryRenderer.TRANSFER_SVG), span("Ground transfer")),
                                div(problem.route()).withClass("problem-detail"),
                                div().withClass("problem-detail").with(rideTimes(problem)),
                                fixSlot(problem)
                        ))
                )
        );
    }

    /**
     * Option B of {@code docs/mockups/CancelledByEmailProblem.html} (Ted, 2026-12-02): the stay
     * leads, then its nights, then which email said so and the number it named the stay by.
     */
    private static DomContent renderCancelledByEmailSection(List<ScheduleProblem.CancelledByEmail> cancelled) {
        return div().withClass("cancelled-by-email-section").with(
                p("Cancelled by Email").withClass("column-heading column-heading--duplicate"),
                div().withClass("problem-list").with(
                        each(cancelled, p -> div().withClass("problem-card problem-card--duplicate-hotel").with(
                                div(p.hotelName() + " — cancelled by email, still booked")
                                        .withClass("problem-title"),
                                div("Nights of " + p.checkIn().format(DATE)
                                    + " through " + p.checkOut().minusDays(1).format(DATE)
                                    + " — check out " + p.checkOut().format(DATE))
                                        .withClass("problem-detail"),
                                div().withClass("problem-detail").with(
                                        text(HotelEmailCard.senderName(p.sender()) + " cancellation email received "),
                                        ZonedTimeTag.render(p.receivedAt(), "MMM d"),
                                        text(" · Confirmation " + p.confirmationNumber())),
                                fixSlot(p)
                        ))
                )
        );
    }

    /**
     * The decided wording of {@code docs/mockups/UnhandledEmailProblem.html} (Ted, 2026-12-02): the
     * title names the email, the line under it its nights, when it arrived and, for a cancellation,
     * the state of the stay it names. An email no handler read has no nights.
     */
    private static DomContent renderEmailsWaitingSection(List<ScheduleProblem.EmailWaiting> waiting) {
        return div().withClass("email-waiting-section").with(
                p("Hotel Emails Waiting to be Handled").withClass("column-heading column-heading--duplicate"),
                div().withClass("problem-list").with(
                        each(waiting, p -> div().withClass("problem-card problem-card--duplicate-hotel").with(
                                div(ProblemBand.emailWaitingTitle(p)).withClass("problem-title"),
                                div().withClass("problem-detail").with(emailWaitingDetail(p)),
                                fixSlot(p)
                        ))
                )
        );
    }

    /** "Wed, Dec 9 – Fri, Dec 11 · received Dec 1 · stay already marked as cancelled". */
    private static DomContent emailWaitingDetail(ScheduleProblem.EmailWaiting waiting) {
        String nights = switch (waiting.reading()) {
            case ScheduleProblem.EmailWaiting.Confirmation read -> WORDS.nights(read.checkIn(), read.checkOut()) + " · ";
            case ScheduleProblem.EmailWaiting.Cancellation read -> WORDS.nights(read.checkIn(), read.checkOut()) + " · ";
            case ScheduleProblem.EmailWaiting.NotRecognized ignored -> "";
        };
        return span(
                text(nights + "received "),
                ZonedTimeTag.render(waiting.receivedAt(), "MMM d"),
                text(ProblemBand.namedStayLine(waiting).map(line -> " · " + line).orElse("")));
    }

    /**
     * "Fri, Nov 20, 4:00–5:00 PM", in the ride's own zone, as the mockup writes it: the first time
     * drops its AM/PM when both share one, which only a ride crossing noon or midnight does not.
     */
    private static DomContent rideTimes(OutdatedTransferEndpoint problem) {
        boolean sameHalfOfTheDay = problem.departsAt().localDateTime().getHour() / 12
                                   == problem.arrivesAt().localDateTime().getHour() / 12;
        return span(
                ZonedTimeTag.render(problem.departsAt(), sameHalfOfTheDay ? "EEE, MMM d, h:mm" : DAY_DATE_TIME_FORMAT),
                rawHtml("&ndash;"),
                ZonedTimeTag.render(problem.arrivesAt(), TIME_FORMAT));
    }

    private static DomContent renderOverlappingTravelSection(
            List<ScheduleProblem.OverlappingTravel> overlaps) {
        return div().withStyle("margin-top: 2rem;").with(
                p("Overlapping Travel").withClass("column-heading column-heading--overlap"),
                div().withClass("problem-list").with(
                        each(overlaps, p -> div().withClass("problem-card problem-card--overlapping-travel").with(
                                div().withClass("problem-title").with(
                                        overlapLeg(p.first()),
                                        text(" and "),
                                        overlapLeg(p.second()),
                                        text(" are both booked at once")
                                ),
                                // Each side keeps its own zone, for the reason a scheduling clash
                                // does: two overlapping legs can fall on different local dates.
                                div().withClass("problem-detail").with(
                                        overlapSide(p.first()),
                                        text(" overlaps "),
                                        overlapSide(p.second())
                                ),
                                fixSlot(p)
                        ))
                )
        );
    }

    private static DomContent overlapLeg(ScheduleProblem.OverlappingLeg leg) {
        return a(leg.leg().label())
                .withHref(leg.leg().detailsPath())
                .withClass("overlap-leg-link");
    }

    private static DomContent overlapSide(ScheduleProblem.OverlappingLeg leg) {
        return span(
                ZonedTimeTag.render(leg.departure(), DAY_DATE_TIME_FORMAT),
                rawHtml("&ndash;"),
                ZonedTimeTag.render(leg.arrival(), TIME_FORMAT),
                text(" (" + leg.fromCity() + " \u2192 " + leg.toCity() + ")")
        );
    }

    private static DomContent renderSchedulingSection(List<ScheduleProblem.SchedulingConflict> scheduling) {
        return div().withStyle("margin-top: 2rem;").with(
                p("Scheduling Conflicts").withClass("column-heading column-heading--scheduling"),
                div().withClass("problem-list").with(
                        each(scheduling, p -> div().withClass("problem-card problem-card--scheduling-conflict").with(
                                div(p.first().name() + " conflicts with " + p.second().name())
                                        .withClass("problem-title"),
                                // Each side shows its OWN date: overlapping gatherings in different
                                // zones can fall on different local days, so there is no shared date.
                                div().withClass("problem-detail").with(
                                        conflictSide(p.first()),
                                        text(" overlaps "),
                                        conflictSide(p.second())
                                ),
                                fixSlot(p)
                        ))
                )
        );
    }

    private static DomContent conflictSide(ScheduleProblem.ConflictingGathering gathering) {
        return span(
                ZonedTimeTag.render(gathering.startsAt(), DAY_DATE_TIME_FORMAT),
                rawHtml("&ndash;"),
                ZonedTimeTag.render(gathering.endsAt(), TIME_FORMAT),
                gathering.city().isBlank()
                        ? span()
                        : text(" (" + gathering.city() + ")")
        );
    }

    private static DomContent renderCityConflictsSection(List<ScheduleProblem.DifferentCityConflict> cityConflicts) {
        return div().withStyle("margin-top: 2rem;").with(
                p("City Conflicts").withClass("column-heading").withStyle("color: #7c3aed;"),
                div().withClass("problem-list").with(
                        each(cityConflicts, p -> div().withClass("problem-card problem-card--city-conflict").with(
                                div(p.gatheringName() + " (" + p.gatheringCity() + ")"
                                    + " — during "
                                    + p.conferenceName() + " (" + p.conferenceCity() + ")")
                                        .withClass("problem-title"),
                                div(p.date().format(DATE)).withClass("problem-detail"),
                                fixSlot(p)
                        ))
                )
        );
    }

    /**
     * The card's fix control: always present, always in the same place, whatever the problem type.
     * A problem with no fix yet ({@code SchedulingConflict}) shows the same control greyed with the
     * reason, per the affordance rule in CLAUDE.md — removing it would change the card's vocabulary
     * from row to row and hide that fixing is a thing you can do here at all.
     */
    /**
     * The card's actions, in the one place every card keeps for them. What sits in the slot
     * follows the standing dropdown rule (Ted, 2026-08-21): <strong>a dropdown only above three
     * choices, or where space is constrained</strong>. A problem card has a whole column's width
     * and at most three answers, so its fixes are links — the menu is left for a duplicate booked
     * four ways, which is the only case here that can exceed three.
     * <p>
     * None is the greyed control with its reason (F6), which stays: a card with no vocabulary at
     * all teaches nothing. The affordance rule the old menu was justified by is about position
     * <em>within a column</em>, where every card is the same problem type and so carries the same
     * control row to row; across columns the widths now differ, which is the accepted trade.
     */
    private static DomContent fixSlot(ScheduleProblem problem) {
        List<ProblemFix> fixes = ProblemFix.forProblem(problem, LinkOrigin.PROBLEM_LIST);
        if (fixes.isEmpty()) {
            return div().withClass("fix-slot").with(
                    span("Fix").withClass("fix-summary fix-summary--disabled")
                            .withTitle(NO_FIX_REASON));
        }
        if (fixes.size() > ProblemFix.MENU_THRESHOLD) {
            return div().withClass("fix-slot").with(
                    DisclosureMenu.render(rawHtml("Fix &#9662;"), "fix-summary",
                            fixes.stream()
                                    .map(fix -> DisclosureMenu.item(fix.label(), fix.href()))
                                    .toList()));
        }
        return div().withClass("fix-slot").with(
                fixes.stream()
                        .map(fix -> a().withHref(fix.href()).withClass("fix-summary")
                                .with(text(fix.label()), rawHtml(" &rarr;")))
                        .toList());
    }
    /**
     * The problems split by kind, by an <strong>exhaustive switch</strong> over the sealed
     * {@link ScheduleProblem}.
     * <p>
     * <strong>This replaced five {@code instanceof} filters, and that is the point.</strong> The
     * three other places that map over a problem — {@code ProblemKey.of}, {@code ProblemFix.fixesFor}
     * and {@code ProblemBand.from} — are all exhaustive switches whose javadoc says a new problem
     * type cannot be added without answering their question. This one silently opted out: a sixth
     * variant matched none of the filters, so it was keyed, linked and drawn on the problem calendar
     * and was <em>absent from this page</em>, with nothing failing. Adding
     * {@code OverlappingTravel} is what made that concrete, but the hole was there for any variant.
     * <p>
     * Keep it a switch. A filter, an {@code instanceof} chain, or a default arm puts the hole back.
     */
    private record Sections(
            List<ScheduleProblem.MissingTravel> travel,
            List<ScheduleProblem.MissingHotel> hotel,
            List<ScheduleProblem.DuplicateHotel> duplicates,
            List<ScheduleProblem.OverlappingTravel> overlaps,
            List<ScheduleProblem.SchedulingConflict> scheduling,
            List<ScheduleProblem.DifferentCityConflict> cityConflicts,
            List<OutdatedTransferEndpoint> outdated,
            List<ScheduleProblem.CancelledByEmail> cancelledByEmail,
            List<ScheduleProblem.EmailWaiting> emailsWaiting) {

        static Sections of(List<ScheduleProblem> problems) {
            List<ScheduleProblem.MissingTravel> travel = new ArrayList<>();
            List<ScheduleProblem.MissingHotel> hotel = new ArrayList<>();
            List<ScheduleProblem.DuplicateHotel> duplicates = new ArrayList<>();
            List<ScheduleProblem.OverlappingTravel> overlaps = new ArrayList<>();
            List<ScheduleProblem.SchedulingConflict> scheduling = new ArrayList<>();
            List<ScheduleProblem.DifferentCityConflict> cityConflicts = new ArrayList<>();
            List<OutdatedTransferEndpoint> outdated = new ArrayList<>();
            List<ScheduleProblem.CancelledByEmail> cancelledByEmail = new ArrayList<>();
            List<ScheduleProblem.EmailWaiting> emailsWaiting = new ArrayList<>();
            for (ScheduleProblem problem : problems) {
                switch (problem) {
                    case ScheduleProblem.MissingTravel p -> travel.add(p);
                    case ScheduleProblem.MissingHotel p -> hotel.add(p);
                    case ScheduleProblem.DuplicateHotel p -> duplicates.add(p);
                    case ScheduleProblem.OverlappingTravel p -> overlaps.add(p);
                    case ScheduleProblem.SchedulingConflict p -> scheduling.add(p);
                    case ScheduleProblem.DifferentCityConflict p -> cityConflicts.add(p);
                    case OutdatedTransferEndpoint p -> outdated.add(p);
                    case ScheduleProblem.CancelledByEmail p -> cancelledByEmail.add(p);
                    case ScheduleProblem.EmailWaiting p -> emailsWaiting.add(p);
                }
            }
            return new Sections(List.copyOf(travel), List.copyOf(hotel), List.copyOf(duplicates),
                    List.copyOf(overlaps), List.copyOf(scheduling), List.copyOf(cityConflicts),
                    List.copyOf(outdated), List.copyOf(cancelledByEmail), List.copyOf(emailsWaiting));
        }
    }

}
