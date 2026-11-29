package dev.ted.jittertravel.domain;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Still fine (D2d) refuses what the page would not offer: the rule is {@link EndpointSource#moveOf}
 * and {@link EndpointMove#canBeKeptAsItIs()}, so each move it decides is a case here.
 */
class AcceptTransferEndpointMoveCommandTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final GroundTransferId RIDE = GroundTransferId.of(UUID.fromString("77777777-7777-7777-7777-777777777777"));
    private static final EndpointSource FLIGHT_ARRIVAL =
            new EndpointSource.FlightArrival(FlightId.of(UUID.fromString("88888888-8888-8888-8888-888888888888")));

    // The ride leaves BER at 7:30 PM and gets to the hotel at 8:15 PM.
    private static final ZonedTimestamp DEPARTS = berlin(20, 19, 30);
    private static final ZonedTimestamp ARRIVES = berlin(20, 20, 15);

    private final AcceptTransferEndpointMoveCommand command =
            new AcceptTransferEndpointMoveCommand(RIDE, TransferSide.ORIGIN);

    @Test
    void aSameDayMoveTheRideStillFitsIsKeptAtItsNewMoment() {
        AcceptTransferEndpointMoveContext landedEarlier = new AcceptTransferEndpointMoveContext(
                FLIGHT_ARRIVAL, berlin(20, 18, 0), berlin(20, 15, 0), DEPARTS, ARRIVES);

        assertThat(command.execute(landedEarlier))
                .as("the 3:00 PM landing is what the origin is planned around now")
                .containsExactly(new TransferEndpointMoveAccepted(RIDE, TransferSide.ORIGIN, berlin(20, 15, 0)));
    }

    @Test
    void aMoveOntoAnotherDayIsRefused() {
        AcceptTransferEndpointMoveContext landedTheDayBefore = new AcceptTransferEndpointMoveContext(
                FLIGHT_ARRIVAL, berlin(20, 18, 0), berlin(19, 18, 0), DEPARTS, ARRIVES);

        assertThatThrownBy(() -> command.execute(landedTheDayBefore))
                .as("a ride waiting a day for its flight is not one tap to keep")
                .isInstanceOf(NoEndpointMoveToAccept.class);
    }

    @Test
    void aMoveToTheWrongSideOfTheRideIsRefused() {
        AcceptTransferEndpointMoveContext landsAfterTheRideLeaves = new AcceptTransferEndpointMoveContext(
                FLIGHT_ARRIVAL, berlin(20, 16, 0), berlin(20, 20, 0), DEPARTS, ARRIVES);

        assertThatThrownBy(() -> command.execute(landsAfterTheRideLeaves))
                .isInstanceOf(NoEndpointMoveToAccept.class);
    }

    @Test
    void aMoveOfTwoHoursOrLessIsRefusedAsNothingToKeep() {
        AcceptTransferEndpointMoveContext movedTwoHours = new AcceptTransferEndpointMoveContext(
                FLIGHT_ARRIVAL, berlin(20, 18, 0), berlin(20, 16, 0), DEPARTS, ARRIVES);

        assertThatThrownBy(() -> command.execute(movedTwoHours))
                .isInstanceOf(NoEndpointMoveToAccept.class);
    }

    @Test
    void anEndWithNoMovedTimeIsRefused() {
        assertThatThrownBy(() -> command.execute(AcceptTransferEndpointMoveContext.nothingMoved()))
                .as("gone, fine again, or reported for something more serious")
                .isInstanceOf(NoEndpointMoveToAccept.class);
    }

    private static ZonedTimestamp berlin(int day, int hour, int minute) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 11, day, hour, minute), BERLIN);
    }
}
