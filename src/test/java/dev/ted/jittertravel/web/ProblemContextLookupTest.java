package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.OutdatedTransferEndpoint;
import dev.ted.jittertravel.application.ScheduleContext;
import dev.ted.jittertravel.application.ScheduleGapProjector;
import dev.ted.jittertravel.application.ScheduleProblem;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

/**
 * Turning the {@code ?problem=} reference on a fix link back into the banner the landing page
 * shows. The report is the only source: a key that matches nothing yields nothing, and the form
 * renders exactly as it does when reached from the index nav card.
 */
@ExtendWith(MockitoExtension.class)
class ProblemContextLookupTest {

    private static final Instant NOW = Instant.parse("2026-09-01T12:00:00Z");

    private static final ScheduleProblem.MissingHotel MISSING_BED = new ScheduleProblem.MissingHotel(
            "Denver", "", LocalDate.of(2026, 9, 14), LocalDate.of(2026, 9, 18), "dev2next");

    @Mock
    ScheduleGapProjector scheduleGapProjector;

    @Test
    void aReferenceResolvesToTheProblemInTheReportsOwnWords() {
        given(scheduleGapProjector.problems(NOW)).willReturn(List.of(MISSING_BED));
        given(scheduleGapProjector.context()).willReturn(List.of());

        ProblemContextView banner = bannerFor(MISSING_BED, LinkOrigin.PROBLEM_CALENDAR).orElseThrow();

        assertThat(banner.title()).isEqualTo("No hotel — Denver");
        assertThat(banner.detail()).isEqualTo("4 nights — dev2next");
        assertThat(banner.markerModifier())
                .as("the banner wears the kind the band Ted clicked wears")
                .isEqualTo("bed");
    }

    /**
     * D2g B: on an outdated ride the banner adds what the ride is now, because the band carries the
     * route alone (its day is its column) and the form below is about to change the rest.
     */
    @Test
    void anOutdatedRidesBannerSaysWhatTheRideIsNow() {
        OutdatedTransferEndpoint outdated = new OutdatedTransferEndpoint(GroundTransferId.random(),
                "Palace tour → Motel One Berlin-Alexanderplatz",
                berlin(16, 0), berlin(17, 0),
                TransferSide.DESTINATION, EndpointSource.Kind.HOTEL,
                "Motel One Berlin-Alexanderplatz",
                new OutdatedTransferEndpoint.EndpointGone(OutdatedTransferEndpoint.EndpointGone.How.CANCELLED));
        given(scheduleGapProjector.problems(NOW)).willReturn(List.of(outdated));
        given(scheduleGapProjector.context()).willReturn(List.of());

        ProblemContextView banner = bannerFor(outdated, LinkOrigin.PROBLEM_LIST).orElseThrow();

        assertThat(banner.title())
                .isEqualTo("Motel One Berlin-Alexanderplatz was canceled");
        assertThat(banner.detail())
                .isEqualTo("Currently: Palace tour → Motel One Berlin-Alexanderplatz · Fri, Nov 20, 4:00–5:00 PM");
    }

    @Test
    void aRideCrossingNoonKeepsBothHalvesOfTheDay() {
        OutdatedTransferEndpoint outdated = new OutdatedTransferEndpoint(GroundTransferId.random(),
                "BER → Leonardo Hotel Berlin Mitte",
                berlin(11, 30), berlin(12, 15),
                TransferSide.DESTINATION, EndpointSource.Kind.HOTEL,
                "Leonardo Hotel Berlin Mitte",
                new OutdatedTransferEndpoint.EndpointGone(OutdatedTransferEndpoint.EndpointGone.How.CANCELLED));
        given(scheduleGapProjector.problems(NOW)).willReturn(List.of(outdated));
        given(scheduleGapProjector.context()).willReturn(List.of());

        assertThat(bannerFor(outdated, LinkOrigin.PROBLEM_LIST).orElseThrow().detail())
                .isEqualTo("Currently: BER → Leonardo Hotel Berlin Mitte · Fri, Nov 20, 11:30 AM–12:15 PM");
    }

    private static ZonedTimestamp berlin(int hour, int minute) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 11, 20, hour, minute), ZoneId.of("Europe/Berlin"));
    }

    @Test
    void theOriginDecidesWhereBackGoes() {
        given(scheduleGapProjector.problems(NOW)).willReturn(List.of(MISSING_BED));
        given(scheduleGapProjector.context()).willReturn(List.of());

        assertThat(bannerFor(MISSING_BED, LinkOrigin.ITINERARY).orElseThrow())
                .extracting(ProblemContextView::backLabel, ProblemContextView::backHref)
                .containsExactly("Back to itinerary", "/itinerary");
    }

    /** A fix link from the itinerary names the window it was on, and Back redraws that window. */
    @Test
    void aCarriedDayTakesBackToThatDay() {
        given(scheduleGapProjector.problems(NOW)).willReturn(List.of(MISSING_BED));
        given(scheduleGapProjector.context()).willReturn(List.of());

        assertThat(lookup().forKey(ProblemKey.of(MISSING_BED).value(), LinkOrigin.ITINERARY,
                        "2026-09-13", NOW).orElseThrow().backHref())
                .as("Back with a day")
                .isEqualTo("/itinerary?date=2026-09-13");
        assertThat(lookup().forKey(ProblemKey.of(MISSING_BED).value(), LinkOrigin.ITINERARY,
                        "not-a-date", NOW).orElseThrow().backHref())
                .as("a day that is not a date is dropped, never echoed")
                .isEqualTo("/itinerary");
    }

    /**
     * The causes are the whole point: a bed is missing <em>because</em> a conference runs those
     * days and a flight lands the morning it starts.
     */
    @Test
    void theBannerNamesWhatTheScheduleHoldsAroundTheProblem() {
        given(scheduleGapProjector.problems(NOW)).willReturn(List.of(MISSING_BED));
        given(scheduleGapProjector.context()).willReturn(List.of(
                new ScheduleContext.Conference("dev2next", "Denver",
                        LocalDate.of(2026, 9, 14), LocalDate.of(2026, 9, 18)),
                new ScheduleContext.Travel("San Francisco", "Denver",
                        LocalDate.of(2026, 9, 14), LocalDate.of(2026, 9, 14))));

        assertThat(bannerFor(MISSING_BED, LinkOrigin.PROBLEM_LIST).orElseThrow().contextLines())
                .containsExactly("San Francisco → Denver · Sep 14",
                                 "dev2next, Denver · Sep 14–18");
    }

    /**
     * A day either side, so the flight that lands the morning the gap opens still shows — and
     * nothing from the trip a fortnight later, which explains nothing about this bed.
     */
    @Test
    void contextIsClippedToTheProblemsOwnDaysWidenedByOne() {
        given(scheduleGapProjector.problems(NOW)).willReturn(List.of(MISSING_BED));
        given(scheduleGapProjector.context()).willReturn(List.of(
                new ScheduleContext.Stay("Reichshof", "Denver",
                        LocalDate.of(2026, 9, 13), LocalDate.of(2026, 9, 13)),
                new ScheduleContext.Gathering("Denver JUG", "Denver",
                        LocalDate.of(2026, 9, 11), LocalDate.of(2026, 9, 11)),
                new ScheduleContext.Conference("JCON", "Cologne",
                        LocalDate.of(2026, 10, 5), LocalDate.of(2026, 10, 8))));

        assertThat(bannerFor(MISSING_BED, LinkOrigin.PROBLEM_LIST).orElseThrow().contextLines())
                .containsExactly("Reichshof, Denver · Sep 13");
    }

    /** A reminder, not a second report — the Back link is there for the rest. */
    @Test
    void theBannerShowsAtMostFourCauses() {
        given(scheduleGapProjector.problems(NOW)).willReturn(List.of(MISSING_BED));
        given(scheduleGapProjector.context()).willReturn(List.of(
                gatheringOn(14), gatheringOn(15), gatheringOn(16), gatheringOn(17), gatheringOn(18)));

        assertThat(bannerFor(MISSING_BED, LinkOrigin.PROBLEM_LIST).orElseThrow().contextLines())
                .hasSize(4);
    }

    @Test
    void anUnknownKeyExplainsNothing() {
        given(scheduleGapProjector.problems(NOW)).willReturn(List.of(MISSING_BED));

        assertThat(lookup().forKey("hotel|Atlantis|2026-09-14|2026-09-18",
                LinkOrigin.PROBLEM_CALENDAR, null, NOW))
                .isEmpty();
    }

    /**
     * The link is stale in exactly the way the report says it is: fix the booking in another tab,
     * come back, and there is no banner rather than a sentence describing a solved problem.
     */
    @Test
    void aProblemThatHasSinceBeenFixedExplainsNothing() {
        given(scheduleGapProjector.problems(NOW)).willReturn(List.of());

        assertThat(bannerFor(MISSING_BED, LinkOrigin.PROBLEM_CALENDAR)).isEmpty();
    }

    @Test
    void noKeyAtAllExplainsNothingAndAsksTheReportNothing() {
        assertThat(lookup().forKey(null, LinkOrigin.PROBLEM_CALENDAR, null, NOW)).isEmpty();
        assertThat(lookup().forKey("  ", LinkOrigin.PROBLEM_CALENDAR, null, NOW)).isEmpty();
    }

    private Optional<ProblemContextView> bannerFor(ScheduleProblem problem, LinkOrigin origin) {
        return lookup().forKey(ProblemKey.of(problem).value(), origin, null, NOW);
    }

    private ProblemContextLookup lookup() {
        return new ProblemContextLookup(scheduleGapProjector);
    }

    private static ScheduleContext gatheringOn(int day) {
        return new ScheduleContext.Gathering("Dinner " + day, "Denver",
                LocalDate.of(2026, 9, day), LocalDate.of(2026, 9, day));
    }
}
