package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.AirportCode;
import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.ConferenceFormat;
import dev.ted.jittertravel.domain.ConferenceId;
import dev.ted.jittertravel.domain.ConferencePlanned;
import dev.ted.jittertravel.domain.Event;
import dev.ted.jittertravel.domain.FlightBooked;
import dev.ted.jittertravel.domain.FlightId;
import dev.ted.jittertravel.domain.HotelBooked;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.PlaceAddedToHomeArea;
import dev.ted.jittertravel.domain.PlaceRemovedFromHomeArea;
import dev.ted.jittertravel.domain.StaticAirportCityResolver;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import dev.ted.jittertravel.infrastructure.StoredEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The only guard on {@code ScheduleGapProjector}'s {@link PlaceAddedToHomeArea} and
 * {@link PlaceRemovedFromHomeArea} branches: both carry a bare place name and no {@link Address},
 * so {@code LocatedEventsReachScheduleProblemsTest} never sees them. Delete either branch and
 * nothing else in the tree fails.
 * <p>
 * The scenario is the one the feature was built for ({@code docs/HomeAreaPlan.md}): JavaOne in
 * Redwood Shores, within an easy drive of home, between a flight landing at SFO on Mar 1 and one
 * leaving on Apr 1. These are the plan's probes, now run against the real events rather than a
 * stand-in.
 * <p>
 * <strong>Three read models are built from the home area</strong>, and each is covered: the
 * missing-travel walk, the missing-hotel sweep and the away band (with {@code atHomeOn}, its other
 * half). The away band is the one with the widest audience — it renders on the anonymous
 * {@code /calendar} — so a change in what it stripes is the change strangers see (plan D5).
 */
class HomeAreaPropagationTest {

    private static final ZoneId PACIFIC = ZoneId.of("America/Los_Angeles");
    private static final List<String> CONFIGURED = List.of("San Francisco", "San Jose", "Oakland");

    private static final LocalDate LANDS = LocalDate.of(2027, 3, 1);
    private static final LocalDate JAVAONE_START = LocalDate.of(2027, 3, 23);
    private static final LocalDate JAVAONE_END = LocalDate.of(2027, 3, 25);
    private static final LocalDate LEAVES = LocalDate.of(2027, 4, 1);

    private static final Address ORACLE_EXEC_CENTER =
            new Address("", "Redwood Shores", "CA", "", "US", "Redwood Shores");

    private final AtomicLong sequence = new AtomicLong();

    /**
     * Probe A: the state of the world before the fix, and the reason for it. Pinned so that if the
     * detector ever stops raising these, the cases below stop proving anything. Nine nights of
     * missing hotel for a local conference, because the walk keeps Ted in Redwood Shores until the
     * next flight.
     */
    @Test
    void aConferenceInTheNextTownDemandsTwoJourneysAndNineNightsOfHotel() {
        ScheduleGapProjector projector = projectorWith(landing(), javaOne(), leaving());

        assertThat(projector.problems())
                .filteredOn(ScheduleProblem.MissingTravel.class::isInstance)
                .as("out to Redwood Shores, and back to San Francisco for the flight")
                .extracting(problem -> route((ScheduleProblem.MissingTravel) problem))
                .containsExactly("San Francisco -> Redwood Shores", "Redwood Shores -> San Francisco");
        assertThat(projector.problems())
                .filteredOn(ScheduleProblem.MissingHotel.class::isInstance)
                .as("every night from the conference to the next flight")
                .containsExactly(new ScheduleProblem.MissingHotel(
                        "Redwood Shores", "US", JAVAONE_START, LEAVES, "JavaOne 2027"));
        assertThat(projector.awayDays())
                .as("banded from the conference to the flight out")
                .contains(JAVAONE_START, LEAVES);
    }

    /**
     * What the confirmation page lists before the tap (mockup C2): the hotel run and both
     * journeys — and, the claim that makes it honest, exactly the problems adding the place really
     * clears.
     */
    @Test
    void theProblemsAnAddWouldClearAreTheOnesItDoesClear() {
        ScheduleGapProjector before = projectorWith(landing(), javaOne(), leaving());
        ScheduleGapProjector after = projectorWith(landing(), javaOne(), leaving(), added("Redwood Shores"));

        List<ScheduleProblem> predicted = before.clearedByAddingToHomeArea("Redwood Shores", Instant.EPOCH);

        assertThat(predicted)
                .as("the hotel run and the journeys out and back")
                .hasSize(3);
        assertThat(after.problems())
                .as("everything predicted is gone, and nothing else changed")
                .isEqualTo(before.problems().stream().filter(problem -> !predicted.contains(problem)).toList());
    }

    /**
     * Q10, the shape mockups/HomeAreaAfterAdd.html found: dev2next in Denver with no flight home,
     * then JavaOne three weeks later. Adding Redwood Shores used to turn "Denver → San Francisco,
     * needed by Mar 4" into "Denver → Redwood Shores", Mar 4 → Mar 23. Now the Denver gap is the
     * same before and after, and the prediction on the add page is exactly what changes.
     */
    @Test
    void addingTheNextTripsPlaceLeavesTheTripHomeBeforeItAlone() {
        Event[] schedule = {flightToDenver(), dev2next(), javaOne(), leaving()};
        ScheduleGapProjector before = projectorWith(schedule);
        ScheduleGapProjector after = projectorWith(append(schedule, added("Redwood Shores")));

        List<ScheduleProblem> predicted = before.clearedByAddingToHomeArea("Redwood Shores", Instant.EPOCH);

        assertThat(after.problems())
                .filteredOn(ScheduleProblem.MissingTravel.class::isInstance)
                .extracting(problem -> route((ScheduleProblem.MissingTravel) problem))
                .as("the trip home from Denver, unchanged")
                .containsExactly("Denver -> San Francisco");
        assertThat(after.problems())
                .as("everything predicted is gone, and nothing else changed")
                .isEqualTo(before.problems().stream().filter(problem -> !predicted.contains(problem)).toList());
    }

    @Test
    void anAddWouldClearNothingForAPlaceTheProblemsDoNotName() {
        ScheduleGapProjector projector = projectorWith(landing(), javaOne(), leaving());

        assertThat(projector.clearedByAddingToHomeArea("San Leandro", Instant.EPOCH))
                .isEmpty();
    }

    @Test
    void thePredictionIgnoresCaseAndSpaces() {
        ScheduleGapProjector projector = projectorWith(landing(), javaOne(), leaving());

        assertThat(projector.clearedByAddingToHomeArea(" redwood shores ", Instant.EPOCH))
                .hasSize(3);
    }

    @Test
    void thePredictionLeavesOutProblemsAlreadyPast() {
        ScheduleGapProjector projector = projectorWith(landing(), javaOne(), leaving());

        assertThat(projector.clearedByAddingToHomeArea("Redwood Shores", Instant.parse("2027-06-01T00:00:00Z")))
                .as("nothing past can be fixed, so nothing past is listed")
                .isEmpty();
    }

    /** What /home-area lists: the added places in the order they were added, as they were spelt. */
    @Test
    void theAddedPlacesAreListedInTheOrderTheyWereAdded() {
        ScheduleGapProjector projector = projectorWith(
                added("Redwood Shores"), added("San Leandro"), added("Sunnyvale"), removed("san leandro"));

        assertThat(projector.addedHomePlaces())
                .containsExactly("Redwood Shores", "Sunnyvale");
        assertThat(projector.configuredHomeCities())
                .as("listed separately, as configured")
                .containsExactly("San Francisco", "San Jose", "Oakland");
    }

    @Test
    void addingAPlaceTwiceListsItOnce() {
        ScheduleGapProjector projector = projectorWith(added("Redwood Shores"), added("redwood shores"));

        assertThat(projector.addedHomePlaces())
                .hasSize(1);
    }

    /** Probe C. */
    @Test
    void addingThePlaceToTheHomeAreaClearsEveryProblemAndTheAwayBand() {
        ScheduleGapProjector projector =
                projectorWith(landing(), javaOne(), leaving(), added("Redwood Shores"));

        assertThat(projector.problems())
                .as("he sleeps at home and drives: no journey, no bed")
                .isEmpty();
        assertThat(projector.awayDays())
                .as("home every night, so no stripe on the public calendar")
                .isEmpty();
        assertThat(projector.atHomeOn(JAVAONE_START.plusDays(1)))
                .as("the schedule positively places him at home during the conference")
                .isTrue();
    }

    /**
     * Probe D, and the reason the fact is about a place: Ted's "if I want to stay at a hotel nearby,
     * I just book it". The booking raises nothing, and its nights band as away, because a hotel bed
     * is not home (Q2) — the stay's four nights plus checkout day.
     */
    @Test
    void aHotelBookedThereAfterwardsRaisesNothingAndBandsItsNights() {
        ScheduleGapProjector projector = projectorWith(landing(), javaOne(), leaving(),
                added("Redwood Shores"),
                hotel(ORACLE_EXEC_CENTER, LocalDate.of(2027, 3, 22), LocalDate.of(2027, 3, 26)));

        assertThat(projector.problems())
                .as("a hotel inside the home area is not a journey out and back")
                .isEmpty();
        assertThat(projector.awayDays())
                .as("the stay's nights, Mar 22-25, and checkout day")
                .containsExactlyInAnyOrder(
                        LocalDate.of(2027, 3, 22), LocalDate.of(2027, 3, 23), LocalDate.of(2027, 3, 24),
                        LocalDate.of(2027, 3, 25), LocalDate.of(2027, 3, 26));
    }

    /**
     * Q2 applies to the configured cities too, and that is a change to the public calendar: before
     * the home area, a hotel in San Francisco banded nothing.
     */
    @Test
    void aHotelInAConfiguredHomeCityBandsAsAway() {
        Address sanFrancisco = new Address("1 Market St", "San Francisco", "CA", "94105", "US", "San Francisco");
        ScheduleGapProjector projector = projectorWith(
                hotel(sanFrancisco, LocalDate.of(2027, 5, 10), LocalDate.of(2027, 5, 12)));

        assertThat(projector.awayDays())
                .as("two nights in a hotel bed, plus checkout day")
                .containsExactlyInAnyOrder(
                        LocalDate.of(2027, 5, 10), LocalDate.of(2027, 5, 11), LocalDate.of(2027, 5, 12));
    }

    @Test
    void removingThePlaceBringsTheProblemsBack() {
        ScheduleGapProjector before = projectorWith(landing(), javaOne(), leaving());

        ScheduleGapProjector afterUndo = projectorWith(landing(), javaOne(), leaving(),
                added("Redwood Shores"), removed("Redwood Shores"));

        assertThat(afterUndo.problems())
                .as("the misclick undone: exactly the problems there were before")
                .isNotEmpty()
                .isEqualTo(before.problems());
        assertThat(afterUndo.awayDays())
                .as("and the same stripes")
                .isEqualTo(before.awayDays());
    }

    @Test
    void aRemovalFindsTheAdditionWhateverItsCaseAndWhitespace() {
        ScheduleGapProjector before = projectorWith(landing(), javaOne(), leaving());

        ScheduleGapProjector afterUndo = projectorWith(landing(), javaOne(), leaving(),
                added("Redwood Shores"), removed(" redwood SHORES "));

        assertThat(afterUndo.problems())
                .as("one place, however it was typed")
                .isEqualTo(before.problems());
    }

    @Test
    void addingThePlaceAgainAfterRemovingItClearsTheProblemsAgain() {
        ScheduleGapProjector projector = projectorWith(landing(), javaOne(), leaving(),
                added("Redwood Shores"), removed("Redwood Shores"), added("Redwood Shores"));

        assertThat(projector.problems())
                .as("the last word is in force")
                .isEmpty();
    }

    @Test
    void addingSomeOtherPlaceLeavesTheseProblemsAlone() {
        // Proves the branch reads the event's place rather than merely noticing the event.
        ScheduleGapProjector before = projectorWith(landing(), javaOne(), leaving());

        ScheduleGapProjector projector =
                projectorWith(landing(), javaOne(), leaving(), added("San Leandro"));

        assertThat(projector.problems())
                .as("San Leandro being home says nothing about Redwood Shores")
                .isEqualTo(before.problems());
    }

    @Test
    void removingAPlaceNeverAddedChangesNothing() {
        ScheduleGapProjector before = projectorWith(landing(), javaOne(), leaving());

        ScheduleGapProjector projector =
                projectorWith(landing(), javaOne(), leaving(), removed("Redwood Shores"));

        assertThat(projector.problems())
                .as("a removal alone is a no-op")
                .isEqualTo(before.problems());
    }

    private ScheduleGapProjector projectorWith(Event... events) {
        ScheduleGapProjector projector = new ScheduleGapProjector(
                new StaticAirportCityResolver(), new HomeCities(CONFIGURED));
        projector.handle(Stream.of(events).map(this::stored));
        return projector;
    }

    private static String route(ScheduleProblem.MissingTravel gap) {
        return gap.fromCity() + " -> " + gap.toCity();
    }

    private static FlightBooked landing() {
        return new FlightBooked(FlightId.random(), "United Airlines", "UA1",
                AirportCode.of("ORD"), at(LANDS, 9, 0), AirportCode.of("SFO"), at(LANDS, 12, 0));
    }

    private static FlightBooked flightToDenver() {
        return new FlightBooked(FlightId.random(), "United Airlines", "UA100",
                AirportCode.of("SFO"), at(LANDS, 8, 0), AirportCode.of("DEN"), at(LANDS, 11, 0));
    }

    private static ConferencePlanned dev2next() {
        ZoneId denver = ZoneId.of("America/Denver");
        return new ConferencePlanned(ConferenceId.random(), "dev2next",
                ZonedTimestamp.fromLocal(LocalDateTime.of(2027, 3, 2, 9, 0), denver),
                ZonedTimestamp.fromLocal(LocalDateTime.of(2027, 3, 4, 17, 0), denver),
                "Gaylord Rockies", new Address("", "Denver", "CO", "", "US", "Denver"),
                ConferenceFormat.ACCEPTANCE_REQUIRED, "");
    }

    private static Event[] append(Event[] events, Event last) {
        Event[] longer = Arrays.copyOf(events, events.length + 1);
        longer[events.length] = last;
        return longer;
    }

    private static FlightBooked leaving() {
        return new FlightBooked(FlightId.random(), "United Airlines", "UA2",
                AirportCode.of("SFO"), at(LEAVES, 9, 0), AirportCode.of("ORD"), at(LEAVES, 15, 0));
    }

    private static ConferencePlanned javaOne() {
        return new ConferencePlanned(ConferenceId.random(), "JavaOne 2027",
                at(JAVAONE_START, 9, 0), at(JAVAONE_END, 17, 0),
                "Oracle Exec Center", ORACLE_EXEC_CENTER, ConferenceFormat.ACCEPTANCE_REQUIRED, "");
    }

    private static HotelBooked hotel(Address address, LocalDate checkIn, LocalDate checkOut) {
        return new HotelBooked(HotelBookingId.random(), "Nearby Hotel", address,
                at(checkIn, 15, 0), at(checkOut, 11, 0), BookingIntent.FINAL, "", null);
    }

    private static PlaceAddedToHomeArea added(String place) {
        return new PlaceAddedToHomeArea(place, Instant.parse("2026-11-27T18:30:00Z"));
    }

    private static PlaceRemovedFromHomeArea removed(String place) {
        return new PlaceRemovedFromHomeArea(place, Instant.parse("2026-11-28T09:15:00Z"));
    }

    private static ZonedTimestamp at(LocalDate date, int hour, int minute) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(date, LocalTime.of(hour, minute)), PACIFIC);
    }

    private StoredEvent stored(Event event) {
        return new StoredEvent(sequence.incrementAndGet(), event.getClass(), UUID.randomUUID(),
                Instant.parse("2026-01-01T00:00:00Z"), event, UUID.randomUUID());
    }
}
