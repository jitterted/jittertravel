package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.ReferencingTransfer;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import dev.ted.jittertravel.web.TransfersLeftBehind.Thing;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The cancel pages' line (mockup M2, M6), word for word, including the wording for every direction
 * agreed with Ted on 2026-11-30 (D2i): "goes to", "leaves from", "go to or from", and "meets" for a
 * flight or train.
 */
class TransfersLeftBehindTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    private static final ReferencingTransfer TO_THE_HOTEL = ride("Palace tour → Motel One Berlin-Alexanderplatz",
            20, 16, 0, TransferSide.DESTINATION);
    private static final ReferencingTransfer FROM_THE_HOTEL = ride("Motel One Berlin-Alexanderplatz → Berlin Hbf",
            23, 10, 30, TransferSide.ORIGIN);

    /** The mockup's own example, exactly. */
    @Test
    void oneRideToAHotelReadsAsTheMockupDrawsIt() {
        TransfersLeftBehind line = TransfersLeftBehind.of(List.of(TO_THE_HOTEL), Thing.HOTEL);

        assertThat(line.title())
                .isEqualTo("1 ground transfer goes to this hotel");
        assertThat(line.rides())
                .containsExactly("Palace tour → Motel One Berlin-Alexanderplatz, Fri, Nov 20, 4:00 PM");
        assertThat(line.closing())
                .isEqualTo("It stays planned. Schedule Problems will list it until you change or cancel it.");
    }

    @Test
    void aRideLeavingTheHotelLeavesFromIt() {
        assertThat(TransfersLeftBehind.of(List.of(FROM_THE_HOTEL), Thing.HOTEL).title())
                .isEqualTo("1 ground transfer leaves from this hotel");
    }

    @Test
    void ridesBothWaysGoToOrFromItAndArePlural() {
        TransfersLeftBehind line = TransfersLeftBehind.of(List.of(TO_THE_HOTEL, FROM_THE_HOTEL), Thing.HOTEL);

        assertThat(line.title())
                .isEqualTo("2 ground transfers go to or from this hotel");
        assertThat(line.closing())
                .isEqualTo("They stay planned. Schedule Problems will list them until you change or cancel them.");
    }

    @Test
    void severalRidesAllOneWayArePluralInThatDirection() {
        assertThat(TransfersLeftBehind.of(List.of(TO_THE_HOTEL, TO_THE_HOTEL), Thing.CONFERENCE).title())
                .isEqualTo("2 ground transfers go to this conference");
        assertThat(TransfersLeftBehind.of(List.of(FROM_THE_HOTEL, FROM_THE_HOTEL), Thing.PRIVATE_EVENT).title())
                .isEqualTo("2 ground transfers leave from this event");
    }

    /** A ride goes to the airport, not to the flight, so a leg is met whichever way the ride goes. */
    @Test
    void aFlightOrTrainIsMet() {
        assertThat(TransfersLeftBehind.of(List.of(TO_THE_HOTEL), Thing.FLIGHT).title())
                .isEqualTo("1 ground transfer meets this flight");
        assertThat(TransfersLeftBehind.of(List.of(TO_THE_HOTEL, FROM_THE_HOTEL), Thing.FLIGHTS).title())
                .isEqualTo("2 ground transfers meet these flights");
        assertThat(TransfersLeftBehind.of(List.of(FROM_THE_HOTEL), Thing.TRAIN).title())
                .isEqualTo("1 ground transfer meets this train");
    }

    /** M6: on Change Gathering nothing is cancelled; the line says what a venue change would do. */
    @Test
    void theVenueLineSaysWhatAVenueChangeWouldDo() {
        TransfersLeftBehind line = TransfersLeftBehind.of(List.of(TO_THE_HOTEL), Thing.VENUE);

        assertThat(line.title())
                .isEqualTo("1 ground transfer goes to this venue");
        assertThat(line.closing())
                .isEqualTo("If the venue changes, Schedule Problems will list it until you change or cancel it.");
        assertThat(TransfersLeftBehind.of(List.of(TO_THE_HOTEL, FROM_THE_HOTEL), Thing.VENUE).closing())
                .isEqualTo("If the venue changes, Schedule Problems will list them until you change or cancel them.");
    }

    /** A change page names what would get the rides listed, since the change might not. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            HOTEL_DATES      | 1 ground transfer goes to this hotel   | If the new dates no longer match, Schedule Problems will list it until you change or cancel it.
            FLIGHT_TIMES     | 1 ground transfer meets this flight    | If the new times no longer match, Schedule Problems will list it until you change or cancel it.
            TRAIN_TIMES      | 1 ground transfer meets this train     | If the new times no longer match, Schedule Problems will list it until you change or cancel it.
            REBOOKED_FLIGHTS | 1 ground transfer meets these flights  | If the rebooking replaces the flight it meets, Schedule Problems will list it until you change or cancel it.
            CONFERENCE_DATES | 1 ground transfer goes to this conference | If the new dates no longer match, Schedule Problems will list it until you change or cancel it.
            TALK_REJECTED_OR_WITHDRAWN | 1 ground transfer goes to this conference | If the talk was rejected or withdrawn, Schedule Problems will list it until you change or cancel it.
            """)
    void aChangePageSaysWhatWouldListOneRide(Thing thing, String title, String closing) {
        TransfersLeftBehind line = TransfersLeftBehind.of(List.of(TO_THE_HOTEL), thing);

        assertThat(line.title()).isEqualTo(title);
        assertThat(line.closing()).isEqualTo(closing);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            HOTEL_DATES      | If the new dates no longer match, Schedule Problems will list them until you change or cancel them.
            FLIGHT_TIMES     | If the new times no longer match, Schedule Problems will list them until you change or cancel them.
            TRAIN_TIMES      | If the new times no longer match, Schedule Problems will list them until you change or cancel them.
            REBOOKED_FLIGHTS | If the rebooking replaces a flight they meet, Schedule Problems will list them until you change or cancel them.
            CONFERENCE_DATES | If the new dates no longer match, Schedule Problems will list them until you change or cancel them.
            TALK_REJECTED_OR_WITHDRAWN | If the talk was rejected or withdrawn, Schedule Problems will list them until you change or cancel them.
            """)
    void aChangePageSaysWhatWouldListSeveralRides(Thing thing, String closing) {
        assertThat(TransfersLeftBehind.of(List.of(TO_THE_HOTEL, FROM_THE_HOTEL), thing).closing())
                .isEqualTo(closing);
    }

    @Test
    void noRidesMeansNoLine() {
        assertThat(TransfersLeftBehind.of(List.of(), Thing.HOTEL))
                .as("null, so the page's th:if draws nothing")
                .isNull();
    }

    /**
     * One ride to the thing, for the cancel pages' {@code @WebMvcTest}s; its line renders as
     * {@code <li>Palace tour → Motel One Berlin-Alexanderplatz, Fri, Nov 20, 4:00 PM</li>}.
     */
    static List<ReferencingTransfer> oneRideTo() {
        return List.of(TO_THE_HOTEL);
    }

    static final String ONE_RIDE_LINE = "<li>Palace tour → Motel One Berlin-Alexanderplatz, Fri, Nov 20, 4:00 PM</li>";

    static String title(String text) {
        return "<div class=\"transfers-left-behind-title\">" + text + "</div>";
    }

    static final String NO_LINE = "class=\"transfers-left-behind\"";

    /**
     * For the pages' {@code @WebMvcTest}s: the line is on the page and comes before {@code marker}
     * (the reason field, or the form), so it is read before the action and not after it.
     */
    static void assertLineIsAbove(String body, String marker) {
        assertThat(body.indexOf(NO_LINE))
                .as("the transfers-left-behind line is on the page, above " + marker)
                .isNotNegative()
                .isLessThan(body.indexOf(marker));
    }

    static final String REASON_FIELD = "name=\"reason\"";

    private static ReferencingTransfer ride(String route, int day, int hour, int minute, TransferSide side) {
        return new ReferencingTransfer(GroundTransferId.random(), route,
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 11, day, hour, minute), BERLIN), Set.of(side));
    }
}
