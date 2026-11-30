package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.*;
import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.ConferenceId;
import dev.ted.jittertravel.domain.EndpointMove;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.FlightId;
import dev.ted.jittertravel.domain.GatheringId;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.PrivateEventId;
import dev.ted.jittertravel.domain.TrainTripId;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ItineraryRendererTest {

    private static final LocalDate JUN_1 = LocalDate.of(2026, 6, 1); // Monday
    private static final LocalDate JUN_2 = LocalDate.of(2026, 6, 2);
    private static final LocalDate JUN_3 = LocalDate.of(2026, 6, 3);
    private static final LocalDate MAY_31 = LocalDate.of(2026, 5, 31);
    private static final LocalDate JUN_10 = LocalDate.of(2026, 6, 10);

    private static final ZoneId SAN_FRANCISCO = ZoneId.of("America/Los_Angeles");
    private static final ZoneId LONDON = ZoneId.of("Europe/London");
    private static final ZoneId FRANKFURT = ZoneId.of("Europe/Berlin");

    /**
     * The page as most of these tests want it: nothing booked after the days shown, and each entry
     * in its own zone. Kept here rather than as a production overload, where it would render "Nothing
     * booked after these days" for any caller whether or not something was.
     */
    private static String render(List<ItineraryDay> days, LocalDate prevDate, LocalDate nextDate,
                                 LocalDate today, boolean isOwner) {
        return ItineraryRenderer.render(days, prevDate, nextDate, today,
                                        Optional.empty(), isOwner, ZoneDisplay.entryOnly());
    }

    // --- Date navigation ---

    @Test
    void prevDateAppearsInPreviousLink() {
        String html = renderEmpty();

        assertThat(html).contains("/itinerary?date=2026-05-31");
    }

    @Test
    void nextDateAppearsInNextLink() {
        String html = renderEmpty();

        assertThat(html).contains("/itinerary?date=2026-06-02");
    }

    @Test
    void todayLinkShownWhenTodayBeforeDisplayedRange() {
        String html = render(
                threeDays(List.of(), List.of(), List.of()), MAY_31, JUN_2, MAY_31, false);

        assertThat(html)
                .contains(">Today<")
                .contains("/itinerary?date=2026-05-31");
    }

    @Test
    void todayLinkShownWhenTodayAfterDisplayedRange() {
        String html = render(
                threeDays(List.of(), List.of(), List.of()), MAY_31, JUN_2, JUN_10, false);

        assertThat(html)
                .contains(">Today<")
                .contains("/itinerary?date=2026-06-10");
    }

    @Test
    void todayShownAsNonLinkWhenTodayWithinDisplayedRange() {
        String html = render(
                threeDays(List.of(), List.of(), List.of()), MAY_31, JUN_2, JUN_1, false);

        assertThat(html).contains("today-link--current");
        assertThat(html).doesNotContain("/itinerary?date=2026-06-01");
    }

    @Test
    void nextEntryLinksToTheDateItIsGiven() {
        String html = ItineraryRenderer.render(
                threeDays(List.of(), List.of(), List.of()), MAY_31, JUN_2, JUN_1,
                Optional.of(JUN_10), false, ZoneDisplay.entryOnly());

        assertThat(html)
                .contains("<a class=\"next-entry-link\" href=\"/itinerary?date=2026-06-10\">Next entry &rArr;</a>");
    }

    @Test
    void nextEntryIsGreyedWithAReasonWhenNothingIsBookedFurtherOut() {
        String html = ItineraryRenderer.render(
                threeDays(List.of(), List.of(), List.of()), MAY_31, JUN_2, JUN_1,
                Optional.empty(), false, ZoneDisplay.entryOnly());

        assertThat(html)
                .contains("<span class=\"next-entry-link next-entry-link--none\" title=\"Nothing booked after these days\">Next entry &rArr;</span>")
                .doesNotContain("<a class=\"next-entry-link\"");
    }

    // --- Day headers ---

    @Test
    void dayHeadersAreFormattedWithDayNameAndMonthDay() {
        String html = renderEmpty();

        assertThat(html)
                .contains("Mon, Jun 1")
                .contains("Tue, Jun 2")
                .contains("Wed, Jun 3");
    }

    @Test
    void emptyDayShowsNothingScheduled() {
        String html = renderEmpty();

        assertThat(html).contains("Nothing scheduled");
    }

    @Test
    void emptyDayCoveredByAStayShowsWhereHeIsInsteadOfNothingScheduled() {
        String html = renderStayingDay();

        assertThat(html)
                .contains("<span>In Frankfurt, DE</span>")
                .contains("<div class=\"whereabouts-detail\">Grand Hotel Frankfurt</div>")
                .doesNotContain("<div class=\"empty-day\">Nothing scheduled</div>");
    }

    @Test
    void theStayRowIsTwoLinesPrefixedWithTheLodgingIconOnATintedGround() {
        String html = renderStayingDay();

        assertThat(html)
                .contains("<div class=\"whereabouts\"><div class=\"whereabouts-where\">"
                          + "<svg viewBox=\"0 0 24 24\" fill=\"none\" stroke=\"#166534\"")
                .contains(".whereabouts { background: #f0fdf4;")
                .doesNotContain(".whereabouts { background: #dcfce7;");
    }

    @Test
    void aDayAwayWithNoBedBookedSaysWhereHeIsAndThatNothingIsBooked() {
        String html = renderNightWithoutABed(true);

        assertThat(html)
                .contains("<span>In Denver</span>")
                .contains("<div class=\"whereabouts-detail\">No hotel booked</div>")
                .doesNotContain("<div class=\"empty-day\">Nothing scheduled</div>");
    }

    @Test
    void theNoBedRowIsAmberNotTheGreenOfANightThatIsSorted() {
        String html = renderNightWithoutABed(true);

        assertThat(html)
                .contains("<div class=\"whereabouts whereabouts--unbooked\">")
                .contains(".whereabouts--unbooked { background: #fffbeb; }");
    }

    @Test
    void theNoBedRowOffersTheSameBookHotelLinkTheProblemReportOffers() {
        String html = renderNightWithoutABed(true);

        assertThat(html)
                .contains("<a href=\"/book-hotel?city=Denver&amp;checkIn=2026-06-01&amp;checkOut=2026-06-05"
                          + "&amp;problem=hotel%7CDenver%7C2026-06-01%7C2026-06-05&amp;from=itinerary"
                          + "&amp;day=2026-06-01\">"
                          + "Book hotel &rarr;</a>");
    }

    /**
     * Like a bin, the fix link carries the window's first day, not its own: {@code /itinerary?date=}
     * names the first column, so a third-column night carrying its own date would come back with
     * the columns shifted left.
     */
    @Test
    void aNoBedRowInTheThirdColumnCarriesTheFirstColumnsDate() {
        String html = render(
                List.of(new ItineraryDay(JUN_1, List.of(gathering("Some Meetup", false, ""))),
                        new ItineraryDay(JUN_2, List.of(gathering("Some Meetup", false, ""))),
                        new ItineraryDay(JUN_3, List.of(), Optional.empty(),
                                Optional.of(new ScheduleProblem.MissingHotel(
                                        "Denver", "", JUN_3, LocalDate.of(2026, 6, 5), "ExploreDDD")),
                                false)),
                MAY_31, JUN_2, JUN_1, true);

        assertThat(html)
                .as("the way back redraws the same three days, not a window starting at the night")
                .contains("&amp;from=itinerary&amp;day=2026-06-01\">Book hotel &rarr;</a>");
    }

    @Test
    void familySeesWhereHeIsButNotTheOwnerOnlyBookingLink() {
        String html = renderNightWithoutABed(false);

        assertThat(html)
                .contains("<span>In Denver</span>")
                .contains("<div class=\"whereabouts-detail\">No hotel booked</div>")
                .doesNotContain("/book-hotel?city=Denver");
    }

    @Test
    void aMissingBedOutranksTheHomeRow() {
        String html = render(
                List.of(new ItineraryDay(JUN_1, List.of(), Optional.empty(),
                                Optional.of(missingHotel()), true),
                        new ItineraryDay(JUN_2, List.of(gathering("Some Meetup", false, ""))),
                        new ItineraryDay(JUN_3, List.of(gathering("Some Meetup", false, "")))),
                MAY_31, JUN_2, JUN_1, true);

        assertThat(html)
                .contains("<span>In Denver</span>")
                .doesNotContain("You&rsquo;re Home");
    }

    @Test
    void aBookedStayOutranksAMissingBed() {
        String html = render(
                List.of(new ItineraryDay(JUN_1, List.of(), Optional.of(ongoingStay()),
                                Optional.of(missingHotel()), false),
                        new ItineraryDay(JUN_2, List.of(gathering("Some Meetup", false, ""))),
                        new ItineraryDay(JUN_3, List.of(gathering("Some Meetup", false, "")))),
                MAY_31, JUN_2, JUN_1, true);

        assertThat(html)
                .contains("<div class=\"whereabouts-detail\">Grand Hotel Frankfurt</div>")
                .doesNotContain("No hotel booked");
    }

    @Test
    void aDayThatIsNeitherAwayNorInAStaySaysHeIsHome() {
        String html = renderHomeDay();

        assertThat(html)
                .contains("<span>You&rsquo;re Home</span>")
                .doesNotContain("<div class=\"empty-day\">Nothing scheduled</div>");
    }

    @Test
    void theHomeRowCarriesTheHouseIconAndNoSecondLine() {
        String html = renderHomeDay();

        assertThat(html)
                .contains("<path d=\"M10 20v-5h4v5\"/>")
                .doesNotContain("<div class=\"whereabouts-detail\">");
    }

    @Test
    void aStayWinsOverHomeSoAHotelBookedInAHomeCityStillNamesTheHotel() {
        String html = render(
                List.of(new ItineraryDay(JUN_1, List.of(), Optional.of(ongoingStay()), Optional.empty(), true),
                        new ItineraryDay(JUN_2, List.of(gathering("Some Meetup", false, ""))),
                        new ItineraryDay(JUN_3, List.of(gathering("Some Meetup", false, "")))),
                MAY_31, JUN_2, JUN_1, false);

        assertThat(html)
                .contains("<div class=\"whereabouts-detail\">Grand Hotel Frankfurt</div>")
                .doesNotContain("You&rsquo;re Home");
    }

    @Test
    void neitherWhereaboutsRowShowsOnADayThatHasItsOwnEntries() {
        ItineraryEntry entry = gathering("Some Meetup", true, "");
        String html = render(
                List.of(new ItineraryDay(JUN_1, List.of(entry), Optional.of(ongoingStay()), Optional.empty(), true),
                        new ItineraryDay(JUN_2, List.of()),
                        new ItineraryDay(JUN_3, List.of())),
                MAY_31, JUN_2, JUN_1, false);

        assertThat(html)
                .doesNotContain("In Frankfurt, DE")
                .doesNotContain("You&rsquo;re Home")
                .doesNotContain("<div class=\"whereabouts\">");
    }

    @Test
    void daysWithEntriesDoNotShowNothingScheduled() {
        ItineraryEntry entry = gathering("Some Meetup", true, "");
        String html = render(
                threeDays(List.of(entry), List.of(entry), List.of(entry)), MAY_31, JUN_2, JUN_1, false);

        assertThat(html).doesNotContain("Nothing scheduled");
    }

    // --- Flight ---

    @Test
    void flightDepartureShowsFlightLabel() {
        String html = renderWithEntry(flight(FlightDayRole.DEPARTURE));

        assertThat(html).contains("Flight");
    }

    @Test
    void flightArrivalShowsArrivingLabel() {
        String html = renderWithEntry(flight(FlightDayRole.ARRIVAL));

        assertThat(html).contains("Arriving");
    }

    @Test
    void flightShowsAirlineFlightNumberAndAirportCodes() {
        String html = renderWithEntry(flight(FlightDayRole.DEPARTURE));

        assertThat(html)
                .contains("British Airways")
                .contains("BA100")
                .contains("SFO")
                .contains("LHR");
    }

    @Test
    void flightShowsFormattedDepartureAndArrivalTimes() {
        String html = renderWithEntry(flight(FlightDayRole.DEPARTURE));

        assertThat(html)
                .contains("9:00 AM")
                .contains("5:15 PM");
    }

    @Test
    void flightTimesRenderAsTimeElementsCarryingEachAirportsOwnInstant() {
        // The two endpoints resolve independently: SFO 9:00 AM PDT is 16:00Z and LHR 5:15 PM BST
        // is 16:15Z — fifteen minutes apart in real time, where the bare wall-clocks read as
        // eight hours. Only the datetime attribute can carry that.
        String html = renderWithEntry(flight(FlightDayRole.DEPARTURE));

        assertThat(html)
                .contains("<time datetime=\"2026-06-01T16:00:00Z\" data-fmt=\"h:mm a\">9:00 AM</time>")
                .contains("<time datetime=\"2026-06-01T16:15:00Z\" data-fmt=\"h:mm a\">5:15 PM</time>");
    }

    // --- Train ---

    @Test
    void trainDepartureShowsTrainLabel() {
        String html = renderWithEntry(train(TrainDayRole.DEPARTURE, "", "", ""));

        assertThat(html).contains("Train");
    }

    @Test
    void trainArrivalShowsArrivingLabel() {
        String html = renderWithEntry(train(TrainDayRole.ARRIVAL, "", "", ""));

        assertThat(html).contains("Arriving");
    }

    @Test
    void trainWithServiceIdShowsServiceId() {
        String html = renderWithEntry(train(TrainDayRole.DEPARTURE, "Caledonian Sleeper", "", ""));

        assertThat(html).contains("Caledonian Sleeper");
    }

    @Test
    void trainWithBlankServiceIdOmitsServiceId() {
        String html = renderWithEntry(train(TrainDayRole.DEPARTURE, "", "", ""));

        assertThat(html).doesNotContain("Caledonian Sleeper");
    }

    @Test
    void trainTimesRenderAsTimeElementsCarryingTheUtcInstant() {
        // London 9:00 AM / 11:15 AM BST are 08:00Z / 10:15Z.
        String html = renderWithEntry(train(TrainDayRole.DEPARTURE, "", "", ""));

        assertThat(html)
                .contains("<time datetime=\"2026-06-01T08:00:00Z\" data-fmt=\"h:mm a\">9:00 AM</time>")
                .contains("<time datetime=\"2026-06-01T10:15:00Z\" data-fmt=\"h:mm a\">11:15 AM</time>");
    }

    @Test
    void trainStationWithMapsUrlRendersAsLink() {
        String html = renderWithEntry(train(TrainDayRole.DEPARTURE, "", "https://maps.example.com/euston", ""));

        assertThat(html).contains("href=\"https://maps.example.com/euston\"");
    }

    @Test
    void trainStationWithoutMapsUrlRendersStationNameAsText() {
        String html = renderWithEntry(train(TrainDayRole.DEPARTURE, "", "", ""));

        assertThat(html).contains("London Euston");
    }

    @Test
    void trainShowsFormattedDepartureAndArrivalTimes() {
        String html = renderWithEntry(train(TrainDayRole.DEPARTURE, "", "", ""));

        assertThat(html)
                .contains("9:00 AM")
                .contains("11:15 AM");
    }

    @Test
    void trainStationLineAppearsBeforeServiceId() {
        String html = renderWithEntry(train(TrainDayRole.DEPARTURE, "Caledonian Sleeper", "", ""));

        assertThat(html.indexOf("London Euston"))
                .as("station -> station must render above the service id")
                .isLessThan(html.indexOf("Caledonian Sleeper"));
    }

    @Test
    void trainShowsEditPencilLinkingToEditPageForOwner() {
        TrainTripId tripId = TrainTripId.random();
        TrainItineraryEntry entry = new TrainItineraryEntry(tripId, TrainDayRole.DEPARTURE, "",
                "London Euston", "London", "", zoned(JUN_1.atTime(9, 0), LONDON),
                "Manchester Piccadilly", "Manchester", "", zoned(JUN_1.atTime(11, 15), LONDON));

        String html = render(
                threeDays(List.of(entry), List.of(), List.of()), MAY_31, JUN_2, JUN_1, true);

        assertThat(html)
                .contains("class=\"edit-pencil\" href=\"/booked-trains/" + tripId.id()
                          + "?from=itinerary&amp;day=2026-06-01\"");
    }

    /**
     * The pencil and bin take the control colour from site.css, and the card's own link rule
     * outranks it — which is how they shipped grey here and accent everywhere else (2026-09-22).
     * The pair is what makes it precise: the exclusion is present, and the unexcluded rule is gone.
     */
    @Test
    void theCardsLinkRuleLeavesThePencilAndBinTheirControlColour() {
        String html = render(
                threeDays(List.of(), List.of(), List.of()), MAY_31, JUN_2, JUN_1, true);

        assertThat(html)
                .contains(".entry-detail a:not(.edit-pencil):not(.cancel-bin) { color: inherit;")
                .doesNotContain(".entry-detail a { color: inherit;");
    }

    @Test
    void trainShowsCancelBinAfterTheEditPencilForOwner() {
        // The train is the first kind carrying both icons. Cancel goes after edit so the pencil
        // stays where it is on every other card.
        TrainTripId tripId = TrainTripId.random();
        TrainItineraryEntry entry = new TrainItineraryEntry(tripId, TrainDayRole.DEPARTURE, "",
                "London Euston", "London", "", zoned(JUN_1.atTime(9, 0), LONDON),
                "Manchester Piccadilly", "Manchester", "", zoned(JUN_1.atTime(11, 15), LONDON));

        String html = render(
                threeDays(List.of(entry), List.of(), List.of()), MAY_31, JUN_2, JUN_1, true);

        assertThat(html)
                .contains("class=\"cancel-bin\" href=\"/booked-trains/" + tripId.id()
                          + "/cancel?from=itinerary&amp;day=2026-06-01\"");
        assertThat(html.indexOf("edit-pencil"))
                .as("the pencil keeps the position it had before the bin existed")
                .isLessThan(html.indexOf("cancel-bin"));
    }

    @Test
    void trainHasNoCancelBinForNonOwner() {
        // Authorization, not state: family can never cancel, so the control renders not at all
        // rather than greyed — a greyed one would disclose that the surface exists.
        String html = renderWithEntry(train(TrainDayRole.DEPARTURE, "Caledonian Sleeper", "", ""));

        // The whole attribute, not the bare word: `.cancel-bin` is in the always-rendered CSS
        // block, so a loose assertion here would fail for the wrong reason (CLAUDE.md: assert
        // whole elements and attributes, never bare words).
        assertThat(html)
                .doesNotContain("class=\"cancel-bin\" href=\"/booked-trains/");
    }

    @Test
    void trainHasNoEditPencilForNonOwner() {
        String html = renderWithEntry(train(TrainDayRole.DEPARTURE, "Caledonian Sleeper", "", ""));

        assertThat(html)
                .doesNotContain("href=\"/booked-trains/");
    }

    @Test
    void flightShowsEditPencilLinkingToEditPageForOwner() {
        FlightId flightId = FlightId.random();
        FlightItineraryEntry entry = new FlightItineraryEntry(flightId, FlightDayRole.DEPARTURE,
                "British Airways", "BA100", "SFO", zoned(JUN_1.atTime(9, 0), SAN_FRANCISCO),
                "LHR", zoned(JUN_1.atTime(17, 15), LONDON));

        String html = render(
                threeDays(List.of(entry), List.of(), List.of()), MAY_31, JUN_2, JUN_1, true);

        assertThat(html)
                .contains("class=\"edit-pencil\" href=\"/booked-flights/" + flightId.id()
                          + "?from=itinerary&amp;day=2026-06-01\"");
    }

    @Test
    void flightShowsCancelBinAfterTheEditPencilForOwner() {
        FlightId flightId = FlightId.random();
        FlightItineraryEntry entry = new FlightItineraryEntry(flightId, FlightDayRole.DEPARTURE,
                "British Airways", "BA100", "SFO", zoned(JUN_1.atTime(9, 0), SAN_FRANCISCO),
                "LHR", zoned(JUN_1.atTime(17, 15), LONDON));

        String html = render(
                threeDays(List.of(entry), List.of(), List.of()), MAY_31, JUN_2, JUN_1, true);

        assertThat(html)
                .contains("class=\"cancel-bin\" href=\"/booked-flights/" + flightId.id()
                          + "/cancel?from=itinerary&amp;day=2026-06-01\"");
        assertThat(html.indexOf("edit-pencil\" href="))
                .as("the pencil keeps the position it had before the bin existed")
                .isLessThan(html.indexOf("cancel-bin\" href="));
    }

    @Test
    void flightHasNoCancelBinForNonOwner() {
        // Authorization, not state: render nothing rather than a greyed control. Whole attribute,
        // because `.cancel-bin` is in the always-rendered CSS.
        String html = renderWithEntry(flight(FlightDayRole.DEPARTURE));

        assertThat(html)
                .doesNotContain("class=\"cancel-bin\" href=\"/booked-flights/");
    }

    // --- Hotel ---

    @Test
    void hotelCheckInShowsCheckInLabel() {
        String html = renderWithEntry(hotel(HotelDayRole.CHECK_IN, "Hessen"));

        assertThat(html).contains("Check-In");
    }

    @Test
    void hotelCheckOutShowsCheckOutLabel() {
        String html = renderWithEntry(hotel(HotelDayRole.CHECK_OUT, "Hessen"));

        assertThat(html).contains("Check-Out");
    }

    @Test
    void hotelShowsHotelNameAndMapsUrl() {
        String html = renderWithEntry(hotel(HotelDayRole.CHECK_IN, "Hessen"));

        assertThat(html)
                .contains("Grand Hotel Frankfurt")
                .contains("https://maps.example.com/hotel");
    }

    @Test
    void hotelWithRegionShowsCityRegionPostalCode() {
        String html = renderWithEntry(hotel(HotelDayRole.CHECK_IN, "Hessen"));

        assertThat(html).contains("Frankfurt, Hessen 60311");
    }

    @Test
    void hotelWithoutRegionShowsCityPostalCode() {
        String html = renderWithEntry(hotel(HotelDayRole.CHECK_IN, ""));

        assertThat(html).contains("Frankfurt 60311");
    }

    @Test
    void hotelShowsFormattedCheckInTime() {
        String html = renderWithEntry(hotel(HotelDayRole.CHECK_IN, ""));

        assertThat(html).contains("3:00 PM");
    }

    @Test
    void hotelCheckOutTimeReadsAsTheLatestHeMayLeave() {
        // Option A of docs/mockups/ItineraryCheckOutOrder.html: "by" on every check-out, because
        // the card may sit above an earlier train out of town. Frankfurt 11:00 CEST is 09:00Z.
        String html = renderWithEntry(hotel(HotelDayRole.CHECK_OUT, ""));

        assertThat(html)
                .contains("<div class=\"entry-detail\">by <time datetime=\"2026-06-01T09:00:00Z\" "
                          + "data-fmt=\"h:mm a\">11:00 AM</time></div>");
    }

    @Test
    void hotelCheckInTimeHasNoDeadlineWording() {
        String html = renderWithEntry(hotel(HotelDayRole.CHECK_IN, ""));

        assertThat(html)
                .contains("<div class=\"entry-detail\"><time datetime=\"2026-06-01T13:00:00Z\" "
                          + "data-fmt=\"h:mm a\">3:00 PM</time></div>");
    }

    @Test
    void hotelCheckInTimeRendersAsTimeElementCarryingTheUtcInstant() {
        // Frankfurt 3:00 PM CEST is 13:00Z.
        String html = renderWithEntry(hotel(HotelDayRole.CHECK_IN, ""));

        assertThat(html)
                .contains("<time datetime=\"2026-06-01T13:00:00Z\" data-fmt=\"h:mm a\">3:00 PM</time>");
    }

    @Test
    void hotelShowsEditPencilLinkingToEditPageForOwner() {
        HotelBookingId bookingId = HotelBookingId.random();
        Address address = new Address("Kaiserstrasse 1", "Frankfurt", "Hessen", "60311", "DE", null);
        HotelItineraryEntry entry = new HotelItineraryEntry(bookingId, "Grand Hotel Frankfurt", address,
                BookingIntent.FINAL, HotelDayRole.CHECK_IN, zoned(JUN_1.atTime(15, 0), FRANKFURT),
                "https://maps.example.com/hotel");

        String html = render(
                threeDays(List.of(entry), List.of(), List.of()), MAY_31, JUN_2, JUN_1, true);

        assertThat(html)
                .contains("class=\"edit-pencil\" href=\"/booked-hotels/" + bookingId.id()
                          + "?from=itinerary&amp;day=2026-06-01\"");
    }

    @Test
    void hotelShowsCancelBinAfterTheEditPencilForOwner() {
        HotelItineraryEntry entry = hotel(HotelDayRole.CHECK_IN, "Hessen");

        String html = render(
                threeDays(List.of(entry), List.of(), List.of()), MAY_31, JUN_2, JUN_1, true);

        assertThat(html)
                .contains("<a class=\"cancel-bin\" href=\"/booked-hotels/" + entry.hotelBookingId().id()
                          + "/cancel?from=itinerary&amp;day=2026-06-01\" title=\"Cancel hotel\">");
        assertThat(html.indexOf("edit-pencil\" href="))
                .as("the pencil keeps the position it had before the bin existed")
                .isLessThan(html.indexOf("cancel-bin\" href="));
    }

    /**
     * Every bin carries the page's <em>first</em> column, whichever column it sits in, because
     * {@code /itinerary?date=} names the window's first day. Carrying the bin's own day would
     * rebuild the page starting there: "Keep it" from the third column would shift all three
     * columns left, a page that moved although nothing changed.
     */
    @Test
    void aBinInTheThirdColumnCarriesTheFirstColumnsDateSoTheWayBackRedrawsTheSameDays() {
        HotelItineraryEntry checkOut = hotel(HotelDayRole.CHECK_OUT, "Hessen");

        String html = render(
                threeDays(List.of(), List.of(), List.of(checkOut)), MAY_31, JUN_2, JUN_1, true);

        assertThat(html)
                .contains("<a class=\"cancel-bin\" href=\"/booked-hotels/" + checkOut.hotelBookingId().id()
                          + "/cancel?from=itinerary&amp;day=2026-06-01\" title=\"Cancel hotel\">");
    }

    @Test
    void hotelHasNoEditPencilForNonOwner() {
        String html = renderWithEntry(hotel(HotelDayRole.CHECK_IN, "Hessen"));

        assertThat(html)
                .doesNotContain("href=\"/booked-hotels/");
    }

    // --- Conference ---

    @Test
    void singleDayConferenceShowsConferenceLabel() {
        String html = renderWithEntry(conference(1, 1));

        assertThat(html).contains("Conference");
    }

    @Test
    void multiDayConferenceShowsDayOfNLabel() {
        String html = renderWithEntry(conference(2, 3));

        assertThat(html).contains("Day 2 of 3");
    }

    /**
     * Both chips were missing here until 2026-09-09 while an anonymous visitor saw them on
     * {@code /calendar} — family were shown less than a stranger. The four cases below are the
     * whole vocabulary; the fourth is the one that must stay unconstructible.
     */
    @Test
    void speculativeConferenceWearsTheMaybeChip() {
        String html = renderWithEntry(conference(1, 1, "", false, AttendanceCommitment.WATCHING));

        assertThat(html)
                .contains("<div class=\"maybe-badge\">Maybe</div>")
                .doesNotContain("<div class=\"speaking-badge\">Speaking</div>");
    }

    @Test
    void committedSpeakingConferenceWearsTheSpeakingChip() {
        String html = renderWithEntry(conference(1, 1, "", true, AttendanceCommitment.GOING));

        assertThat(html)
                .contains("<div class=\"speaking-badge\">Speaking</div>")
                .doesNotContain("<div class=\"maybe-badge\">Maybe</div>");
    }

    @Test
    void committedConferenceHeMerelyAttendsWearsNoChip() {
        String html = renderWithEntry(conference(1, 1, "", false, AttendanceCommitment.GOING));

        assertThat(html)
                .doesNotContain("<div class=\"speaking-badge\">Speaking</div>")
                .doesNotContain("<div class=\"maybe-badge\">Maybe</div>");
    }

    /**
     * A "Maybe" conference must never also say he is speaking: that pair would tell the reader he
     * was asked to speak somewhere he has not decided about. The projector is what makes it
     * unconstructible, and this pins the renderer's half — the chip is chosen by commitment first.
     */
    @Test
    void aSpeculativeConferenceNeverWearsBothChips() {
        String html = renderWithEntry(conference(1, 1, "", true, AttendanceCommitment.WATCHING));

        assertThat(html)
                .contains("<div class=\"maybe-badge\">Maybe</div>")
                .doesNotContain("<div class=\"speaking-badge\">Speaking</div>");
    }

    /**
     * A family viewer gets the conference's own page, in a new tab — the same treatment a
     * gathering's title gets. The detail page is a surface they cannot reach at all.
     */
    @Test
    void conferenceTitleLinksToItsOwnPageWhenThereIsOne() {
        String html = renderWithEntry(conference(1, 1, "https://jitterconf.example/"));

        assertThat(html)
                .contains("<div class=\"entry-title\">"
                          + "<a href=\"https://jitterconf.example/\" target=\"_blank\" "
                          + "rel=\"noopener\">JitterConf 2026</a></div>");
    }

    @Test
    void conferenceWithNoPageOfItsOwnKeepsAPlainTitle() {
        String html = renderWithEntry(conference(1, 1));

        assertThat(html)
                .contains("<div class=\"entry-title\">JitterConf 2026</div>");
    }

    /**
     * <strong>Ted's title opens the conference's page in this app instead</strong> (Ted,
     * 2026-09-04), and it does so whether or not the conference has a website — the detail page
     * carries that link. There is deliberately <em>no pencil</em>, unlike the gathering card: a
     * pencil means edit and there is nothing to edit yet.
     */
    @Test
    void ownerConferenceTitleLinksToTheDetailPage() {
        String html = render(
                threeDays(List.of(conference(1, 1, "https://jitterconf.example/")), List.of(), List.of()),
                MAY_31, JUN_2, JUN_1, true);

        assertThat(html)
                .contains("<div class=\"entry-title\">"
                          + "<a href=\"/conferences/" + CONFERENCE_ID.id() + "\" "
                          + "title=\"Open this conference&#x27;s details\">JitterConf 2026</a></div>")
                .as("the conference's own site is reached from the detail page, not from this card")
                .doesNotContain("https://jitterconf.example/")
                .as("a pencil means edit, and a conference has nothing to edit yet")
                .doesNotContain("class=\"edit-pencil\" href=\"/conferences/");
    }

    @Test
    void conferenceShowsNameVenueAndLocation() {
        String html = renderWithEntry(conference(1, 1));

        assertThat(html)
                .contains("JitterConf 2026")
                .contains("Moscone Center")
                .contains("<div class=\"entry-detail entry-location\">San Francisco, CA</div>");
    }

    // --- Gathering ---

    @Test
    void gatheringShowsGatheringLabel() {
        String html = renderWithEntry(gathering("Some Meetup", false, ""));

        assertThat(html).contains("entry-kind--gathering");
        assertThat(html).contains(">Gathering<");
    }

    @Test
    void gatheringWithInfoUrlRendersTitleAsLink() {
        String html = renderWithEntry(gathering("London Java Community", false, "https://meetup.com/ljc/events/123"));

        assertThat(html).contains("href=\"https://meetup.com/ljc/events/123\"");
        assertThat(html).contains("London Java Community");
    }

    @Test
    void gatheringWithoutInfoUrlRendersTitleAsPlainText() {
        String html = renderWithEntry(gathering("London Java Community", false, ""));

        assertThat(html).contains("London Java Community");
        assertThat(html).doesNotContain("href=\"https://meetup.com");
    }

    @Test
    void gatheringSpeakingTrueRendersSpeakingBadge() {
        String html = renderWithEntry(gathering("Some Meetup", true, ""));

        assertThat(html).contains("Speaking");
    }

    @Test
    void gatheringSpeakingFalseOmitsSpeakingBadge() {
        String html = renderWithEntry(gathering("Some Meetup", false, ""));

        assertThat(html).doesNotContain("Speaking");
    }

    @Test
    void gatheringShowsEditPencilLinkingToEditPageForOwner() {
        GatheringId gatheringId = GatheringId.random();
        GatheringItineraryEntry entry = new GatheringItineraryEntry(
                gatheringId, "London Java Community", "Skills Matter", "London", "GB",
                false, "",
                zoned(JUN_1.atTime(LocalTime.of(18, 0)), LONDON),
                zoned(JUN_1.atTime(LocalTime.of(21, 0)), LONDON));

        String html = render(
                threeDays(List.of(entry), List.of(), List.of()), MAY_31, JUN_2, JUN_1, true);

        assertThat(html)
                .contains("class=\"edit-pencil\" href=\"/planned-gatherings/" + gatheringId.id()
                          + "?from=itinerary&amp;day=2026-06-01\"");
    }

    @Test
    void gatheringHasNoEditPencilForNonOwner() {
        String html = renderWithEntry(gathering("Some Meetup", false, ""));

        assertThat(html)
                .doesNotContain("href=\"/planned-gatherings/");
    }

    @Test
    void gatheringShowsVenueAndLocation() {
        String html = renderWithEntry(gathering("Some Meetup", false, ""));

        assertThat(html)
                .contains("Skills Matter")
                .contains("London, GB");
    }

    @Test
    void gatheringShowsTimeRange() {
        String html = renderWithEntry(gathering("Some Meetup", false, ""));

        assertThat(html).contains("6:00 PM");
        assertThat(html).contains("9:00 PM");
    }

    @Test
    void gatheringTimeRangeRendersAsTimeElementsCarryingTheUtcInstant() {
        // London 6:00–9:00 PM BST is 17:00–20:00Z.
        String html = renderWithEntry(gathering("Some Meetup", false, ""));

        assertThat(html)
                .contains("<time datetime=\"2026-06-01T17:00:00Z\" data-fmt=\"h:mm a\">6:00 PM</time>")
                .contains("<time datetime=\"2026-06-01T20:00:00Z\" data-fmt=\"h:mm a\">9:00 PM</time>");
    }

    // --- Private event ---

    @Test
    void privateEventShowsPrivateLabel() {
        String html = renderWithEntry(privateEvent("Dinner with the Smiths", "Chez Moi"));

        assertThat(html).contains("entry-kind--private-event");
        assertThat(html).contains(">Private<");
    }

    @Test
    void privateEventShowsTitleAsPlainTextWithNoLink() {
        String html = renderWithEntry(privateEvent("Dinner with the Smiths", "Chez Moi"));

        assertThat(html).contains("Dinner with the Smiths");
        // A private event has no public info URL, so the title is never a link.
        assertThat(html).doesNotContain("<a href=\"http");
    }

    @Test
    void privateEventShowsVenueAndLocation() {
        String html = renderWithEntry(privateEvent("Dinner with the Smiths", "Chez Moi"));

        assertThat(html)
                .contains("Chez Moi")
                .contains("London, GB");
    }

    @Test
    void privateEventWithBlankVenueShowsOnlyLocation() {
        String html = renderWithEntry(privateEvent("Evening out", ""));

        assertThat(html).contains("London, GB");
        assertThat(html).doesNotContain(" · ");
    }

    @Test
    void privateEventShowsTimeRange() {
        String html = renderWithEntry(privateEvent("Dinner with the Smiths", "Chez Moi"));

        assertThat(html).contains("7:00 PM");
        assertThat(html).contains("10:00 PM");
    }

    @Test
    void privateEventTimeRangeRendersAsTimeElementsCarryingTheUtcInstant() {
        // London 7:00–10:00 PM BST is 18:00–21:00Z.
        String html = renderWithEntry(privateEvent("Dinner with the Smiths", "Chez Moi"));

        assertThat(html)
                .contains("<time datetime=\"2026-06-01T18:00:00Z\" data-fmt=\"h:mm a\">7:00 PM</time>")
                .contains("<time datetime=\"2026-06-01T21:00:00Z\" data-fmt=\"h:mm a\">10:00 PM</time>");
    }

    /**
     * There is no edit page for a private event yet, so the owner's action in the pencil's slot is
     * a cancel — the same arrangement a ground transfer has, and for a related reason: a wrong
     * private event keeps asserting Ted is in that city.
     */
    @Test
    void privateEventCarriesTheOwnersCancelBinInThePencilsSlot() {
        String html = render(
                threeDays(List.of(privateEvent("Dinner with the Smiths", "Chez Moi")), List.of(), List.of()),
                MAY_31, JUN_2, JUN_1, true);

        assertThat(html)
                .contains("<a class=\"cancel-bin\""
                          + " href=\"/planned-private-events/66666666-7777-8888-9999-aaaaaaaaaaaa/cancel"
                          + "?from=itinerary&amp;day=2026-06-01\""
                          + " title=\"Cancel private event\">");
    }

    @Test
    void familyViewersGetNoPrivateEventCancelBinAtAllRatherThanAGreyedOne() {
        // Hiding by permission stays hiding: a greyed control would itself disclose that the
        // OWNER-only cancel surface exists (CLAUDE.md, affordances vs authorization). The card
        // itself is still there — family may read the evening, just not cancel it.
        String html = renderWithEntry(privateEvent("Dinner with the Smiths", "Chez Moi"));

        assertThat(html)
                .contains("Dinner with the Smiths")
                .doesNotContain("/planned-private-events/");
    }

    // --- Ground transfer ---

    @Test
    void groundTransferShowsItsOwnKindLabelAndColour() {
        String html = renderWithEntry(groundTransfer());

        assertThat(html)
                .contains("entry-card entry-card--ground-transfer")
                .contains("entry-kind entry-kind--ground-transfer")
                .contains(">Ground transfer<");
    }

    @Test
    void groundTransferNamesBothEndsAndNothingElse() {
        // The itinerary is OWNER/FAMILY only, so the hotel is named in full here — redaction is an
        // anonymous-calendar concern. But the journey is stated once: naming the same hop again as
        // cities was noise on the card (Ted, 2026-08-20).
        String html = renderWithEntry(groundTransfer());

        assertThat(html)
                .contains("DEN")
                .contains("Marriott Lone Tree")
                .doesNotContain("Denver to Lone Tree")
                .doesNotContain("entry-detail entry-location");
    }


    /**
     * Pencil, then bin, as a flight or a hotel has (mockup ChangeGroundTransfer A): since slice 5 a
     * transfer has a change page, so the pencil takes its slot and the bin follows it.
     */
    @Test
    void groundTransferCarriesTheOwnersPencilThenBin() {
        String html = render(
                threeDays(List.of(groundTransfer()), List.of(), List.of()), MAY_31, JUN_2, JUN_1, true);

        String pencil = "<a class=\"edit-pencil\""
                        + " href=\"/ground-transfers/11111111-2222-3333-4444-555555555555/change"
                        + "?from=itinerary&amp;day=2026-06-01\""
                        + " title=\"Change ground transfer\">";
        String bin = "<a class=\"cancel-bin\""
                     + " href=\"/ground-transfers/11111111-2222-3333-4444-555555555555/cancel"
                     + "?from=itinerary&amp;day=2026-06-01\""
                     + " title=\"Cancel ground transfer\">";
        assertThat(html)
                .contains(pencil)
                .contains(bin);
        assertThat(html.indexOf(pencil))
                .as("the pencil first, where it is on every other kind")
                .isLessThan(html.indexOf(bin));
    }

    @Test
    void familyViewersGetNoCancelBinAtAllRatherThanAGreyedOne() {
        // Hiding by permission stays hiding: a greyed control would itself disclose that the
        // OWNER-only cancel surface exists (CLAUDE.md, affordances vs authorization).
        String html = renderWithEntry(groundTransfer());

        assertThat(html)
                .doesNotContain("cancel-bin\" href=")
                .doesNotContain("/ground-transfers/");
    }

    @Test
    void groundTransferTimesRenderAsTimeElementsCarryingTheUtcInstant() {
        // London 12:00-12:45 PM BST is 11:00-11:45Z.
        String html = renderWithEntry(groundTransfer());

        assertThat(html)
                .contains("<time datetime=\"2026-06-01T11:00:00Z\" data-fmt=\"h:mm a\">12:00 PM</time>")
                .contains("<time datetime=\"2026-06-01T11:45:00Z\" data-fmt=\"h:mm a\">12:45 PM</time>");
    }

    /**
     * How the hop is made is what Ted acts on, so a recorded mode is the title and the route drops
     * under the times (Ted, 2026-10-10).
     */
    @Test
    void groundTransferWithAModeTitlesTheCardWithItAndPutsTheRouteUnderTheTimes() {
        String html = renderWithEntry(groundTransfer("A16 hotel shuttle"));

        assertThat(html)
                .contains("<div class=\"entry-title\"><span>A16 hotel shuttle</span></div>")
                .contains("<div class=\"entry-detail\"><span>DEN</span>&nbsp;&rarr;&nbsp;"
                          + "<span>Marriott Lone Tree</span></div>")
                .doesNotContain("<div class=\"entry-title\"><span>DEN</span>");
        assertThat(html.indexOf("data-fmt=\"h:mm a\">12:45 PM</time>"))
                .as("the times come before the route line")
                .isLessThan(html.indexOf("<div class=\"entry-detail\"><span>DEN</span>"));
    }

    /** A transfer with no mode reads exactly as it did before the field existed. */
    @Test
    void groundTransferWithNoModeKeepsTheRouteAsItsTitleAndCarriesNoExtraLine() {
        String html = renderWithEntry(groundTransfer());

        assertThat(html)
                .contains("<div class=\"entry-title\"><span>DEN</span>&nbsp;&rarr;&nbsp;"
                          + "<span>Marriott Lone Tree</span></div>")
                .doesNotContain("<div class=\"entry-detail\"><span>DEN</span>")
                .doesNotContain("<div class=\"entry-detail\"></div>");
    }

    // --- Ground transfer: an end no longer valid (mockup StaleGroundTransfer M3, M7) ---

    private static final String OUTDATED_KEY = "problem=outdated%7C11111111-2222-3333-4444-555555555555%7C";

    @Test
    void theOwnerSeesTheSentenceAndChangeTransferOnAStripInTheCard() {
        String html = renderWithOutdatedEnds(true, hotelCancelled());

        assertThat(html)
                .contains("<span>Marriott Lone Tree was canceled. <span class=\"strip-actions\">"
                          + "<a href=\"/ground-transfers/11111111-2222-3333-4444-555555555555/change?"
                          + OUTDATED_KEY + "DESTINATION&amp;from=itinerary&amp;day=2026-06-01\">"
                          + "Change transfer &rarr;</a></span></span></div>");
        assertThat(html.indexOf("<div class=\"outdated-strip\">"))
                .as("the strip is inside the ride's card, after its times")
                .isGreaterThan(html.indexOf("data-fmt=\"h:mm a\">12:45 PM</time>"));
    }

    /** Family sees the same sentence and no control at all: they can never change Ted's ride. */
    @Test
    void familySeesTheSentenceAloneWithNoLinks() {
        String html = renderWithOutdatedEnds(false, hotelCancelled());

        assertThat(html)
                .contains("<span>Marriott Lone Tree was canceled.</span></div>")
                .doesNotContain("<span class=\"strip-actions\">")
                .doesNotContain("/ground-transfers/");
    }

    @Test
    void aSameDayMoveAddsStillFineAfterChangeTransfer() {
        String html = renderWithOutdatedEnds(true, flightMovedTheSameDay());

        assertThat(html)
                .contains("<span>Flight UA 100 now arrives 8:00 AM instead of 11:30 AM. <span class=\"strip-actions\">"
                          + "<a href=\"/ground-transfers/11111111-2222-3333-4444-555555555555/change?"
                          + OUTDATED_KEY + "ORIGIN&amp;from=itinerary&amp;day=2026-06-01\">Change transfer &rarr;</a>"
                          + "<a href=\"/ground-transfers/11111111-2222-3333-4444-555555555555/still-fine?end=origin&amp;"
                          + OUTDATED_KEY + "ORIGIN&amp;from=itinerary&amp;day=2026-06-01\">✓ Still fine &rarr;</a>"
                          + "</span></span></div>");
    }

    @Test
    void bothEndsOutdatedAreTwoStripsOriginFirst() {
        String html = renderWithOutdatedEnds(true, hotelCancelled(), flightMovedTheSameDay());

        assertThat(html.indexOf("Flight UA 100 now arrives"))
                .as("the origin's strip first, whatever order they arrive in")
                .isPositive()
                .isLessThan(html.indexOf("Marriott Lone Tree was canceled."));
    }

    @Test
    void aRideWithNothingOutdatedHasNoStrip() {
        OutdatedTransferEndpoint anotherRide = new OutdatedTransferEndpoint(
                GroundTransferId.of(UUID.fromString("99999999-2222-3333-4444-555555555555")),
                "DEN → Marriott Lone Tree", hotelCancelled().departsAt(), hotelCancelled().arrivesAt(),
                TransferSide.DESTINATION, EndpointSource.Kind.HOTEL, "Marriott Lone Tree",
                new OutdatedTransferEndpoint.EndpointGone(OutdatedTransferEndpoint.EndpointGone.How.CANCELLED));

        assertThat(renderWithOutdatedEnds(true, anotherRide))
                .as("an end belongs on its own ride's card only")
                .doesNotContain("<div class=\"outdated-strip\">");
    }

    /** M7, 4a: after Still fine the green line stands on the ride's card, where its strip was. */
    @Test
    void theKeptLineAfterStillFineIsOnTheKeptRidesCard() {
        String kept = "Kept DEN → Marriott Lone Tree, Mon, Jun 1, 12:00 PM, with Flight UA 100 arriving 8:00 AM.";

        String html = ItineraryRenderer.render(threeDays(List.of(groundTransfer()), List.of(), List.of()),
                MAY_31, JUN_2, JUN_1, Optional.empty(), true, ZoneDisplay.entryOnly(),
                Optional.of(new ItineraryRenderer.KeptRide(TRANSFER_ID, kept)));

        assertThat(html)
                .contains("<div class=\"kept-note\">" + kept + "</div></div>");
    }

    @Test
    void theKeptLineIsNotDrawnOnAnotherRide() {
        String html = ItineraryRenderer.render(threeDays(List.of(groundTransfer()), List.of(), List.of()),
                MAY_31, JUN_2, JUN_1, Optional.empty(), true, ZoneDisplay.entryOnly(),
                Optional.of(new ItineraryRenderer.KeptRide(
                        GroundTransferId.of(UUID.fromString("99999999-2222-3333-4444-555555555555")), "Kept a ride")));

        assertThat(html)
                .doesNotContain("<div class=\"kept-note\">");
    }

    // --- Helpers ---

    private static String renderWithOutdatedEnds(boolean isOwner, OutdatedTransferEndpoint... outdatedEnds) {
        return render(List.of(new ItineraryDay(JUN_1, List.of(groundTransfer()), Optional.empty(), Optional.empty(),
                                      false, List.of(outdatedEnds)),
                              new ItineraryDay(JUN_2, List.of()),
                              new ItineraryDay(JUN_3, List.of())),
                MAY_31, JUN_2, JUN_1, isOwner);
    }

    private static OutdatedTransferEndpoint hotelCancelled() {
        return new OutdatedTransferEndpoint(TRANSFER_ID, "DEN → Marriott Lone Tree",
                zoned(JUN_1.atTime(12, 0), LONDON), zoned(JUN_1.atTime(12, 45), LONDON),
                TransferSide.DESTINATION, EndpointSource.Kind.HOTEL, "Marriott Lone Tree",
                new OutdatedTransferEndpoint.EndpointGone(OutdatedTransferEndpoint.EndpointGone.How.CANCELLED));
    }

    private static OutdatedTransferEndpoint flightMovedTheSameDay() {
        return new OutdatedTransferEndpoint(TRANSFER_ID, "DEN → Marriott Lone Tree",
                zoned(JUN_1.atTime(12, 0), LONDON), zoned(JUN_1.atTime(12, 45), LONDON),
                TransferSide.ORIGIN, EndpointSource.Kind.FLIGHT_ARRIVAL, "UA 100",
                new OutdatedTransferEndpoint.EndpointTimeMoved(zoned(JUN_1.atTime(11, 30), LONDON),
                        zoned(JUN_1.atTime(8, 0), LONDON), EndpointMove.MOVED_THE_SAME_DAY));
    }

    private static String renderEmpty() {
        return render(threeDays(List.of(), List.of(), List.of()), MAY_31, JUN_2, JUN_1, false);
    }

    private static String renderStayingDay() {
        return render(
                List.of(new ItineraryDay(JUN_1, List.of(), Optional.of(ongoingStay()), Optional.empty(), false),
                        new ItineraryDay(JUN_2, List.of(gathering("Some Meetup", false, ""))),
                        new ItineraryDay(JUN_3, List.of(gathering("Some Meetup", false, "")))),
                MAY_31, JUN_2, JUN_1, false);
    }

    private static String renderHomeDay() {
        return render(
                List.of(new ItineraryDay(JUN_1, List.of(), Optional.empty(), Optional.empty(), true),
                        new ItineraryDay(JUN_2, List.of(gathering("Some Meetup", false, ""))),
                        new ItineraryDay(JUN_3, List.of(gathering("Some Meetup", false, "")))),
                MAY_31, JUN_2, JUN_1, false);
    }

    private static String renderNightWithoutABed(boolean isOwner) {
        return render(
                List.of(new ItineraryDay(JUN_1, List.of(), Optional.empty(),
                                Optional.of(missingHotel()), false),
                        new ItineraryDay(JUN_2, List.of(gathering("Some Meetup", false, ""))),
                        new ItineraryDay(JUN_3, List.of(gathering("Some Meetup", false, "")))),
                MAY_31, JUN_2, JUN_1, isOwner);
    }

    private static ScheduleProblem.MissingHotel missingHotel() {
        return new ScheduleProblem.MissingHotel("Denver", "", JUN_1, LocalDate.of(2026, 6, 5), "ExploreDDD");
    }

    private static OngoingStay ongoingStay() {
        return new OngoingStay("Grand Hotel Frankfurt", "Frankfurt", "DE");
    }

    private static String renderWithEntry(ItineraryEntry entry) {
        return render(threeDays(List.of(entry), List.of(), List.of()), MAY_31, JUN_2, JUN_1, false);
    }

    private static List<ItineraryDay> threeDays(List<ItineraryEntry> day1,
                                                List<ItineraryEntry> day2,
                                                List<ItineraryEntry> day3) {
        return List.of(
                new ItineraryDay(JUN_1, day1),
                new ItineraryDay(JUN_2, day2),
                new ItineraryDay(JUN_3, day3));
    }

    private static FlightItineraryEntry flight(FlightDayRole role) {
        // A genuinely cross-zone flight: each endpoint's time is that airport's wall-clock.
        return new FlightItineraryEntry(FlightId.random(), role, "British Airways", "BA100",
                "SFO", zoned(JUN_1.atTime(9, 0), SAN_FRANCISCO),
                "LHR", zoned(JUN_1.atTime(17, 15), LONDON));
    }

    private static TrainItineraryEntry train(TrainDayRole role, String serviceId,
                                             String departureMapsUrl, String arrivalMapsUrl) {
        return new TrainItineraryEntry(TrainTripId.random(), role, serviceId,
                "London Euston", "London", departureMapsUrl,
                zoned(JUN_1.atTime(9, 0), LONDON),
                "Manchester Piccadilly", "Manchester", arrivalMapsUrl,
                zoned(JUN_1.atTime(11, 15), LONDON));
    }

    private static HotelItineraryEntry hotel(HotelDayRole dayRole, String region) {
        Address address = new Address("Kaiserstrasse 1", "Frankfurt", region, "60311", "DE", null);
        LocalDateTime anchorTime = dayRole == HotelDayRole.CHECK_IN
                ? JUN_1.atTime(15, 0) : JUN_1.atTime(11, 0);
        return new HotelItineraryEntry(HotelBookingId.random(), "Grand Hotel Frankfurt", address,
                BookingIntent.FINAL, dayRole, zoned(anchorTime, FRANKFURT),
                "https://maps.example.com/hotel");
    }

    private static ConferenceItineraryEntry conference(int dayNumber, int totalDays) {
        return conference(dayNumber, totalDays, "");
    }

    private static final ConferenceId CONFERENCE_ID =
            ConferenceId.of(UUID.fromString("22222222-3333-4444-5555-666666666666"));

    /** A committed conference Ted merely attends — the state that wears no chip at all. */
    private static ConferenceItineraryEntry conference(int dayNumber, int totalDays, String infoUrl) {
        return conference(dayNumber, totalDays, infoUrl, false, AttendanceCommitment.GOING);
    }

    private static ConferenceItineraryEntry conference(int dayNumber, int totalDays, String infoUrl,
                                                       boolean speaking,
                                                       AttendanceCommitment commitment) {
        Address venue = new Address("747 Howard St", "San Francisco", "CA", "94103", "US", null);
        return new ConferenceItineraryEntry(CONFERENCE_ID, "JitterConf 2026", "Moscone Center", venue,
                dayNumber, totalDays, JUN_1.atTime(9, 0), infoUrl, speaking, commitment);
    }

    private static GatheringItineraryEntry gathering(String title, boolean speaking, String infoUrl) {
        return new GatheringItineraryEntry(GatheringId.random(), title, "Skills Matter", "London", "GB",
                speaking, infoUrl,
                zoned(JUN_1.atTime(LocalTime.of(18, 0)), LONDON),
                zoned(JUN_1.atTime(LocalTime.of(21, 0)), LONDON));
    }

    private static final PrivateEventId PRIVATE_EVENT_ID =
            PrivateEventId.of(UUID.fromString("66666666-7777-8888-9999-aaaaaaaaaaaa"));

    private static PrivateEventItineraryEntry privateEvent(String title, String venueName) {
        return new PrivateEventItineraryEntry(PRIVATE_EVENT_ID, title, venueName, "London", "GB",
                zoned(JUN_1.atTime(LocalTime.of(19, 0)), LONDON),
                zoned(JUN_1.atTime(LocalTime.of(22, 0)), LONDON));
    }

    private static final GroundTransferId TRANSFER_ID =
            GroundTransferId.of(UUID.fromString("11111111-2222-3333-4444-555555555555"));

    private static GroundTransferItineraryEntry groundTransfer() {
        return groundTransfer("");
    }

    private static GroundTransferItineraryEntry groundTransfer(String mode) {
        return new GroundTransferItineraryEntry(TRANSFER_ID, "DEN", "Marriott Lone Tree",
                zoned(JUN_1.atTime(LocalTime.of(12, 0)), LONDON),
                zoned(JUN_1.atTime(LocalTime.of(12, 45)), LONDON),
                mode);
    }

    private static ZonedTimestamp zoned(LocalDateTime local, ZoneId zone) {
        return ZonedTimestamp.fromLocal(local, zone);
    }
}
