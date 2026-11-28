package dev.ted.jittertravel.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EndpointSourceTest {

    @Test
    void aNullIdIsTheEmptyId() {
        assertThat(new EndpointSource(EndpointSource.Kind.NONE, null))
                .as("no null Strings in the domain")
                .isEqualTo(EndpointSource.NONE);
    }

    @Test
    void aKindIsRequired() {
        assertThatThrownBy(() -> new EndpointSource(null, "88888888-8888-8888-8888-888888888888"))
                .isInstanceOf(NullPointerException.class);
    }

    /** SoCraTes-shaped: Aug 27 to Aug 30, in Berlin's zone. */
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final TransferEndpointWindow AUG_27_TO_30 = new TransferEndpointWindow(
            ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 8, 27, 9, 0), BERLIN),
            ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 8, 30, 13, 0), BERLIN));

    @ParameterizedTest
    @EnumSource(value = EndpointSource.Kind.class, names = {"HOTEL", "GATHERING", "CONFERENCE", "PRIVATE_EVENT"})
    void aHotelOrEventExcludesExactlyTheDaysOutsideItsOwn(EndpointSource.Kind kind) {
        EndpointSource source = new EndpointSource(kind, "some-id");

        assertThat(source.excludesDay(AUG_27_TO_30, LocalDate.of(2026, 8, 26)))
                .as("the day before it starts: no margin")
                .isTrue();
        assertThat(source.excludesDay(AUG_27_TO_30, LocalDate.of(2026, 8, 27)))
                .as("its first day")
                .isFalse();
        assertThat(source.excludesDay(AUG_27_TO_30, LocalDate.of(2026, 8, 30)))
                .as("its last day")
                .isFalse();
        assertThat(source.excludesDay(AUG_27_TO_30, LocalDate.of(2026, 8, 31)))
                .as("the day after it ends: no margin")
                .isTrue();
        assertThat(source.excludesDay(null, LocalDate.of(2026, 8, 26)))
                .as("days not known exclude nothing")
                .isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = EndpointSource.Kind.class,
                names = {"NONE", "FLIGHT_ARRIVAL", "FLIGHT_DEPARTURE", "TRAIN_ARRIVAL", "TRAIN_DEPARTURE"})
    void aLegOrABareAirportIsNeverHeldToADay(EndpointSource.Kind kind) {
        assertThat(new EndpointSource(kind, "some-id").excludesDay(AUG_27_TO_30, LocalDate.of(2026, 9, 15)))
                .as("a leg is held to its time instead, and an overnight landing is ridden from the next day")
                .isFalse();
    }

    private static ZonedTimestamp berlin(int day, int hour, int minute) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 11, day, hour, minute), BERLIN);
    }

    @Test
    void aLegIsPlannedAroundItsOwnMomentWhicheverSideItIsOn() {
        var landing = TransferEndpointWindow.at(berlin(20, 18, 0));

        assertThat(new EndpointSource(EndpointSource.Kind.FLIGHT_ARRIVAL, "f").momentFor(TransferSide.ORIGIN, landing))
                .isEqualTo(berlin(20, 18, 0));
        assertThat(new EndpointSource(EndpointSource.Kind.TRAIN_DEPARTURE, "t").momentFor(TransferSide.DESTINATION, landing))
                .isEqualTo(berlin(20, 18, 0));
    }

    @Test
    void anEventIsPlannedAroundItsEndWhenRiddenFromAndItsStartWhenRiddenTo() {
        var meetup = new TransferEndpointWindow(berlin(20, 18, 30), berlin(20, 21, 0));
        EndpointSource gathering = new EndpointSource(EndpointSource.Kind.GATHERING, "g");

        assertThat(gathering.momentFor(TransferSide.ORIGIN, meetup))
                .as("a ride from the meetup leaves when it ends")
                .isEqualTo(berlin(20, 21, 0));
        assertThat(gathering.momentFor(TransferSide.DESTINATION, meetup))
                .as("a ride to it arrives for its start")
                .isEqualTo(berlin(20, 18, 30));
    }

    @Test
    void aHotelABareAirportAndAnUnknownWindowAreNotPlannedAroundAnyTime() {
        var stay = new TransferEndpointWindow(berlin(20, 15, 0), berlin(23, 11, 0));

        assertThat(new EndpointSource(EndpointSource.Kind.HOTEL, "h").momentFor(TransferSide.DESTINATION, stay))
                .as("a hotel is held to its days")
                .isNull();
        assertThat(EndpointSource.NONE.momentFor(TransferSide.ORIGIN, stay))
                .isNull();
        assertThat(new EndpointSource(EndpointSource.Kind.FLIGHT_ARRIVAL, "f").momentFor(TransferSide.ORIGIN, null))
                .isNull();
    }

    @Test
    void aRideIsContradictedOnlyByALegOnTheWrongSideOfIt() {
        ZonedTimestamp lands = berlin(20, 18, 0);
        EndpointSource arrival = new EndpointSource(EndpointSource.Kind.FLIGHT_ARRIVAL, "f");
        EndpointSource departure = new EndpointSource(EndpointSource.Kind.TRAIN_DEPARTURE, "t");

        assertThat(arrival.isContradictedBy(lands, berlin(20, 17, 59), berlin(20, 19, 0)))
                .as("leaving a minute before landing")
                .isTrue();
        assertThat(arrival.isContradictedBy(lands, berlin(20, 18, 0), berlin(20, 19, 0)))
                .as("leaving exactly as it lands")
                .isFalse();
        assertThat(departure.isContradictedBy(lands, berlin(20, 17, 0), berlin(20, 18, 1)))
                .as("arriving a minute after it leaves")
                .isTrue();
        assertThat(departure.isContradictedBy(lands, berlin(20, 17, 0), berlin(20, 18, 0)))
                .as("arriving exactly as it leaves")
                .isFalse();
        assertThat(new EndpointSource(EndpointSource.Kind.GATHERING, "g")
                           .isContradictedBy(lands, berlin(20, 17, 0), berlin(20, 19, 0)))
                .as("an event is not held to its time this way")
                .isFalse();
        assertThat(arrival.isContradictedBy(null, berlin(20, 17, 0), berlin(20, 19, 0)))
                .as("no moment known, nothing to contradict")
                .isFalse();
    }

    /** Ted's own example: LH 1234 planned at 6:00 PM. */
    @Test
    void aMoveOfMoreThanTwoHoursEitherWayIsTooFar() {
        EndpointSource flight = new EndpointSource(EndpointSource.Kind.FLIGHT_ARRIVAL, "f");
        ZonedTimestamp planned = berlin(20, 18, 0);

        assertThat(flight.hasMovedTooFar(planned, berlin(20, 15, 0)))
                .as("3 hours earlier")
                .isTrue();
        assertThat(flight.hasMovedTooFar(planned, berlin(20, 16, 0)))
                .as("exactly 2 hours earlier is still the same ride")
                .isFalse();
        assertThat(flight.hasMovedTooFar(planned, berlin(20, 15, 59)))
                .as("2 hours and a minute earlier")
                .isTrue();
        assertThat(flight.hasMovedTooFar(planned, berlin(20, 20, 1)))
                .as("2 hours and a minute later")
                .isTrue();
        assertThat(flight.hasMovedTooFar(planned, berlin(20, 20, 0)))
                .as("exactly 2 hours later")
                .isFalse();
    }

    @Test
    void anEventMovesTooFarButAHotelOrAnUnplannedTimeNever() {
        ZonedTimestamp planned = berlin(20, 18, 30);

        assertThat(new EndpointSource(EndpointSource.Kind.PRIVATE_EVENT, "p").hasMovedTooFar(planned, berlin(20, 21, 0)))
                .as("D2b covers events too")
                .isTrue();
        assertThat(new EndpointSource(EndpointSource.Kind.HOTEL, "h").hasMovedTooFar(planned, berlin(20, 23, 0)))
                .as("a hotel is held to its days only")
                .isFalse();
        assertThat(new EndpointSource(EndpointSource.Kind.TRAIN_ARRIVAL, "t").hasMovedTooFar(null, berlin(20, 23, 0)))
                .as("a ride recorded before D2b is never checked for a move")
                .isFalse();
    }

    /** LH 1234 planned to land Fri Nov 20 at 6:00 PM, the ride leaving at 7:30 PM. */
    @Test
    void aMoveIsClassifiedAgainstTheRide() {
        EndpointSource flight = new EndpointSource(EndpointSource.Kind.FLIGHT_ARRIVAL, "f");
        ZonedTimestamp planned = berlin(20, 18, 0);
        ZonedTimestamp departs = berlin(20, 19, 30);
        ZonedTimestamp arrives = berlin(20, 20, 15);

        assertThat(flight.moveOf(planned, berlin(20, 16, 0), departs, arrives))
                .as("two hours earlier")
                .isEqualTo(EndpointMove.WITHIN_TWO_HOURS);
        assertThat(flight.moveOf(planned, berlin(20, 19, 31), departs, arrives))
                .as("a minute after the ride leaves, though only 1 h 31 later")
                .isEqualTo(EndpointMove.NO_LONGER_FITS_THE_RIDE);
        assertThat(flight.moveOf(planned, berlin(20, 11, 0), departs, arrives))
                .as("seven hours earlier, the same day")
                .isEqualTo(EndpointMove.MOVED_THE_SAME_DAY);
        assertThat(flight.moveOf(planned, berlin(19, 23, 0), departs, arrives))
                .as("the evening before")
                .isEqualTo(EndpointMove.MOVED_TO_ANOTHER_DAY);
    }

    /** The edge Ted accepted: a short move across midnight is still another day. */
    @Test
    void aMoveAcrossMidnightIsAnotherDayHoweverShort() {
        EndpointSource flight = new EndpointSource(EndpointSource.Kind.FLIGHT_ARRIVAL, "f");

        assertThat(flight.moveOf(berlin(20, 0, 30), berlin(19, 22, 0), berlin(20, 1, 0), berlin(20, 1, 45)))
                .isEqualTo(EndpointMove.MOVED_TO_ANOTHER_DAY);
    }

    @Test
    void onlyAMoveTheSameDayCanBeKeptAsItIs() {
        assertThat(EndpointMove.MOVED_THE_SAME_DAY.canBeKeptAsItIs())
                .isTrue();
        assertThat(EndpointMove.MOVED_TO_ANOTHER_DAY.canBeKeptAsItIs())
                .as("a ride waiting a day is almost certainly a mistake")
                .isFalse();
        assertThat(EndpointMove.NO_LONGER_FITS_THE_RIDE.canBeKeptAsItIs())
                .isFalse();
        assertThat(EndpointMove.WITHIN_TWO_HOURS.canBeKeptAsItIs())
                .as("nothing to keep")
                .isFalse();
    }

    @Test
    void aTransferPlannedWithoutSourcesPointsAtNothing() {
        GroundTransferPlanned planned = new GroundTransferPlanned(
                GroundTransferId.random(), "DEN", "", new Address("", "Denver", "", "", "US", "Denver"),
                "", "Marriott Lone Tree", new Address("", "Lone Tree", "CO", "", "US", "Lone Tree"),
                null, null, "", null, null, null, null);

        assertThat(planned.originSource())
                .as("a stored payload from before the field binds null, which means no source")
                .isEqualTo(EndpointSource.NONE);
        assertThat(planned.destinationSource())
                .isEqualTo(EndpointSource.NONE);
    }
}
