package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.OutdatedTransferEndpoint;
import dev.ted.jittertravel.application.ScheduleProblem;
import dev.ted.jittertravel.application.TravelLeg;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * One way to fix one {@link ScheduleProblem}: the words on the link, and where it goes.
 * <p>
 * {@link #forProblem} is the single mapping, read by <strong>both</strong> views — the list card
 * (`ScheduleProblemsRenderer`) and the calendar band (`ProblemCalendarRenderer`) — so the two can
 * never offer different answers to the same problem. It is an exhaustive switch over the sealed
 * {@code ScheduleProblem}, like {@code ProblemBand.from}, so a new problem type cannot be added
 * without deciding how it gets fixed.
 * <p>
 * Every href points at a GET page with query prefill; nothing here POSTs. <strong>Every target must
 * be an OWNER surface</strong>, gated by path in {@code SecurityConfig} and listed in the
 * {@code AuthorizationMatrixTest} matrix — a query parameter cannot escape a path matcher, so the
 * path is the whole gate. {@code /home-area/add} is the one target added for a fix rather than
 * reused, and got its matcher and its row in the same change.
 * <p>
 * Every href also carries {@code ?problem=} and {@code ?from=} (see {@link #explaining}), which is
 * what lets the landing page show the banner saying <em>why you are here</em> — the prefill puts
 * the right values in the inputs, and the banner is the sentence that made them the right ones.
 */
public record ProblemFix(String label, String href) {

    /**
     * Above this many fixes a surface shows a {@code Fix ▾} menu; up to it, links — the standing
     * dropdown rule. One number for the list cards and the calendar bands, which read the same
     * fixes and so must agree on when they become a menu (docs/HomeAreaPlan.md Q3).
     */
    public static final int MENU_THRESHOLD = 3;

    /**
     * Wall-clock at the leg's own end. Its own constant rather than one shared with
     * {@code ProblemBand}: a band's detail and a link's label are different sentences that
     * happen to agree today, and a shared formatter would be a single-method utility class
     * standing between them.
     */
    private static final DateTimeFormatter LEG_TIME =
            DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);

    /**
     * The fixes for {@code problem}, in the order they should be offered. Empty means the problem
     * has no actionable fix yet — the renderers show the same control greyed with the reason,
     * rather than dropping it (CLAUDE.md: an action that cannot be triggered is disabled, not
     * removed).
     */
    public static List<ProblemFix> forProblem(ScheduleProblem problem, LinkOrigin origin) {
        return forProblem(problem, origin, null);
    }

    /**
     * The same fixes, drawn on {@code day} of a surface laid out by day: each href also carries
     * {@code &day=}, so the form's Back link and its success redirect return to that day. The
     * itinerary passes its window's <em>first</em> day, as its bins do, because that is what
     * {@code /itinerary?date=} names.
     */
    public static List<ProblemFix> forProblem(ScheduleProblem problem, LinkOrigin origin, LocalDate day) {
        return fixesFor(problem).stream()
                .map(fix -> fix.explaining(problem, origin, day))
                .toList();
    }

    /**
     * The {@code ?problem=} reference and the {@code ?from=} origin, appended in one place so a new
     * fix cannot forget them: without the reference the landing page cannot say why you are here,
     * and without the origin its Back link guesses at which surface you left.
     * <p>
     * Neither parameter changes where the link goes — every target is an existing OWNER-only GET
     * page, and a query parameter cannot escape a path matcher — so this still adds no
     * {@code SecurityConfig} matcher and no {@code AuthorizationMatrixTest} row.
     */
    private ProblemFix explaining(ScheduleProblem problem, LinkOrigin origin, LocalDate day) {
        // A #fragment stays last, where the browser reads it: the query goes before it.
        int hash = href.indexOf('#');
        String path = hash < 0 ? href : href.substring(0, hash);
        String fragment = hash < 0 ? "" : href.substring(hash);
        String separator = path.contains("?") ? "&" : "?";
        return new ProblemFix(label, path + separator
                                     + "problem=" + encode(ProblemKey.of(problem).value())
                                     + "&from=" + origin.param()
                                     + (day == null ? "" : "&day=" + day)
                                     + fragment);
    }

    private static List<ProblemFix> fixesFor(ScheduleProblem problem) {
        return switch (problem) {
            case ScheduleProblem.MissingHotel missingHotel ->
                    List.of(bookHotel(missingHotel), homeArea(missingHotel.city()));
            case ScheduleProblem.MissingTravel missingTravel -> travelFixes(missingTravel);
            case ScheduleProblem.DuplicateHotel duplicateHotel -> cancelEachStay(duplicateHotel);
            case ScheduleProblem.OverlappingTravel overlap -> cancelEachLeg(overlap);
            case ScheduleProblem.DifferentCityConflict cityConflict -> List.of(clearConflict(cityConflict));
            // Its two sides are names, cities and times with no ids, and either may be a gathering
            // or a private event — so a link would need a kind+id reference the record does not
            // carry. That is the cause-linking gap: docs/ProblemCauseLinkingPlan.md.
            //
            // MissingTravel above has the same gap for a different reason — it knows the two
            // cities and not which entry raised them — which is why a dinner four miles from the
            // hotel cannot offer "same place as where I'm staying" here, though the page that
            // does it exists (/planned-private-events/{id}/matching-location). That second,
            // sharper case is what the plan was written for.
            case ScheduleProblem.SchedulingConflict ignored -> List.of();
            case OutdatedTransferEndpoint outdated -> outdatedTransferFixes(outdated);
            // The Cancel page with the email above the stay, as the Hotel Emails row's red link opens
            // it: one submit cancels the stay and matches the email with it (D8).
            case ScheduleProblem.CancelledByEmail cancelled -> List.of(new ProblemFix("Cancel this matched stay",
                    "/booked-hotels/" + cancelled.hotelBookingId().id() + "/cancel?email="
                    + cancelled.bookingEmailId().id()));
            case ScheduleProblem.EmailWaiting waiting -> emailWaitingFixes(waiting);
        };
    }

    /**
     * The Hotel Emails row's own actions, in its words and its order (D7, Ted 2026-12-02), each to
     * the page that row link opens. A cancellation has no Record as new, and its first slot acts on
     * the stay it names. The one exception is a stay already marked as cancelled: the row matches
     * it with one click, a button and not a page, so the fix opens the list at that row.
     */
    private static List<ProblemFix> emailWaitingFixes(ScheduleProblem.EmailWaiting waiting) {
        String email = waiting.bookingEmailId().id().toString();
        String base = HotelEmailsController.PAGE + "/" + email;
        ProblemFix dismiss = new ProblemFix("Dismiss", base + "/dismiss");
        if (!(waiting.reading() instanceof ScheduleProblem.EmailWaiting.Cancellation cancellation)) {
            return List.of(new ProblemFix("Match with stay", base + "/link"),
                    new ProblemFix("Record as new", "/book-hotel?email=" + email),
                    dismiss);
        }
        return switch (cancellation.names()) {
            case ScheduleProblem.EmailWaiting.NoStay ignored -> List.of(dismiss);
            case ScheduleProblem.EmailWaiting.SeveralStays ignored ->
                    List.of(new ProblemFix("Choose the matching stay", base + "/choose"), dismiss);
            case ScheduleProblem.EmailWaiting.OneBooked booked -> List.of(new ProblemFix("Match and Cancel this stay",
                    "/booked-hotels/" + booked.hotelBookingId().id() + "/cancel?email=" + email), dismiss);
            case ScheduleProblem.EmailWaiting.OneCancelled ignored -> List.of(
                    new ProblemFix("Match with this cancelled stay", HotelEmailsController.PAGE + "#email-" + email),
                    dismiss);
        };
    }

    /**
     * Change first, then Cancel (mockup ChangeGroundTransfer A), then Still fine last (M7), so the
     * first two sit in the same place on every card. Still fine is <strong>absent</strong>, not
     * greyed, wherever it would be false (the state-machine rule): only a time moved more than two
     * hours on the same day that the ride still fits can be kept as it is (D2d). It is a link like
     * the others, to a page holding the POST (Ted, 2026-11-28: two taps, so this stays j2html with
     * no CSRF plumbing).
     */
    private static List<ProblemFix> outdatedTransferFixes(OutdatedTransferEndpoint outdated) {
        List<ProblemFix> fixes = new ArrayList<>(List.of(changeTransfer(outdated), cancelTransfer(outdated)));
        stillFine(outdated).ifPresent(fixes::add);
        return List.copyOf(fixes);
    }

    /**
     * The fixes on the itinerary strip (mockup M3, with M7's Still fine): Change transfer, then Still
     * fine where it applies, each carrying its problem and the window's first {@code day} as the
     * report's links do. <strong>No Cancel transfer</strong>: the strip sits on the ride's own card,
     * whose bin already cancels it, and the approved strip draws none. Everything else about the
     * links is {@link #forProblem}'s, so the strip and the report cannot disagree about where a fix
     * goes.
     */
    public static List<ProblemFix> forItineraryStrip(OutdatedTransferEndpoint outdated, LocalDate day) {
        List<ProblemFix> fixes = new ArrayList<>(List.of(changeTransfer(outdated)));
        stillFine(outdated).ifPresent(fixes::add);
        return fixes.stream()
                .map(fix -> fix.explaining(outdated, LinkOrigin.ITINERARY, day))
                .toList();
    }

    private static ProblemFix changeTransfer(OutdatedTransferEndpoint outdated) {
        return new ProblemFix("Change transfer", ride(outdated) + "/change");
    }

    private static ProblemFix cancelTransfer(OutdatedTransferEndpoint outdated) {
        return new ProblemFix("Cancel transfer", ride(outdated) + "/cancel");
    }

    private static Optional<ProblemFix> stillFine(OutdatedTransferEndpoint outdated) {
        if (outdated.reason() instanceof OutdatedTransferEndpoint.EndpointTimeMoved moved
            && moved.move().canBeKeptAsItIs()) {
            return Optional.of(new ProblemFix("✓ Still fine",
                    ride(outdated) + "/still-fine?end=" + outdated.side().name().toLowerCase(Locale.ROOT)));
        }
        return Optional.empty();
    }

    private static String ride(OutdatedTransferEndpoint outdated) {
        return "/ground-transfers/" + outdated.groundTransferId().id();
    }

    private static ProblemFix bookHotel(ScheduleProblem.MissingHotel missingHotel) {
        // No zone: the night sweep carries a city and its country, never a zone. The form's own
        // default clock times (15:00 / 11:00) fill the rest. See F5 in the plan.
        return new ProblemFix("Book hotel",
                "/book-hotel?city=" + encode(missingHotel.city())
                + optional("country", missingHotel.country())
                + "&checkIn=" + missingHotel.checkIn()
                + "&checkOut=" + missingHotel.checkOut());
    }

    /**
     * The place is in Ted's home area: he sleeps at home and drives, so it needs no hotel and no
     * travel from home (docs/HomeAreaPlan.md D2). Offered on a missing hotel only (Q9). It opens a
     * confirmation page rather than posting, because the report never posts. That page lists what
     * the tap will clear, the journeys to and from the place included.
     */
    private static ProblemFix homeArea(String place) {
        return new ProblemFix("Home area", "/home-area/add?place=" + encode(place));
    }

    /**
     * A gap has three answers, and which one is right is Ted's call, not a guess: flight first
     * because it is the common case in his data, then train (a Frankfurt→Leipzig gap is a train,
     * and guessing wrong costs a page load), then the ground transfer that covers the short hop no
     * booking exists for.
     * <p>
     * <strong>Never "Home area"</strong> (docs/HomeAreaPlan.md Q9, Ted 2026-11-28). Every gap into
     * or out of home has one home end, so it would offer to add Denver to a Denver → San Francisco
     * gap. A nearby event raises a missing hotel beside its gaps, and adding the place from the
     * hotel row clears the gaps too.
     */
    private static List<ProblemFix> travelFixes(ScheduleProblem.MissingTravel missingTravel) {
        String cities = "fromCity=" + encode(missingTravel.fromCity())
                        + "&toCity=" + encode(missingTravel.toCity());
        // The day the traveller has to have moved by, read in the departure's own zone.
        String date = missingTravel.nextDepartureAt().localDateTime().toLocalDate().toString();
        // Only the train form has country inputs; the flight form names airports, whose table
        // already knows the country. Blank (the configured home end) sends nothing.
        String countries = optional("fromCountry", missingTravel.fromCountry())
                           + optional("toCountry", missingTravel.toCountry());
        return List.of(
                new ProblemFix("Book flight", "/book-flight?" + cities + "&date=" + date),
                new ProblemFix("Book train", "/book-train?" + cities + countries + "&date=" + date),
                // Only the date and, appended by explaining() below, the problem reference: the
                // transfer form takes no typed cities, and its endpoint options are flight legs and
                // booked hotels that the date itself brings into range. The two ends *are*
                // preselected as of D16 — from the gap the reference names, server-side, and only
                // when the gap leaves exactly one candidate at that end (GroundTransferPreselection).
                // The earlier "never preselect, one `airport:` value can belong to several legs"
                // (D13) was superseded there, and the hazard it named is why an option's value now
                // carries its leg — see GroundTransferEndpointResolver.airportToken.
                new ProblemFix("Ground transfer", "/plan-ground-transfer?date=" + date));
    }

    /**
     * One link per stay, never a single "cancel the redundant one": which room to keep is Ted's
     * call, and the booking intent shown beside them is what informs it. The target is the existing
     * gated cancel page with its own confirmation, so the link navigates — the report never POSTs.
     */
    private static List<ProblemFix> cancelEachStay(ScheduleProblem.DuplicateHotel duplicateHotel) {
        List<ProblemFix> fixes = new ArrayList<>();
        for (ScheduleProblem.DuplicateStay stay : duplicateHotel.stays()) {
            fixes.add(new ProblemFix("Cancel \"" + stay.hotelName() + "\"",
                    "/booked-hotels/" + stay.bookingId().id() + "/cancel"));
        }
        return List.copyOf(fixes);
    }

    /**
     * One link per leg, never a single "cancel the redundant one" — which of two overlapping legs
     * is the real one is Ted's call, exactly as it is for two overlapping hotel stays.
     * <p>
     * <strong>The label leads with the departure time</strong> (Ted, 2026-09-06), because the leg's
     * own name does not always distinguish the two. A train's service id is optional on the form,
     * and two <em>duplicate</em> legs entered without one fall back to the same route — two links
     * reading "Cancel Hamburg → Berlin", pointing at different trips, in exactly the situation this
     * detector exists for. The time is always there and always short. (Production's service ids run
     * to 51 characters, so leading with the name would not fit a chip either.)
     * <p>
     * A true exact duplicate — same route, same times, same service id — still produces two
     * identical labels. That is honest: the entries are interchangeable and it does not matter
     * which one goes. Numbering them would imply an order the report does not have.
     * <p>
     * A flight links to {@code /booked-flights/{id}/cancel} like the others (2026-10-04); that
     * page was shipped without it on purpose, as the minimum slice, and now carries the
     * problem-context banner and the {@code from} origin.
     */
    private static List<ProblemFix> cancelEachLeg(ScheduleProblem.OverlappingTravel overlap) {
        return Stream.of(overlap.first(), overlap.second())
                .map(ProblemFix::cancelLeg)
                .flatMap(Optional::stream)
                .toList();
    }

    private static Optional<ProblemFix> cancelLeg(ScheduleProblem.OverlappingLeg leg) {
        return cancelPath(leg.leg())
                .map(path -> new ProblemFix(
                        "Cancel " + LEG_TIME.format(leg.departure().atEntryZone())
                        + " \u00b7 " + leg.leg().label(),
                        path));
    }

    private static Optional<String> cancelPath(TravelLeg leg) {
        return switch (leg) {
            case TravelLeg.Train train -> Optional.of("/booked-trains/" + train.id().id() + "/cancel");
            case TravelLeg.Transfer transfer ->
                    Optional.of("/ground-transfers/" + transfer.id().id() + "/cancel");
            case TravelLeg.Flight flight -> Optional.of("/booked-flights/" + flight.id().id() + "/cancel");
        };
    }

    /** The existing URL, moved here unchanged so the band and the card demonstrably share it. */
    private static ProblemFix clearConflict(ScheduleProblem.DifferentCityConflict conflict) {
        return new ProblemFix("Clear this conflict",
                "/clear-conflict"
                + "?gatheringId=" + conflict.gatheringId().id()
                + "&conferenceId=" + conflict.conferenceId().id()
                + "&gatheringName=" + encode(conflict.gatheringName())
                + "&gatheringCity=" + encode(conflict.gatheringCity())
                + "&conferenceName=" + encode(conflict.conferenceName())
                + "&conferenceCity=" + encode(conflict.conferenceCity())
                + "&date=" + conflict.date());
    }

    /** {@code &name=value}, or nothing when the value is blank — a prefill with nothing to say. */
    private static String optional(String name, String value) {
        return value.isBlank() ? "" : "&" + name + "=" + encode(value);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
