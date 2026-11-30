package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.OutdatedTransferEndpoint;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointGone;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointTimeMoved;
import dev.ted.jittertravel.application.ScheduleProblem;
import dev.ted.jittertravel.domain.EndpointMove;
import dev.ted.jittertravel.domain.EndpointSource.Kind;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * How an outdated ground-transfer endpoint reaches {@code /schedule-problems} (plan slice 4, mockup
 * M1): its key, its fix, its band on the problem calendar, and its section on the list.
 */
class OutdatedTransfersOnScheduleProblemsTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final GroundTransferId RIDE =
            GroundTransferId.of(UUID.fromString("11111111-2222-3333-4444-555555555555"));

    private static final OutdatedTransferEndpoint HOTEL_CANCELLED = new OutdatedTransferEndpoint(RIDE,
            "Palace tour → Motel One Berlin-Alexanderplatz", berlin(20, 16, 0), berlin(20, 17, 0),
            TransferSide.DESTINATION, Kind.HOTEL, "Motel One Berlin-Alexanderplatz",
            new EndpointGone(EndpointGone.How.CANCELLED));

    // --- The key ---------------------------------------------------------------------------------

    /** The reason can change under an open fix link (moved, then cancelled); the key must not. */
    @Test
    void theKeyNamesTheRideAndTheEndAndNotTheReason() {
        OutdatedTransferEndpoint sameEndNowMoved = new OutdatedTransferEndpoint(RIDE,
                HOTEL_CANCELLED.route(), HOTEL_CANCELLED.departsAt(), HOTEL_CANCELLED.arrivesAt(),
                TransferSide.DESTINATION, Kind.HOTEL, "Motel One Berlin-Alexanderplatz",
                new OutdatedTransferEndpoint.EndpointDaysMoved(LocalDate.of(2026, 11, 21), LocalDate.of(2026, 11, 23)));

        assertThat(ProblemKey.of(sameEndNowMoved))
                .as("same ride, same end")
                .isEqualTo(ProblemKey.of(HOTEL_CANCELLED));
        assertThat(ProblemKey.of(HOTEL_CANCELLED).value())
                .as("the ride's id and the end, and nothing else")
                .isEqualTo(new ProblemKey("outdated|" + RIDE.id() + "|DESTINATION").value());
    }

    @Test
    void theTwoEndsOfOneRideAreTwoProblems() {
        OutdatedTransferEndpoint origin = new OutdatedTransferEndpoint(RIDE, HOTEL_CANCELLED.route(),
                HOTEL_CANCELLED.departsAt(), HOTEL_CANCELLED.arrivesAt(), TransferSide.ORIGIN, Kind.FLIGHT_ARRIVAL,
                "LH 1234", new EndpointGone(EndpointGone.How.CANCELLED));

        assertThat(ProblemKey.of(origin))
                .isNotEqualTo(ProblemKey.of(HOTEL_CANCELLED));
    }

    // --- The fix ---------------------------------------------------------------------------------

    /**
     * Slice 5: Change transfer joins ahead of Cancel transfer (mockup ChangeGroundTransfer A);
     * Still fine arrives last with its own slice (5b).
     */
    @Test
    void theFixesAreChangeThenCancelEachCarryingTheProblem() {
        List<ProblemFix> fixes = ProblemFix.forProblem(HOTEL_CANCELLED, LinkOrigin.PROBLEM_LIST);

        assertThat(fixes)
                .extracting(ProblemFix::label)
                .containsExactly("Change transfer", "Cancel transfer");
        assertThat(fixes.get(0).href())
                .as("the change form, with the banner's problem and the way back")
                .startsWith("/ground-transfers/" + RIDE.id() + "/change?problem=outdated")
                .endsWith("&from=problems-list");
        assertThat(fixes.get(1).href())
                .startsWith("/ground-transfers/" + RIDE.id() + "/cancel?problem=outdated")
                .endsWith("&from=problems-list");
    }

    /** Slice 5b: Still fine comes last, only for a same-day move the ride still fits (D2d, M7). */
    @Test
    void aSameDayMoveOffersStillFineLastForItsEnd() {
        List<ProblemFix> fixes = ProblemFix.forProblem(flightMoved(EndpointMove.MOVED_THE_SAME_DAY), LinkOrigin.PROBLEM_LIST);

        assertThat(fixes)
                .extracting(ProblemFix::label)
                .containsExactly("Change transfer", "Cancel transfer", "✓ Still fine");
        assertThat(fixes.get(2).href())
                .as("its page, for the end that moved, with the banner's problem and the way back")
                .startsWith("/ground-transfers/" + RIDE.id() + "/still-fine?end=origin&problem=outdated")
                .endsWith("&from=problems-list");
    }

    @Test
    void aMoveOntoAnotherDayOrToTheWrongSideHasNoStillFine() {
        for (EndpointMove move : List.of(EndpointMove.MOVED_TO_ANOTHER_DAY, EndpointMove.NO_LONGER_FITS_THE_RIDE)) {
            assertThat(ProblemFix.forProblem(flightMoved(move), LinkOrigin.PROBLEM_LIST))
                    .as("absent, not greyed, for " + move)
                    .extracting(ProblemFix::label)
                    .containsExactly("Change transfer", "Cancel transfer");
        }
    }

    // --- The itinerary strip (slice 6) -----------------------------------------------------------

    /**
     * The strip sits on the ride's own card, whose bin already cancels it, so it offers Change and
     * Still fine only (M3, M7), each carrying the problem and the itinerary's window.
     */
    @Test
    void theStripOffersChangeThenStillFineAndNoCancel() {
        List<ProblemFix> fixes = ProblemFix.forItineraryStrip(
                flightMoved(EndpointMove.MOVED_THE_SAME_DAY), LocalDate.of(2026, 11, 19));

        assertThat(fixes)
                .extracting(ProblemFix::label)
                .containsExactly("Change transfer", "✓ Still fine");
        assertThat(fixes.get(0).href())
                .isEqualTo("/ground-transfers/" + RIDE.id() + "/change?problem=outdated%7C" + RIDE.id()
                           + "%7CORIGIN&from=itinerary&day=2026-11-19");
        assertThat(fixes.get(1).href())
                .isEqualTo("/ground-transfers/" + RIDE.id() + "/still-fine?end=origin&problem=outdated%7C"
                           + RIDE.id() + "%7CORIGIN&from=itinerary&day=2026-11-19");
    }

    @Test
    void theStripOffersOnlyChangeWhereStillFineWouldBeFalse() {
        assertThat(ProblemFix.forItineraryStrip(HOTEL_CANCELLED, LocalDate.of(2026, 11, 19)))
                .extracting(ProblemFix::label)
                .containsExactly("Change transfer");
        assertThat(ProblemFix.forItineraryStrip(flightMoved(EndpointMove.MOVED_TO_ANOTHER_DAY), LocalDate.of(2026, 11, 19)))
                .extracting(ProblemFix::label)
                .containsExactly("Change transfer");
    }

    // --- The band --------------------------------------------------------------------------------

    @Test
    void theBandSitsOnTheRidesDayWithTheCardsSentenceAndTheRoute() {
        ProblemBand band = ProblemBand.from(HOTEL_CANCELLED);

        assertThat(band.marker())
                .isEqualTo(ProblemBand.Marker.OUTDATED_TRANSFER);
        assertThat(band.lane())
                .as("a ride is travel")
                .isEqualTo(ProblemBand.Lane.TRAVEL);
        assertThat(band.firstDay())
                .isEqualTo(LocalDate.of(2026, 11, 20));
        assertThat(band.lastDay())
                .as("one day wide")
                .isEqualTo(LocalDate.of(2026, 11, 20));
        assertThat(band.title())
                .as("the card's sentence, so the band, the list and the fix page's banner agree (D2e)")
                .isEqualTo("Motel One Berlin-Alexanderplatz was canceled");
        assertThat(band.detail())
                .isEqualTo("Palace tour → Motel One Berlin-Alexanderplatz");
        assertThat(band.fixes())
                .isEqualTo(ProblemFix.forProblem(HOTEL_CANCELLED, LinkOrigin.PROBLEM_CALENDAR));
    }

    @Test
    void theBandWearsTheGroundTransferBrownOnItsEdge() {
        assertThat(ProblemCalendarRenderer.render(List.of(), List.of(), LocalDate.of(2026, 11, 20)))
                .contains("--pc-outdated-transfer-border: #854d0e;")
                .contains(".pc-band--outdated-transfer { border-left-color: var(--pc-outdated-transfer-border); }");
    }

    // --- The section -----------------------------------------------------------------------------

    @Test
    void theSectionComesFirstAboveTheColumns() {
        String page = ScheduleProblemsRenderer.render(List.of(missingHotel(), HOTEL_CANCELLED));

        assertThat(page.indexOf("<p class=\"column-heading column-heading--outdated\">Outdated Ground Transfers</p>"))
                .as("the section is there, and before Missing Travel (Ted, 2026-11-27)")
                .isPositive()
                .isLessThan(page.indexOf(">Missing Travel</p>"));
    }

    @Test
    void theCardLeadsWithTheChangeThenTheRide() {
        String page = ScheduleProblemsRenderer.render(List.of(HOTEL_CANCELLED));

        assertThat(page)
                .contains("<div class=\"problem-card problem-card--outdated-transfer\">"
                          + "<div class=\"problem-title\">Motel One Berlin-Alexanderplatz was canceled</div>"
                          + "<div class=\"problem-kind\"><svg")
                .contains("<span>Ground transfer</span></div>"
                          + "<div class=\"problem-detail\">Palace tour → Motel One Berlin-Alexanderplatz</div>")
                .contains(">Fri, Nov 20, 4:00</time>&ndash;<time")
                .contains(">5:00 PM</time>")
                .contains(">Change transfer &rarr;</a>")
                .contains(">Cancel transfer &rarr;</a>");
    }

    @Test
    void aRideCrossingNoonKeepsBothHalvesOfTheDay() {
        OutdatedTransferEndpoint acrossNoon = new OutdatedTransferEndpoint(RIDE, "Leonardo Hotel Berlin Mitte → BER",
                berlin(24, 11, 30), berlin(24, 12, 15), TransferSide.DESTINATION, Kind.FLIGHT_DEPARTURE, "LH 1234",
                new EndpointTimeMoved(berlin(24, 13, 0), berlin(24, 12, 0), EndpointMove.NO_LONGER_FITS_THE_RIDE));

        assertThat(ScheduleProblemsRenderer.render(List.of(acrossNoon)))
                .contains(">Tue, Nov 24, 11:30 AM</time>&ndash;<time")
                .contains(">12:15 PM</time>");
    }

    @Test
    void noOutdatedRideMeansNoSection() {
        assertThat(ScheduleProblemsRenderer.render(List.of(missingHotel())))
                .doesNotContain(">Outdated Ground Transfers</p>");
    }

    /** LH 1234 was to land at 6:00 PM; where it lands now depends only on {@code move}'s story. */
    private static OutdatedTransferEndpoint flightMoved(EndpointMove move) {
        return new OutdatedTransferEndpoint(RIDE, "BER → Leonardo Hotel Berlin Mitte",
                berlin(20, 19, 30), berlin(20, 20, 15), TransferSide.ORIGIN, Kind.FLIGHT_ARRIVAL, "LH 1234",
                new EndpointTimeMoved(berlin(20, 18, 0), berlin(20, 15, 0), move));
    }

    private static ScheduleProblem.MissingHotel missingHotel() {
        return new ScheduleProblem.MissingHotel("Berlin", "DE",
                LocalDate.of(2026, 11, 21), LocalDate.of(2026, 11, 22), "");
    }

    private static ZonedTimestamp berlin(int day, int hour, int minute) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 11, day, hour, minute), BERLIN);
    }
}
