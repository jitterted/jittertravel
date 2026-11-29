package dev.ted.jittertravel.application;

import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointDaysMoved;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointGone;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointPlaceMoved;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointTimeMoved;
import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.AirportCode;
import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.ConferenceAttendanceDeclined;
import dev.ted.jittertravel.domain.ConferenceCancelled;
import dev.ted.jittertravel.domain.ConferenceDatesChanged;
import dev.ted.jittertravel.domain.ConferenceId;
import dev.ted.jittertravel.domain.ConferencePlanned;
import dev.ted.jittertravel.domain.EndpointMove;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.EndpointSources;
import dev.ted.jittertravel.domain.Event;
import dev.ted.jittertravel.domain.FlightBooked;
import dev.ted.jittertravel.domain.FlightCancellationCause;
import dev.ted.jittertravel.domain.FlightCancelled;
import dev.ted.jittertravel.domain.FlightChanged;
import dev.ted.jittertravel.domain.FlightId;
import dev.ted.jittertravel.domain.GatheringChanged;
import dev.ted.jittertravel.domain.GatheringId;
import dev.ted.jittertravel.domain.GatheringPlanned;
import dev.ted.jittertravel.domain.GroundTransferCancelled;
import dev.ted.jittertravel.domain.GroundTransferChanged;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.GroundTransferPlanned;
import dev.ted.jittertravel.domain.HotelBooked;
import dev.ted.jittertravel.domain.HotelBookingCancelled;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.HotelChanged;
import dev.ted.jittertravel.domain.PrivateEventCancelled;
import dev.ted.jittertravel.domain.PrivateEventId;
import dev.ted.jittertravel.domain.PrivateEventPlanned;
import dev.ted.jittertravel.domain.StaticAirportCityResolver;
import dev.ted.jittertravel.domain.TrainBooked;
import dev.ted.jittertravel.domain.TrainCancelled;
import dev.ted.jittertravel.domain.TrainChanged;
import dev.ted.jittertravel.domain.TrainStationAddress;
import dev.ted.jittertravel.domain.TrainTripId;
import dev.ted.jittertravel.domain.TransferEndpointMoveAccepted;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import dev.ted.jittertravel.infrastructure.StoredEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * One case per cell of the plan's table ({@code docs/GroundTransferEndpointReferencesPlan.md}, D2 and
 * D2a–D2e), driven by real events through a real {@link ScheduleGapProjector}. A ride is written as
 * the plan form would write it: each end's source, and the moment it was planned around.
 */
class OutdatedTransferEndpointsTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    private static final HotelBookingId HOTEL = HotelBookingId.random();
    private static final FlightId FLIGHT = FlightId.random();
    private static final TrainTripId TRAIN = TrainTripId.random();
    private static final ConferenceId CONFERENCE = ConferenceId.random();
    private static final GatheringId GATHERING = GatheringId.random();
    private static final PrivateEventId DINNER = PrivateEventId.random();
    private static final GroundTransferId RIDE = GroundTransferId.random();

    private static final Address HOTEL_ADDRESS = new Address("Leipziger Str. 10", "Berlin", "", "10117", "DE", "Berlin");
    private static final Address MITTE_HALL = new Address("Torstr. 1", "Berlin", "", "", "DE", "Berlin");
    private static final Address PALACE = new Address("Maulbeerallee", "Potsdam", "", "", "DE", "Potsdam");
    private static final TrainStationAddress HBF = new TrainStationAddress("Berlin Hbf", "Berlin", "DE", "");
    private static final TrainStationAddress HAMBURG_HBF = new TrainStationAddress("Hamburg Hbf", "Hamburg", "DE", "");

    private static final End PALACE_TOUR = new End("", "Palace tour", PALACE, EndpointSource.NONE, null);

    private final ScheduleGapProjector projector = new ScheduleGapProjector(new StaticAirportCityResolver());

    // --- Gone -----------------------------------------------------------------------------------

    @Test
    void aCancelledHotelIsGoneUnderTheNameItHad() {
        given(hotelBooked(berlin(20, 15, 0), berlin(23, 11, 0)),
              ride(PALACE_TOUR, toTheHotel(), berlin(20, 16, 0), berlin(20, 17, 0)),
              new HotelBookingCancelled(HOTEL, "Booked another"));

        assertThat(projector.outdatedTransferEndpoints())
                .containsExactly(new OutdatedTransferEndpoint(RIDE,
                        "Palace tour → Motel One Berlin-Alexanderplatz",
                        berlin(20, 16, 0), berlin(20, 17, 0),
                        TransferSide.DESTINATION, EndpointSource.Kind.HOTEL,
                        "Motel One Berlin-Alexanderplatz", new EndpointGone(EndpointGone.How.CANCELLED)));
    }

    @Test
    void aFlightCancelledOrRebookedIsGoneAndSaysWhich() {
        given(flightLandingAt(berlin(20, 18, 0)),
              ride(fromTheFlight(berlin(20, 18, 0)), toTheHotel(), berlin(20, 19, 30), berlin(20, 20, 15)),
              new FlightCancelled(FLIGHT, "", Instant.parse("2026-11-01T00:00:00Z"), FlightCancellationCause.REBOOKED));

        assertThat(projector.outdatedTransferEndpoints())
                .extracting(OutdatedTransferEndpoint::endpointName, OutdatedTransferEndpoint::reason)
                .as("the flight by the label the schedule already gives it")
                .containsExactly(tuple(
                        "LH 1234", new EndpointGone(EndpointGone.How.REBOOKED)));
    }

    @Test
    void aFlightCancelledByHandIsCancelled() {
        given(flightLandingAt(berlin(20, 18, 0)),
              ride(fromTheFlight(berlin(20, 18, 0)), toTheHotel(), berlin(20, 19, 30), berlin(20, 20, 15)),
              new FlightCancelled(FLIGHT, "", Instant.parse("2026-11-01T00:00:00Z"), FlightCancellationCause.MANUAL));

        assertThat(onlyReason())
                .isEqualTo(new EndpointGone(EndpointGone.How.CANCELLED));
    }

    @Test
    void aCancelledTrainIsGone() {
        given(trainArrivingAt(berlin(23, 16, 0)),
              ride(fromTheTrain(berlin(23, 16, 0)), toTheHotel(), berlin(23, 16, 30), berlin(23, 16, 50)),
              new TrainCancelled(TRAIN, ""));

        assertThat(projector.outdatedTransferEndpoints())
                .extracting(OutdatedTransferEndpoint::endpointName, OutdatedTransferEndpoint::reason)
                .containsExactly(tuple(
                        "ICE 571", new EndpointGone(EndpointGone.How.CANCELLED)));
    }

    @Test
    void aConferenceCancelledByItsOrganizersIsCancelled() {
        given(conferencePlanned(berlin(24, 9, 0), berlin(25, 17, 0)),
              ride(fromTheHotel(), toTheConference(berlin(24, 9, 0)), berlin(24, 8, 15), berlin(24, 8, 45)),
              new ConferenceCancelled(CONFERENCE, "called off"));

        assertThat(projector.outdatedTransferEndpoints())
                .extracting(OutdatedTransferEndpoint::endpointName, OutdatedTransferEndpoint::reason)
                .containsExactly(tuple(
                        "Dev Summit", new EndpointGone(EndpointGone.How.CANCELLED)));
    }

    /** A decline is Ted's doing, so "canceled" would be wrong (M3). */
    @Test
    void aDeclinedConferenceIsNoLongerOnTheSchedule() {
        given(conferencePlanned(berlin(24, 9, 0), berlin(25, 17, 0)),
              ride(fromTheHotel(), toTheConference(berlin(24, 9, 0)), berlin(24, 8, 15), berlin(24, 8, 45)),
              new ConferenceAttendanceDeclined(CONFERENCE, "clash", Instant.parse("2026-11-01T00:00:00Z")));

        assertThat(projector.outdatedTransferEndpoints())
                .extracting(OutdatedTransferEndpoint::endpointName, OutdatedTransferEndpoint::reason)
                .containsExactly(tuple(
                        "Dev Summit", new EndpointGone(EndpointGone.How.NO_LONGER_ON_THE_SCHEDULE)));
    }

    @Test
    void aCancelledPrivateEventIsGone() {
        given(new PrivateEventPlanned(DINNER, "Dinner with friends", "Chez Nous", MITTE_HALL,
                      berlin(20, 19, 0), berlin(20, 22, 0)),
              ride(fromTheHotel(), new End("", "Chez Nous", MITTE_HALL,
                                           source(EndpointSource.Kind.PRIVATE_EVENT, DINNER.id()), berlin(20, 19, 0)),
                   berlin(20, 18, 30), berlin(20, 19, 0)),
              new PrivateEventCancelled(DINNER, ""));

        assertThat(projector.outdatedTransferEndpoints())
                .extracting(OutdatedTransferEndpoint::endpointName, OutdatedTransferEndpoint::reason)
                .containsExactly(tuple(
                        "Dinner with friends", new EndpointGone(EndpointGone.How.CANCELLED)));
    }

    // --- Days moved -----------------------------------------------------------------------------

    @Test
    void aHotelWhoseCheckInMovedLaterNoLongerHasTheRidesDay() {
        given(hotelBooked(berlin(20, 15, 0), berlin(23, 11, 0)),
              ride(PALACE_TOUR, toTheHotel(), berlin(20, 16, 0), berlin(20, 17, 0)),
              hotelChanged(berlin(21, 15, 0), berlin(23, 11, 0)));

        assertThat(onlyReason())
                .as("the stay's days as they are now, in its own zone")
                .isEqualTo(new EndpointDaysMoved(LocalDate.of(2026, 11, 21), LocalDate.of(2026, 11, 23)));
    }

    @Test
    void aHotelWhoseCheckOutMovedEarlierNoLongerHasTheRidesDay() {
        given(hotelBooked(berlin(20, 15, 0), berlin(23, 11, 0)),
              ride(fromTheHotel(), new End("", "Berlin Hbf", MITTE_HALL, EndpointSource.NONE, null),
                   berlin(23, 10, 30), berlin(23, 11, 0)),
              hotelChanged(berlin(20, 15, 0), berlin(22, 11, 0)));

        assertThat(onlyReason())
                .isEqualTo(new EndpointDaysMoved(LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 22)));
    }

    @Test
    void aConferenceWhoseDatesChangedNoLongerHasTheRidesDay() {
        given(conferencePlanned(berlin(24, 9, 0), berlin(25, 17, 0)),
              ride(fromTheHotel(), toTheConference(berlin(24, 9, 0)), berlin(24, 8, 15), berlin(24, 8, 45)),
              new ConferenceDatesChanged(CONFERENCE, berlin(26, 9, 0), berlin(27, 17, 0)));

        assertThat(onlyReason())
                .isEqualTo(new EndpointDaysMoved(LocalDate.of(2026, 11, 26), LocalDate.of(2026, 11, 27)));
    }

    @Test
    void aGatheringMovedToAnotherDayNoLongerHasTheRidesDay() {
        given(gatheringPlanned("Mitte Hall", MITTE_HALL, berlin(20, 18, 30), berlin(20, 21, 0)),
              ride(fromTheHotel(), toTheGathering(berlin(20, 18, 30)), berlin(20, 17, 45), berlin(20, 18, 15)),
              gatheringChanged("Berlin Crafters Meetup", "Mitte Hall", MITTE_HALL, berlin(21, 18, 30), berlin(21, 21, 0)));

        assertThat(onlyReason())
                .isEqualTo(new EndpointDaysMoved(LocalDate.of(2026, 11, 21), LocalDate.of(2026, 11, 21)));
    }

    // --- Time moved -----------------------------------------------------------------------------

    @Test
    void aTrainNowArrivingAfterTheRideLeavesHasMovedToTheWrongSide() {
        given(trainArrivingAt(berlin(23, 16, 0)),
              ride(fromTheTrain(berlin(23, 16, 0)), toTheHotel(), berlin(23, 16, 30), berlin(23, 16, 50)),
              new TrainChanged(TRAIN, HAMBURG_HBF, berlin(23, 14, 0), HBF, berlin(23, 18, 10), "ICE 571"));

        assertThat(onlyReason())
                .as("the ride no longer fits, so Still fine is not offered (D2d)")
                .isEqualTo(new EndpointTimeMoved(berlin(23, 16, 0), berlin(23, 18, 10), EndpointMove.NO_LONGER_FITS_THE_RIDE));
    }

    /** Wrong side however small the move: 1 hour 40, under the two-hour rule. */
    @Test
    void aFlightNowLeavingBeforeTheRideGetsThereHasMovedToTheWrongSide() {
        given(flightDepartingAt(berlin(24, 13, 0)),
              ride(fromTheHotel(), toTheFlight(berlin(24, 13, 0)), berlin(24, 11, 0), berlin(24, 11, 50)),
              new FlightChanged(FLIGHT, "LH", "1234", AirportCode.of("BER"), berlin(24, 11, 20),
                                AirportCode.of("FRA"), berlin(24, 12, 30), "schedule change"));

        assertThat(onlyReason())
                .isEqualTo(new EndpointTimeMoved(berlin(24, 13, 0), berlin(24, 11, 20), EndpointMove.NO_LONGER_FITS_THE_RIDE));
    }

    /** Ted's example: LH 1234 planned at 6:00 PM, moved to 3:00 PM; the 7:30 PM ride still fits. */
    @Test
    void aFlightMovedMoreThanTwoHoursIsReportedThoughTheRideStillFits() {
        given(flightLandingAt(berlin(20, 18, 0)),
              ride(fromTheFlight(berlin(20, 18, 0)), toTheHotel(), berlin(20, 19, 30), berlin(20, 20, 15)),
              flightChangedToLand(berlin(20, 15, 0)));

        assertThat(onlyReason())
                .as("still fits, so Still fine can be offered (D2d)")
                .isEqualTo(new EndpointTimeMoved(berlin(20, 18, 0), berlin(20, 15, 0), EndpointMove.MOVED_THE_SAME_DAY));
    }

    @Test
    void aFlightMovedExactlyTwoHoursIsStillTheSameRide() {
        given(flightLandingAt(berlin(20, 18, 0)),
              ride(fromTheFlight(berlin(20, 18, 0)), toTheHotel(), berlin(20, 19, 30), berlin(20, 20, 15)),
              flightChangedToLand(berlin(20, 16, 0)));

        assertThat(projector.outdatedTransferEndpoints())
                .isEmpty();
    }

    /** D2b covers events: the meetup moved from 6:30 PM to 9:30 PM, same day. */
    @Test
    void aGatheringStartingMoreThanTwoHoursLaterIsReported() {
        given(gatheringPlanned("Mitte Hall", MITTE_HALL, berlin(20, 18, 30), berlin(20, 21, 0)),
              ride(fromTheHotel(), toTheGathering(berlin(20, 18, 30)), berlin(20, 17, 45), berlin(20, 18, 15)),
              gatheringChanged("Berlin Crafters Meetup", "Mitte Hall", MITTE_HALL, berlin(20, 21, 30), berlin(20, 23, 0)));

        assertThat(onlyReason())
                .isEqualTo(new EndpointTimeMoved(berlin(20, 18, 30), berlin(20, 21, 30), EndpointMove.MOVED_THE_SAME_DAY));
    }

    @Test
    void aTrainNowLeavingBeforeTheRideGetsThereHasMovedToTheWrongSide() {
        given(new TrainBooked(TRAIN, HBF, berlin(24, 13, 0), HAMBURG_HBF, berlin(24, 15, 0), "ICE 571"),
              ride(fromTheHotel(), new End("", "Berlin Hbf", new Address("", "Berlin", "", "", "DE", "Berlin"),
                                           source(EndpointSource.Kind.TRAIN_DEPARTURE, TRAIN.id()), berlin(24, 13, 0)),
                   berlin(24, 12, 0), berlin(24, 12, 30)),
              new TrainChanged(TRAIN, HBF, berlin(24, 12, 15), HAMBURG_HBF, berlin(24, 14, 15), "ICE 571"));

        assertThat(onlyReason())
                .as("its departure, not its arrival, is what the ride is dropped at")
                .isEqualTo(new EndpointTimeMoved(berlin(24, 13, 0), berlin(24, 12, 15), EndpointMove.NO_LONGER_FITS_THE_RIDE));
    }

    @Test
    void aPrivateEventStillPlannedIsNotReported() {
        given(new PrivateEventPlanned(DINNER, "Dinner with friends", "Chez Nous", MITTE_HALL,
                      berlin(20, 19, 0), berlin(20, 22, 0)),
              ride(fromTheHotel(), new End("", "Chez Nous", MITTE_HALL,
                                           source(EndpointSource.Kind.PRIVATE_EVENT, DINNER.id()), berlin(20, 19, 0)),
                   berlin(20, 18, 30), berlin(20, 19, 0)));

        assertThat(projector.outdatedTransferEndpoints())
                .isEmpty();
    }

    // --- Place moved ----------------------------------------------------------------------------

    @Test
    void aGatheringNowAtAnotherVenueHasMoved() {
        Address cBase = new Address("Rungestr. 20", "Berlin", "", "10179", "DE", "Berlin");
        given(gatheringPlanned("Mitte Hall", MITTE_HALL, berlin(20, 18, 30), berlin(20, 21, 0)),
              ride(fromTheHotel(), toTheGathering(berlin(20, 18, 30)), berlin(20, 17, 45), berlin(20, 18, 15)),
              gatheringChanged("Berlin Crafters Meetup", "c-base", cBase, berlin(20, 18, 30), berlin(20, 21, 0)));

        assertThat(onlyReason())
                .isEqualTo(new EndpointPlaceMoved("Mitte Hall", MITTE_HALL, "c-base", cBase));
    }

    @Test
    void theSameVenueAtANewStreetHasMoved() {
        Address corrected = new Address("Torstr. 9", "Berlin", "", "", "DE", "Berlin");
        given(gatheringPlanned("Mitte Hall", MITTE_HALL, berlin(20, 18, 30), berlin(20, 21, 0)),
              ride(fromTheHotel(), toTheGathering(berlin(20, 18, 30)), berlin(20, 17, 45), berlin(20, 18, 15)),
              gatheringChanged("Berlin Crafters Meetup", "Mitte Hall", corrected, berlin(20, 18, 30), berlin(20, 21, 0)));

        assertThat(onlyReason())
                .isEqualTo(new EndpointPlaceMoved("Mitte Hall", MITTE_HALL, "Mitte Hall", corrected));
    }

    @Test
    void theSameVenueInAnotherCityHasMoved() {
        Address potsdam = new Address("Torstr. 1", "Potsdam", "", "", "DE", "Potsdam");
        given(gatheringPlanned("Mitte Hall", MITTE_HALL, berlin(20, 18, 30), berlin(20, 21, 0)),
              ride(fromTheHotel(), toTheGathering(berlin(20, 18, 30)), berlin(20, 17, 45), berlin(20, 18, 15)),
              gatheringChanged("Berlin Crafters Meetup", "Mitte Hall", potsdam, berlin(20, 18, 30), berlin(20, 21, 0)));

        assertThat(onlyReason())
                .isEqualTo(new EndpointPlaceMoved("Mitte Hall", MITTE_HALL, "Mitte Hall", potsdam));
    }

    /**
     * M6: a postal code or region added, the event renamed, a name retyped in another case: the ride
     * still goes to the right building.
     */
    @Test
    void detailsThatDoNotMoveTheBuildingAreNotAMove() {
        Address withPostalCodeAndRegion = new Address("Torstr. 1", "Berlin", "BE", "10119", "DE", "Berlin");
        given(gatheringPlanned("Mitte Hall", MITTE_HALL, berlin(20, 18, 30), berlin(20, 21, 0)),
              ride(fromTheHotel(), toTheGathering(berlin(20, 18, 30)), berlin(20, 17, 45), berlin(20, 18, 15)),
              gatheringChanged("Crafters Meetup, renamed", "MITTE HALL", withPostalCodeAndRegion,
                               berlin(20, 18, 30), berlin(20, 21, 0)));

        assertThat(projector.outdatedTransferEndpoints())
                .isEmpty();
    }

    // --- Which reason, which rides --------------------------------------------------------------

    /** D2c: a wrong day makes the ride itself wrong, so it is said before the new venue. */
    @Test
    void aGatheringMovedToAnotherDayAndAnotherVenueIsReportedForItsDay() {
        Address cBase = new Address("Rungestr. 20", "Berlin", "", "10179", "DE", "Berlin");
        given(gatheringPlanned("Mitte Hall", MITTE_HALL, berlin(20, 18, 30), berlin(20, 21, 0)),
              ride(fromTheHotel(), toTheGathering(berlin(20, 18, 30)), berlin(20, 17, 45), berlin(20, 18, 15)),
              gatheringChanged("Berlin Crafters Meetup", "c-base", cBase, berlin(21, 18, 30), berlin(21, 21, 0)));

        assertThat(onlyReason())
                .isInstanceOf(EndpointDaysMoved.class);
    }

    /** A day moved is also a time moved by far more than two hours; the day is what is said. */
    @Test
    void aFlightMovedToAnotherDayIsReportedForItsTime() {
        given(flightLandingAt(berlin(20, 18, 0)),
              ride(fromTheFlight(berlin(20, 18, 0)), toTheHotel(), berlin(20, 19, 30), berlin(20, 20, 15)),
              flightChangedToLand(berlin(19, 18, 0)));

        assertThat(onlyReason())
                .as("a leg is never held to a day, so a day's move is a time's move, and one Still fine "
                    + "may not keep (Ted, 2026-11-27)")
                .isEqualTo(new EndpointTimeMoved(berlin(20, 18, 0), berlin(19, 18, 0),
                                                 EndpointMove.MOVED_TO_ANOTHER_DAY));
    }

    @Test
    void bothEndsOutdatedAreTwoProblemsOriginFirst() {
        given(flightLandingAt(berlin(20, 18, 0)),
              hotelBooked(berlin(20, 15, 0), berlin(23, 11, 0)),
              ride(fromTheFlight(berlin(20, 18, 0)), toTheHotel(), berlin(20, 19, 30), berlin(20, 20, 15)),
              new HotelBookingCancelled(HOTEL, ""),
              new FlightCancelled(FLIGHT, "", Instant.parse("2026-11-01T00:00:00Z"), FlightCancellationCause.MANUAL));

        assertThat(projector.outdatedTransferEndpoints())
                .extracting(OutdatedTransferEndpoint::side)
                .containsExactly(TransferSide.ORIGIN, TransferSide.DESTINATION);
    }

    /** In the order the rides happen, whatever order they were planned in. */
    @Test
    void outdatedEndsAreInTheOrderTheRidesLeave() {
        GroundTransferId earlier = GroundTransferId.random();
        GroundTransferId later = GroundTransferId.random();
        given(hotelBooked(berlin(20, 15, 0), berlin(23, 11, 0)),
              rideWithId(later, fromTheHotel(), new End("", "Berlin Hbf", MITTE_HALL, EndpointSource.NONE, null),
                         berlin(23, 10, 0), berlin(23, 10, 30)),
              rideWithId(earlier, PALACE_TOUR, toTheHotel(), berlin(20, 16, 0), berlin(20, 17, 0)),
              new HotelBookingCancelled(HOTEL, ""));

        assertThat(projector.outdatedTransferEndpoints())
                .extracting(OutdatedTransferEndpoint::groundTransferId)
                .containsExactly(earlier, later);
    }

    /** Two rides leaving at the same moment still come out in one order: the ride's id breaks the tie. */
    @Test
    void ridesLeavingTogetherAreOrderedByTheirIds() {
        GroundTransferId first = GroundTransferId.of(UUID.fromString("00000000-0000-0000-0000-000000000001"));
        GroundTransferId second = GroundTransferId.of(UUID.fromString("00000000-0000-0000-0000-000000000002"));
        given(hotelBooked(berlin(20, 15, 0), berlin(23, 11, 0)),
              rideWithId(second, PALACE_TOUR, toTheHotel(), berlin(20, 16, 0), berlin(20, 17, 0)),
              rideWithId(first, PALACE_TOUR, toTheHotel(), berlin(20, 16, 0), berlin(20, 17, 0)),
              new HotelBookingCancelled(HOTEL, ""));

        assertThat(projector.outdatedTransferEndpoints())
                .extracting(OutdatedTransferEndpoint::groundTransferId)
                .containsExactly(first, second);
    }

    @Test
    void aRideWhoseEndsStillFitIsNotReported() {
        given(flightLandingAt(berlin(20, 18, 0)),
              hotelBooked(berlin(20, 15, 0), berlin(23, 11, 0)),
              ride(fromTheFlight(berlin(20, 18, 0)), toTheHotel(), berlin(20, 19, 30), berlin(20, 20, 15)),
              flightChangedToLand(berlin(20, 18, 45)));

        assertThat(projector.outdatedTransferEndpoints())
                .as("45 minutes later, still before the ride leaves")
                .isEmpty();
    }

    /** D3: a ride recorded before the sources points at nothing, and is never reported. */
    @Test
    void aRideWithNoSourcesIsNeverReported() {
        given(hotelBooked(berlin(20, 15, 0), berlin(23, 11, 0)),
              ride(PALACE_TOUR, new End("", "Motel One Berlin-Alexanderplatz", HOTEL_ADDRESS, EndpointSource.NONE, null),
                   berlin(20, 16, 0), berlin(20, 17, 0)),
              new HotelBookingCancelled(HOTEL, ""));

        assertThat(projector.outdatedTransferEndpoints())
                .isEmpty();
    }

    @Test
    void aCancelledRideIsNeverReported() {
        given(hotelBooked(berlin(20, 15, 0), berlin(23, 11, 0)),
              ride(PALACE_TOUR, toTheHotel(), berlin(20, 16, 0), berlin(20, 17, 0)),
              new HotelBookingCancelled(HOTEL, ""),
              new GroundTransferCancelled(RIDE));

        assertThat(projector.outdatedTransferEndpoints())
                .isEmpty();
    }

    /** Slice 5: the fix. The same ride, changed to a hotel that is still booked, is fine again. */
    @Test
    void aRideChangedToALiveHotelIsNoLongerReported() {
        HotelBookingId leonardo = HotelBookingId.random();
        given(hotelBooked(berlin(20, 15, 0), berlin(23, 11, 0)),
              new HotelBooked(leonardo, "Leonardo Hotel Berlin Mitte", HOTEL_ADDRESS,
                              berlin(20, 15, 0), berlin(23, 11, 0), BookingIntent.FINAL, "", null),
              ride(PALACE_TOUR, toTheHotel(), berlin(20, 16, 0), berlin(20, 17, 0)),
              new HotelBookingCancelled(HOTEL, ""),
              new GroundTransferChanged(RIDE,
                      "", "Palace tour", PALACE,
                      "", "Leonardo Hotel Berlin Mitte", HOTEL_ADDRESS,
                      berlin(20, 16, 0), berlin(20, 17, 0), "",
                      EndpointSource.NONE, source(EndpointSource.Kind.HOTEL, leonardo.id()), null, null));

        assertThat(projector.outdatedTransferEndpoints())
                .as("the change replaced the end that pointed at the cancelled hotel")
                .isEmpty();
    }

    /** And a change is watched like a plan: an end it points at that goes away is reported. */
    @Test
    void anEndAChangePointsAtIsWatched() {
        given(hotelBooked(berlin(20, 15, 0), berlin(23, 11, 0)),
              new GroundTransferChanged(RIDE,
                      "", "Palace tour", PALACE,
                      "", "Motel One Berlin-Alexanderplatz", HOTEL_ADDRESS,
                      berlin(20, 16, 0), berlin(20, 17, 0), "",
                      EndpointSource.NONE, source(EndpointSource.Kind.HOTEL, HOTEL.id()), null, null),
              new HotelBookingCancelled(HOTEL, ""));

        assertThat(onlyReason())
                .isEqualTo(new EndpointGone(EndpointGone.How.CANCELLED));
    }

    /** Slice 4: they are schedule problems, so every page that lists problems lists them. */
    @Test
    void anOutdatedEndIsOneOfTheSchedulesProblems() {
        given(hotelBooked(berlin(20, 15, 0), berlin(23, 11, 0)),
              ride(PALACE_TOUR, toTheHotel(), berlin(20, 16, 0), berlin(20, 17, 0)),
              new HotelBookingCancelled(HOTEL, ""));

        assertThat(projector.problems())
                .as("the same one the check found")
                .containsAll(projector.outdatedTransferEndpoints())
                .hasAtLeastOneElementOfType(OutdatedTransferEndpoint.class);
    }

    @Test
    void anOutdatedEndStopsMatteringOnceTheRideWouldHaveArrived() {
        given(hotelBooked(berlin(20, 15, 0), berlin(23, 11, 0)),
              ride(PALACE_TOUR, toTheHotel(), berlin(20, 16, 0), berlin(20, 17, 0)),
              new HotelBookingCancelled(HOTEL, ""));

        assertThat(projector.outdatedTransferEndpoints())
                .extracting(OutdatedTransferEndpoint::relevantUntil)
                .containsExactly(berlin(20, 17, 0).utc());
    }

    // --- Still fine (D2d, slice 5b) ------------------------------------------------------------

    /** Ted's example kept: LH 1234 now lands at 3:00 PM, and the 7:30 PM ride is still fine. */
    @Test
    void aKeptMoveIsNoLongerReported() {
        given(flightLandingAt(berlin(20, 18, 0)),
              ride(fromTheFlight(berlin(20, 18, 0)), toTheHotel(), berlin(20, 19, 30), berlin(20, 20, 15)),
              flightChangedToLand(berlin(20, 15, 0)),
              new TransferEndpointMoveAccepted(RIDE, TransferSide.ORIGIN, berlin(20, 15, 0)));

        assertThat(projector.outdatedTransferEndpoints())
                .as("the ride is now planned around the 3:00 PM landing")
                .isEmpty();
    }

    @Test
    void aKeptEndIsMeasuredFromWhereItWasKept() {
        given(flightLandingAt(berlin(20, 18, 0)),
              ride(fromTheFlight(berlin(20, 18, 0)), toTheHotel(), berlin(20, 19, 30), berlin(20, 20, 15)),
              flightChangedToLand(berlin(20, 15, 0)),
              new TransferEndpointMoveAccepted(RIDE, TransferSide.ORIGIN, berlin(20, 15, 0)),
              flightChangedToLand(berlin(20, 12, 30)));

        assertThat(onlyReason())
                .as("two and a half hours from the kept 3:00 PM, not five and a half from 6:00 PM")
                .isEqualTo(new EndpointTimeMoved(berlin(20, 15, 0), berlin(20, 12, 30), EndpointMove.MOVED_THE_SAME_DAY));
    }

    @Test
    void keepingOneEndLeavesTheOtherAsPlanned() {
        given(flightLandingAt(berlin(20, 18, 0)),
              ride(fromTheFlight(berlin(20, 18, 0)), toTheHotel(), berlin(20, 19, 30), berlin(20, 20, 15)),
              flightChangedToLand(berlin(20, 15, 0)),
              new TransferEndpointMoveAccepted(RIDE, TransferSide.DESTINATION, berlin(20, 15, 0)));

        assertThat(onlyReason())
                .as("the destination was kept, and the flight is at the origin")
                .isEqualTo(new EndpointTimeMoved(berlin(20, 18, 0), berlin(20, 15, 0), EndpointMove.MOVED_THE_SAME_DAY));
    }

    @Test
    void aChangeOfTheRideSpendsAnEarlierStillFine() {
        given(flightLandingAt(berlin(20, 18, 0)),
              ride(fromTheFlight(berlin(20, 18, 0)), toTheHotel(), berlin(20, 19, 30), berlin(20, 20, 15)),
              flightChangedToLand(berlin(20, 15, 0)),
              new TransferEndpointMoveAccepted(RIDE, TransferSide.ORIGIN, berlin(20, 15, 0)),
              new GroundTransferChanged(RIDE,
                      "BER", "", new Address("", "Berlin", "", "", "DE", "Berlin"),
                      "", "Motel One Berlin-Alexanderplatz", HOTEL_ADDRESS,
                      berlin(20, 19, 30), berlin(20, 20, 15), "",
                      source(EndpointSource.Kind.FLIGHT_ARRIVAL, FLIGHT.id()),
                      source(EndpointSource.Kind.HOTEL, HOTEL.id()), berlin(20, 18, 0), null));

        assertThat(onlyReason())
                .as("the change carries its own time as planned, which replaces the kept one")
                .isEqualTo(new EndpointTimeMoved(berlin(20, 18, 0), berlin(20, 15, 0), EndpointMove.MOVED_THE_SAME_DAY));
    }

    @Test
    void oneEndOfOneRideCanBeLookedUp() {
        given(flightLandingAt(berlin(20, 18, 0)),
              ride(fromTheFlight(berlin(20, 18, 0)), toTheHotel(), berlin(20, 19, 30), berlin(20, 20, 15)),
              flightChangedToLand(berlin(20, 15, 0)));

        assertThat(projector.outdatedTransferEndpoint(RIDE, TransferSide.ORIGIN))
                .as("the origin is the outdated end")
                .isPresent()
                .map(OutdatedTransferEndpoint::side)
                .as("and it is that end's report")
                .hasValue(TransferSide.ORIGIN);
        assertThat(projector.outdatedTransferEndpoint(RIDE, TransferSide.DESTINATION))
                .as("the hotel end is fine")
                .isEmpty();
    }

    @Test
    void anEndsSourceIsKnownWhileTheRideIsPlanned() {
        given(ride(fromTheFlight(berlin(20, 18, 0)), toTheHotel(), berlin(20, 19, 30), berlin(20, 20, 15)));

        assertThat(projector.endpointSource(RIDE, TransferSide.DESTINATION))
                .as("the destination was picked from the hotel")
                .hasValue(source(EndpointSource.Kind.HOTEL, HOTEL.id()));

        given(new GroundTransferCancelled(RIDE));

        assertThat(projector.endpointSource(RIDE, TransferSide.DESTINATION))
                .as("a cancelled ride has no ends")
                .isEmpty();
    }

    // --- Fixtures -------------------------------------------------------------------------------

    /** One end of a ride, as the plan form writes it. */
    private record End(String airportCode, String name, Address address,
                       EndpointSource source, ZonedTimestamp timeAsPlanned) {
    }

    private static End toTheHotel() {
        return new End("", "Motel One Berlin-Alexanderplatz", HOTEL_ADDRESS,
                       source(EndpointSource.Kind.HOTEL, HOTEL.id()), null);
    }

    private static End fromTheHotel() {
        return toTheHotel();
    }

    private static End fromTheFlight(ZonedTimestamp lands) {
        return new End("BER", "", new Address("", "Berlin", "", "", "DE", "Berlin"),
                       source(EndpointSource.Kind.FLIGHT_ARRIVAL, FLIGHT.id()), lands);
    }

    private static End toTheFlight(ZonedTimestamp departs) {
        return new End("BER", "", new Address("", "Berlin", "", "", "DE", "Berlin"),
                       source(EndpointSource.Kind.FLIGHT_DEPARTURE, FLIGHT.id()), departs);
    }

    private static End fromTheTrain(ZonedTimestamp arrives) {
        return new End("", "Berlin Hbf", new Address("", "Berlin", "", "", "DE", "Berlin"),
                       source(EndpointSource.Kind.TRAIN_ARRIVAL, TRAIN.id()), arrives);
    }

    private static End toTheConference(ZonedTimestamp starts) {
        return new End("", "Dev Summit venue", MITTE_HALL,
                       source(EndpointSource.Kind.CONFERENCE, CONFERENCE.id()), starts);
    }

    private static End toTheGathering(ZonedTimestamp starts) {
        return new End("", "Mitte Hall", MITTE_HALL, source(EndpointSource.Kind.GATHERING, GATHERING.id()), starts);
    }

    private static EndpointSource source(EndpointSource.Kind kind, UUID id) {
        return EndpointSources.of(kind, id);
    }

    private static GroundTransferPlanned ride(End from, End to, ZonedTimestamp departs, ZonedTimestamp arrives) {
        return rideWithId(RIDE, from, to, departs, arrives);
    }

    private static GroundTransferPlanned rideWithId(GroundTransferId id, End from, End to,
                                                    ZonedTimestamp departs, ZonedTimestamp arrives) {
        return new GroundTransferPlanned(id,
                from.airportCode(), from.name(), from.address(),
                to.airportCode(), to.name(), to.address(),
                departs, arrives, "",
                from.source(), to.source(), from.timeAsPlanned(), to.timeAsPlanned());
    }

    private static HotelBooked hotelBooked(ZonedTimestamp checkIn, ZonedTimestamp checkOut) {
        return new HotelBooked(HOTEL, "Motel One Berlin-Alexanderplatz", HOTEL_ADDRESS, checkIn, checkOut,
                               BookingIntent.FINAL, "", null);
    }

    private static HotelChanged hotelChanged(ZonedTimestamp checkIn, ZonedTimestamp checkOut) {
        return new HotelChanged(HOTEL, "Motel One Berlin-Alexanderplatz", HOTEL_ADDRESS, checkIn, checkOut,
                                BookingIntent.FINAL, "", null);
    }

    private static FlightBooked flightLandingAt(ZonedTimestamp lands) {
        return new FlightBooked(FLIGHT, "LH", "1234", AirportCode.of("FRA"), hoursFrom(lands, -1),
                                AirportCode.of("BER"), lands);
    }

    private static FlightBooked flightDepartingAt(ZonedTimestamp departs) {
        return new FlightBooked(FLIGHT, "LH", "1234", AirportCode.of("BER"), departs,
                                AirportCode.of("FRA"), hoursFrom(departs, 1));
    }

    private static FlightChanged flightChangedToLand(ZonedTimestamp lands) {
        return new FlightChanged(FLIGHT, "LH", "1234", AirportCode.of("FRA"), hoursFrom(lands, -1),
                                 AirportCode.of("BER"), lands, "schedule change");
    }

    private static TrainBooked trainArrivingAt(ZonedTimestamp arrives) {
        return new TrainBooked(TRAIN, HAMBURG_HBF, hoursFrom(arrives, -2), HBF, arrives, "ICE 571");
    }

    private static ZonedTimestamp hoursFrom(ZonedTimestamp moment, int hours) {
        return ZonedTimestamp.fromLocal(moment.localDateTime().plusHours(hours), BERLIN);
    }

    private static ConferencePlanned conferencePlanned(ZonedTimestamp starts, ZonedTimestamp ends) {
        return new ConferencePlanned(CONFERENCE, "Dev Summit", starts, ends, "Dev Summit venue", MITTE_HALL);
    }

    private static GatheringPlanned gatheringPlanned(String venue, Address address,
                                                     ZonedTimestamp starts, ZonedTimestamp ends) {
        return new GatheringPlanned(GATHERING, "Berlin Crafters Meetup", venue, address, starts, ends, false, "");
    }

    private static GatheringChanged gatheringChanged(String title, String venue, Address address,
                                                     ZonedTimestamp starts, ZonedTimestamp ends) {
        return new GatheringChanged(GATHERING, title, venue, address, starts, ends, false, "");
    }

    private static ZonedTimestamp berlin(int day, int hour, int minute) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 11, day, hour, minute), BERLIN);
    }

    private OutdatedTransferEndpoint.Reason onlyReason() {
        assertThat(projector.outdatedTransferEndpoints())
                .as("exactly one end outdated")
                .hasSize(1);
        return projector.outdatedTransferEndpoints().getFirst().reason();
    }

    private void given(Event... history) {
        projector.handle(Stream.of(history).map(OutdatedTransferEndpointsTest::stored));
    }

    private static StoredEvent stored(Event event) {
        return new StoredEvent(1, event.getClass(), UUID.randomUUID(),
                Instant.parse("2026-01-01T00:00:00Z"), event, UUID.randomUUID());
    }
}
