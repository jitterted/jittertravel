package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.Event;
import dev.ted.jittertravel.domain.FlightId;
import dev.ted.jittertravel.domain.GroundTransferCancelled;
import dev.ted.jittertravel.domain.GroundTransferChanged;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.GroundTransferPlanned;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import dev.ted.jittertravel.infrastructure.StoredEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Which rides point at a hotel, leg or event (plan D7, M2): what a cancel page lists. Plan, change
 * and cancel, as the plan's test list asks, plus the two things the page depends on: which way each
 * ride goes, and that a ride already over is not listed.
 */
class TransfersByEndpointProjectorTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Address AIRPORT = new Address("", "Berlin", "", "", "DE", "Berlin");
    private static final Address HOTEL = new Address("Wallstr. 23", "Berlin", "", "10179", "DE", "Berlin");
    private static final Address OTHER_HOTEL = new Address("Alexanderplatz 1", "Berlin", "", "10178", "DE", "Berlin");
    private static final Instant BEFORE_THE_TRIP = Instant.parse("2026-11-01T00:00:00Z");

    private static final EndpointSource.Hotel LEONARDO =
            new EndpointSource.Hotel(HotelBookingId.of(UUID.fromString("22222222-2222-2222-2222-222222222222")));
    private static final EndpointSource.Hotel MOTEL_ONE =
            new EndpointSource.Hotel(HotelBookingId.of(UUID.fromString("33333333-3333-3333-3333-333333333333")));
    private static final EndpointSource.FlightArrival LH_1234 =
            new EndpointSource.FlightArrival(FlightId.of(UUID.fromString("11111111-1111-1111-1111-111111111111")));

    private final TransfersByEndpointProjector projector = new TransfersByEndpointProjector();
    private final AtomicLong sequence = new AtomicLong();
    private final GroundTransferId toTheHotel = GroundTransferId.random();
    private final GroundTransferId fromTheHotel = GroundTransferId.random();

    @Test
    void aPlannedRideIsListedUnderEachThingItWasPickedFrom() {
        projector.handle(Stream.of(stored(planned(toTheHotel, LH_1234, LEONARDO, 20))));

        assertThat(projector.transfersReferencing(Set.of(LEONARDO), BEFORE_THE_TRIP))
                .singleElement()
                .isEqualTo(new ReferencingTransfer(toTheHotel, "BER → Leonardo Hotel Berlin Mitte",
                        at(20, 19, 30), Set.of(TransferSide.DESTINATION)));
        assertThat(projector.transfersReferencing(Set.of(LH_1234), BEFORE_THE_TRIP))
                .singleElement()
                .extracting(ReferencingTransfer::sides)
                .as("the flight is the ride's origin")
                .isEqualTo(Set.of(TransferSide.ORIGIN));
    }

    @Test
    void ridesToAndFromTheSameThingAreListedSoonestFirstWithTheirOwnSides() {
        projector.handle(Stream.of(
                stored(planned(fromTheHotel, LEONARDO, EndpointSource.NONE, 23)),
                stored(planned(toTheHotel, LH_1234, LEONARDO, 20))));

        assertThat(projector.transfersReferencing(Set.of(LEONARDO), BEFORE_THE_TRIP))
                .extracting(ReferencingTransfer::groundTransferId, ReferencingTransfer::sides)
                .containsExactly(
                        tuple(toTheHotel, Set.of(TransferSide.DESTINATION)),
                        tuple(fromTheHotel, Set.of(TransferSide.ORIGIN)));
    }

    /** Two rides leaving at the same minute keep one order on every page load, by their ids. */
    @Test
    void ridesLeavingAtTheSameTimeAreOrderedByTheirIds() {
        GroundTransferId first = GroundTransferId.of(UUID.fromString("00000000-0000-0000-0000-000000000001"));
        GroundTransferId second = GroundTransferId.of(UUID.fromString("00000000-0000-0000-0000-000000000002"));
        projector.handle(Stream.of(
                stored(planned(second, LH_1234, LEONARDO, 20)),
                stored(planned(first, LH_1234, LEONARDO, 20))));

        assertThat(projector.transfersReferencing(Set.of(LEONARDO), BEFORE_THE_TRIP))
                .extracting(ReferencingTransfer::groundTransferId)
                .containsExactly(first, second);
    }

    @Test
    void aChangeMovesTheRideFromTheOldThingToTheNewOne() {
        projector.handle(Stream.of(
                stored(planned(toTheHotel, LH_1234, LEONARDO, 20)),
                stored(changed(toTheHotel, LH_1234, MOTEL_ONE))));

        assertThat(projector.transfersReferencing(Set.of(LEONARDO), BEFORE_THE_TRIP))
                .as("the old hotel no longer has the ride")
                .isEmpty();
        assertThat(projector.transfersReferencing(Set.of(MOTEL_ONE), BEFORE_THE_TRIP))
                .singleElement()
                .extracting(ReferencingTransfer::route)
                .isEqualTo("BER → Motel One Berlin-Alexanderplatz");
    }

    @Test
    void aCancelledRideIsNoLongerListed() {
        projector.handle(Stream.of(
                stored(planned(toTheHotel, LH_1234, LEONARDO, 20)),
                stored(new GroundTransferCancelled(toTheHotel))));

        assertThat(projector.transfersReferencing(Set.of(LEONARDO, LH_1234), BEFORE_THE_TRIP))
                .isEmpty();
    }

    /** The page says Schedule Problems will list it, which stops being true once the ride is over. */
    @Test
    void aRideThatHasArrivedIsNotListedButOneStillUnderwayIs() {
        projector.handle(Stream.of(stored(planned(toTheHotel, LH_1234, LEONARDO, 20))));

        assertThat(projector.transfersReferencing(Set.of(LEONARDO), at(20, 20, 15).utc()))
                .as("arriving this very moment, still listed")
                .hasSize(1);
        assertThat(projector.transfersReferencing(Set.of(LEONARDO), at(20, 20, 16).utc()))
                .as("a minute after it arrived")
                .isEmpty();
    }

    @Test
    void aRidePickedFromNothingIsNeverListed() {
        projector.handle(Stream.of(stored(planned(toTheHotel, EndpointSource.NONE, EndpointSource.NONE, 20))));

        assertThat(projector.transfersReferencing(Set.of(LEONARDO, LH_1234), BEFORE_THE_TRIP))
                .isEmpty();
    }

    private static GroundTransferPlanned planned(GroundTransferId id, EndpointSource origin,
                                                 EndpointSource destination, int day) {
        boolean fromTheHotel = origin instanceof EndpointSource.Hotel;
        return new GroundTransferPlanned(id,
                fromTheHotel ? "" : "BER", fromTheHotel ? "Leonardo Hotel Berlin Mitte" : "", fromTheHotel ? HOTEL : AIRPORT,
                fromTheHotel ? "BER" : "", fromTheHotel ? "" : "Leonardo Hotel Berlin Mitte", fromTheHotel ? AIRPORT : HOTEL,
                at(day, 19, 30), at(day, 20, 15), "",
                origin, destination, null, null);
    }

    private static GroundTransferChanged changed(GroundTransferId id, EndpointSource origin, EndpointSource destination) {
        return new GroundTransferChanged(id,
                "BER", "", AIRPORT,
                "", "Motel One Berlin-Alexanderplatz", OTHER_HOTEL,
                at(20, 19, 30), at(20, 20, 15), "",
                origin, destination, null, null);
    }

    private static ZonedTimestamp at(int day, int hour, int minute) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 11, day, hour, minute), BERLIN);
    }

    private StoredEvent stored(Event event) {
        return new StoredEvent(sequence.incrementAndGet(), event.getClass(), UUID.randomUUID(),
                Instant.parse("2026-01-01T00:00:00Z"), event, UUID.randomUUID());
    }
}
