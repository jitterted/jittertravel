package dev.ted.jittertravel.domain;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The change command applies exactly the plan command's rules (mockup ChangeGroundTransfer E), so
 * one case per rule here proves it calls them; their boundaries are {@link PlanGroundTransferCommandTest}'s.
 */
class ChangeGroundTransferCommandTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Address AIRPORT = new Address("", "Berlin", "", "", "DE", "Berlin");
    private static final Address HOTEL = new Address("Wallstraße 23", "Berlin", "", "10179", "DE", "Berlin");
    private static final ZonedTimestamp LANDS = at(18, 0);
    private static final GroundTransferId TRANSFER = GroundTransferId.random();
    private static final EndpointSource FLIGHT =
            new EndpointSource(EndpointSource.Kind.FLIGHT_ARRIVAL, UUID.randomUUID().toString());
    private static final EndpointSource STAY =
            new EndpointSource(EndpointSource.Kind.HOTEL, UUID.randomUUID().toString());
    private static final TransferEndpointWindow STAY_WINDOW =
            new TransferEndpointWindow(at(15, 0), ZonedTimestamp.fromLocal(
                    LocalDateTime.of(2026, 11, 23, 11, 0), BERLIN));

    @Test
    void recordsTheWholeRideOnTheSameTransfer() {
        ChangeGroundTransferCommand command = change(at(19, 30), at(20, 15),
                                                     TransferEndpointWindow.at(LANDS), STAY_WINDOW);

        List<GroundTransferChanged> events =
                command.execute(new ChangeGroundTransferContext(true)).toList();

        assertThat(events)
                .as("a full snapshot: the mode, both sources and the time the ride was planned "
                    + "around, or an edit silently clears them")
                .containsExactly(new GroundTransferChanged(TRANSFER,
                        "BER", "", AIRPORT,
                        "", "Leonardo Hotel Berlin Mitte", HOTEL,
                        at(19, 30), at(20, 15), "Taxi",
                        FLIGHT, STAY,
                        LANDS, null));
    }

    @Test
    void aTransferThatIsNotPlannedIsRefused() {
        ChangeGroundTransferCommand command = change(at(19, 30), at(20, 15),
                                                     TransferEndpointWindow.at(LANDS), STAY_WINDOW);

        assertThatThrownBy(() -> command.execute(new ChangeGroundTransferContext(false)).toList())
                .as("existence is state, so it is decided in execute and recorded")
                .isInstanceOf(GroundTransferNotFound.class);
    }

    @Test
    void anArrivalBeforeTheDepartureIsRefusedAsTheCommandIsBuilt() {
        assertThatThrownBy(() -> change(at(20, 15), at(19, 30),
                                        TransferEndpointWindow.at(LANDS), STAY_WINDOW))
                .isInstanceOf(InvalidGroundTransferTimeRange.class);
    }

    @Test
    void leavingBeforeTheFlightLandsIsRefusedAsTheCommandIsBuilt() {
        assertThatThrownBy(() -> change(at(17, 0), at(17, 45),
                                        TransferEndpointWindow.at(LANDS), STAY_WINDOW))
                .isInstanceOf(TransferDoesNotFitItsEnds.class);
    }

    @Test
    void aDateThatIsTheDayOfNeitherEndIsRefusedAsTheCommandIsBuilt() {
        TransferEndpointWindow lastWeek = TransferEndpointWindow.at(
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 11, 13, 18, 0), BERLIN));

        assertThatThrownBy(() -> new ChangeGroundTransferCommand(TRANSFER,
                "BER", "", AIRPORT, "", "Leonardo Hotel Berlin Mitte", HOTEL,
                at(19, 30), at(20, 15), "Taxi",
                EndpointSource.NONE, EndpointSource.NONE, lastWeek, null))
                .isInstanceOf(InvalidGroundTransferDate.class);
    }

    private static ChangeGroundTransferCommand change(ZonedTimestamp departs, ZonedTimestamp arrives,
                                                      TransferEndpointWindow originWindow,
                                                      TransferEndpointWindow destinationWindow) {
        return new ChangeGroundTransferCommand(TRANSFER,
                "BER", "", AIRPORT,
                "", "Leonardo Hotel Berlin Mitte", HOTEL,
                departs, arrives, "Taxi",
                FLIGHT, STAY, originWindow, destinationWindow);
    }

    private static ZonedTimestamp at(int hour, int minute) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 11, 20, hour, minute), BERLIN);
    }
}
