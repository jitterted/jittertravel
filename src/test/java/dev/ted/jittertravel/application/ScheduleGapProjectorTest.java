package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.*;
import dev.ted.jittertravel.infrastructure.StoredEvent;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class ScheduleGapProjectorTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/London");
    // Three-letter codes usable with AirportCode + identity resolver (code == city name)
    private static final String LON = "LON";
    private static final String AMS = "AMS";
    private static final String BRU = "BRU";
    private static final String PRG = "PRG";

    // Fixed dates for deterministic tests
    private static final LocalDate SEP_15 = LocalDate.of(2026, 9, 15);
    private static final LocalDate SEP_16 = LocalDate.of(2026, 9, 16);
    private static final LocalDate SEP_17 = LocalDate.of(2026, 9, 17);
    private static final LocalDate SEP_18 = LocalDate.of(2026, 9, 18);

    // Cross-zone cases: October, so the northern-hemisphere fixtures are still on summer time
    // (CEST/BST/PDT/CDT) and the offset arithmetic in those tests reads as written.
    private static final LocalDate OCT_3 = LocalDate.of(2026, 10, 3);
    private static final LocalDate OCT_4 = LocalDate.of(2026, 10, 4);
    private static final LocalDate OCT_5 = LocalDate.of(2026, 10, 5);
    private static final LocalDate OCT_7 = LocalDate.of(2026, 10, 7);
    private static final LocalDate OCT_8 = LocalDate.of(2026, 10, 8);

    /**
     * Identity resolver: the airport code is used directly as the city name. Spelled out rather
     * than a lambda because the interface also answers the reverse, city → sole airport — which
     * this projector never asks, and which no stub should pretend to know.
     */
    private static final AirportCityResolver IDENTITY = new AirportCityResolver() {
        @Override
        public String cityFor(String airportCode) {
            return airportCode;
        }

        @Override
        public Optional<Address> addressFor(String airportCode) {
            return Optional.empty();
        }

        @Override
        public Optional<String> soleAirportFor(String city) {
            return Optional.empty();
        }
    };

    // -------------------------------------------------------------------------
    // Missing travel
    // -------------------------------------------------------------------------

    @Nested
    class MissingTravelDetection {

        @Test
        void noProblemsWithNoTravelEvents() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);

            assertThat(projector.problems()).isEmpty();
        }

        @Test
        void noMissingTravelWithOnlyOneLeg() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(stored(flight(LON, SEP_15.atTime(9, 0), AMS, SEP_15.atTime(11, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .isEmpty();
        }

        @Test
        void noMissingTravelWhenConsecutiveLegsAreConnected() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(flight(LON, SEP_15.atTime(7, 0), AMS, SEP_15.atTime(9, 0))),
                    stored(train("AMS", SEP_16.atTime(10, 0), "BRU", SEP_16.atTime(12, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .isEmpty();
        }

        @Test
        void missingTravelReportedWhenLegsArriveAndDepartFromDifferentCities() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            LocalDateTime flightArrival = SEP_15.atTime(11, 0);
            LocalDateTime nextDeparture = SEP_18.atTime(9, 0);
            projector.handle(Stream.of(
                    stored(flight(LON, SEP_15.atTime(7, 0), AMS, flightArrival)),
                    stored(flight(BRU, nextDeparture, PRG, SEP_18.atTime(11, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .containsExactly(new ScheduleProblem.MissingTravel("AMS", "", zt(flightArrival), "BRU", "", zt(nextDeparture), ScheduleProblem.HomeEnd.NONE));
        }

        @Test
        void multipleMissingTravelGapsAllReported() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(flight(LON, SEP_15.atTime(7, 0), AMS, SEP_15.atTime(9, 0))),
                    stored(flight(BRU, SEP_16.atTime(10, 0), PRG, SEP_16.atTime(12, 0))),
                    stored(flight(LON, SEP_17.atTime(14, 0), AMS, SEP_17.atTime(16, 0)))));

            List<ScheduleProblem.MissingTravel> gaps = projector.problems().stream()
                    .filter(p -> p instanceof ScheduleProblem.MissingTravel)
                    .map(p -> (ScheduleProblem.MissingTravel) p)
                    .toList();
            assertThat(gaps).hasSize(2);
            assertThat(gaps).extracting(ScheduleProblem.MissingTravel::fromCity)
                    .containsExactly("AMS", "PRG");
            assertThat(gaps).extracting(ScheduleProblem.MissingTravel::toCity)
                    .containsExactly("BRU", "LON");
        }

        @Test
        void flightChangedReplacesOriginalLegForGapDetection() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            FlightId id = FlightId.random();
            // Originally LON→AMS (gap before next LON leg), changed to LON→LON (no gap)
            FlightBooked original = new FlightBooked(id, "Air", "A1",
                    AirportCode.of(LON), zt(SEP_15.atTime(7, 0)),
                    AirportCode.of(AMS), zt(SEP_15.atTime(9, 0)));
            FlightChanged changed = new FlightChanged(id, "Air", "A1",
                    AirportCode.of(LON), zt(SEP_15.atTime(7, 0)),
                    AirportCode.of(LON), zt(SEP_15.atTime(9, 0)), null);
            FlightBooked next = new FlightBooked(FlightId.random(), "Air", "A2",
                    AirportCode.of(LON), zt(SEP_16.atTime(10, 0)),
                    AirportCode.of(AMS), zt(SEP_16.atTime(12, 0)));

            projector.handle(Stream.of(stored(original), stored(changed), stored(next)));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .isEmpty();
        }

        @Test
        void readModelRefreshesAfterEachHandledBatchNotJustTheFirst() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            FlightId secondLeg = FlightId.random();

            // Batch 1: LON→AMS then BRU→PRG leaves an AMS→BRU gap.
            projector.handle(Stream.of(
                    stored(flight(LON, SEP_15.atTime(7, 0), AMS, SEP_15.atTime(9, 0))),
                    stored(new FlightBooked(secondLeg, "Air", "A2",
                            AirportCode.of(BRU), zt(SEP_16.atTime(10, 0)),
                            AirportCode.of(PRG), zt(SEP_16.atTime(12, 0))))));
            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .as("the gap is in the read model after the first batch")
                    .hasSize(1);

            // Batch 2: change the second leg to depart from AMS — the gap is gone. If problems were
            // computed only on the first batch (or re-derived lazily on read), this later event
            // would not refresh the read model.
            projector.handle(Stream.of(
                    stored(new FlightChanged(secondLeg, "Air", "A2",
                            AirportCode.of(AMS), zt(SEP_16.atTime(10, 0)),
                            AirportCode.of(PRG), zt(SEP_16.atTime(12, 0)), null))));
            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .as("handling the change refreshed the read model, clearing the gap")
                    .isEmpty();
        }

        @Test
        void airportCodesResolvedToCityNamesForConnectivityCheck() {
            // LHR → "London" via StaticAirportCityResolver; train departs from "London"
            ScheduleGapProjector projector = new ScheduleGapProjector(new StaticAirportCityResolver());
            projector.handle(Stream.of(
                    stored(new FlightBooked(FlightId.random(), "BA", "BA100",
                            AirportCode.of("SFO"), zt(SEP_15.atTime(10, 0)),
                            AirportCode.of("LHR"), zt(SEP_16.atTime(6, 0)))),
                    stored(train("London", SEP_17.atTime(9, 0), "Amsterdam", SEP_17.atTime(13, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .isEmpty();
        }

        @Test
        void unknownAirportCodeUsedDirectlyAsCityName() {
            // "ZZZ" is not in the static map — resolver returns "ZZZ" as-is
            ScheduleGapProjector projector = new ScheduleGapProjector(new StaticAirportCityResolver());
            projector.handle(Stream.of(
                    stored(new FlightBooked(FlightId.random(), "Air", "X1",
                            AirportCode.of("SFO"), zt(SEP_15.atTime(10, 0)),
                            AirportCode.of("ZZZ"), zt(SEP_15.atTime(14, 0)))),
                    stored(new FlightBooked(FlightId.random(), "Air", "X2",
                            AirportCode.of("ZZZ"), zt(SEP_16.atTime(9, 0)),
                            AirportCode.of("AMS"), zt(SEP_16.atTime(11, 0))))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .isEmpty();
        }

        @Test
        void bothAirportsForSameCityTreatedAsConnected() {
            // JFK and LGA both map to "New York" — consecutive legs still connected
            ScheduleGapProjector projector = new ScheduleGapProjector(new StaticAirportCityResolver());
            projector.handle(Stream.of(
                    stored(new FlightBooked(FlightId.random(), "AA", "AA1",
                            AirportCode.of("SFO"), zt(SEP_15.atTime(8, 0)),
                            AirportCode.of("JFK"), zt(SEP_15.atTime(16, 0)))),
                    stored(new FlightBooked(FlightId.random(), "AA", "AA2",
                            AirportCode.of("LGA"), zt(SEP_17.atTime(9, 0)),
                            AirportCode.of("LHR"), zt(SEP_18.atTime(6, 0))))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .isEmpty();
        }
    }

    // -------------------------------------------------------------------------
    // Missing hotel
    // -------------------------------------------------------------------------

    @Nested
    class MissingHotelDetection {

        @Test
        void noMissingHotelWhenHotelCoversArrivalNight() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(flight(LON, SEP_15.atTime(7, 0), AMS, SEP_15.atTime(9, 0))),
                    stored(hotel("AMS", SEP_15, SEP_18))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .isEmpty();
        }

        @Test
        void noMissingHotelWhenArrivalCityHasNoOnwardTravel() {
            // Final destination (home city) with no booked departure — no overnight stay needed
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(flight(AMS, SEP_15.atTime(7, 0), LON, SEP_15.atTime(9, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .isEmpty();
        }

        @Test
        void missingHotelReportedWhenNoHotelBookedInArrivalCity() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(flight(LON, SEP_15.atTime(7, 0), AMS, SEP_15.atTime(9, 0))),
                    stored(flight(AMS, SEP_16.atTime(10, 0), BRU, SEP_16.atTime(11, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .containsExactly(new ScheduleProblem.MissingHotel("AMS", "", SEP_15, SEP_16, ""));
        }

        @Test
        void noMissingHotelWhenHotelCheckedInBeforeFlightArrival() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(flight(LON, SEP_15.atTime(7, 0), AMS, SEP_15.atTime(9, 0))),
                    stored(hotel("AMS", SEP_14, SEP_18))));  // checked in the day before

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .isEmpty();
        }

        @Test
        void aStayInAnotherCityPutsHimThereAndOpensTravelGapsRatherThanLeavingABedMissing() {
            // A hotel is a presence fact: booking Brussels says he is in Brussels, so those nights
            // are covered and what is actually missing is the travel at each end. The old detector
            // read stays as coverage only, so the same events read as "no bed in Amsterdam" while
            // silently accepting that he teleports there and back.
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(flight(LON, SEP_15.atTime(7, 0), AMS, SEP_15.atTime(9, 0))),
                    stored(flight(AMS, SEP_18.atTime(10, 0), LON, SEP_18.atTime(12, 0))),
                    stored(hotel("BRU", SEP_15, SEP_18))));  // hotel in Brussels, not Amsterdam

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .isEmpty();
            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .extracting(p -> ((ScheduleProblem.MissingTravel) p).fromCity(),
                                p -> ((ScheduleProblem.MissingTravel) p).toCity())
                    .containsExactly(tuple(AMS, "BRU"), tuple("BRU", AMS));
        }

        @Test
        void multiNightStayWithNoHotelConsolidatedIntoSingleEntry() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            // Arrive AMS Sep 15, leave Sep 18 → need nights Sep 15, 16, 17 → one entry
            projector.handle(Stream.of(
                    stored(flight(LON, SEP_15.atTime(7, 0), AMS, SEP_15.atTime(9, 0))),
                    stored(flight(AMS, SEP_18.atTime(10, 0), BRU, SEP_18.atTime(11, 0))),
                    stored(hotel("BRU", SEP_18, SEP_20))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .containsExactly(new ScheduleProblem.MissingHotel("AMS", "", SEP_15, SEP_18, ""));
        }

        @Test
        void onlyUncoveredNightsReportedWhenHotelCoversPartially() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            // Hotel covers Sep 16-18 (nights 16, 17) — Sep 15 uncovered, one-night gap
            projector.handle(Stream.of(
                    stored(flight(LON, SEP_15.atTime(7, 0), AMS, SEP_15.atTime(9, 0))),
                    stored(flight(AMS, SEP_18.atTime(10, 0), BRU, SEP_18.atTime(11, 0))),
                    stored(hotel("AMS", SEP_16, SEP_18)),
                    stored(hotel("BRU", SEP_18, SEP_20))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .containsExactly(new ScheduleProblem.MissingHotel("AMS", "", SEP_15, SEP_16, ""));
        }

        @Test
        void noHotelNeededForSameDayArrivalAndDeparture() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            // Arrive AMS 10 AM, depart AMS 4 PM same day — no hotel needed for AMS
            // Hotel in BRU covers the overnight destination
            projector.handle(Stream.of(
                    stored(flight(LON, SEP_15.atTime(8, 0), AMS, SEP_15.atTime(10, 0))),
                    stored(flight(AMS, SEP_15.atTime(16, 0), BRU, SEP_15.atTime(17, 0))),
                    stored(hotel("BRU", SEP_15, SEP_17))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .isEmpty();
        }

        @Test
        void conferenceDatesWithoutHotelConsolidatedWithConferenceName() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(conference("Amsterdam", SEP_15, SEP_17))));

            // Conference Sep 15–17 → nights Sep 15, 16 → one consolidated entry with conference name
            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .containsExactly(new ScheduleProblem.MissingHotel("Amsterdam", "XX", SEP_15, SEP_17, "Conf"));
        }

        @Test
        void conferenceDatesWithHotelGenerateNoMissingHotel() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(conference("Amsterdam", SEP_15, SEP_17)),
                    stored(hotel("Amsterdam", SEP_15, SEP_17))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .isEmpty();
        }

        @Test
        void overlappingLegAndConferenceNightsConsolidatedIntoOneEntry() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            // Flight arrives AMS Sep 15 (leg covers Sep 15 night)
            // Conference AMS Sep 15–17 (covers Sep 15, 16 nights)
            // Deduplicated → nights Sep 15, 16 → one consolidated entry with conference name
            projector.handle(Stream.of(
                    stored(flight(LON, SEP_15.atTime(7, 0), AMS, SEP_15.atTime(9, 0))),
                    stored(conference("AMS", SEP_15, SEP_17))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .containsExactly(new ScheduleProblem.MissingHotel("AMS", "XX", SEP_15, SEP_17, "Conf"));
        }

        @Test
        void decliningAConferenceClearsItsMissingHotelProblem() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            ConferenceId conferenceId = ConferenceId.random();
            projector.handle(Stream.of(stored(conferenceWithId(conferenceId, "Marrakesh", SEP_15, SEP_17))));
            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .as("a conference away from home with no hotel raises a missing-hotel problem")
                    .isNotEmpty();

            projector.handle(Stream.of(stored(new ConferenceAttendanceDeclined(
                    conferenceId, "Schedule clash", Instant.parse("2026-08-16T18:30:00Z")))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .as("declining the conference clears its schedule problems, like a cancellation")
                    .isEmpty();
        }

        @Test
        void anOrganizerCancellationClearsItsMissingHotelProblem() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            ConferenceId conferenceId = ConferenceId.random();
            projector.handle(Stream.of(stored(conferenceWithId(conferenceId, "Marrakesh", SEP_15, SEP_17))));

            projector.handle(Stream.of(stored(new ConferenceCancelled(conferenceId, "Venue lost"))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .as("a conference the organizers called off books no rooms")
                    .isEmpty();
        }

        @Test
        void aRejectionClearsThemWhereAcceptanceWasTheWayIn() {
            // The drop is DERIVED — no event says NOT_GOING — so this projector only sees it by
            // folding the same rules the calendars fold. Before this was fixed, a PLoP-style
            // rejection took the conference off both calendars and left it here, asking for a
            // hotel for a trip Ted is no longer taking.
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            ConferenceId conferenceId = ConferenceId.random();
            projector.handle(Stream.of(stored(conferenceWithId(
                    conferenceId, "Allerton", SEP_15, SEP_17, ConferenceFormat.ACCEPTANCE_REQUIRED))));
            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .as("before the rejection it is an ordinary trip with no bed booked")
                    .isNotEmpty();

            projector.handle(Stream.of(
                    stored(new TalkSubmitted(conferenceId, Instant.parse("2026-08-01T10:00:00Z"))),
                    stored(new TalkRejected(conferenceId, Instant.parse("2026-08-16T18:30:00Z")))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .as("acceptance was the way in, so the rejection ends the trip — "
                        + "the report gets quieter, not louder")
                    .isEmpty();
        }

        @Test
        void aRejectionLeavesTheProblemsWhereTedCanStillGoAnyway() {
            // The other side of the same fold, and the reason it must be a fold and not "any
            // TalkRejected removes it": at a call-for-papers conference a rejection decides
            // nothing about attending, so the trip — and its missing bed — is still real.
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            ConferenceId conferenceId = ConferenceId.random();
            projector.handle(Stream.of(
                    stored(conferenceWithId(conferenceId, "Marrakesh", SEP_15, SEP_17,
                                            ConferenceFormat.CALL_FOR_PAPERS)),
                    stored(new TalkSubmitted(conferenceId, Instant.parse("2026-08-01T10:00:00Z"))),
                    stored(new TalkRejected(conferenceId, Instant.parse("2026-08-16T18:30:00Z")))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .as("rejected but undecided is still a trip he may take")
                    .isNotEmpty();
        }

        @Test
        void aConferenceTedHasNotCommittedToStillOccupiesTheSchedule() {
            // Pinned deliberately (Ted, 2026-08-23). A conference with no confirmation is
            // WATCHING — the "Maybe" chip on the calendar — and it goes on raising problems.
            // Filtering those out would also empty the away band, which shares this timeline and
            // is commitment-blind by decision: "if it is on the schedule, it counts as away…
            // a future reader should not fix the two into agreement"
            // (docs/archived/CalendarAwayBandPlan.md, decision 5).
            // A home is configured so the away band has an opinion at all: with none, it yields
            // no days by design, and the second assertion below would pass for the wrong reason.
            ScheduleGapProjector projector =
                    new ScheduleGapProjector(IDENTITY, new HomeCities(List.of(LON)));

            projector.handle(Stream.of(stored(conference("Marrakesh", SEP_15, SEP_17))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .as("only a DROPPED conference leaves the schedule; a merely watched one stays")
                    .isNotEmpty();
            assertThat(projector.awayDays())
                    .as("and the away band it shares a timeline with still stripes those days")
                    .contains(SEP_15, SEP_16);
        }
    }

    // -------------------------------------------------------------------------
    // Conference-city overlap: travel city nights must not overlap conference city nights
    // -------------------------------------------------------------------------

    @Nested
    class ConferenceCityOverlapDetection {

        @Test
        void conferenceNightsRunOnPastItsLastDayUntilSomethingMovesHim() {
            // Arrive LON Sep 15, conference in Steventon Sep 15-17, depart LON Sep 18.
            // The night of the 17th is in Steventon, not London: the conference ending does not
            // carry him back, only a booked leg would, and the first one is the 18th. The old
            // detector assumed a return, and reported a London bed he had no way to reach.
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(flight(AMS, SEP_15.atTime(7, 0), LON, SEP_15.atTime(9, 0))),
                    stored(flight(LON, SEP_18.atTime(10, 0), AMS, SEP_18.atTime(12, 0))),
                    stored(hotel("AMS", SEP_18, SEP_19)),
                    stored(conference("Steventon", SEP_15, SEP_17))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .containsExactly(new ScheduleProblem.MissingHotel("Steventon", "XX", SEP_15, SEP_18, "Conf"));
        }

        @Test
        void conferenceCoversAllArrivalCityNightsLeavingNoArrivalCityProblem() {
            // Arrive LON Sep 15, conference in Steventon Sep 15-17, depart LON Sep 17
            // → LON has no uncovered nights; only Steventon Sep 15-16 is uncovered
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(flight(AMS, SEP_15.atTime(7, 0), LON, SEP_15.atTime(9, 0))),
                    stored(flight(LON, SEP_17.atTime(10, 0), AMS, SEP_17.atTime(12, 0))),
                    stored(hotel("AMS", SEP_17, SEP_19)),
                    stored(conference("Steventon", SEP_15, SEP_17))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .containsExactly(new ScheduleProblem.MissingHotel("Steventon", "XX", SEP_15, SEP_17, "Conf"));
        }

        @Test
        void hotelInConferenceCityOnPreConferenceNightDoesNotRequireHotelInArrivalCity() {
            // Arrive LON Sep 15; hotel in Steventon Sep 15-19; conference in Steventon Sep 16-19.
            // Sep 15 is pre-conference but in the conference city — traveler is in Steventon.
            // London Sep 15 should not be flagged; Steventon nights Sep 16-18 covered by hotel.
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(train("BRU", SEP_15.atTime(10, 0), LON, SEP_15.atTime(12, 0))),
                    stored(hotel("Steventon", SEP_15, SEP_19)),
                    stored(conference("Steventon", SEP_16, SEP_19)),
                    stored(flight(LON, SEP_19.atTime(14, 0), AMS, SEP_19.atTime(16, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .isEmpty();
        }

        @Test
        void nightsSplitWhereTheCityChangesAndOnlyWhereTheCityChanges() {
            // Arrive LON Sep 15, conference in Steventon Sep 16-18, depart LON Sep 19.
            // Two runs, not three: London for the night before the conference, then Steventon from
            // the 16th right through the night of the 18th. Splitting the Steventon run at the
            // conference's last day would split a booking he would make in one go.
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(flight(AMS, SEP_15.atTime(7, 0), LON, SEP_15.atTime(9, 0))),
                    stored(flight(LON, SEP_19.atTime(10, 0), AMS, SEP_19.atTime(12, 0))),
                    stored(hotel("AMS", SEP_19, SEP_21)),
                    stored(conference("Steventon", SEP_16, SEP_18))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .containsExactly(
                            new ScheduleProblem.MissingHotel(LON, "", SEP_15, SEP_16, ""),
                            new ScheduleProblem.MissingHotel("Steventon", "XX", SEP_16, SEP_19, "Conf"));
        }
    }

    // -------------------------------------------------------------------------
    // Gathering scheduling conflicts
    // -------------------------------------------------------------------------

    @Nested
    class GatheringConflictDetection {

        @Test
        void noConflictWhenOnlyOneGathering() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(stored(gathering("LJC", SEP_15, LocalTime.of(18, 0), LocalTime.of(21, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.SchedulingConflict)
                    .isEmpty();
        }

        @Test
        void noConflictWhenGatheringsAreOnDifferentDates() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(gathering("LJC", SEP_15, LocalTime.of(18, 0), LocalTime.of(21, 0))),
                    stored(gathering("MJUG", SEP_16, LocalTime.of(18, 30), LocalTime.of(21, 30)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.SchedulingConflict)
                    .isEmpty();
        }

        @Test
        void noConflictWhenGatheringsOnSameDayDoNotOverlap() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(gathering("LJC", SEP_15, LocalTime.of(18, 0), LocalTime.of(20, 0))),
                    stored(gathering("MJUG", SEP_15, LocalTime.of(20, 0), LocalTime.of(22, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.SchedulingConflict)
                    .isEmpty();
        }

        @Test
        void conflictReportedWhenGatheringsOnSameDayOverlap() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            LocalTime start1 = LocalTime.of(18, 0);
            LocalTime end1 = LocalTime.of(21, 0);
            LocalTime start2 = LocalTime.of(19, 30);
            LocalTime end2 = LocalTime.of(22, 0);
            projector.handle(Stream.of(
                    stored(gathering("LJC", SEP_15, start1, end1)),
                    stored(gathering("MJUG", SEP_15, start2, end2))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.SchedulingConflict)
                    .hasSize(1);
            ScheduleProblem.SchedulingConflict conflict = projector.problems().stream()
                    .filter(p -> p instanceof ScheduleProblem.SchedulingConflict)
                    .map(p -> (ScheduleProblem.SchedulingConflict) p)
                    .findFirst().orElseThrow();
            assertThat(conflict.first().startsAt().localDateTime().toLocalDate())
                    .isEqualTo(SEP_15);
            assertThat(conflict.second().startsAt().localDateTime().toLocalDate())
                    .isEqualTo(SEP_15);
        }

        @Test
        void conflictReportedWhenOneGatheringContainsAnother() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(gathering("Long event", SEP_15, LocalTime.of(17, 0), LocalTime.of(23, 0))),
                    stored(gathering("Short event", SEP_15, LocalTime.of(19, 0), LocalTime.of(21, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.SchedulingConflict)
                    .hasSize(1);
        }

        @Test
        void changingAGatheringToANonOverlappingSlotClearsTheConflict() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            GatheringId movedId = GatheringId.random();
            projector.handle(Stream.of(
                    stored(gathering("LJC", SEP_15, LocalTime.of(18, 0), LocalTime.of(21, 0))),
                    stored(gatheringWithId(movedId, "London", "MJUG", SEP_15,
                            LocalTime.of(19, 30), LocalTime.of(22, 0)))));
            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.SchedulingConflict)
                    .as("the two gatherings overlap before the change")
                    .hasSize(1);

            projector.handle(Stream.of(stored(new GatheringChanged(movedId, "MJUG", "Venue",
                    new Address("1 Street", "London", "", "", "", null),
                    zt(SEP_16.atTime(19, 30)), zt(SEP_16.atTime(22, 0)), false, ""))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.SchedulingConflict)
                    .as("moving one gathering to another day resolves the overlap")
                    .isEmpty();
        }
    }

    // -------------------------------------------------------------------------
    // Cross-zone conflicts — detection compares instants, never wall-clock
    // -------------------------------------------------------------------------

    /**
     * The whole point of comparing instants: wall-clock numbers from two zones denote different
     * moments, so reading them as if they were comparable produces both false positives and — worse
     * — silent false negatives. Every fixture here is deliberately in a zone other than the
     * UTC-pinned test JVM's, and the arithmetic is spelled out so a regression is diagnosable.
     */
    @Nested
    class CrossZoneConflictDetection {

        @Test
        void noConflictWhenLocalTimesOverlapButTheActualMomentsDoNot() {
            // Amsterdam 19:00–20:30 CEST (UTC+2) is 17:00–18:30Z;
            // London    19:30–21:00 BST  (UTC+1) is 18:30–20:00Z — they meet, never overlap.
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(gatheringAt("Amsterdam", "Europe/Amsterdam", "DUJUG",
                            SEP_15.atTime(19, 0), SEP_15.atTime(20, 30))),
                    stored(gatheringAt("London", "Europe/London", "LJC",
                            SEP_15.atTime(19, 30), SEP_15.atTime(21, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.SchedulingConflict)
                    .as("the wall-clock ranges overlap on paper, but you could attend both")
                    .isEmpty();
        }

        @Test
        void conflictReportedWhenMomentsOverlapDespiteDifferentLocalDates() {
            // San Francisco Oct 3 18:00–21:00 PDT (UTC-7) is Oct 4 01:00–04:00Z;
            // Tokyo         Oct 4 09:00–12:00 JST (UTC+9) is Oct 4 00:00–03:00Z — two hours apart.
            // The old same-date precondition compared Oct 3 with Oct 4 and never even looked.
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(gatheringAt("San Francisco", "America/Los_Angeles", "SFJUG",
                            OCT_3.atTime(18, 0), OCT_3.atTime(21, 0))),
                    stored(gatheringAt("Tokyo", "Asia/Tokyo", "JJUG",
                            OCT_4.atTime(9, 0), OCT_4.atTime(12, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.SchedulingConflict)
                    .as("these genuinely overlap in real time and cannot both be attended")
                    .hasSize(1);
        }

        @Test
        void eachConflictingGatheringCarriesItsOwnLocalDateAndCity() {
            // Reporting a single shared date puts one gathering's times under the other's date:
            // the Tokyo morning would read as happening on Oct 3, a day it never touched.
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(gatheringAt("San Francisco", "America/Los_Angeles", "SFJUG",
                            OCT_3.atTime(18, 0), OCT_3.atTime(21, 0))),
                    stored(gatheringAt("Tokyo", "Asia/Tokyo", "JJUG",
                            OCT_4.atTime(9, 0), OCT_4.atTime(12, 0)))));

            ScheduleProblem.SchedulingConflict conflict = projector.problems().stream()
                    .filter(p -> p instanceof ScheduleProblem.SchedulingConflict)
                    .map(p -> (ScheduleProblem.SchedulingConflict) p)
                    .findFirst().orElseThrow();

            ScheduleProblem.ConflictingGathering sanFrancisco =
                    conflict.first().name().equals("SFJUG") ? conflict.first() : conflict.second();
            ScheduleProblem.ConflictingGathering tokyo =
                    conflict.first().name().equals("SFJUG") ? conflict.second() : conflict.first();

            assertThat(sanFrancisco.city())
                    .isEqualTo("San Francisco");
            assertThat(sanFrancisco.startsAt().localDateTime())
                    .isEqualTo(OCT_3.atTime(18, 0));
            assertThat(sanFrancisco.endsAt().localDateTime())
                    .isEqualTo(OCT_3.atTime(21, 0));
            assertThat(tokyo.city())
                    .isEqualTo("Tokyo");
            assertThat(tokyo.startsAt().localDateTime())
                    .isEqualTo(OCT_4.atTime(9, 0));
            assertThat(tokyo.endsAt().localDateTime())
                    .isEqualTo(OCT_4.atTime(12, 0));
        }

        @Test
        void differentCityConflictReportedWhenGatheringStartsBeforeAConferenceEndsInAnotherZone() {
            // Chicago conference ends Oct 7 17:00 CDT (UTC-5) = Oct 7 22:00Z;
            // Tokyo gathering starts Oct 8 06:00 JST (UTC+9) = Oct 7 21:00Z — one hour earlier.
            // By local date (Oct 8 vs a range ending Oct 7) this looked like no conflict at all.
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(conferenceAtZone("Chicago", "America/Chicago",
                            OCT_5.atTime(9, 0), OCT_7.atTime(17, 0))),
                    stored(gatheringAt("Tokyo", "Asia/Tokyo", "JJUG",
                            OCT_8.atTime(6, 0), OCT_8.atTime(9, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.DifferentCityConflict)
                    .extracting(p -> ((ScheduleProblem.DifferentCityConflict) p).gatheringName())
                    .as("you cannot be in Tokyo while the Chicago conference is still running")
                    .containsExactly("JJUG");
        }

        @Test
        void sameZoneOverlapStillConflicts() {
            // The common case, pinned so the instant rewrite cannot quietly break it.
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(gatheringAt("Tokyo", "Asia/Tokyo", "JJUG",
                            OCT_4.atTime(18, 0), OCT_4.atTime(21, 0))),
                    stored(gatheringAt("Tokyo", "Asia/Tokyo", "Tokyo Rubyist Meetup",
                            OCT_4.atTime(19, 30), OCT_4.atTime(22, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.SchedulingConflict)
                    .hasSize(1);
        }
    }

    // -------------------------------------------------------------------------
    // Ordering
    // -------------------------------------------------------------------------

    @Nested
    class ProblemOrdering {

        @Test
        void problemsOrderedByFirstDateAscendingNotByCityName() {
            // AMS (alphabetically first) has check-in Sep 16; BRU has check-in Sep 15.
            // Without date sort, city-alphabetical ordering produces [AMS Sep 16, BRU Sep 15] — wrong.
            // With date sort, output must be [BRU Sep 15, AMS Sep 16].
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(conference(AMS, SEP_16, SEP_18)),
                    stored(conference(BRU, SEP_15, SEP_16))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .extracting(p -> ((ScheduleProblem.MissingHotel) p).checkIn())
                    .containsExactly(SEP_15, SEP_16);
        }

        @Test
        void hotelProblemWithEarlierDateOrdersBeforeMissingTravel() {
            // Hotel problem check-in Sep 15, travel gap arrives Sep 16 — hotel should sort first.
            // Without date sort, MissingTravel is always emitted before MissingHotel — wrong here.
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            LocalDateTime gapArrival = SEP_16.atTime(9, 0);
            LocalDateTime nextDep = SEP_18.atTime(9, 0);
            // Flight departs from AMS (conference city) so no conference-departure gap is triggered;
            // the travel gap BRU→AMS is detected by the consecutive-leg check.
            projector.handle(Stream.of(
                    stored(conference(AMS, SEP_15, SEP_16)),                          // hotel Sep 15
                    stored(flight(AMS, SEP_16.atTime(7, 0), BRU, gapArrival)),        // arrives BRU Sep 16
                    stored(flight(AMS, nextDep, PRG, SEP_18.atTime(11, 0))),          // departs AMS (travel gap BRU→AMS)
                    stored(hotel("BRU", SEP_16, SEP_18)),
                    stored(hotel("PRG", SEP_18, SEP_20))));

            List<ScheduleProblem> problems = projector.problems();
            assertThat(problems).hasSize(2);
            assertThat(problems.get(0))
                    .isInstanceOf(ScheduleProblem.MissingHotel.class);
            assertThat(((ScheduleProblem.MissingHotel) problems.get(0)).checkIn()).isEqualTo(SEP_15);
            assertThat(problems.get(1)).isInstanceOf(ScheduleProblem.MissingTravel.class);
        }
    }

    // -------------------------------------------------------------------------
    // Missing travel to/from conference venue
    // -------------------------------------------------------------------------

    @Nested
    class MissingTravelToFromConference {

        @Test
        void missingTravelDetectedWhenLastLegBeforeConferenceIsInDifferentCity() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            LocalDateTime trainArrival = SEP_15.atTime(11, 57);
            projector.handle(Stream.of(
                    stored(train("BRU", SEP_15.atTime(10, 0), LON, trainArrival)),
                    stored(conference("Steventon", SEP_16, SEP_17))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .containsExactly(new ScheduleProblem.MissingTravel(
                            LON, "XX", zt(trainArrival), "Steventon", "XX", zt(SEP_16.atTime(9, 0)), ScheduleProblem.HomeEnd.NONE));
        }

        @Test
        void noMissingTravelToConferenceWhenLastLegArrivesInConferenceCity() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(train(LON, SEP_15.atTime(10, 0), "Steventon", SEP_15.atTime(13, 0))),
                    stored(conference("Steventon", SEP_16, SEP_17))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .isEmpty();
        }

        @Test
        void missingTravelDetectedWhenFirstLegAfterConferenceIsInDifferentCity() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            LocalDateTime flightDeparture = SEP_18.atTime(10, 0);
            projector.handle(Stream.of(
                    stored(conference("Steventon", SEP_16, SEP_17)),
                    stored(flight(LON, flightDeparture, AMS, SEP_18.atTime(12, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .containsExactly(new ScheduleProblem.MissingTravel(
                            "Steventon", "XX", zt(SEP_17.atTime(17, 0)), LON, "", zt(flightDeparture), ScheduleProblem.HomeEnd.NONE));
        }

        @Test
        void noMissingTravelFromConferenceWhenFirstLegDepartsFromConferenceCity() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(conference("Steventon", SEP_16, SEP_17)),
                    stored(train("Steventon", SEP_17.atTime(14, 0), LON, SEP_17.atTime(16, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .isEmpty();
        }

        @Test
        void noMissingTravelToConferenceWhenConnectingLegDepartsBeforeConferenceStartButArrivesAfter() {
            // Train departs LON 7:51 AM and arrives AMS 9:36 AM; conference in AMS starts 9:00 AM.
            // Arrival is after conference start, but transport was arranged — no missing travel.
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            LocalDateTime confStart = SEP_16.atTime(9, 0);
            projector.handle(Stream.of(
                    stored(train("BRU", SEP_15.atTime(10, 0), LON, SEP_15.atTime(11, 56))),
                    stored(train(LON, SEP_16.atTime(7, 51), AMS, SEP_16.atTime(9, 36))),
                    stored(conferenceAt(AMS, confStart, SEP_17.atTime(17, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .isEmpty();
        }

        @Test
        void noMissingTravelFromConferenceWhenLegDepartsConferenceCityBeforeConferenceEnds() {
            // Conference ends AMS 17:00; train from AMS departs 16:30 (before conference ends);
            // flight from LON departs next day. Transport from conference city was arranged.
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(conferenceAt(AMS, SEP_16.atTime(9, 0), SEP_17.atTime(17, 0))),
                    stored(train(AMS, SEP_17.atTime(16, 30), LON, SEP_17.atTime(19, 0))),
                    stored(flight(LON, SEP_18.atTime(10, 0), PRG, SEP_18.atTime(12, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .isEmpty();
        }

        @Test
        void noMissingTravelWhenConferenceHasNoSurroundingLegs() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(conference("Steventon", SEP_16, SEP_17))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .isEmpty();
        }

        @Test
        void bothGapsReportedWhenConferenceCityDiffersFromBothArrivalAndDepartureCities() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            LocalDateTime trainArrival = SEP_15.atTime(11, 57);
            LocalDateTime flightDeparture = SEP_18.atTime(10, 0);
            projector.handle(Stream.of(
                    stored(train("BRU", SEP_15.atTime(10, 0), LON, trainArrival)),
                    stored(conference("Steventon", SEP_16, SEP_17)),
                    stored(flight(LON, flightDeparture, AMS, SEP_18.atTime(12, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .containsExactlyInAnyOrder(
                            new ScheduleProblem.MissingTravel(LON, "XX", zt(trainArrival), "Steventon", "XX", zt(SEP_16.atTime(9, 0)), ScheduleProblem.HomeEnd.NONE),
                            new ScheduleProblem.MissingTravel("Steventon", "XX", zt(SEP_17.atTime(17, 0)), LON, "", zt(flightDeparture), ScheduleProblem.HomeEnd.NONE));
        }
    }

    // -------------------------------------------------------------------------
    // Deduplication of duplicate MissingTravel problems
    // -------------------------------------------------------------------------

    @Nested
    class MissingTravelDeduplication {

        @Test
        void sameGapDetectedByBothLegAndConferenceDetectionProducesOneProblem() {
            // Leg arrives LON; conference in AMS starts Sep 16; leg departs AMS Sep 18.
            // leg-to-leg detects: LON→AMS, arrives Sep 15, next leg Sep 18
            // conference detects: LON→AMS, arrives Sep 15, conference start Sep 16
            // → should produce exactly ONE problem with earliest nextDepartureAt
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            LocalDateTime arrival = SEP_15.atTime(19, 18);
            LocalDateTime confStart = SEP_16.atTime(9, 0);
            LocalDateTime legDep = SEP_18.atTime(11, 0);
            projector.handle(Stream.of(
                    stored(train("BRU", SEP_15.atTime(10, 0), LON, arrival)),
                    stored(conference(AMS, SEP_16, SEP_17)),
                    stored(flight(AMS, legDep, PRG, SEP_18.atTime(13, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .containsExactly(new ScheduleProblem.MissingTravel(
                            LON, "XX", zt(arrival), AMS, "XX", zt(confStart), ScheduleProblem.HomeEnd.NONE));
        }

        @Test
        void multipleConferenceEndsInSameCityWithSameNextDepartureProduceOneProblem() {
            // Two conferences end in LON at different times; both detect same Brussels departure.
            // conference-from detects: LON→AMS, arrives Sep 15 9:36, next leg Sep 18
            // conference-from detects: LON→AMS, arrives Sep 16 17:00, next leg Sep 18
            // → should produce exactly ONE problem with latest arrivedAt (Sep 16 17:00)
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            LocalDateTime end1 = SEP_15.atTime(9, 36);
            LocalDateTime end2 = SEP_16.atTime(17, 0);
            LocalDateTime nextDep = SEP_18.atTime(10, 56);
            projector.handle(Stream.of(
                    stored(conferenceAt(LON, SEP_14.atTime(10, 0), end1)),
                    stored(conferenceAt(LON, SEP_15.atTime(14, 0), end2)),
                    stored(flight(AMS, nextDep, PRG, SEP_18.atTime(13, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .containsExactly(new ScheduleProblem.MissingTravel(
                            LON, "XX", zt(end2), AMS, "", zt(nextDep), ScheduleProblem.HomeEnd.NONE));
        }
    }

    // -------------------------------------------------------------------------
    // Countries ride along for the fix links' prefill
    // -------------------------------------------------------------------------

    /**
     * The fixtures above all say {@code "XX"}, so they cannot tell one end's country from the
     * other's. These use a different country at every place involved, so a swapped end, or a
     * country taken from the wrong event, fails by name.
     */
    @Nested
    class CountriesRideAlong {

        @Test
        void aMissingJourneyCarriesTheCountryOfEachEndsOwnEvent() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(new TrainBooked(TrainTripId.random(),
                            new TrainStationAddress("Wien Hbf", "Wien", "AT", ""), zt(SEP_15.atTime(8, 0)),
                            new TrainStationAddress("Hamburg Hbf", "Hamburg", "DE", ""), zt(SEP_15.atTime(16, 0)),
                            "")),
                    stored(conferenceIn("Amsterdam", "NL", SEP_16, SEP_17))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .containsExactly(new ScheduleProblem.MissingTravel(
                            "Hamburg", "DE", zt(SEP_15.atTime(16, 0)),
                            "Amsterdam", "NL", zt(SEP_16.atTime(9, 0)), ScheduleProblem.HomeEnd.NONE));
        }

        @Test
        void aMissingHotelCarriesTheCountryOfWhatPlacedHimThere() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(stored(conferenceIn("Amsterdam", "NL", SEP_15, SEP_17))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .containsExactly(new ScheduleProblem.MissingHotel(
                            "Amsterdam", "NL", SEP_15, SEP_17, "Conf"));
        }

        /**
         * Across a trip break the gap splits at home, and home is configured as a city name alone —
         * so that end has no country, and the away ends keep their own.
         */
        @Test
        void theHomeEndOfASplitGapHasNoCountry() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY,
                    new HomeCities(List.of("San Francisco")));
            projector.handle(Stream.of(
                    stored(conferenceIn("Potsdam", "DE", SEP_15, SEP_17)),
                    stored(conferenceIn("Stockholm", "SE", SEP_15.plusDays(40), SEP_15.plusDays(42)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .extracting(p -> ((ScheduleProblem.MissingTravel) p).fromCity(),
                                p -> ((ScheduleProblem.MissingTravel) p).fromCountry(),
                                p -> ((ScheduleProblem.MissingTravel) p).toCity(),
                                p -> ((ScheduleProblem.MissingTravel) p).toCountry())
                    .containsExactly(tuple("Potsdam", "DE", "San Francisco", ""),
                                     tuple("San Francisco", "", "Stockholm", "SE"));
        }

        private static ConferencePlanned conferenceIn(String city, String country,
                                                      LocalDate start, LocalDate end) {
            return new ConferencePlanned(ConferenceId.random(), "Conf",
                    zt(start.atTime(9, 0)), zt(end.atTime(17, 0)), "Venue",
                    new Address("1 Street", city, "", "00000", country, null));
        }
    }

    // -------------------------------------------------------------------------
    // Integration
    // -------------------------------------------------------------------------

    @Nested
    class FullItinerary {

        @Test
        void completeItineraryGeneratesNoProblems() {
            // SFO → London (LHR), hotel 3 nights, train to Amsterdam, hotel 2 nights
            ScheduleGapProjector projector = new ScheduleGapProjector(new StaticAirportCityResolver());
            projector.handle(Stream.of(
                    stored(new FlightBooked(FlightId.random(), "BA", "BA286",
                            AirportCode.of("SFO"), zt(SEP_15.atTime(11, 0)),
                            AirportCode.of("LHR"), zt(SEP_16.atTime(7, 0)))),
                    stored(hotel("London", SEP_16, SEP_19)),
                    stored(train("London", SEP_19.atTime(9, 0), "Amsterdam", SEP_19.atTime(13, 0))),
                    stored(hotel("Amsterdam", SEP_19, SEP_21))));

            assertThat(projector.problems()).isEmpty();
        }

        @Test
        void missingTravelReportedWhenLegsArriveAndDepartFromDifferentCities() {
            ScheduleGapProjector projector = new ScheduleGapProjector(new StaticAirportCityResolver());
            // Flight lands in London; next leg departs Amsterdam — missing travel detected.
            // London has no booked departure so hotel need cannot be determined.
            projector.handle(Stream.of(
                    stored(new FlightBooked(FlightId.random(), "BA", "BA286",
                            AirportCode.of("SFO"), zt(SEP_15.atTime(11, 0)),
                            AirportCode.of("LHR"), zt(SEP_16.atTime(7, 0)))),
                    stored(new FlightBooked(FlightId.random(), "KL", "KL1000",
                            AirportCode.of("AMS"), zt(SEP_19.atTime(10, 0)),
                            AirportCode.of("SFO"), zt(SEP_19.atTime(13, 0))))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .hasSize(1)
                    .first()
                    .isEqualTo(new ScheduleProblem.MissingTravel(
                            "London", "GB", zt(SEP_16.atTime(7, 0)), "Amsterdam", "NL", zt(SEP_19.atTime(10, 0)), ScheduleProblem.HomeEnd.NONE));
        }
    }

    // -------------------------------------------------------------------------
    // Change Train propagation
    // -------------------------------------------------------------------------

    @Test
    void trainChangedRevaluatesTravelLegForSameTrip() {
        ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
        TrainBooked booked = train(AMS, SEP_15.atTime(13, 0), BRU, SEP_15.atTime(15, 0));

        // Flight LON->AMS connects with the train departing AMS: no missing travel.
        projector.handle(Stream.of(
                stored(flight(LON, SEP_15.atTime(9, 0), AMS, SEP_15.atTime(11, 0))),
                stored(booked)));
        assertThat(projector.problems())
                .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                .isEmpty();

        // Re-route the same trip to depart from PRG: now the flight arrives AMS with no onward leg.
        projector.handle(Stream.of(stored(
                trainChanged(booked.tripId(), PRG, SEP_15.atTime(13, 0), BRU, SEP_15.atTime(15, 0)))));

        assertThat(projector.problems())
                .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                .hasSize(1)
                .first()
                .isEqualTo(new ScheduleProblem.MissingTravel(
                        "AMS", "", zt(SEP_15.atTime(11, 0)), "PRG", "XX", zt(SEP_15.atTime(13, 0)), ScheduleProblem.HomeEnd.NONE));
    }

    // -------------------------------------------------------------------------
    // Change Hotel propagation
    // -------------------------------------------------------------------------

    @Test
    void hotelChangedRevaluatesStayCityForSameBooking() {
        ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
        HotelBookingId id = HotelBookingId.random();
        // Arrive AMS Sep 15, depart AMS Sep 18; hotel in AMS covers the stay → no missing hotel.
        projector.handle(Stream.of(
                stored(flight(LON, SEP_15.atTime(7, 0), AMS, SEP_15.atTime(9, 0))),
                stored(flight(AMS, SEP_18.atTime(10, 0), LON, SEP_18.atTime(12, 0))),
                stored(hotelWithId(id, AMS, SEP_15, SEP_18))));
        assertThat(projector.problems())
                .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                .isEmpty();

        // Move the same booking to Brussels: the stay now places him in Brussels, so the flights
        // at each end no longer connect to where he sleeps.
        projector.handle(Stream.of(stored(hotelChanged(id, BRU, SEP_15, SEP_18))));

        assertThat(projector.problems())
                .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                .extracting(p -> ((ScheduleProblem.MissingTravel) p).fromCity(),
                            p -> ((ScheduleProblem.MissingTravel) p).toCity())
                .containsExactly(tuple(AMS, BRU), tuple(BRU, AMS));
    }

    // -------------------------------------------------------------------------
    // Home cities: no hotel needed at home, and all home airports are one place
    // -------------------------------------------------------------------------

    @Nested
    class HomeCityHandling {

        private ScheduleGapProjector projectorWithBayAreaHome() {
            return new ScheduleGapProjector(new StaticAirportCityResolver(),
                    new HomeCities(List.of("San Francisco", "San Jose", "Oakland")));
        }

        @Test
        void noMissingHotelForNightsSpentAtHome() {
            ScheduleGapProjector projector = projectorWithBayAreaHome();
            // Home Sep 15–18 between an inbound flight and the next departure
            projector.handle(Stream.of(
                    stored(flight("AMS", SEP_15.atTime(9, 0), "SFO", SEP_15.atTime(13, 0))),
                    stored(flight("SFO", SEP_18.atTime(10, 0), "LHR", SEP_19.atTime(6, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .isEmpty();
        }

        @Test
        void missingHotelStillReportedForNightsAwayFromHome() {
            ScheduleGapProjector projector = projectorWithBayAreaHome();
            projector.handle(Stream.of(
                    stored(flight("SFO", SEP_14.atTime(9, 0), "AMS", SEP_15.atTime(9, 0))),
                    stored(flight("AMS", SEP_18.atTime(10, 0), "SFO", SEP_18.atTime(20, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .containsExactly(new ScheduleProblem.MissingHotel("Amsterdam", "NL", SEP_15, SEP_18, ""));
        }

        @Test
        void noMissingHotelForConferenceInHomeCity() {
            ScheduleGapProjector projector = projectorWithBayAreaHome();
            projector.handle(Stream.of(stored(conference("San Francisco", SEP_15, SEP_17))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .isEmpty();
        }

        @Test
        void missingHotelStillReportedForConferenceAwayFromHome() {
            ScheduleGapProjector projector = projectorWithBayAreaHome();
            projector.handle(Stream.of(stored(conference("Amsterdam", SEP_15, SEP_17))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .containsExactly(new ScheduleProblem.MissingHotel("Amsterdam", "XX", SEP_15, SEP_17, "Conf"));
        }

        @Test
        void noMissingTravelWhenArrivingAndDepartingDifferentHomeAirports() {
            ScheduleGapProjector projector = projectorWithBayAreaHome();
            // Land at SFO ("San Francisco"), later depart from SJC ("San Jose") — both home
            projector.handle(Stream.of(
                    stored(flight("LHR", SEP_15.atTime(9, 0), "SFO", SEP_15.atTime(13, 0))),
                    stored(flight("SJC", SEP_18.atTime(10, 0), "LAX", SEP_18.atTime(11, 30)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .isEmpty();
        }

        @Test
        void missingTravelStillReportedWhenDepartingFromNonHomeCity() {
            ScheduleGapProjector projector = projectorWithBayAreaHome();
            projector.handle(Stream.of(
                    stored(flight("LHR", SEP_15.atTime(9, 0), "SFO", SEP_15.atTime(13, 0))),
                    stored(flight("LAX", SEP_18.atTime(10, 0), "SEA", SEP_18.atTime(13, 0)))));

            // Both ends of the window are the LAX departure, not the SFO landing three days
            // earlier: the days at home are not part of the problem, so the gap is dated by the
            // day he has to be in Los Angeles. See ScheduleTimeline.gapLeaving.
            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .containsExactly(new ScheduleProblem.MissingTravel(
                            "San Francisco", "US", zt(SEP_18.atTime(10, 0)),
                            "Los Angeles", "US", zt(SEP_18.atTime(10, 0)), ScheduleProblem.HomeEnd.FROM));
        }

        @Test
        void missingTravelBetweenNonHomeCitiesUnaffectedByHomeCities() {
            ScheduleGapProjector projector = projectorWithBayAreaHome();
            projector.handle(Stream.of(
                    stored(flight("LHR", SEP_15.atTime(9, 0), "AMS", SEP_15.atTime(11, 0))),
                    stored(flight("BRU", SEP_18.atTime(10, 0), "CDG", SEP_18.atTime(11, 30)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingTravel)
                    .containsExactly(new ScheduleProblem.MissingTravel(
                            "Amsterdam", "NL", zt(SEP_15.atTime(11, 0)),
                            "Brussels", "BE", zt(SEP_18.atTime(10, 0)), ScheduleProblem.HomeEnd.NONE));
        }
    }

    // -------------------------------------------------------------------------
    // Away days (the calendar's away band)
    // -------------------------------------------------------------------------

    @Nested
    class AwayDaysReadModel {

        private ScheduleGapProjector projectorWithBayAreaHome() {
            return new ScheduleGapProjector(new StaticAirportCityResolver(),
                    new HomeCities(List.of("San Francisco", "San Jose", "Oakland")));
        }

        @Test
        void aBookedRoundTripBandsItsDepartureDayThroughItsReturnDay() {
            ScheduleGapProjector projector = projectorWithBayAreaHome();
            projector.handle(Stream.of(
                    stored(flight("SFO", SEP_15.atTime(9, 0), "AMS", SEP_15.atTime(23, 0))),
                    stored(hotel("Amsterdam", SEP_15, SEP_18)),
                    stored(flight("AMS", SEP_18.atTime(10, 0), "SFO", SEP_18.atTime(20, 0)))));

            assertThat(projector.awayDays())
                    .containsExactlyInAnyOrder(SEP_15, SEP_16, SEP_17, SEP_18);
        }

        @Test
        void aConferenceBandsItsDaysWithNoAttendanceDecisionRecorded() {
            // The band is commitment-blind: a conference Ted is only watching — no confirmation
            // event, so /conferences shows it as "Maybe" — bands exactly like a committed one.
            // If it is on the schedule, it counts as away.
            ScheduleGapProjector projector = projectorWithBayAreaHome();
            projector.handle(Stream.of(stored(conference("Amsterdam", SEP_15, SEP_17))));

            assertThat(projector.awayDays())
                    .contains(SEP_15, SEP_16);
        }

        @Test
        void noAwayDaysBeforeAnyEventsAreHandled() {
            assertThat(projectorWithBayAreaHome().awayDays()).isEmpty();
        }
    }

    // -------------------------------------------------------------------------
    // Nights without a bed (the itinerary's "In Denver / No hotel booked" row)
    // -------------------------------------------------------------------------

    @Nested
    class MissingHotelOnReadModel {

        // Ted's scenario, 2026-08-21: flown to a conference with no hotel booked at all. The days
        // he asked about — the 22nd, and the 26th and 27th after the conference ends — have no
        // entries of their own, so they are exactly the days the itinerary had nothing to say on.
        private ScheduleGapProjector projectorWithAConferenceTripAndNoHotel() {
            ScheduleGapProjector projector = new ScheduleGapProjector(new StaticAirportCityResolver(),
                    new HomeCities(List.of("San Francisco", "San Jose", "Oakland")));
            projector.handle(Stream.of(
                    stored(flight("SFO", SEP_21.atTime(9, 0), "DEN", SEP_21.atTime(12, 30))),
                    stored(conferenceNamed("ExploreDDD", "Denver", SEP_23, SEP_25)),
                    stored(flight("DEN", SEP_28.atTime(10, 0), "SFO", SEP_28.atTime(12, 0)))));
            return projector;
        }

        @Test
        void aDayInsideTheTripWithNoBedReportsWhereHeIs() {
            ScheduleGapProjector projector = projectorWithAConferenceTripAndNoHotel();

            assertThat(projector.missingHotelOn(SEP_22))
                    .map(ScheduleProblem.MissingHotel::city)
                    .contains("Denver");
        }

        @Test
        void theDaysAfterTheConferenceEndsStillReportTheCityHeIsStillIn() {
            ScheduleGapProjector projector = projectorWithAConferenceTripAndNoHotel();

            assertThat(projector.missingHotelOn(SEP_26))
                    .map(ScheduleProblem.MissingHotel::city)
                    .contains("Denver");
            assertThat(projector.missingHotelOn(SEP_27))
                    .map(ScheduleProblem.MissingHotel::city)
                    .contains("Denver");
        }

        @Test
        void theRunCarriesTheWholeGapSoTheBookingLinkPrefillsIt() {
            ScheduleGapProjector projector = projectorWithAConferenceTripAndNoHotel();

            assertThat(projector.missingHotelOn(SEP_26))
                    .contains(new ScheduleProblem.MissingHotel("Denver", "US", SEP_21, SEP_28, "ExploreDDD"));
        }

        @Test
        void theFirstNightOfTheRunIsInIt() {
            ScheduleGapProjector projector = projectorWithAConferenceTripAndNoHotel();

            assertThat(projector.missingHotelOn(SEP_21))
                    .as("the night he lands is the first one with no bed under it")
                    .isPresent();
        }

        @Test
        void theDayHeFliesHomeIsNotANightWithoutABed() {
            ScheduleGapProjector projector = projectorWithAConferenceTripAndNoHotel();

            assertThat(projector.missingHotelOn(SEP_28))
                    .as("the checkout day is the morning he leaves, not a night to book")
                    .isEmpty();
        }

        @Test
        void aDayBeforeTheTripReportsNothing() {
            ScheduleGapProjector projector = projectorWithAConferenceTripAndNoHotel();

            assertThat(projector.missingHotelOn(SEP_20))
                    .isEmpty();
        }

        @Test
        void bookingTheHotelSilencesTheRow() {
            ScheduleGapProjector projector = projectorWithAConferenceTripAndNoHotel();
            assertThat(projector.missingHotelOn(SEP_22)).isPresent();

            projector.handle(Stream.of(stored(hotel("Denver", SEP_21, SEP_28))));

            assertThat(projector.missingHotelOn(SEP_22))
                    .isEmpty();
        }

        @Test
        void aNightAtHomeIsNeverANightWithoutABed() {
            ScheduleGapProjector projector = new ScheduleGapProjector(new StaticAirportCityResolver(),
                    new HomeCities(List.of("San Francisco")));
            projector.handle(Stream.of(
                    stored(flight("DEN", SEP_21.atTime(10, 0), "SFO", SEP_21.atTime(12, 0))),
                    stored(conference("San Francisco", SEP_23, SEP_25))));

            assertThat(projector.missingHotelOn(SEP_22))
                    .as("his own bed is a bed")
                    .isEmpty();
        }
    }

    // -------------------------------------------------------------------------
    // At home (the itinerary's "You're Home" row)
    // -------------------------------------------------------------------------

    @Nested
    class AtHomeReadModel {

        private ScheduleGapProjector projectorWithBayAreaHome() {
            return new ScheduleGapProjector(new StaticAirportCityResolver(),
                    new HomeCities(List.of("San Francisco", "San Jose", "Oakland")));
        }

        private ScheduleGapProjector projectorWithARoundTrip() {
            ScheduleGapProjector projector = projectorWithBayAreaHome();
            projector.handle(Stream.of(
                    stored(flight("SFO", SEP_15.atTime(9, 0), "AMS", SEP_15.atTime(23, 0))),
                    stored(hotel("Amsterdam", SEP_15, SEP_18)),
                    stored(flight("AMS", SEP_18.atTime(10, 0), "SFO", SEP_18.atTime(20, 0)))));
            return projector;
        }

        @Test
        void theDayAfterHeLandsBackIsHome() {
            assertThat(projectorWithARoundTrip().atHomeOn(SEP_19))
                    .as("the last fact of the 18th is the landing at SFO, and the 19th is unbanded")
                    .isTrue();
        }

        @Test
        void theReturnDayItselfIsNotHomeBecauseItIsStillPartOfTheTrip() {
            assertThat(projectorWithARoundTrip().atHomeOn(SEP_18))
                    .as("the away band covers the travel-home day, and the two must agree")
                    .isFalse();
        }

        @Test
        void aDayInTheMiddleOfTheTripIsNotHome() {
            assertThat(projectorWithARoundTrip().atHomeOn(SEP_16))
                    .isFalse();
        }

        @Test
        void aTripWithNoReturnBookedNeverClaimsHome() {
            // The case that rules out trusting the away band alone: flown out, no hotel entered
            // and nothing after it, so no night is banded — but he is in Amsterdam, not at home.
            ScheduleGapProjector projector = projectorWithBayAreaHome();
            projector.handle(Stream.of(
                    stored(flight("SFO", SEP_15.atTime(9, 0), "AMS", SEP_15.atTime(23, 0)))));

            assertThat(projector.awayDays())
                    .as("the band has nothing to say here, which is exactly the trap")
                    .doesNotContain(SEP_17);
            assertThat(projector.atHomeOn(SEP_17))
                    .isFalse();
        }

        @Test
        void aDayBeforeTheScheduleSaysAnythingClaimsNothing() {
            assertThat(projectorWithARoundTrip().atHomeOn(SEP_14))
                    .isFalse();
        }

        @Test
        void withNoHomeConfiguredNoDayIsEverHome() {
            ScheduleGapProjector projector = new ScheduleGapProjector(new StaticAirportCityResolver());
            projector.handle(Stream.of(
                    stored(flight("AMS", SEP_18.atTime(10, 0), "SFO", SEP_18.atTime(20, 0)))));

            assertThat(projector.atHomeOn(SEP_19))
                    .as("no home city is configured, so landing at SFO places him nowhere in particular")
                    .isFalse();
        }

        @Test
        void nothingIsHomeBeforeAnyEventsAreHandled() {
            assertThat(projectorWithBayAreaHome().atHomeOn(SEP_15))
                    .isFalse();
        }
    }

    // -------------------------------------------------------------------------
    // Time filtering (problems(now) drops the ones already past)
    // -------------------------------------------------------------------------

    @Nested
    class TimeFiltering {

        @Test
        void problemsWithNowKeepOnlyStillActionableOnesWhileTheModelKeepsThemAll() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            // Two conferences away from home, each implying a missing hotel: one long past, one ahead.
            projector.handle(Stream.of(
                    stored(conference("Oslo", LocalDate.of(2026, 1, 10), LocalDate.of(2026, 1, 12))),
                    stored(conference("Lima", LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 12)))));

            Instant june = Instant.parse("2026-06-01T00:00:00Z");

            // The whole read model keeps both — handle() maintains every detected problem.
            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .extracting(p -> ((ScheduleProblem.MissingHotel) p).city())
                    .contains("Oslo", "Lima");

            // The time-filtered read drops the Oslo stay whose checkout is already behind us.
            assertThat(projector.problems(june))
                    .filteredOn(p -> p instanceof ScheduleProblem.MissingHotel)
                    .extracting(p -> ((ScheduleProblem.MissingHotel) p).city())
                    .containsExactly("Lima");
        }
    }

    // -------------------------------------------------------------------------
    // Context read model
    // -------------------------------------------------------------------------

    @Nested
    class ContextReadModel {

        @Test
        void noContextWithNoEvents() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);

            assertThat(projector.context()).isEmpty();
        }

        @Test
        void everyKindOfHeldSchedulePlaceBecomesContext() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(conference("AMS", SEP_15, SEP_17)),
                    stored(gatheringIn("AMS", "AMS JUG", SEP_16, LocalTime.of(18, 0), LocalTime.of(21, 0))),
                    stored(hotel("AMS", SEP_15, SEP_17)),
                    stored(flight(LON, SEP_15.atTime(9, 0), AMS, SEP_15.atTime(11, 0)))));

            assertThat(projector.context())
                    .containsExactlyInAnyOrder(
                            new ScheduleContext.Conference("Conf", "AMS", SEP_15, SEP_17),
                            new ScheduleContext.Gathering("AMS JUG", "AMS", SEP_16, SEP_16),
                            new ScheduleContext.Stay("Hotel", "AMS", SEP_15, SEP_17),
                            new ScheduleContext.Travel(LON, AMS, SEP_15, SEP_15));
        }

        @Test
        void contextIsOrderedByFirstDay() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(conference("AMS", SEP_17, SEP_18)),
                    stored(flight(LON, SEP_15.atTime(9, 0), AMS, SEP_15.atTime(11, 0)))));

            assertThat(projector.context())
                    .extracting(ScheduleContext::firstDay)
                    .containsExactly(SEP_15, SEP_17);
        }

        @Test
        void aCancelledStayLeavesTheContextAsWellAsTheDetection() {
            // Context and problems are computed from one state in one pass, so they cannot describe
            // two different schedules: the stay that stops covering the nights also stops being
            // drawn behind the gap it leaves.
            HotelBookingId bookingId = HotelBookingId.random();
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(stored(hotelWithId(bookingId, "AMS", SEP_15, SEP_17))));
            assertThat(projector.context()).hasSize(1);

            projector.handle(Stream.of(stored(new HotelBookingCancelled(bookingId, "plans changed"))));

            assertThat(projector.context()).isEmpty();
        }
    }

    /**
     * The regression from production, 2026-08-30: a private event was planned in Hamburg from an
     * iPhone, whose keyboard left a trailing space on the city when the space bar committed an
     * autocorrect suggestion. The comparison was exact apart from case, so {@code "Hamburg "} was a
     * different city — and HTML collapses the space, so {@code /schedule-problems} said "No travel
     * — Hamburg → Hamburg" and demanded a hotel for nights the Hamburg booking already covered.
     * <p>
     * Written against the projector rather than {@code Address} because that is where it was
     * <em>visible</em>: the normalization lives two types away, and this is the sentence that says
     * why it may not be removed.
     */
    @Nested
    class LocationsTypedWithStrayWhitespace {

        @Test
        void aPrivateEventWhoseCityCarriesATrailingSpaceIsInTheCityItNames() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);

            projector.handle(Stream.of(
                    stored(hotel("Hamburg", SEP_15, SEP_18)),
                    stored(privateEventIn("Hamburg ", SEP_16,
                            LocalTime.of(18, 0), LocalTime.of(21, 0)))));

            assertThat(projector.problems())
                    .as("the event is in the city the hotel is in, so nothing is missing")
                    .isEmpty();
        }

        @Test
        void aStationWhoseCityCarriesALeadingSpaceIsInTheCityItNames() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);

            projector.handle(Stream.of(
                    stored(train(LON, SEP_15.atTime(9, 0), " Frankfurt", SEP_15.atTime(14, 0))),
                    stored(hotel("Frankfurt", SEP_15, SEP_16))));

            assertThat(projector.problems())
                    .as("the train arrives in the city the hotel is in")
                    .isEmpty();
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static final LocalDate SEP_14 = LocalDate.of(2026, 9, 14);
    private static final LocalDate SEP_19 = LocalDate.of(2026, 9, 19);
    private static final LocalDate SEP_20 = LocalDate.of(2026, 9, 20);
    private static final LocalDate SEP_21 = LocalDate.of(2026, 9, 21);
    private static final LocalDate SEP_22 = LocalDate.of(2026, 9, 22);
    private static final LocalDate SEP_23 = LocalDate.of(2026, 9, 23);
    private static final LocalDate SEP_25 = LocalDate.of(2026, 9, 25);
    private static final LocalDate SEP_26 = LocalDate.of(2026, 9, 26);
    private static final LocalDate SEP_27 = LocalDate.of(2026, 9, 27);
    private static final LocalDate SEP_28 = LocalDate.of(2026, 9, 28);

    // -------------------------------------------------------------------------
    // Overlapping travel
    // -------------------------------------------------------------------------

    @Nested
    class OverlappingTravelDetection {

        @Test
        void twoTrainsOnTheSameJourneyAtOverlappingTimesAreReported() {
            // The bug as reported (Ted, 2026-09-06): two similar trains entered on the same day.
            // Before the detector this raised NOTHING — verified against the real projector.
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(train(AMS, SEP_15.atTime(9, 0), BRU, SEP_15.atTime(11, 0))),
                    stored(train(AMS, SEP_15.atTime(10, 0), BRU, SEP_15.atTime(12, 0)))));

            assertThat(projector.problems())
                    .filteredOn(ScheduleProblem.OverlappingTravel.class::isInstance)
                    .hasSize(1);
        }

        @Test
        void aFlightOverlappingATrainIsTheSameImpossibility() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(flight(AMS, SEP_15.atTime(9, 0), BRU, SEP_15.atTime(10, 30))),
                    stored(train(AMS, SEP_15.atTime(10, 0), BRU, SEP_15.atTime(12, 0)))));

            assertThat(projector.problems())
                    .filteredOn(ScheduleProblem.OverlappingTravel.class::isInstance)
                    .hasSize(1);
        }

        @Test
        void aCancelledLegNoLongerOverlapsAnything() {
            // Which is how Ted fixes it, and why Cancel Train shipped first.
            TrainTripId wrong = TrainTripId.random();
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(train(AMS, SEP_15.atTime(9, 0), BRU, SEP_15.atTime(11, 0))),
                    stored(trainWithId(wrong, AMS, SEP_15.atTime(10, 0), BRU, SEP_15.atTime(12, 0))),
                    stored(new TrainCancelled(wrong, "entered by mistake"))));

            assertThat(projector.problems())
                    .noneMatch(ScheduleProblem.OverlappingTravel.class::isInstance);
        }

        @Test
        void sameInstantLegsAreReportedInASpecifiedOrderNotAnIncidentalOne() {
            // ProblemKey is derived from the pair's order, so that order has to be *specified*.
            //
            // Note what this does NOT claim. Iteration over a ConcurrentHashMap with a fixed key
            // set is already deterministic, so two projectors fed identical events agree with or
            // without a tiebreaker — a "stable across recomputes" test can never fail and would
            // pin nothing. What the tiebreaker buys is that the order is *ours* rather than
            // whatever the UUID hashes happen to produce, so a future change to the map type or
            // the fold cannot silently renumber every open fix link.
            //
            // Run over many id pairs: without the tiebreaker each one is a coin flip.
            for (int attempt = 0; attempt < 25; attempt++) {
                ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
                projector.handle(Stream.of(
                        stored(train(AMS, SEP_15.atTime(9, 0), BRU, SEP_15.atTime(11, 0))),
                        stored(train(AMS, SEP_15.atTime(9, 0), BRU, SEP_15.atTime(11, 0)))));

                ScheduleProblem.OverlappingTravel overlap = projector.problems().stream()
                        .filter(ScheduleProblem.OverlappingTravel.class::isInstance)
                        .map(ScheduleProblem.OverlappingTravel.class::cast)
                        .findFirst()
                        .orElseThrow();

                assertThat(overlap.first().leg().identity())
                        .as("legs departing at the same instant order on their own id")
                        .isLessThan(overlap.second().leg().identity());
            }
        }

    }

    private static FlightBooked flight(String fromCode, LocalDateTime dep, String toCode, LocalDateTime arr) {
        return new FlightBooked(FlightId.random(), "Airline", "F1",
                AirportCode.of(fromCode), zt(dep), AirportCode.of(toCode), zt(arr));
    }

    private static TrainBooked train(String fromCity, LocalDateTime dep, String toCity, LocalDateTime arr) {
        return trainWithId(TrainTripId.random(), fromCity, dep, toCity, arr);
    }

    private static TrainBooked trainWithId(TrainTripId tripId, String fromCity, LocalDateTime dep,
                                           String toCity, LocalDateTime arr) {
        return new TrainBooked(tripId,
                new TrainStationAddress("Station", fromCity, "XX", ""), zt(dep),
                new TrainStationAddress("Station", toCity, "XX", ""), zt(arr), "");
    }

    private static TrainChanged trainChanged(TrainTripId tripId, String fromCity, LocalDateTime dep,
                                             String toCity, LocalDateTime arr) {
        return new TrainChanged(tripId,
                new TrainStationAddress("Station", fromCity, "XX", ""), zt(dep),
                new TrainStationAddress("Station", toCity, "XX", ""), zt(arr), "");
    }

    private static HotelBooked hotel(String city, LocalDate checkIn, LocalDate checkOut) {
        return new HotelBooked(HotelBookingId.random(), "Hotel",
                new Address("1 Street", city, "", "00000", "XX", null),
                zt(checkIn.atTime(15, 0)), zt(checkOut.atTime(11, 0)), BookingIntent.FINAL, null, null);
    }

    private static HotelBooked hotelWithId(HotelBookingId id, String city, LocalDate checkIn, LocalDate checkOut) {
        return new HotelBooked(id, "Hotel",
                new Address("1 Street", city, "", "00000", "XX", null),
                zt(checkIn.atTime(15, 0)), zt(checkOut.atTime(11, 0)), BookingIntent.FINAL, null, null);
    }

    private static HotelChanged hotelChanged(HotelBookingId id, String city, LocalDate checkIn, LocalDate checkOut) {
        return new HotelChanged(id, "Hotel",
                new Address("1 Street", city, "", "00000", "XX", null),
                zt(checkIn.atTime(15, 0)), zt(checkOut.atTime(11, 0)), BookingIntent.FINAL, null, null);
    }

    private static ConferencePlanned conference(String city, LocalDate start, LocalDate end) {
        return conferenceNamed("Conf", city, start, end);
    }

    /**
     * A conference by its days, open 09:00-17:00 as every one in the production log is. Not
     * midnight: points sort by clock time, so a 00:00 start would put him at the venue before the
     * morning flight that takes him there — a time no conference form has ever been given.
     */
    private static ConferencePlanned conferenceNamed(String name, String city, LocalDate start, LocalDate end) {
        return new ConferencePlanned(ConferenceId.random(), name,
                zt(start.atTime(9, 0)), zt(end.atTime(17, 0)), "Venue",
                new Address("1 Street", city, "", "00000", "XX", null));
    }

    private static ConferencePlanned conferenceAt(String city, LocalDateTime start, LocalDateTime end) {
        return new ConferencePlanned(ConferenceId.random(), "Conf",
                zt(start), zt(end), "Venue",
                new Address("1 Street", city, "", "00000", "XX", null));
    }

    /**
     * Cross-zone fixtures name their zone explicitly, rather than going through {@link #zt}, which
     * pins everything to one zone — the point of these cases is that the zones differ.
     */
    private static GatheringPlanned gatheringAt(String city, String zone, String title,
                                                LocalDateTime start, LocalDateTime end) {
        return new GatheringPlanned(GatheringId.random(), title, "Venue",
                new Address("1 Street", city, "", "", "", null),
                inZone(zone, start), inZone(zone, end), false, "");
    }

    private static ConferencePlanned conferenceAtZone(String city, String zone,
                                                      LocalDateTime start, LocalDateTime end) {
        return new ConferencePlanned(ConferenceId.random(), "Conf",
                inZone(zone, start), inZone(zone, end), "Venue",
                new Address("1 Street", city, "", "00000", "XX", null));
    }

    private static ZonedTimestamp inZone(String zone, LocalDateTime local) {
        return ZonedTimestamp.fromLocal(local, ZoneId.of(zone));
    }

    private static PrivateEventPlanned privateEventIn(String city, LocalDate date,
                                                      LocalTime start, LocalTime end) {
        return new PrivateEventPlanned(PrivateEventId.random(), "Dinner", "Venue",
                new Address("1 Street", city, "", "00000", "XX", null),
                zt(date.atTime(start)), zt(date.atTime(end)));
    }

    private static GatheringPlanned gathering(String title, LocalDate date, LocalTime start, LocalTime end) {
        return new GatheringPlanned(GatheringId.random(), title, "Venue",
                new Address("1 Street", "London", "", "EC1A", "GB", null),
                zt(date.atTime(start)), zt(date.atTime(end)), false, "");
    }

    // -------------------------------------------------------------------------
    // Gathering vs. conference different-city conflicts
    // -------------------------------------------------------------------------

    @Nested
    class DifferentCityConflictDetection {

        @Test
        void noConflictWhenGatheringCityMatchesConferenceCity() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(conference("Amsterdam", SEP_15, SEP_17)),
                    stored(gatheringIn("Amsterdam", "AMS JUG", SEP_15,
                            LocalTime.of(18, 0), LocalTime.of(21, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.DifferentCityConflict)
                    .isEmpty();
        }

        @Test
        void conflictReportedWhenGatheringCityDiffersFromConferenceCity() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(conference("Amsterdam", SEP_15, SEP_17)),
                    stored(gatheringIn("Brussels", "BRU JUG", SEP_16,
                            LocalTime.of(18, 0), LocalTime.of(21, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.DifferentCityConflict)
                    .hasSize(1);
            ScheduleProblem.DifferentCityConflict conflict = projector.problems().stream()
                    .filter(p -> p instanceof ScheduleProblem.DifferentCityConflict)
                    .map(p -> (ScheduleProblem.DifferentCityConflict) p)
                    .findFirst().orElseThrow();
            assertThat(conflict.gatheringName()).isEqualTo("BRU JUG");
            assertThat(conflict.gatheringCity()).isEqualTo("Brussels");
            assertThat(conflict.conferenceName()).isEqualTo("Conf");
            assertThat(conflict.conferenceCity()).isEqualTo("Amsterdam");
            assertThat(conflict.date()).isEqualTo(SEP_16);
        }

        @Test
        void noConflictWhenGatheringIsOutsideConferenceDateRange() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(conference("Amsterdam", SEP_15, SEP_17)),
                    stored(gatheringIn("Brussels", "BRU JUG", SEP_18,
                            LocalTime.of(18, 0), LocalTime.of(21, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.DifferentCityConflict)
                    .isEmpty();
        }

        @Test
        void noConflictWhenNoConferencePlanned() {
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(gatheringIn("Brussels", "BRU JUG", SEP_15,
                            LocalTime.of(18, 0), LocalTime.of(21, 0)))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.DifferentCityConflict)
                    .isEmpty();
        }
    }

    // -------------------------------------------------------------------------
    // Clearing different-city conflicts
    // -------------------------------------------------------------------------

    @Nested
    class DifferentCityConflictClearedHandling {

        @Test
        void clearedConflictNoLongerAppears() {
            GatheringId gatheringId = GatheringId.random();
            ConferenceId conferenceId = ConferenceId.random();
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(conferenceWithId(conferenceId, "Amsterdam", SEP_15, SEP_17)),
                    stored(gatheringWithId(gatheringId, "Brussels", "BRU JUG", SEP_16,
                            LocalTime.of(18, 0), LocalTime.of(21, 0))),
                    stored(new DifferentCityConflictCleared(gatheringId, conferenceId, "attending virtually"))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.DifferentCityConflict)
                    .isEmpty();
        }

        @Test
        void otherConflictsStillAppearAfterUnrelatedClear() {
            GatheringId gatheringId1 = GatheringId.random();
            GatheringId gatheringId2 = GatheringId.random();
            ConferenceId conferenceId = ConferenceId.random();
            ScheduleGapProjector projector = new ScheduleGapProjector(IDENTITY);
            projector.handle(Stream.of(
                    stored(conferenceWithId(conferenceId, "Amsterdam", SEP_15, SEP_17)),
                    stored(gatheringWithId(gatheringId1, "Brussels", "BRU JUG", SEP_16,
                            LocalTime.of(18, 0), LocalTime.of(21, 0))),
                    stored(gatheringWithId(gatheringId2, "London", "LJC", SEP_16,
                            LocalTime.of(18, 0), LocalTime.of(21, 0))),
                    stored(new DifferentCityConflictCleared(gatheringId1, conferenceId, ""))));

            assertThat(projector.problems())
                    .filteredOn(p -> p instanceof ScheduleProblem.DifferentCityConflict)
                    .hasSize(1)
                    .extracting(p -> ((ScheduleProblem.DifferentCityConflict) p).gatheringName())
                    .containsExactly("LJC");
        }
    }

    private static ConferencePlanned conferenceWithId(ConferenceId id, String city,
                                                      LocalDate start, LocalDate end) {
        return new ConferencePlanned(id, "Conf",
                zt(start.atStartOfDay()), zt(end.atStartOfDay()), "Venue",
                new Address("1 Street", city, "", "00000", "XX", null));
    }

    /** The format matters only where a rejection decides attendance — see the rejection cases. */
    private static ConferencePlanned conferenceWithId(ConferenceId id, String city,
                                                      LocalDate start, LocalDate end,
                                                      ConferenceFormat format) {
        return new ConferencePlanned(id, "Conf",
                zt(start.atStartOfDay()), zt(end.atStartOfDay()), "Venue",
                new Address("1 Street", city, "", "00000", "XX", null), format);
    }

    private static GatheringPlanned gatheringWithId(GatheringId id, String city, String title,
                                                    LocalDate date, LocalTime start, LocalTime end) {
        return new GatheringPlanned(id, title, "Venue",
                new Address("1 Street", city, "", "", "", null),
                zt(date.atTime(start)), zt(date.atTime(end)), false, "");
    }

    private static GatheringPlanned gatheringIn(String city, String title, LocalDate date, LocalTime start, LocalTime end) {
        return new GatheringPlanned(GatheringId.random(), title, "Venue",
                new Address("1 Street", city, "", "", "", null),
                zt(date.atTime(start)), zt(date.atTime(end)), false, "");
    }

    private static ZonedTimestamp zt(LocalDateTime local) {
        return ZonedTimestamp.fromLocal(local, ZONE);
    }

    private static StoredEvent stored(Event event) {
        return new StoredEvent(1, event.getClass(), UUID.randomUUID(), Instant.now(), event, UUID.randomUUID());
    }
}
