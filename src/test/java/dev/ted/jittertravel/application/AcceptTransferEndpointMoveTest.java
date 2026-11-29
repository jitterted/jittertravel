package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.AirportCode;
import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.DecisionContext;
import dev.ted.jittertravel.domain.DomainCommand;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.Event;
import dev.ted.jittertravel.domain.FlightBooked;
import dev.ted.jittertravel.domain.FlightChanged;
import dev.ted.jittertravel.domain.FlightId;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.GroundTransferPlanned;
import dev.ted.jittertravel.domain.HotelBooked;
import dev.ted.jittertravel.domain.HotelBookingCancelled;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.NoEndpointMoveToAccept;
import dev.ted.jittertravel.domain.StaticAirportCityResolver;
import dev.ted.jittertravel.domain.TransferEndpointMoveAccepted;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import dev.ted.jittertravel.infrastructure.StoredEvent;
import dev.ted.jittertravel.web.AcceptTransferEndpointMoveRequest;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Still fine through the real service and a real {@link ScheduleGapProjector}: the facts the command
 * decides on are the ones the schedule reports, for the end that was asked about.
 */
class AcceptTransferEndpointMoveTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final GroundTransferId RIDE = GroundTransferId.random();
    private static final FlightId FLIGHT = FlightId.random();
    private static final HotelBookingId HOTEL = HotelBookingId.random();
    private static final Address BERLIN_AIRPORT = new Address("", "Berlin", "", "", "DE", "Berlin");
    private static final Address HOTEL_ADDRESS = new Address("Wallstr. 23", "Berlin", "", "10179", "DE", "Berlin");

    private final ScheduleGapProjector projector = new ScheduleGapProjector(new StaticAirportCityResolver());
    private final RecordingCommandExecutor executor = new RecordingCommandExecutor();
    private final AcceptTransferEndpointMove acceptTransferEndpointMove =
            new AcceptTransferEndpointMove(executor, projector);

    @Test
    void aSameDayMoveIsKeptAtTheMomentTheScheduleReports() {
        given(hotelBooked(), flightBookedToLand(berlin(20, 18, 0)), rideFromTheFlightToTheHotel(),
              flightChangedToLand(berlin(20, 15, 0)));

        acceptTransferEndpointMove.accept(UUID.randomUUID(),
                new AcceptTransferEndpointMoveRequest(RIDE.id(), TransferSide.ORIGIN));

        assertThat(executor.emitted)
                .containsExactly(new TransferEndpointMoveAccepted(RIDE, TransferSide.ORIGIN, berlin(20, 15, 0)));
    }

    @Test
    void theOtherEndHasNothingToKeep() {
        given(hotelBooked(), flightBookedToLand(berlin(20, 18, 0)), rideFromTheFlightToTheHotel(),
              flightChangedToLand(berlin(20, 15, 0)));

        assertThatThrownBy(() -> acceptTransferEndpointMove.accept(UUID.randomUUID(),
                new AcceptTransferEndpointMoveRequest(RIDE.id(), TransferSide.DESTINATION)))
                .as("the hotel end is fine")
                .isInstanceOf(NoEndpointMoveToAccept.class);
    }

    @Test
    void anEndReportedForSomethingMoreSeriousHasNothingToKeep() {
        given(hotelBooked(), flightBookedToLand(berlin(20, 18, 0)), rideFromTheFlightToTheHotel(),
              new HotelBookingCancelled(HOTEL, ""));

        assertThatThrownBy(() -> acceptTransferEndpointMove.accept(UUID.randomUUID(),
                new AcceptTransferEndpointMoveRequest(RIDE.id(), TransferSide.DESTINATION)))
                .as("a cancelled hotel is not a moved time")
                .isInstanceOf(NoEndpointMoveToAccept.class);
    }

    @Test
    void aMoveOntoAnotherDayIsRefused() {
        given(hotelBooked(), flightBookedToLand(berlin(20, 18, 0)), rideFromTheFlightToTheHotel(),
              flightChangedToLand(berlin(19, 18, 0)));

        assertThatThrownBy(() -> acceptTransferEndpointMove.accept(UUID.randomUUID(),
                new AcceptTransferEndpointMoveRequest(RIDE.id(), TransferSide.ORIGIN)))
                .isInstanceOf(NoEndpointMoveToAccept.class);
    }

    private static HotelBooked hotelBooked() {
        return new HotelBooked(HOTEL, "Leonardo Hotel Berlin Mitte", HOTEL_ADDRESS,
                               berlin(20, 15, 0), berlin(23, 11, 0), BookingIntent.FINAL, "", null);
    }

    private static FlightBooked flightBookedToLand(ZonedTimestamp lands) {
        return new FlightBooked(FLIGHT, "LH", "1234", AirportCode.of("FRA"), anHourBefore(lands),
                                AirportCode.of("BER"), lands);
    }

    private static FlightChanged flightChangedToLand(ZonedTimestamp lands) {
        return new FlightChanged(FLIGHT, "LH", "1234", AirportCode.of("FRA"), anHourBefore(lands),
                                 AirportCode.of("BER"), lands, "schedule change");
    }

    private static ZonedTimestamp anHourBefore(ZonedTimestamp moment) {
        return ZonedTimestamp.fromLocal(moment.localDateTime().minusHours(1), BERLIN);
    }

    private static GroundTransferPlanned rideFromTheFlightToTheHotel() {
        return new GroundTransferPlanned(RIDE,
                "BER", "", BERLIN_AIRPORT,
                "", "Leonardo Hotel Berlin Mitte", HOTEL_ADDRESS,
                berlin(20, 19, 30), berlin(20, 20, 15), "",
                new EndpointSource.FlightArrival(FLIGHT), new EndpointSource.Hotel(HOTEL),
                berlin(20, 18, 0), null);
    }

    private void given(Event... history) {
        projector.handle(Stream.of(history).map(AcceptTransferEndpointMoveTest::stored));
    }

    private static StoredEvent stored(Event event) {
        return new StoredEvent(1, event.getClass(), UUID.randomUUID(),
                Instant.parse("2026-01-01T00:00:00Z"), event, UUID.randomUUID());
    }

    private static ZonedTimestamp berlin(int day, int hour, int minute) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 11, day, hour, minute), BERLIN);
    }

    /**
     * A spy: records what the service emitted, and runs the command against the context it was
     * given, so a refusal propagates exactly as it would in production.
     */
    private static final class RecordingCommandExecutor extends CommandExecutor {
        private List<Event> emitted = List.of();

        RecordingCommandExecutor() {
            super(null, null);
        }

        @Override
        public <C extends DecisionContext> void execute(UUID commandId, Object request, C context,
                                                        DomainCommand<C> command) {
            this.emitted = List.copyOf(command.execute(context).toList());
        }
    }
}
