package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.OutdatedTransferEndpoint;
import dev.ted.jittertravel.application.ScheduleProblem;
import dev.ted.jittertravel.application.TravelLeg;
import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.ConferenceId;
import dev.ted.jittertravel.domain.EndpointMove;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.FlightId;
import dev.ted.jittertravel.domain.GatheringId;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.TrainTripId;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The banner is wired by {@link ProblemContextAdvice}, which no controller mentions — that is the
 * accepted cost of handling it in one place instead of giving six unrelated controllers a
 * dependency they do not otherwise use (D6). This test is what stops it from being invisible: it
 * walks every href {@link ProblemFix} can produce and fails when the page it lands on does not
 * render the fragment.
 * <p>
 * A new fix target therefore fails here twice over — once because its path is not in
 * {@link #TEMPLATE_FOR_PATH}, and again if its template forgets the fragment. That is deliberate:
 * a form Ted arrives at from the report and which cannot say why he is there is exactly the
 * papercut this whole change is about.
 */
class ProblemContextFragmentConventionTest {

    private static final String FRAGMENT_REFERENCE = "~{fragments/problem-context :: problemContext}";
    private static final Path FRAGMENT = TemplateSources.ROOT.resolve("fragments/problem-context.html");

    /** Every path a fix link can point at, and the template that answers it. */
    private static final Map<String, String> TEMPLATE_FOR_PATH = Map.ofEntries(
            Map.entry("/book-hotel", "book-hotel.html"),
            Map.entry("/book-flight", "book-flight.html"),
            Map.entry("/book-train", "book-train.html"),
            Map.entry("/plan-ground-transfer", "plan-ground-transfer.html"),
            Map.entry("/booked-hotels/{id}/cancel", "cancel-hotel.html"),
            // Both reached from an OverlappingTravel fix link: "cancel one of these two legs".
            // A cancel page IS a legitimate fix target — cancel-hotel has been one since the
            // duplicate-hotel fixes shipped — and the banner is what says why Ted is there.
            Map.entry("/booked-trains/{id}/cancel", "cancel-train.html"),
            Map.entry("/booked-flights/{id}/cancel", "cancel-flight.html"),
            Map.entry("/ground-transfers/{id}/cancel", "cancel-ground-transfer.html"),
            Map.entry("/ground-transfers/{id}/change", "change-ground-transfer.html"),
            Map.entry("/ground-transfers/{id}/still-fine", "still-fine.html"),
            Map.entry("/clear-conflict", "clear-conflict.html"),
            // Reached from a "Home area" fix on a missing hotel or a gap with one home end.
            Map.entry("/home-area/add", "home-area-add.html"),
            // Reached from a hotel email waiting to be handled (D7): the row's own pages, and the
            // list itself for the one action that is a button rather than a page.
            Map.entry("/hotel-emails/{id}/link", "hotel-email-link.html"),
            Map.entry("/hotel-emails/{id}/dismiss", "hotel-email-dismiss.html"),
            Map.entry("/hotel-emails/{id}/choose", "hotel-email-choose.html"),
            Map.entry("/hotel-emails", "hotel-emails.html"));

    private final TemplateSources templates = new TemplateSources();

    @Test
    void everyPageAFixLinkReachesRendersTheSharedBanner() {
        Set<String> paths = fixTargetPaths();

        assertThat(paths).isNotEmpty();
        assertThat(paths)
                .as("a fix link points somewhere this test does not know about — add it to "
                    + "TEMPLATE_FOR_PATH, and put the fragment on that page")
                .isSubsetOf(TEMPLATE_FOR_PATH.keySet());
        assertThat(paths).allSatisfy(path -> {
            Path template = TemplateSources.ROOT.resolve(TEMPLATE_FOR_PATH.get(path));
            assertThat(templates.read(template))
                    .as("%s is reached from a fix link, so it must say why Ted is there", path)
                    .contains(FRAGMENT_REFERENCE);
        });
    }

    @Test
    void onlyTheFragmentRendersTheBannerMarkup() {
        assertThat(templates.containing("class=\"problem-context\""))
                .as("a page with its own copy of the banner is a copy that can drift")
                .containsExactly(FRAGMENT);
    }

    /**
     * The advice supplies {@code problemContext} and leaves it null on every page reached any other
     * way — from the index nav card, the calendar day-menu, or a POST. Without the guard the
     * fragment would blow up on exactly those pages.
     */
    @Test
    void theFragmentRendersNothingWhenThereIsNoProblemToExplain() {
        assertThat(templates.read(FRAGMENT))
                .contains("th:if=\"${problemContext != null}\"");
    }

    /**
     * The other half of a fix link's round trip: having arrived, the action has to come back.
     * The banner's Back link only helps someone who changes their mind; whoever performs the fix
     * lands wherever that controller always redirected. So every fix target's form carries the
     * origin through its own POST.
     * <p>
     * The input is looked for <strong>inside the form that posts to the fix path</strong>, not
     * anywhere in the file. A file-wide {@code contains} is what let {@code book-flight.html} ship
     * the input inside the AeroDataBox lookup form, where the booking POST never sends it: the
     * assertion passed and the feature did not work.
     */
    @Test
    void everyPageAFixLinkReachesCarriesItsOriginThroughThePost() {
        Set<String> paths = fixTargetPaths();

        assertThat(paths).isNotEmpty();
        assertThat(paths).allSatisfy(path -> {
            Path template = TemplateSources.ROOT.resolve(TEMPLATE_FOR_PATH.get(path));
            String form = ACTION_ELSEWHERE.containsKey(path)
                    ? formWithAction(templates.read(template), ACTION_ELSEWHERE.get(path))
                    : formPostingTo(templates.read(template), path);
            assertThat(form)
                    .as("the form posting to %s must carry ?from= through the POST, or the action "
                        + "lands somewhere else", path)
                    .contains(LinkOriginFragmentConventionTest.FRAGMENT_REFERENCE);
        });
    }

    /**
     * Fix targets whose action posts to another path, named by the {@code th:action} the form
     * carries (D7): the choose page and the list both match a cancellation with a stay already
     * marked as cancelled, a POST to {@code /match-cancelled} whose href the controller builds.
     */
    private static final Map<String, String> ACTION_ELSEWHERE = Map.of(
            "/hotel-emails/{id}/choose", "${choice.href()}",
            "/hotel-emails", "${action.href()}");

    /** The one {@code <form>} in {@code template} whose {@code th:action} is exactly {@code action}. */
    private static String formWithAction(String template, String action) {
        Matcher form = Pattern.compile("<form\\b.*?</form>", Pattern.DOTALL).matcher(template);
        while (form.find()) {
            if (form.group().contains("th:action=\"" + action + "\"")) {
                return form.group();
            }
        }
        throw new AssertionError("no form's action is " + action);
    }

    /**
     * The one {@code <form>} in {@code template} whose {@code th:action} resolves to {@code path},
     * with every {@code ${...}} expression read as an id. Fails rather than returns empty when
     * there is none: a fix target with no form posting to its own path is a broken page.
     */
    static String formPostingTo(String template, String path) {
        Matcher form = Pattern.compile("<form\\b.*?</form>", Pattern.DOTALL).matcher(template);
        while (form.find()) {
            Matcher action = Pattern.compile("th:action=\"([^\"]*)\"").matcher(form.group());
            if (action.find() && pathOf(action.group(1)).equals(path)) {
                return form.group();
            }
        }
        throw new AssertionError("no form posts to " + path);
    }

    /** {@code @{|/booked-trains/${trip.id()}/cancel|}} reads as {@code /booked-trains/{id}/cancel}. */
    private static String pathOf(String thymeleafAction) {
        return thymeleafAction.replaceAll("^@\\{\\|?", "")
                              .replaceAll("\\|?}$", "")
                              .replaceAll("\\$\\{[^}]*}", "{id}");
    }

    /**
     * The origin decides a <strong>redirect</strong>, and it arrives in a query parameter — so it
     * has to be resolved through {@link LinkOrigin} and never used as a path. An unrecognized value
     * comes back as the calendar, which is what stops a hand-edited {@code ?from=} being an open
     * redirect.
     */
    @Test
    void anUnknownOriginCannotBecomeARedirectTarget() {
        assertThat(LinkOrigin.returnTo("https://evil.example.com", null, "/booked-hotels"))
                .isEqualTo("/schedule-problems?view=calendar");
        assertThat(LinkOrigin.returnTo("/admin/database", null, "/booked-hotels"))
                .isEqualTo("/schedule-problems?view=calendar");
    }

    /**
     * And absent must stay distinguishable from {@code calendar}: an ordinary booking made from the
     * nav card has no origin, and must keep its controller's own landing place rather than being
     * sent to a report it never came from.
     */
    @Test
    void noOriginLeavesTheControllersOwnDestinationAlone() {
        assertThat(LinkOrigin.returnTo(null, "2026-12-03", "/booked-hotels"))
                .isEqualTo("/booked-hotels");
        assertThat(LinkOrigin.returnTo("  ", "2026-12-03", "/booked-hotels"))
                .isEqualTo("/booked-hotels");
    }

    /**
     * Every path {@link ProblemFix} emits, with the query string dropped and hotel ids collapsed —
     * one sample of every {@link ScheduleProblem} variant, so a new variant with a new target
     * shows up here.
     */
    private Set<String> fixTargetPaths() {
        Set<String> paths = new LinkedHashSet<>();
        for (ScheduleProblem problem : oneOfEveryProblem()) {
            for (ProblemFix fix : everyFixFor(problem)) {
                String path = fix.href().split("\\?")[0];
                paths.add(path
                        .replaceFirst("^/booked-hotels/[^/]+/cancel$", "/booked-hotels/{id}/cancel")
                        .replaceFirst("^/booked-trains/[^/]+/cancel$", "/booked-trains/{id}/cancel")
                        .replaceFirst("^/booked-flights/[^/]+/cancel$", "/booked-flights/{id}/cancel")
                        .replaceFirst("^/ground-transfers/[^/]+/(cancel|change|still-fine)$", "/ground-transfers/{id}/$1")
                        .replaceFirst("^/hotel-emails/[^/]+/(link|dismiss|choose)$", "/hotel-emails/{id}/$1"));
            }
        }
        return paths;
    }

    /**
     * Every fix any surface offers for {@code problem}: the report's, and for an outdated end the
     * itinerary strip's too, which {@link ProblemFix} builds separately — so a fix added to the strip
     * alone still has to land on a page that shows the banner.
     */
    private static List<ProblemFix> everyFixFor(ScheduleProblem problem) {
        List<ProblemFix> fixes = new ArrayList<>(ProblemFix.forProblem(problem, LinkOrigin.PROBLEM_LIST));
        if (problem instanceof OutdatedTransferEndpoint outdated) {
            fixes.addAll(ProblemFix.forItineraryStrip(outdated, LocalDate.of(2026, 11, 20)));
        }
        return fixes;
    }

    private static List<ScheduleProblem> oneOfEveryProblem() {
        ZoneId denver = ZoneId.of("America/Denver");
        return List.of(
                new ScheduleProblem.MissingHotel("Denver", "",
                        LocalDate.of(2026, 9, 14), LocalDate.of(2026, 9, 18), "dev2next"),
                new ScheduleProblem.MissingTravel("Denver", "",
                        zoned(LocalDateTime.of(2026, 9, 14, 11, 30), denver),
                        "Lone Tree", "", zoned(LocalDateTime.of(2026, 9, 15, 9, 0), denver),
                        ScheduleProblem.HomeEnd.NONE),
                new ScheduleProblem.DuplicateHotel(LocalDate.of(2026, 8, 26), LocalDate.of(2026, 8, 28),
                        List.of(new ScheduleProblem.DuplicateStay(HotelBookingId.random(),
                                        "Reichshof", "Hamburg", BookingIntent.FINAL),
                                new ScheduleProblem.DuplicateStay(HotelBookingId.random(),
                                        "Park Hotel", "Soltau", BookingIntent.TENTATIVE))),
                new ScheduleProblem.DifferentCityConflict("Aachen JUG", "Aachen", "DDD Europe", "Antwerp",
                        LocalDate.of(2026, 6, 11), GatheringId.random(), ConferenceId.random()),
                new ScheduleProblem.SchedulingConflict(
                        new ScheduleProblem.ConflictingGathering("Aachen JUG", "Aachen",
                                zoned(LocalDateTime.of(2026, 9, 8, 19, 0), denver),
                                zoned(LocalDateTime.of(2026, 9, 8, 22, 0), denver)),
                        new ScheduleProblem.ConflictingGathering("Cologne JUG", "Cologne",
                                zoned(LocalDateTime.of(2026, 9, 8, 20, 0), denver),
                                zoned(LocalDateTime.of(2026, 9, 8, 23, 0), denver))),
                overlap(new TravelLeg.Flight(FlightId.random(), "UA 512"),
                        new TravelLeg.Train(TrainTripId.random(), "ICE 597")),
                overlap(new TravelLeg.Transfer(GroundTransferId.random(), "Berlin → hotel"),
                        new TravelLeg.Flight(FlightId.random(), "UA 514")),
                // A same-day move, the one outdated end with all three fixes: Change, Cancel and
                // Still fine.
                new OutdatedTransferEndpoint(GroundTransferId.random(), "BER → Leonardo Hotel Berlin Mitte",
                        zoned(LocalDateTime.of(2026, 11, 20, 19, 30), ZoneId.of("Europe/Berlin")),
                        zoned(LocalDateTime.of(2026, 11, 20, 20, 15), ZoneId.of("Europe/Berlin")),
                        TransferSide.ORIGIN, EndpointSource.Kind.FLIGHT_ARRIVAL, "LH 1234",
                        new OutdatedTransferEndpoint.EndpointTimeMoved(
                                zoned(LocalDateTime.of(2026, 11, 20, 18, 0), ZoneId.of("Europe/Berlin")),
                                zoned(LocalDateTime.of(2026, 11, 20, 15, 0), ZoneId.of("Europe/Berlin")),
                                EndpointMove.MOVED_THE_SAME_DAY)),
                HotelEmailFixtures.westbrookCancelledByEmail(),
                // D7: every fix target a waiting email can have.
                HotelEmailFixtures.westbrookConfirmationWaiting(),
                HotelEmailFixtures.westbrookCancellationWaiting(
                        new ScheduleProblem.EmailWaiting.OneBooked(HotelEmailFixtures.STAY)),
                HotelEmailFixtures.westbrookCancellationWaiting(
                        new ScheduleProblem.EmailWaiting.OneCancelled(HotelEmailFixtures.STAY)),
                HotelEmailFixtures.westbrookCancellationWaiting(new ScheduleProblem.EmailWaiting.SeveralStays(2)),
                HotelEmailFixtures.unrecognizedWaiting());
    }

    private static ScheduleProblem.OverlappingTravel overlap(TravelLeg first, TravelLeg second) {
        ZoneId berlin = ZoneId.of("Europe/Berlin");
        return new ScheduleProblem.OverlappingTravel(
                new ScheduleProblem.OverlappingLeg(first, "Hamburg", "Berlin",
                        zoned(LocalDateTime.of(2026, 6, 1, 9, 0), berlin),
                        zoned(LocalDateTime.of(2026, 6, 1, 11, 0), berlin)),
                new ScheduleProblem.OverlappingLeg(second, "Hamburg", "Berlin",
                        zoned(LocalDateTime.of(2026, 6, 1, 10, 0), berlin),
                        zoned(LocalDateTime.of(2026, 6, 1, 12, 0), berlin)));
    }

    private static ZonedTimestamp zoned(LocalDateTime local, ZoneId zone) {
        return ZonedTimestamp.fromLocal(local, zone);
    }
}
