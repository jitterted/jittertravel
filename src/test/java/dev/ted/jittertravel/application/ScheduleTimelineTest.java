package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.TrainTripId;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * The rules of the location trace, at unit level. The whole-itinerary claims live in
 * {@code ScheduleProblemsAcceptanceTest}; these pin the individual rules that make those come out
 * right, and would otherwise only be tested by luck.
 */
class ScheduleTimelineTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final HomeCities NO_HOME = new HomeCities(List.of());
    private static final HomeCities HOME_IN_SF = new HomeCities(List.of("San Francisco"));

    @Nested
    class WithinDayOrdering {

        @Test
        void aCheckInRecordedAtMidnightDoesNotOutrankTheFlightThatGetsHimThere() {
            // The hostile case for ordering by instant: a Leipzig check-in stamped 00:00 sorts
            // ahead of the 11:30 flight that carries him there, and the walk would report a gap
            // from London to Leipzig with a booked flight sitting right there. Ordering by day
            // and then by role — leave, travel, arrive — is what makes the clock time irrelevant.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(stay("Le Mirage", "London", "2026-06-21 15:00", "2026-06-22 11:00"),
                            stay("Staycity", "Leipzig", "2026-06-22 00:00", "2026-06-24 00:00")),
                    List.of(),
                    List.of(movement("London", "2026-06-22 11:30", "Frankfurt", "2026-06-22 14:00"),
                            movement("Frankfurt", "2026-06-22 16:00", "Leipzig", "2026-06-22 19:00")),
                    NO_HOME);

            assertThat(timeline.missingTravel()).isEmpty();
        }

        @Test
        void anEventBeforeTheDaysTransferSortsByItsClockTimeNotAfterTheTravel() {
            // Production, Nov 20: a palace tour in Potsdam 12:10-16:00, then a 16:00 transfer to
            // Berlin and a Motel One check-in at 18:00. Ordered by role, the tour's start went to
            // the evening slot after the transfer, and the walk reported Berlin -> Potsdam and
            // Potsdam -> Berlin around a day that is fully connected.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(stay("Holiday Inn", "Potsdam", "2026-11-18 15:00", "2026-11-20 11:00"),
                            stay("Motel One", "Berlin", "2026-11-20 18:00", "2026-11-22 11:00")),
                    List.of(occupancy("Palace tour", "Potsdam", "2026-11-20 12:10", "2026-11-20 16:00")),
                    List.of(movement("Potsdam", "2026-11-20 16:00", "Berlin", "2026-11-20 17:00")),
                    NO_HOME);

            assertThat(timeline.missingTravel()).isEmpty();
        }

        @Test
        void anArrivalAndAnEventStartingThereAtTheSameMinuteIsNotAGap() {
            // Clock order alone leaves a tie, and the event's requirement must not be asked before
            // the leg that satisfies it has landed.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(),
                    List.of(occupancy("Dinner", "Berlin", "2026-11-20 17:00", "2026-11-20 20:00")),
                    List.of(movement("Potsdam", "2026-11-20 16:00", "Berlin", "2026-11-20 17:00")),
                    NO_HOME);

            assertThat(timeline.missingTravel()).isEmpty();
        }

        @Test
        void arrivingAfterAnEventStartsThroughAConnectionIsALateArrivalNotAGap() {
            // The conference opens at 09:00 while he is still over the Atlantic; two legs, landing
            // in Cologne at 13:00, are booked. Late, not missing.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(),
                    List.of(occupancy("Conf", "Cologne", "2026-06-07 09:00", "2026-06-08 17:00")),
                    List.of(movement("San Francisco", "2026-06-06 13:55", "Frankfurt", "2026-06-07 09:45"),
                            movement("Frankfurt", "2026-06-07 11:30", "Cologne", "2026-06-07 13:00")),
                    NO_HOME);

            assertThat(timeline.missingTravel()).isEmpty();
        }

        @Test
        void aLegLeavingAfterTheEventStartsStillReachesItIfItLandsBeforeTheEnd() {
            // DDD Europe opens at 09:00; the train out of Gembloux only leaves at 10:00 and lands
            // at 11:30. He misses the first morning, which is lateness, not a missing journey —
            // and the 10:00 departure must still be made from Gembloux, not from Antwerp.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(stay("Les 3 Cles", "Gembloux", "2026-06-08 15:00", "2026-06-10 09:30")),
                    List.of(occupancy("DDD Europe", "Antwerp", "2026-06-10 09:00", "2026-06-12 17:00")),
                    List.of(movement("Gembloux", "2026-06-10 10:00", "Antwerp", "2026-06-10 11:30")),
                    NO_HOME);

            assertThat(timeline.missingTravel()).isEmpty();
        }

        @Test
        void aLegLandingAfterTheEventHasEndedDoesNotReachIt() {
            // Still in Potsdam for a 12:10-14:00 lunch in Berlin; the transfer lands at 17:00, when
            // the lunch is over. The leg reaches the city but not the event: a journey is missing.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(stay("Holiday Inn", "Potsdam", "2026-11-18 15:00", "2026-11-20 11:00")),
                    List.of(occupancy("Lunch", "Berlin", "2026-11-20 12:10", "2026-11-20 14:00")),
                    List.of(movement("Potsdam", "2026-11-20 16:00", "Berlin", "2026-11-20 17:00")),
                    NO_HOME);

            assertThat(timeline.missingTravel())
                    .extracting(ScheduleProblem.MissingTravel::fromCity,
                                ScheduleProblem.MissingTravel::toCity)
                    .contains(tuple("Potsdam", "Berlin"));
        }

        @Test
        void aCheckoutStampedAfterTheFlightHomeLandsDoesNotMakeTheDayAway() {
            // The form's 11:00 default outlasts an early hop home. The checkout now sorts by its
            // clock time, so it is the day's last point — but it is in a city he has already
            // left, and it must not be what decides that he spent the day away.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(stay("Hotel", "Los Angeles", "2026-06-20 15:00", "2026-06-22 11:00")),
                    List.of(),
                    List.of(movement("Los Angeles", "2026-06-22 08:00", "San Francisco", "2026-06-22 09:30")),
                    HOME_IN_SF);

            assertThat(timeline.homeByLastFactOfDay())
                    .as("Home on the day he flew back")
                    .containsEntry(date("2026-06-22"), true);
        }

        @Test
        void twoStaysHandingOverOnTheSameDayInDifferentCitiesIsAGap() {
            // The same shape with no leg between them: checking out of Hamburg and into Soltau on
            // the 26th is exactly one missing journey, and the day-ordering must still see it.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(stay("Reichshof", "Hamburg", "2026-08-25 15:00", "2026-08-26 11:00"),
                            stay("Park Hotel", "Soltau", "2026-08-26 15:00", "2026-08-31 11:00")),
                    List.of(), List.of(), NO_HOME);

            assertThat(timeline.missingTravel())
                    .extracting(ScheduleProblem.MissingTravel::fromCity,
                                ScheduleProblem.MissingTravel::toCity)
                    .containsExactly(tuple("Hamburg", "Soltau"));
        }
    }

    @Nested
    class ABookedBedIsWhereHeSleeps {

        @Test
        void anEventAwayFromTonightsHotelNeedsTheRideBackNotAHotelThere() {
            // Production, Dec 9-11 (Ted, 2026-12-06): a hotel in Carlsbad for both nights and a
            // full-day event in San Marcos on the 10th. Nothing put him back in Carlsbad after the
            // event, so the walk had him sleeping in San Marcos and asked for a hotel there.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(stay("Seaside Inn", "Carlsbad", "2026-12-09 15:00", "2026-12-11 11:00")),
                    List.of(occupancy("Workshop", "San Marcos", "2026-12-10 09:00", "2026-12-10 21:00")),
                    List.of(movement("San Francisco", "2026-12-09 12:00", "San Diego", "2026-12-09 14:00"),
                            movement("San Diego", "2026-12-09 14:00", "Carlsbad", "2026-12-09 15:00"),
                            movement("San Diego", "2026-12-11 12:30", "San Francisco", "2026-12-11 14:15")),
                    HOME_IN_SF);

            assertThat(timeline.missingHotels())
                    .as("He has a bed in Carlsbad that night")
                    .isEmpty();
            assertThat(timeline.missingTravel())
                    .extracting(ScheduleProblem.MissingTravel::fromCity,
                                ScheduleProblem.MissingTravel::toCity)
                    .containsExactly(tuple("Carlsbad", "San Marcos"),
                                     tuple("San Marcos", "Carlsbad"),
                                     tuple("Carlsbad", "San Diego"));
        }

        @Test
        void theRideBackIsNeededBetweenTheEventsEndAndTheEndOfThatDay() {
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(stay("Seaside Inn", "Carlsbad", "2026-12-09 15:00", "2026-12-11 11:00")),
                    List.of(occupancy("Workshop", "San Marcos", "2026-12-10 09:00", "2026-12-10 21:00")),
                    List.of(),
                    NO_HOME);

            assertThat(timeline.missingTravel())
                    .filteredOn(gap -> gap.toCity().equals("Carlsbad"))
                    .extracting(ScheduleProblem.MissingTravel::arrivedAt,
                                ScheduleProblem.MissingTravel::nextDepartureAt)
                    .containsExactly(tuple(at("2026-12-10 21:00"), at("2026-12-10 23:59")));
        }

        @Test
        void aNightAtTheHotelWithNothingElsewhereRaisesNothing() {
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(stay("Seaside Inn", "Carlsbad", "2026-12-09 15:00", "2026-12-12 11:00")),
                    List.of(occupancy("Workshop", "Carlsbad", "2026-12-10 09:00", "2026-12-10 21:00")),
                    List.of(),
                    NO_HOME);

            assertThat(timeline.missingTravel()).isEmpty();
            assertThat(timeline.missingHotels()).isEmpty();
        }

        @Test
        void twoBedsInDifferentCitiesTheSameNightDoNotSayWhichOneHeGoesBackTo() {
            // That night is already reported as a duplicate hotel. Guessing a bed would add a ride
            // to one of them and, the night after, a ride to the other.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(stay("Seaside Inn", "Carlsbad", "2026-12-09 15:00", "2026-12-11 11:00"),
                            stay("Hillside Inn", "San Marcos", "2026-12-09 15:00", "2026-12-11 11:00")),
                    List.of(occupancy("Workshop", "San Marcos", "2026-12-10 09:00", "2026-12-10 21:00")),
                    List.of(),
                    NO_HOME);

            assertThat(timeline.missingTravel())
                    .extracting(ScheduleProblem.MissingTravel::toCity)
                    .doesNotContain("Carlsbad");
        }

        @Test
        void aNightInTransitNeedsNoRideBackToTheHotelHeLeft() {
            // The stay still covers the night he spends on the sleeper: he left it for good.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(stay("Motel One", "Berlin", "2026-11-18 15:00", "2026-11-20 11:00")),
                    List.of(),
                    List.of(movement("Berlin", "2026-11-19 18:00", "Hamburg", "2026-11-19 20:00"),
                            movement("Hamburg", "2026-11-19 22:00", "Zurich", "2026-11-20 08:00")),
                    NO_HOME);

            assertThat(timeline.missingTravel())
                    .extracting(ScheduleProblem.MissingTravel::toCity)
                    .doesNotContain("Berlin");
        }
    }

    @Nested
    class NightsInTransit {

        @Test
        void aNightSpentEntirelyOnAFlightNeedsNoBed() {
            // "I am technically in SFO until I land in FRA" — the red-eye of the 6th lands on the
            // 7th, so the night of the 6th belongs to the leg, not to a hotel.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(stay("Lindner", "Cologne", "2026-06-07 15:00", "2026-06-08 11:00")),
                    List.of(),
                    List.of(movement("San Francisco", "2026-06-06 13:55", "Frankfurt", "2026-06-07 09:45"),
                            movement("Frankfurt", "2026-06-07 11:30", "Cologne", "2026-06-07 13:00")),
                    NO_HOME);

            assertThat(timeline.missingHotels()).isEmpty();
        }

        @Test
        void aNightBeforeADaytimeFlightStillNeedsABed() {
            // Same shape, but the leg lands the day it leaves — nothing covers the night before it.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(),
                    List.of(occupancy("JCrete", "Soltau", "2026-08-25 09:00", "2026-08-25 17:00")),
                    List.of(movement("Soltau", "2026-08-27 09:00", "Frankfurt", "2026-08-27 13:00")),
                    NO_HOME);

            assertThat(timeline.missingHotels())
                    .extracting(ScheduleProblem.MissingHotel::city,
                                ScheduleProblem.MissingHotel::checkIn,
                                ScheduleProblem.MissingHotel::checkOut)
                    .containsExactly(tuple("Soltau", date("2026-08-25"), date("2026-08-27")));
        }
    }

    @Nested
    class TripBreak {

        @Test
        void aFortnightOfSilenceEndsTheRunRatherThanBookingRoomsUntilTheNextTrip() {
            // Two conferences eleven months apart with nothing booked between them. Last-known-
            // location carried literally would demand a hotel in Oslo every night until December.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(),
                    List.of(occupancy("Oslo Conf", "Oslo", "2026-01-10 09:00", "2026-01-12 17:00"),
                            occupancy("Lima Conf", "Lima", "2026-12-10 09:00", "2026-12-12 17:00")),
                    List.of(), NO_HOME);

            assertThat(timeline.missingHotels())
                    .extracting(ScheduleProblem.MissingHotel::city,
                                ScheduleProblem.MissingHotel::checkIn,
                                ScheduleProblem.MissingHotel::checkOut)
                    .containsExactly(tuple("Oslo", date("2026-01-10"), date("2026-01-13")),
                                     tuple("Lima", date("2026-12-10"), date("2026-12-12")));
        }

        @Test
        void aQuietStretchInsideATripStillNeedsEveryNight() {
            // Six nights between two gatherings in the same city is a trip in progress, not a gap
            // between trips: every one of those nights needs a bed.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(),
                    List.of(occupancy("Rush", "New York", "2026-07-28 19:30", "2026-07-28 23:30"),
                            occupancy("Rush", "New York", "2026-08-03 18:30", "2026-08-03 23:30")),
                    List.of(movement("New York", "2026-08-04 14:55", "San Francisco", "2026-08-04 18:24")),
                    HOME_IN_SF);

            assertThat(timeline.missingHotels())
                    .extracting(ScheduleProblem.MissingHotel::city,
                                ScheduleProblem.MissingHotel::checkIn,
                                ScheduleProblem.MissingHotel::checkOut)
                    .containsExactly(tuple("New York", date("2026-07-28"), date("2026-08-04")));
        }

        @Test
        void aBreakLongEnoughToHaveGoneHomeIsTwoMissingJourneysAndNotOne() {
            // Ted's real schedule, 2026-09-08: ATD in Potsdam in November, Jfokus in Stockholm in
            // February, no flights entered for either. One gap read "No travel — Potsdam →
            // Stockholm" across twelve weeks, which no single booking fixes.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(),
                    List.of(occupancy("ATD", "Potsdam", "2026-11-16 09:00", "2026-11-19 17:00"),
                            occupancy("Jfokus", "Stockholm", "2027-02-08 09:00", "2027-02-10 17:00")),
                    List.of(), HOME_IN_SF);

            assertThat(timeline.missingTravel())
                    .extracting(ScheduleProblem.MissingTravel::fromCity,
                                ScheduleProblem.MissingTravel::toCity)
                    .containsExactly(tuple("Potsdam", "San Francisco"),
                                     tuple("San Francisco", "Stockholm"));
        }

        @Test
        void neitherHalfOfASplitGapSpansTheMonthsBetweenTheTwoTrips() {
            // Each half is anchored at its own away end, so its window is one moment wide: the
            // flight out of Potsdam is needed when the conference ends, the flight to Stockholm
            // when the next one starts, and neither problem occupies the winter in between.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(),
                    List.of(occupancy("ATD", "Potsdam", "2026-11-16 09:00", "2026-11-19 17:00"),
                            occupancy("Jfokus", "Stockholm", "2027-02-08 09:00", "2027-02-10 17:00")),
                    List.of(), HOME_IN_SF);

            assertThat(timeline.missingTravel())
                    .extracting(ScheduleProblem.MissingTravel::arrivedAt,
                                ScheduleProblem.MissingTravel::nextDepartureAt)
                    .containsExactly(tuple(at("2026-11-19 17:00"), at("2026-11-19 17:00")),
                                     tuple(at("2027-02-08 09:00"), at("2027-02-08 09:00")));
        }

        @Test
        void aQuietStretchInsideATripIsStillOneJourney() {
            // A fortnight is the line, and six days is well inside a trip: he is still in Europe,
            // and Potsdam → Stockholm is exactly the one flight to book.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(),
                    List.of(occupancy("ATD", "Potsdam", "2026-11-16 09:00", "2026-11-19 17:00"),
                            occupancy("Jfokus", "Stockholm", "2026-11-25 09:00", "2026-11-27 17:00")),
                    List.of(), HOME_IN_SF);

            assertThat(timeline.missingTravel())
                    .extracting(ScheduleProblem.MissingTravel::fromCity,
                                ScheduleProblem.MissingTravel::toCity)
                    .containsExactly(tuple("Potsdam", "Stockholm"));
        }

        @Test
        void withNoHomeConfiguredThereIsNowhereToSplitTheGapAt() {
            // Splitting needs a city to name, and an empty HomeCities has none. Reporting the one
            // long gap is then the honest answer rather than inventing a homecoming.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(),
                    List.of(occupancy("ATD", "Potsdam", "2026-11-16 09:00", "2026-11-19 17:00"),
                            occupancy("Jfokus", "Stockholm", "2027-02-08 09:00", "2027-02-10 17:00")),
                    List.of(), NO_HOME);

            assertThat(timeline.missingTravel())
                    .extracting(ScheduleProblem.MissingTravel::fromCity,
                                ScheduleProblem.MissingTravel::toCity)
                    .containsExactly(tuple("Potsdam", "Stockholm"));
        }

        /**
         * Slice 4 of docs/HomeAreaPlan.md (Q10). After a break, the next thing being at home means
         * he went home when the trip ended: the trip home is the missing journey, needed when the
         * conference ended, and the weeks at home are not part of any problem — the same anchoring
         * the split's first half has. Before this it was one gap spanning the whole break.
         */
        @Test
        void aBreakIntoAHomeCityIsTheTripHomeOnTheDayTheTripEnded() {
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(),
                    List.of(occupancy("ATD", "Potsdam", "2026-11-16 09:00", "2026-11-19 17:00"),
                            occupancy("SF JUG", "San Francisco", "2027-02-08 18:00", "2027-02-08 21:00")),
                    List.of(), HOME_IN_SF);

            assertThat(timeline.missingTravel())
                    .extracting(ScheduleProblem.MissingTravel::fromCity,
                                ScheduleProblem.MissingTravel::toCity,
                                ScheduleProblem.MissingTravel::arrivedAt,
                                ScheduleProblem.MissingTravel::nextDepartureAt)
                    .containsExactly(tuple("Potsdam", "San Francisco",
                                           at("2026-11-19 17:00"), at("2026-11-19 17:00")));
        }

        /**
         * The same with a place added to the home area, which is how Q10 was found: the gap was
         * named for the added place (no airport) and ran from the end of one trip to the start of
         * the next. It is named for home, as the split names it, and the hop from home to the added
         * place is no journey.
         */
        @Test
        void aBreakIntoAnAddedPlaceIsTheTripHomeNamedForTheConfiguredHome() {
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(),
                    List.of(occupancy("dev2next", "Denver", "2027-03-02 09:00", "2027-03-04 17:00"),
                            occupancy("JavaOne", "Redwood Shores", "2027-03-23 09:00", "2027-03-25 17:00")),
                    List.of(), HOME_IN_SF.including(List.of("Redwood Shores")));

            assertThat(timeline.missingTravel())
                    .extracting(ScheduleProblem.MissingTravel::fromCity,
                                ScheduleProblem.MissingTravel::toCity,
                                ScheduleProblem.MissingTravel::arrivedAt,
                                ScheduleProblem.MissingTravel::nextDepartureAt)
                    .containsExactly(tuple("Denver", "San Francisco",
                                           at("2027-03-04 17:00"), at("2027-03-04 17:00")));
        }

        @Test
        void withoutABreakAGapIntoAnAddedPlaceGoesHomeButKeepsItsWindow() {
            // Two days is a trip in progress, so the window runs from the end of one event to the
            // start of the next. Redwood Shores is home, so the gap goes home — by the configured
            // city, which a Book flight link can find an airport for (docs/HomeAreaPlan.md Q12).
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(),
                    List.of(occupancy("dev2next", "Denver", "2027-03-02 09:00", "2027-03-04 17:00"),
                            occupancy("JavaOne", "Redwood Shores", "2027-03-06 09:00", "2027-03-08 17:00")),
                    List.of(), HOME_IN_SF.including(List.of("Redwood Shores")));

            assertThat(timeline.missingTravel())
                    .extracting(ScheduleProblem.MissingTravel::fromCity,
                                ScheduleProblem.MissingTravel::toCity,
                                ScheduleProblem.MissingTravel::toCountry,
                                ScheduleProblem.MissingTravel::arrivedAt,
                                ScheduleProblem.MissingTravel::nextDepartureAt,
                                ScheduleProblem.MissingTravel::homeEnd)
                    .containsExactly(tuple("Denver", "San Francisco", "",
                                           at("2027-03-04 17:00"), at("2027-03-06 09:00"),
                                           ScheduleProblem.HomeEnd.TO));
        }

        @Test
        void eachGapSaysWhichOfItsEndsIsHome() {
            // Out of home, back into it, and a hop between two away places.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(),
                    List.of(occupancy("SF JUG", "San Francisco", "2027-03-01 18:00", "2027-03-01 21:00"),
                            occupancy("dev2next", "Denver", "2027-03-02 09:00", "2027-03-04 17:00"),
                            occupancy("Dinner", "Lone Tree", "2027-03-04 19:00", "2027-03-04 21:00"),
                            occupancy("East Bay JUG", "Oakland", "2027-03-06 18:00", "2027-03-06 21:00")),
                    List.of(), HOME_IN_SF.including(List.of("Oakland")));

            assertThat(timeline.missingTravel())
                    .extracting(ScheduleProblem.MissingTravel::fromCity,
                                ScheduleProblem.MissingTravel::toCity,
                                ScheduleProblem.MissingTravel::homeEnd)
                    .containsExactly(tuple("San Francisco", "Denver", ScheduleProblem.HomeEnd.FROM),
                                     tuple("Denver", "Lone Tree", ScheduleProblem.HomeEnd.NONE),
                                     tuple("Lone Tree", "San Francisco", ScheduleProblem.HomeEnd.TO));
        }

        /**
         * Q11 of docs/HomeAreaPlan.md, found in the production backup: JavaOne in Redwood Shores,
         * then a conference in Amsterdam six days later. He leaves from home, and a town with no
         * airport is no use to a Book flight link, so the gap leaving an added place is named for
         * home. Its window is unchanged: time at home is not part of the problem.
         */
        @Test
        void aGapLeavingAnAddedPlaceIsNamedForHome() {
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(),
                    List.of(occupancy("JavaOne", "Redwood Shores", "2027-03-23 09:00", "2027-03-25 17:00"),
                            occupancy("Devoxx", "Amsterdam", "2027-03-31 09:00", "2027-04-02 17:00")),
                    List.of(), HOME_IN_SF.including(List.of("Redwood Shores")));

            assertThat(timeline.missingTravel())
                    .extracting(ScheduleProblem.MissingTravel::fromCity,
                                ScheduleProblem.MissingTravel::fromCountry,
                                ScheduleProblem.MissingTravel::toCity,
                                ScheduleProblem.MissingTravel::arrivedAt,
                                ScheduleProblem.MissingTravel::nextDepartureAt)
                    .containsExactly(tuple("San Francisco", "", "Amsterdam",
                                           at("2027-03-31 09:00"), at("2027-03-31 09:00")));
        }

        @Test
        void aGapLeavingAConfiguredHomeCityKeepsItsOwnName() {
            // Oakland is configured, and has an airport of its own: the gap says where he is.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(),
                    List.of(occupancy("East Bay JUG", "Oakland", "2027-03-23 18:00", "2027-03-23 21:00"),
                            occupancy("Devoxx", "Amsterdam", "2027-03-31 09:00", "2027-04-02 17:00")),
                    List.of(), new HomeCities(List.of("San Francisco", "Oakland")));

            assertThat(timeline.missingTravel())
                    .extracting(ScheduleProblem.MissingTravel::fromCity,
                                ScheduleProblem.MissingTravel::toCity)
                    .containsExactly(tuple("Oakland", "Amsterdam"));
        }

        /**
         * An added place is named for home only when home has a name. With nothing configured,
         * {@code primaryCity()} is blank, and naming the place for it would leave a gap with no city
         * at that end and a Book flight link prefilled with nothing, so the place keeps its own.
         */
        @Test
        void withNoHomeConfiguredAnAddedPlaceKeepsItsOwnName() {
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(),
                    List.of(occupancy("dev2next", "Denver", "2027-03-02 09:00", "2027-03-04 17:00"),
                            occupancy("JavaOne", "Redwood Shores", "2027-03-06 09:00", "2027-03-08 17:00"),
                            occupancy("Devoxx", "Amsterdam", "2027-03-10 09:00", "2027-03-12 17:00")),
                    List.of(), new HomeCities(List.of()).including(List.of("Redwood Shores")));

            assertThat(timeline.missingTravel())
                    .extracting(ScheduleProblem.MissingTravel::fromCity,
                                ScheduleProblem.MissingTravel::toCity)
                    .containsExactly(tuple("Denver", "Redwood Shores"),
                                     tuple("Redwood Shores", "Amsterdam"));
        }

        @Test
        void aBreakWithHomeAtOneEndIsAlreadyOneJourneyAndIsNotSplit() {
            // He flies home from Potsdam in November and to Stockholm in February, and only the
            // second flight is missing. Splitting here would report a journey from home to home.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(),
                    List.of(occupancy("ATD", "Potsdam", "2026-11-16 09:00", "2026-11-19 17:00"),
                            occupancy("Jfokus", "Stockholm", "2027-02-08 09:00", "2027-02-10 17:00")),
                    List.of(movement("Potsdam", "2026-11-19 19:00", "San Francisco", "2026-11-20 06:00")),
                    HOME_IN_SF);

            assertThat(timeline.missingTravel())
                    .extracting(ScheduleProblem.MissingTravel::fromCity,
                                ScheduleProblem.MissingTravel::toCity)
                    .containsExactly(tuple("San Francisco", "Stockholm"));
        }
    }

    @Nested
    class DuplicateStays {

        @Test
        void twoStaysInDifferentCitiesOverlappingTheSameNightsAreStillDuplicates() {
            // He can only sleep in one of them, and the one in the other city is worse, not better.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(stay("Oak House", "Toronto", "2026-08-08 15:00", "2026-08-11 11:00"),
                            stay("Aparthotel", "Montreal", "2026-08-08 15:00", "2026-08-11 11:00")),
                    List.of(), List.of(), NO_HOME);

            assertThat(timeline.duplicateHotels())
                    .extracting(ScheduleProblem.DuplicateHotel::firstNight,
                                ScheduleProblem.DuplicateHotel::lastNight)
                    .containsExactly(tuple(date("2026-08-08"), date("2026-08-10")));
        }

        @Test
        void staysThatMeetOnCheckoutDayShareNoNightAndAreNotDuplicates() {
            // Two Antwerp hotels, the 10th to the 13th and the 13th to the 15th, are a hand-off.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(stay("Park Inn", "Antwerp", "2026-06-10 15:00", "2026-06-13 11:00"),
                            stay("Radisson", "Antwerp", "2026-06-13 15:00", "2026-06-15 11:00")),
                    List.of(), List.of(), NO_HOME);

            assertThat(timeline.duplicateHotels()).isEmpty();
        }

        @Test
        void aTentativeBookingBothCoversItsNightsAndDuplicates() {
            // "Tentative still means I booked the hotel with a provider, and until I cancel it,
            // that reservation exists." So intent is not a detection input — it only rides along
            // to say which of the two to cancel.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(stay("Oak House", "Toronto", "2026-08-08 15:00", "2026-08-10 11:00"),
                            stay("Doubletree", "Toronto", "2026-08-08 15:00", "2026-08-10 11:00",
                                    BookingIntent.TENTATIVE)),
                    List.of(), List.of(), NO_HOME);

            assertThat(timeline.missingHotels()).isEmpty();
            assertThat(timeline.duplicateHotels())
                    .singleElement()
                    .extracting(duplicate -> duplicate.stays().stream()
                            .map(ScheduleProblem.DuplicateStay::bookingIntent)
                            .toList())
                    .isEqualTo(List.of(BookingIntent.FINAL, BookingIntent.TENTATIVE));
        }

        @Test
        void aThirdBookingJoiningPartWayThroughIsItsOwnProblem() {
            // The run holds only while the same stays are the ones overlapping.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(stay("Oak House", "Toronto", "2026-08-08 15:00", "2026-08-12 11:00"),
                            stay("Doubletree", "Toronto", "2026-08-08 15:00", "2026-08-12 11:00"),
                            stay("Aparthotel", "Toronto", "2026-08-10 15:00", "2026-08-12 11:00")),
                    List.of(), List.of(), NO_HOME);

            assertThat(timeline.duplicateHotels())
                    .extracting(ScheduleProblem.DuplicateHotel::firstNight,
                                ScheduleProblem.DuplicateHotel::lastNight,
                                duplicate -> duplicate.stays().size())
                    .containsExactly(tuple(date("2026-08-08"), date("2026-08-09"), 2),
                                     tuple(date("2026-08-10"), date("2026-08-11"), 3));
        }
    }

    @Nested
    class HomeNights {

        @Test
        void nightsAtHomeNeedNoBedAndDoNotSplitTheRunsAroundThem() {
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(),
                    List.of(occupancy("Rush", "New York", "2026-07-28 19:30", "2026-07-28 23:30")),
                    List.of(movement("San Francisco", "2026-07-27 08:55", "New York", "2026-07-27 17:45"),
                            movement("New York", "2026-07-30 14:55", "San Francisco", "2026-07-30 18:24"),
                            movement("San Francisco", "2026-08-08 08:10", "Toronto", "2026-08-08 16:10")),
                    HOME_IN_SF);

            assertThat(timeline.missingHotels())
                    .extracting(ScheduleProblem.MissingHotel::city,
                                ScheduleProblem.MissingHotel::checkIn,
                                ScheduleProblem.MissingHotel::checkOut)
                    .containsExactly(tuple("New York", date("2026-07-27"), date("2026-07-30")));
        }
    }

    /**
     * The days {@code /calendar} stripes as away from home. The rule is the nights, not the days:
     * a night away bands its own day, plus the following day when something brings him home.
     * See {@code docs/archived/CalendarAwayBandPlan.md}.
     */
    @Nested
    class AwayDays {

        @Test
        void aRoundTripBandsTheDepartureDayThroughTheReturnDay() {
            // Out on the 27th, home on the 30th: four days, and neither neighbour.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(stay("The Standard", "New York", "2026-07-27 15:00", "2026-07-30 11:00")),
                    List.of(),
                    List.of(movement("San Francisco", "2026-07-27 08:55", "New York", "2026-07-27 17:45"),
                            movement("New York", "2026-07-30 14:55", "San Francisco", "2026-07-30 18:24")),
                    HOME_IN_SF);

            assertThat(timeline.awayDays())
                    .containsExactlyInAnyOrder(date("2026-07-27"), date("2026-07-28"),
                                               date("2026-07-29"), date("2026-07-30"));
        }

        @Test
        void anOvernightOutboundLegMakesItsDepartureDayTheFirstAwayDay() {
            // Ted's explicit rule: the red-eye of the 6th leaves home that evening, so the 6th is
            // an away day even though the walk still has him in San Francisco that night. The
            // transit-night clause is what delivers it.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(stay("Lindner", "Cologne", "2026-06-07 15:00", "2026-06-09 11:00")),
                    List.of(),
                    List.of(movement("San Francisco", "2026-06-06 13:55", "Frankfurt", "2026-06-07 09:45"),
                            movement("Frankfurt", "2026-06-07 11:30", "Cologne", "2026-06-07 13:00")),
                    HOME_IN_SF);

            assertThat(timeline.awayDays())
                    .contains(date("2026-06-06"))
                    .doesNotContain(date("2026-06-05"));
        }

        @Test
        void anOvernightReturnLegMakesItsArrivalDayTheLastAwayDay() {
            // The mirror image: the flight home leaves on the 30th and lands on the 31st, so the
            // night of the 30th is still away and the 31st is the return day.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(stay("The Standard", "New York", "2026-07-28 15:00", "2026-07-30 11:00")),
                    List.of(),
                    List.of(movement("San Francisco", "2026-07-28 08:55", "New York", "2026-07-28 17:45"),
                            movement("New York", "2026-07-30 21:00", "San Francisco", "2026-07-31 06:00")),
                    HOME_IN_SF);

            assertThat(timeline.awayDays())
                    .containsExactlyInAnyOrder(date("2026-07-28"), date("2026-07-29"),
                                               date("2026-07-30"), date("2026-07-31"));
        }

        @Test
        void aTripWithNoReturnBookedRunsToTheLastDaySomethingPlacesHimSomewhere() {
            // The same trip as the round trip above, minus the flight home. The band still covers
            // the 30th — he checks out that morning, so the schedule says where he is — and stops
            // at the 31st, which nothing accounts for: banding on would invent a homecoming. The
            // missing flight is /schedule-problems' business, not the band's.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(stay("The Standard", "New York", "2026-07-27 15:00", "2026-07-30 11:00")),
                    List.of(),
                    List.of(movement("San Francisco", "2026-07-27 08:55", "New York", "2026-07-27 17:45")),
                    HOME_IN_SF);

            assertThat(timeline.awayDays())
                    .containsExactlyInAnyOrder(date("2026-07-27"), date("2026-07-28"),
                                               date("2026-07-29"), date("2026-07-30"));
        }

        @Test
        void twoConferencesWithNoTravelBookedBandOneStripeCoveringBothAndTheDaysBetween() {
            // CFP season, and the commonest state Ted's calendar is in: conferences committed,
            // nothing booked around them. J-Fall in Ede, then Agile Testing Days in Potsdam five
            // days later. He is not home in between, so it is one stripe, not two — and it has to
            // reach the 19th, the closing afternoon of a conference with no flight out of it yet.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(),
                    List.of(occupancy("J-Fall", "Ede", "2026-11-11 09:00", "2026-11-12 17:00"),
                            occupancy("Agile Testing Days", "Potsdam", "2026-11-16 09:00", "2026-11-19 17:00")),
                    List.of(), HOME_IN_SF);

            assertThat(timeline.awayDays())
                    .containsExactlyInAnyOrder(date("2026-11-11"), date("2026-11-12"), date("2026-11-13"),
                                               date("2026-11-14"), date("2026-11-15"), date("2026-11-16"),
                                               date("2026-11-17"), date("2026-11-18"), date("2026-11-19"));
        }

        @Test
        void twoTripsWithANightAtHomeBetweenThemLeaveThatDayUnbanded() {
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(),
                    List.of(),
                    List.of(movement("San Francisco", "2026-07-27 08:55", "New York", "2026-07-27 17:45"),
                            movement("New York", "2026-07-29 14:55", "San Francisco", "2026-07-29 18:24"),
                            movement("San Francisco", "2026-07-31 08:10", "Toronto", "2026-07-31 16:10"),
                            movement("Toronto", "2026-08-02 14:00", "San Francisco", "2026-08-02 18:00")),
                    HOME_IN_SF);

            assertThat(timeline.awayDays())
                    .contains(date("2026-07-29"), date("2026-07-31"))
                    .doesNotContain(date("2026-07-30"));
        }

        @Test
        void aSameDayRoundTripIsNotAwayAtAll() {
            // No night away, so no away day — by definition, not as a limitation. The flights
            // themselves still show on the calendar.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(), List.of(),
                    List.of(movement("San Francisco", "2026-07-27 08:00", "Portland", "2026-07-27 10:00"),
                            movement("Portland", "2026-07-27 20:00", "San Francisco", "2026-07-27 22:00")),
                    HOME_IN_SF);

            assertThat(timeline.awayDays()).isEmpty();
        }

        @Test
        void aLegCrossingMidnightBetweenTwoHomeLocationsStillBandsBothDays() {
            // Chosen behaviour, not an oversight (Ted, 2026-08-20): the transit-night rule is
            // shared verbatim with the missing-hotel sweep rather than forked, so the late taxi
            // home from the airport bands the 3rd and the 4th. See the plan doc.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(), List.of(),
                    List.of(movement("San Francisco", "2026-08-03 23:40", "San Francisco", "2026-08-04 00:15")),
                    HOME_IN_SF);

            assertThat(timeline.awayDays())
                    .containsExactlyInAnyOrder(date("2026-08-03"), date("2026-08-04"));
        }

        @Test
        void aTentativeHotelBookingBandsItsNightsLikeAnyOther() {
            // The band is commitment-blind: if it is on the schedule, it counts as away. A
            // tentative room is still a room, exactly as duplicateHotels() reads it.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(stay("Maybe Inn", "New York", "2026-07-27 15:00", "2026-07-30 11:00",
                                 BookingIntent.TENTATIVE)),
                    List.of(), List.of(), HOME_IN_SF);

            assertThat(timeline.awayDays())
                    .containsExactlyInAnyOrder(date("2026-07-27"), date("2026-07-28"),
                                               date("2026-07-29"), date("2026-07-30"));
        }

        @Test
        void aQuietStretchPastTheTripBreakEndsTheBandRatherThanBridgingToTheNextTrip() {
            // Eleven months of Oslo would otherwise stripe the whole calendar. The walk stops
            // carrying last-known-location, so the band stops with it.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(),
                    List.of(occupancy("JavaZone", "Oslo", "2026-01-10 09:00", "2026-01-12 17:00"),
                            occupancy("JavaZone", "Oslo", "2026-12-01 09:00", "2026-12-03 17:00")),
                    List.of(), HOME_IN_SF);

            assertThat(timeline.awayDays())
                    .containsExactlyInAnyOrder(date("2026-01-10"), date("2026-01-11"), date("2026-01-12"),
                                               date("2026-12-01"), date("2026-12-02"), date("2026-12-03"));
        }

        @Test
        void withNoHomeCitiesConfiguredNothingIsAway() {
            // Every city would fail the home test, striping the entire calendar. Silence is the
            // right failure for a missing jittertravel.home-cities.
            ScheduleTimeline timeline = new ScheduleTimeline(
                    List.of(stay("The Standard", "New York", "2026-07-27 15:00", "2026-07-30 11:00")),
                    List.of(),
                    List.of(movement("San Francisco", "2026-07-27 08:55", "New York", "2026-07-27 17:45")),
                    NO_HOME);

            assertThat(timeline.awayDays()).isEmpty();
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static ScheduleTimeline.Stay stay(String name, String city, String checkIn, String checkOut) {
        return stay(name, city, checkIn, checkOut, BookingIntent.FINAL);
    }

    private static ScheduleTimeline.Stay stay(String name, String city, String checkIn, String checkOut,
                                              BookingIntent intent) {
        return new ScheduleTimeline.Stay(HotelBookingId.random(), name, city, "",
                at(checkIn), at(checkOut), intent);
    }

    private static ScheduleTimeline.Occupancy occupancy(String name, String city, String start, String end) {
        return new ScheduleTimeline.Occupancy(name, city, "", at(start), at(end),
                ScheduleTimeline.Occupancy.Kind.CONFERENCE);
    }

    private static ScheduleTimeline.Movement movement(String fromCity, String departure,
                                                      String toCity, String arrival) {
        return movement(TrainTripId.random(), fromCity, departure, toCity, arrival);
    }

    /** Same leg with a caller-chosen id, for cases that need two legs told apart. */
    private static ScheduleTimeline.Movement movement(TrainTripId tripId, String fromCity,
                                                      String departure, String toCity,
                                                      String arrival) {
        return new ScheduleTimeline.Movement(
                new TravelLeg.Train(tripId, fromCity + " \u2192 " + toCity),
                fromCity, "", at(departure), toCity, "", at(arrival));
    }

    private static ZonedTimestamp at(String dayAndTime) {
        return ZonedTimestamp.fromLocal(
                LocalDateTime.parse(dayAndTime.replace(' ', 'T')), ZONE);
    }

    private static LocalDate date(String isoDate) {
        return LocalDate.parse(isoDate);
    }
    // -------------------------------------------------------------------------
    // Overlapping travel
    // -------------------------------------------------------------------------

    @Nested
    class OverlappingTravelDetection {

        @Test
        void twoLegsOverlappingInTimeAreReported() {
            // The case the walk cannot see: both departures sort before both arrivals, so every
            // departure agrees with the city the walk is holding and no gap is raised.
            ScheduleTimeline timeline = timelineWith(
                    movement("Hamburg", "2026-06-01 09:00", "Berlin", "2026-06-01 11:00"),
                    movement("Hamburg", "2026-06-01 10:00", "Berlin", "2026-06-01 12:00"));

            assertThat(timeline.overlappingTravel())
                    .hasSize(1);
        }

        @Test
        void aConnectionIsNotAConflict() {
            // Arrive 11:00, depart 11:00. The ordinary shape of a journey — a closed comparison
            // would report every changeover in the log.
            ScheduleTimeline timeline = timelineWith(
                    movement("Hamburg", "2026-06-01 09:00", "Berlin", "2026-06-01 11:00"),
                    movement("Berlin", "2026-06-01 11:00", "Munich", "2026-06-01 14:00"));

            assertThat(timeline.overlappingTravel())
                    .isEmpty();
        }

        @Test
        void sequentialLegsAreNotReported() {
            ScheduleTimeline timeline = timelineWith(
                    movement("Hamburg", "2026-06-01 09:00", "Berlin", "2026-06-01 11:00"),
                    movement("Berlin", "2026-06-01 14:00", "Munich", "2026-06-01 17:00"));

            assertThat(timeline.overlappingTravel())
                    .isEmpty();
        }

        @Test
        void differentDestinationsOverlappingAreStillOneImpossibility() {
            ScheduleTimeline timeline = timelineWith(
                    movement("Hamburg", "2026-06-01 09:00", "Berlin", "2026-06-01 11:00"),
                    movement("Hamburg", "2026-06-01 09:30", "Munich", "2026-06-01 14:00"));

            assertThat(timeline.overlappingTravel())
                    .hasSize(1);
        }

        @Test
        void bothLegsAreNamedWithTheirOwnCitiesAndTimes() {
            TrainTripId early = TrainTripId.random();
            TrainTripId late = TrainTripId.random();
            ScheduleTimeline timeline = timelineWith(
                    movement(early, "Hamburg", "2026-06-01 09:00", "Berlin", "2026-06-01 11:00"),
                    movement(late, "Hamburg", "2026-06-01 10:00", "Berlin", "2026-06-01 12:00"));

            ScheduleProblem.OverlappingTravel overlap = timeline.overlappingTravel().getFirst();

            assertThat(overlap.first().leg().detailsPath())
                    .isEqualTo("/booked-trains/" + early.id());
            assertThat(overlap.second().leg().detailsPath())
                    .isEqualTo("/booked-trains/" + late.id());
            assertThat(overlap.first().fromCity())
                    .isEqualTo("Hamburg");
            assertThat(overlap.first().arrival())
                    .isEqualTo(at("2026-06-01 11:00"));
        }

        @Test
        void threeMutuallyOverlappingLegsAreReportedAsThreePairs() {
            // Not collapsed into one row: which two to reconcile is the question, and each pair is
            // its own decision — the same reasoning that gives DuplicateHotel one row per run.
            ScheduleTimeline timeline = timelineWith(
                    movement("Hamburg", "2026-06-01 09:00", "Berlin", "2026-06-01 12:00"),
                    movement("Hamburg", "2026-06-01 10:00", "Berlin", "2026-06-01 13:00"),
                    movement("Hamburg", "2026-06-01 11:00", "Berlin", "2026-06-01 14:00"));

            assertThat(timeline.overlappingTravel())
                    .hasSize(3);
        }

        @Test
        void legsInDifferentZonesAreComparedAsInstantsNotLocalDates() {
            // 23:00 CEST on the 1st is 21:00Z; a leg 22:00Z-23:00Z on the 1st overlaps it in real
            // time while its local dates say otherwise elsewhere. Comparing local dates would miss
            // this, exactly as it did for the Tokyo/Chicago gathering clash.
            ScheduleTimeline timeline = timelineWith(
                    movement("Berlin", "2026-06-01 23:00", "Warsaw", "2026-06-02 03:00"),
                    movement("Berlin", "2026-06-02 00:00", "Prague", "2026-06-02 02:00"));

            assertThat(timeline.overlappingTravel())
                    .hasSize(1);
        }

        private ScheduleTimeline timelineWith(ScheduleTimeline.Movement... movements) {
            return new ScheduleTimeline(List.of(), List.of(), List.of(movements),
                    new HomeCities(List.of("San Jose")));
        }
    }

}
