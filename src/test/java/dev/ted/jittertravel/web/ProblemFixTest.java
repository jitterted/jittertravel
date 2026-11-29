package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.ScheduleProblem;
import dev.ted.jittertravel.application.TravelLeg;
import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.ConferenceId;
import dev.ted.jittertravel.domain.FlightId;
import dev.ted.jittertravel.domain.GatheringId;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.TrainTripId;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The one mapping both views read. Every case asserts the <strong>whole href</strong>: a fix link
 * that is subtly wrong lands on a form that quietly ignores the parameter it could not parse, and
 * nothing anywhere says so.
 */
class ProblemFixTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    /**
     * The reference and origin every fix for {@link #missingTravel()} carries: the gap named by its
     * two cities and the two instants that bound it, so the page it lands on can say why you are
     * here, plus the surface to come back to.
     */
    private static final String TRAVEL_REFERENCE =
            "&problem=travel%7CDenver%7C2026-09-14T17%3A30%3A00Z"
            + "%7CLone+Tree%7C2026-09-15T15%3A00%3A00Z&from=problems-list";
    private static final ZoneId TOKYO = ZoneId.of("Asia/Tokyo");

    @Test
    void aMissingHotelOffersBookingOneOrAddingItsCityToTheHomeArea() {
        List<ProblemFix> fixes = ProblemFix.forProblem(new ScheduleProblem.MissingHotel(
                "Redwood Shores", "US", LocalDate.of(2027, 3, 23), LocalDate.of(2027, 4, 1), "JavaOne 2027"),
                LinkOrigin.PROBLEM_LIST);

        String reference = "&problem=hotel%7CRedwood+Shores%7C2027-03-23%7C2027-04-01&from=problems-list";
        assertThat(fixes).containsExactly(
                new ProblemFix("Book hotel",
                        "/book-hotel?city=Redwood+Shores&country=US&checkIn=2027-03-23&checkOut=2027-04-01"
                        + reference),
                new ProblemFix("Home area", "/home-area/add?place=Redwood+Shores" + reference));
    }

    @Test
    void aGapOutOfHomeOffersAddingItsFarEndToTheHomeAreaLast() {
        List<ProblemFix> fixes = ProblemFix.forProblem(
                travelWithHomeEnd(ScheduleProblem.HomeEnd.FROM), LinkOrigin.PROBLEM_LIST);

        assertThat(fixes)
                .extracting(ProblemFix::label)
                .containsExactly("Book flight", "Book train", "Ground transfer", "Home area");
        assertThat(fixes.getLast().href())
                .startsWith("/home-area/add?place=Redwood+Shores&problem=");
    }

    @Test
    void aGapIntoHomeOffersAddingItsNearEndToTheHomeArea() {
        List<ProblemFix> fixes = ProblemFix.forProblem(
                travelWithHomeEnd(ScheduleProblem.HomeEnd.TO), LinkOrigin.PROBLEM_LIST);

        assertThat(fixes.getLast().href())
                .as("the end that is not home is the one added")
                .startsWith("/home-area/add?place=San+Francisco&problem=");
    }

    @Test
    void aGapBetweenTwoAwayPlacesDoesNotOfferTheHomeArea() {
        // Lone Tree -> Centennial is a short hop away from home; its fix is the matching-location
        // override, and neither end is home (docs/HomeAreaPlan.md D2).
        List<ProblemFix> fixes = ProblemFix.forProblem(
                travelWithHomeEnd(ScheduleProblem.HomeEnd.NONE), LinkOrigin.PROBLEM_LIST);

        assertThat(fixes)
                .extracting(ProblemFix::label)
                .containsExactly("Book flight", "Book train", "Ground transfer");
    }

    /** San Francisco -> Redwood Shores; which end is home is the parameter. */
    private static ScheduleProblem.MissingTravel travelWithHomeEnd(ScheduleProblem.HomeEnd homeEnd) {
        ZoneId pacific = ZoneId.of("America/Los_Angeles");
        return new ScheduleProblem.MissingTravel(
                "San Francisco", "US", ZonedTimestamp.fromLocal(LocalDateTime.of(2027, 3, 23, 9, 0), pacific),
                "Redwood Shores", "US", ZonedTimestamp.fromLocal(LocalDateTime.of(2027, 3, 23, 9, 0), pacific),
                homeEnd);
    }

    /**
     * A fix drawn on a surface laid out by day names the day it was drawn on, so the form's way
     * back returns there ({@link LinkOrigin#returnTo}). It comes last, after the origin it belongs to.
     */
    @Test
    void aFixDrawnOnADayCarriesThatDay() {
        List<ProblemFix> fixes = ProblemFix.forProblem(new ScheduleProblem.MissingHotel(
                "Johannesberg", "DE", LocalDate.of(2026, 9, 10), LocalDate.of(2026, 9, 14), "JCON"),
                LinkOrigin.ITINERARY, LocalDate.of(2026, 9, 9));

        assertThat(fixes.getFirst().href())
                .isEqualTo("/book-hotel?city=Johannesberg&country=DE&checkIn=2026-09-10&checkOut=2026-09-14"
                           + "&problem=hotel%7CJohannesberg%7C2026-09-10%7C2026-09-14&from=itinerary"
                           + "&day=2026-09-09");
    }

    /** Also: a hotel row with no country sends no {@code country=} rather than an empty one. */
    @Test
    void aCityWithASpaceIsPercentEncodedSoTheFormReceivesItWhole() {
        List<ProblemFix> fixes = ProblemFix.forProblem(new ScheduleProblem.MissingHotel(
                "Lone Tree", "", LocalDate.of(2026, 9, 14), LocalDate.of(2026, 9, 18), ""),
                LinkOrigin.PROBLEM_LIST);

        assertThat(fixes.getFirst().href())
                .isEqualTo("/book-hotel?city=Lone+Tree&checkIn=2026-09-14&checkOut=2026-09-18"
                           + "&problem=hotel%7CLone+Tree%7C2026-09-14%7C2026-09-18&from=problems-list");
    }

    /**
     * Three answers, in the order Ted would try them: flight is the common case in his data, train
     * is a real answer for a Frankfurt→Leipzig gap, and a ground transfer covers the short hop that
     * has no booking at all.
     */
    @Test
    void aMissingTravelGapOffersFlightThenTrainThenGroundTransfer() {
        List<ProblemFix> fixes = ProblemFix.forProblem(missingTravel(), LinkOrigin.PROBLEM_LIST);

        assertThat(fixes).containsExactly(
                new ProblemFix("Book flight",
                        "/book-flight?fromCity=Denver&toCity=Lone+Tree&date=2026-09-15" + TRAVEL_REFERENCE),
                new ProblemFix("Book train",
                        "/book-train?fromCity=Denver&toCity=Lone+Tree&fromCountry=US&toCountry=US"
                        + "&date=2026-09-15" + TRAVEL_REFERENCE),
                new ProblemFix("Ground transfer",
                        "/plan-ground-transfer?date=2026-09-15" + TRAVEL_REFERENCE));
    }

    /**
     * Each end's country goes to its own parameter, and an end with none — the configured home,
     * which is a city name alone — sends nothing rather than an empty value.
     */
    @Test
    void theTrainFixCarriesEachEndsCountryAndOmitsABlankOne() {
        ScheduleProblem.MissingTravel fromHome = new ScheduleProblem.MissingTravel(
                "San Francisco", "",
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 9, 14, 18, 0),
                        ZoneId.of("America/Los_Angeles")),
                "Basel", "CH",
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 9, 16, 9, 0), ZoneId.of("Europe/Zurich")),
                ScheduleProblem.HomeEnd.FROM);

        ProblemFix train = ProblemFix.forProblem(fromHome, LinkOrigin.PROBLEM_LIST).get(1);

        assertThat(train.href())
                .startsWith("/book-train?fromCity=San+Francisco&toCity=Basel&toCountry=CH&date=2026-09-16")
                .doesNotContain("fromCountry");
    }

    /**
     * The transfer form takes no typed cities — each end is a select of flight legs and booked
     * hotels — so its link carries the date and the problem reference, and no endpoint of its own.
     * The ends <em>are</em> preselected as of D16, from that reference, server-side and only where
     * the gap leaves one candidate; putting a token in the URL would be a second way to say it, and
     * one that goes stale the moment the booking changes.
     */
    @Test
    void theGroundTransferFixCarriesOnlyTheDateNeverCities() {
        ProblemFix transfer = ProblemFix.forProblem(missingTravel(), LinkOrigin.PROBLEM_LIST).getLast();

        assertThat(transfer.href())
                .doesNotContain("fromCity")
                .doesNotContain("toCity")
                .doesNotContain("airport:");
    }

    /**
     * The date is the day the traveller has to have moved <em>by</em>, read in the departure's own
     * zone — the two ends of a gap are usually in different zones, and a Tokyo departure is a day
     * ahead of the Denver arrival that stranded him.
     */
    @Test
    void theTravelDateIsTheDepartureDayInTheDeparturesOwnZone() {
        ScheduleProblem.MissingTravel crossesTheDateLine = new ScheduleProblem.MissingTravel(
                "San Francisco", "US",
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 9, 14, 18, 0),
                        ZoneId.of("America/Los_Angeles")),
                "Tokyo", "JP",
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 9, 16, 9, 0), TOKYO),
                ScheduleProblem.HomeEnd.FROM);

        assertThat(ProblemFix.forProblem(crossesTheDateLine, LinkOrigin.PROBLEM_LIST).getFirst().href())
                .contains("&date=2026-09-16&problem=");
    }

    /**
     * One link per stay, never one "cancel the redundant one": which room to keep is Ted's call.
     * The target is the existing gated cancel page, so the link navigates and the report never POSTs.
     */
    @Test
    void aDuplicateHotelOffersOneCancelLinkPerStayNamingEachHotel() {
        HotelBookingId reichshof = HotelBookingId.of(UUID.fromString("11111111-1111-1111-1111-111111111111"));
        HotelBookingId parkHotel = HotelBookingId.of(UUID.fromString("22222222-2222-2222-2222-222222222222"));

        List<ProblemFix> fixes = ProblemFix.forProblem(new ScheduleProblem.DuplicateHotel(
                LocalDate.of(2026, 8, 26), LocalDate.of(2026, 8, 28),
                List.of(new ScheduleProblem.DuplicateStay(reichshof, "Reichshof", "Hamburg", BookingIntent.FINAL),
                        new ScheduleProblem.DuplicateStay(parkHotel, "Park Hotel", "Soltau", BookingIntent.TENTATIVE))),
                LinkOrigin.PROBLEM_CALENDAR);

        // A cancel link has no query string of its own, so the reference opens one with '?'.
        String reference = "?problem=dup%7C2026-08-26%7C2026-08-28"
                           + "%7C11111111-1111-1111-1111-111111111111%2C22222222-2222-2222-2222-222222222222"
                           + "&from=problems-calendar";
        assertThat(fixes).containsExactly(
                new ProblemFix("Cancel \"Reichshof\"",
                        "/booked-hotels/11111111-1111-1111-1111-111111111111/cancel" + reference),
                new ProblemFix("Cancel \"Park Hotel\"",
                        "/booked-hotels/22222222-2222-2222-2222-222222222222/cancel" + reference));
    }

    @Test
    void aCityConflictOffersTheExistingClearConflictUrlUnchanged() {
        GatheringId gathering = GatheringId.of(UUID.fromString("33333333-3333-3333-3333-333333333333"));
        ConferenceId conference = ConferenceId.of(UUID.fromString("44444444-4444-4444-4444-444444444444"));

        List<ProblemFix> fixes = ProblemFix.forProblem(new ScheduleProblem.DifferentCityConflict(
                "Aachen JUG", "Aachen", "DDD Europe", "Antwerp",
                LocalDate.of(2026, 6, 11), gathering, conference), LinkOrigin.PROBLEM_LIST);

        assertThat(fixes).containsExactly(new ProblemFix("Clear this conflict",
                "/clear-conflict"
                + "?gatheringId=33333333-3333-3333-3333-333333333333"
                + "&conferenceId=44444444-4444-4444-4444-444444444444"
                + "&gatheringName=Aachen+JUG"
                + "&gatheringCity=Aachen"
                + "&conferenceName=DDD+Europe"
                + "&conferenceCity=Antwerp"
                + "&date=2026-06-11"
                + "&problem=city%7C33333333-3333-3333-3333-333333333333"
                + "%7C44444444-4444-4444-4444-444444444444%7C2026-06-11"
                + "&from=problems-list"));
    }

    /**
     * F6: its two sides are names, cities and times with no ids, so there is nothing to link to.
     * Empty here, and the renderers turn that into a greyed control with the reason — never a
     * silently missing one.
     */
    @Test
    void aSchedulingConflictHasNoFixYet() {
        ScheduleProblem.SchedulingConflict conflict = new ScheduleProblem.SchedulingConflict(
                new ScheduleProblem.ConflictingGathering("Aachen JUG", "Aachen",
                        ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 9, 8, 19, 0), BERLIN),
                        ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 9, 8, 22, 0), BERLIN)),
                new ScheduleProblem.ConflictingGathering("Tokyo JUG", "Tokyo",
                        ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 9, 9, 10, 0), TOKYO),
                        ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 9, 9, 12, 0), TOKYO)));

        assertThat(ProblemFix.forProblem(conflict, LinkOrigin.PROBLEM_LIST)).isEmpty();
    }

    /**
     * The itinerary offers the same fix as the report, and its links have to come back to the
     * itinerary — landing on a report Ted was not reading is its own small loss of place.
     */
    @Test
    void aFixClickedOnTheItineraryComesBackToTheItinerary() {
        List<ProblemFix> fixes = ProblemFix.forProblem(new ScheduleProblem.MissingHotel(
                "Denver", "US", LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 5), ""),
                LinkOrigin.ITINERARY);

        assertThat(fixes.getFirst().href()).endsWith("&from=itinerary");
    }

    /**
     * The reference rides on <em>every</em> fix, not just the ones that happen to prefill: it is
     * appended in one place precisely so a new fix cannot ship without it and land on a page that
     * cannot say why you are there.
     */
    @Test
    void everyFixCarriesTheReferenceToTheProblemItFixes() {
        assertThat(ProblemFix.forProblem(missingTravel(), LinkOrigin.PROBLEM_CALENDAR))
                .isNotEmpty()
                .allSatisfy(fix -> assertThat(fix.href())
                        .contains("&problem=travel%7CDenver%7C")
                        .endsWith("&from=problems-calendar"));
    }

    // -------------------------------------------------------------------------
    // Overlapping travel
    // -------------------------------------------------------------------------

    @Test
    void twoOverlappingTrainsOfferOneCancelLinkEach() {
        TrainTripId early = TrainTripId.random();
        TrainTripId late = TrainTripId.random();

        List<ProblemFix> fixes = ProblemFix.forProblem(
                overlap(new TravelLeg.Train(early, "ICE 597"), 9,
                        new TravelLeg.Train(late, "ICE 599"), 10),
                LinkOrigin.PROBLEM_LIST);

        assertThat(fixes)
                .extracting(ProblemFix::href)
                .allSatisfy(href -> assertThat(href).contains("&from=problems-list"))
                .satisfies(hrefs -> {
                    assertThat(hrefs.get(0)).startsWith("/booked-trains/" + early.id() + "/cancel?problem=");
                    assertThat(hrefs.get(1)).startsWith("/booked-trains/" + late.id() + "/cancel?problem=");
                });
    }

    @Test
    void theLabelLeadsWithTheDepartureTime() {
        // Ted, 2026-09-06. The service id cannot be relied on to tell the two apart — it is
        // optional on the form, and production's run to 51 characters.
        List<ProblemFix> fixes = ProblemFix.forProblem(
                overlap(new TravelLeg.Train(TrainTripId.random(), "ICE 597"), 9,
                        new TravelLeg.Train(TrainTripId.random(), "ICE 599"), 10),
                LinkOrigin.PROBLEM_LIST);

        assertThat(fixes)
                .extracting(ProblemFix::label)
                .containsExactly("Cancel 9:00 AM \u00b7 ICE 597", "Cancel 10:00 AM \u00b7 ICE 599");
    }

    @Test
    void twoIdenticalLegsStillOfferTwoLinksToTwoDifferentTrips() {
        // A true exact duplicate: same route, same times, same service id. The labels match, which
        // is honest — the entries are interchangeable — but the hrefs must not.
        TrainTripId one = TrainTripId.random();
        TrainTripId two = TrainTripId.random();

        List<ProblemFix> fixes = ProblemFix.forProblem(
                overlap(new TravelLeg.Train(one, "ICE 597"), 9,
                        new TravelLeg.Train(two, "ICE 597"), 9),
                LinkOrigin.PROBLEM_LIST);

        assertThat(fixes)
                .extracting(ProblemFix::label)
                .containsExactly("Cancel 9:00 AM \u00b7 ICE 597", "Cancel 9:00 AM \u00b7 ICE 597");
        assertThat(fixes.get(0).href())
                .isNotEqualTo(fixes.get(1).href());
    }

    @Test
    void aGroundTransferOffersItsOwnCancelPage() {
        GroundTransferId transferId = GroundTransferId.random();

        List<ProblemFix> fixes = ProblemFix.forProblem(
                overlap(new TravelLeg.Train(TrainTripId.random(), "ICE 597"), 9,
                        new TravelLeg.Transfer(transferId, "Berlin \u2192 hotel"), 10),
                LinkOrigin.PROBLEM_LIST);

        assertThat(fixes.get(1).href())
                .startsWith("/ground-transfers/" + transferId.id() + "/cancel?problem=");
    }

    @Test
    void aFlightLinksToItsCancelPageLikeAnyOtherLeg() {
        FlightId flightId = FlightId.random();

        List<ProblemFix> fixes = ProblemFix.forProblem(
                overlap(new TravelLeg.Flight(flightId, "LH 402"), 9,
                        new TravelLeg.Train(TrainTripId.random(), "ICE 599"), 10),
                LinkOrigin.PROBLEM_LIST);

        assertThat(fixes)
                .extracting(ProblemFix::label)
                .containsExactly("Cancel 9:00 AM \u00b7 LH 402", "Cancel 10:00 AM \u00b7 ICE 599");
        assertThat(fixes.get(0).href())
                .startsWith("/booked-flights/" + flightId.id() + "/cancel?problem=")
                .contains("&from=problems-list");
    }

    @Test
    void twoOverlappingFlightsOfferOneCancelLinkEach() {
        FlightId early = FlightId.random();
        FlightId late = FlightId.random();

        List<ProblemFix> fixes = ProblemFix.forProblem(
                overlap(new TravelLeg.Flight(early, "LH 402"), 9,
                        new TravelLeg.Flight(late, "LH 404"), 10),
                LinkOrigin.PROBLEM_LIST);

        assertThat(fixes)
                .hasSize(2);
        assertThat(fixes.get(0).href())
                .startsWith("/booked-flights/" + early.id() + "/cancel?problem=");
        assertThat(fixes.get(1).href())
                .startsWith("/booked-flights/" + late.id() + "/cancel?problem=");
    }

    private static ScheduleProblem.OverlappingTravel overlap(TravelLeg first, int firstHour,
                                                             TravelLeg second, int secondHour) {
        return new ScheduleProblem.OverlappingTravel(
                new ScheduleProblem.OverlappingLeg(first, "Hamburg", "Berlin",
                        berlinAt(firstHour), berlinAt(firstHour + 2)),
                new ScheduleProblem.OverlappingLeg(second, "Hamburg", "Berlin",
                        berlinAt(secondHour), berlinAt(secondHour + 2)));
    }

    private static ZonedTimestamp berlinAt(int hour) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 6, 1, hour, 0), BERLIN);
    }

    private static ScheduleProblem.MissingTravel missingTravel() {
        return new ScheduleProblem.MissingTravel(
                "Denver", "US",
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 9, 14, 11, 30),
                        ZoneId.of("America/Denver")),
                "Lone Tree", "US",
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 9, 15, 9, 0),
                        ZoneId.of("America/Denver")),
                ScheduleProblem.HomeEnd.NONE);
    }
}
