package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.Event;
import dev.ted.jittertravel.domain.FlightId;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.GroundTransferPlanned;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import dev.ted.jittertravel.infrastructure.StoredEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class GroundTransferDetailsViewProjectorTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Address AIRPORT = new Address("", "Berlin", "", "", "DE", "Berlin");
    private static final Address HOTEL = new Address("Wallstr. 23", "Berlin", "", "10179", "DE", "Berlin");
    private static final String FLIGHT = "11111111-1111-1111-1111-111111111111";
    private static final String STAY = "22222222-2222-2222-2222-222222222222";

    private final GroundTransferId transferId = GroundTransferId.random();

    @Test
    void eachEndCarriesTheTokenOfTheOptionItWasPickedFrom() {
        GroundTransferDetailsViewProjector projector = new GroundTransferDetailsViewProjector();

        projector.handle(Stream.of(stored(planned(
                new EndpointSource.FlightArrival(FlightId.of(UUID.fromString(FLIGHT))),
                new EndpointSource.Hotel(HotelBookingId.of(UUID.fromString(STAY)))))));

        assertThat(projector.findById(transferId))
                .as("transfer " + transferId)
                .isPresent()
                .map(GroundTransferDetailsView::originToken)
                .as("the flight's airport and the leg, as its option carries them")
                .hasValue("airport:BER:" + FLIGHT);
        assertThat(projector.findById(transferId))
                .isPresent()
                .map(GroundTransferDetailsView::destinationToken)
                .hasValue("hotel:" + STAY);
    }

    @Test
    void anEndPointingAtNothingHasNoToken() {
        GroundTransferDetailsViewProjector projector = new GroundTransferDetailsViewProjector();

        projector.handle(Stream.of(stored(planned(EndpointSource.NONE, EndpointSource.NONE))));

        assertThat(projector.findById(transferId))
                .isPresent()
                .map(GroundTransferDetailsView::originToken)
                .as("blank, so the Change form's select opens on Choose a place")
                .hasValue("");
    }

    private GroundTransferPlanned planned(EndpointSource origin, EndpointSource destination) {
        return new GroundTransferPlanned(transferId,
                "BER", "", AIRPORT,
                "", "Leonardo Hotel Berlin Mitte", HOTEL,
                at(19, 30), at(20, 15), "",
                origin, destination, null, null);
    }

    private static ZonedTimestamp at(int hour, int minute) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 11, 20, hour, minute), BERLIN);
    }

    private static StoredEvent stored(Event event) {
        return new StoredEvent(1, event.getClass(), UUID.randomUUID(),
                Instant.parse("2026-01-01T00:00:00Z"), event, UUID.randomUUID());
    }
}
