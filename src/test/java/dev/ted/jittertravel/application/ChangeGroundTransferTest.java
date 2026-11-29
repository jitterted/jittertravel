package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.AirportZoneResolver;
import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.DecisionContext;
import dev.ted.jittertravel.domain.DomainCommand;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.Event;
import dev.ted.jittertravel.domain.GatheringId;
import dev.ted.jittertravel.domain.GatheringPlanned;
import dev.ted.jittertravel.domain.GroundTransferCancelled;
import dev.ted.jittertravel.domain.GroundTransferChanged;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.GroundTransferNotFound;
import dev.ted.jittertravel.domain.GroundTransferPlanned;
import dev.ted.jittertravel.domain.HotelBooked;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.LocationZoneResolver;
import dev.ted.jittertravel.domain.StaticAirportCityResolver;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import dev.ted.jittertravel.infrastructure.StoredEvent;
import dev.ted.jittertravel.web.ChangeGroundTransferRequest;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The change form resolves its two picked ends exactly as the plan form does, and folds whether the
 * ride is still planned from the event stream (R1), the way {@link CancelGroundTransfer} does.
 */
class ChangeGroundTransferTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final GroundTransferId RIDE = GroundTransferId.random();
    private static final HotelBookingId MOTEL_ONE = HotelBookingId.random();
    private static final HotelBookingId LEONARDO = HotelBookingId.random();
    private static final GatheringId PALACE_TOUR = GatheringId.random();
    private static final Address PALACE = new Address("Maulbeerallee", "Potsdam", "", "14469", "DE", "Potsdam");
    private static final Address ALEXANDERPLATZ = new Address("Dircksenstr. 36", "Berlin", "", "10179", "DE", "Berlin");
    private static final Address MITTE = new Address("Wallstr. 23", "Berlin", "", "10179", "DE", "Berlin");

    private final AtomicLong sequence = new AtomicLong();
    private final HotelDetailsViewProjector hotelDetails = new HotelDetailsViewProjector();
    private final TrainDetailsViewProjector trainDetails = new TrainDetailsViewProjector();
    private final GatheringDetailsViewProjector gatheringDetails = new GatheringDetailsViewProjector();
    private final ConferenceProjector conferences = new ConferenceProjector();
    private final TransferEndpointProjector transferEndpoints =
            new TransferEndpointProjector(new StaticAirportCityResolver());
    private final GroundTransferEndpointResolver resolver = new GroundTransferEndpointResolver(
            hotelDetails, trainDetails, gatheringDetails, conferences,
            new StaticAirportCityResolver(), new AirportZoneResolver(),
            new LocationZoneResolver(), transferEndpoints);

    @Test
    void theRideIsChangedInPlaceToTheNewlyPickedEnd() {
        RecordingCommandExecutor executor = given(tourAndHotels(), stored(ride()));

        new ChangeGroundTransfer(executor, resolver).changeGroundTransfer(UUID.randomUUID(),
                RIDE.id().toString(), request("hotel:" + LEONARDO.id(), "  Taxi  "));

        assertThat(executor.emitted)
                .singleElement()
                .isInstanceOf(GroundTransferChanged.class);
        GroundTransferChanged changed = (GroundTransferChanged) executor.emitted.getFirst();
        assertThat(changed.groundTransferId())
                .as("the same ride, not a stranger planned under a new id")
                .isEqualTo(RIDE);
        assertThat(changed.destinationName())
                .isEqualTo("Leonardo Hotel Berlin Mitte");
        assertThat(changed.destinationSource())
                .as("the new end is watched from now on")
                .isEqualTo(new EndpointSource(EndpointSource.Kind.HOTEL, LEONARDO.id().toString()));
        assertThat(changed.originSource())
                .as("the end that was not touched is round-tripped, not cleared")
                .isEqualTo(new EndpointSource(EndpointSource.Kind.GATHERING, PALACE_TOUR.id().toString()));
        assertThat(changed.mode())
                .isEqualTo("Taxi");
        assertThat(changed.departsAt())
                .isEqualTo(berlin(20, 16, 0));
    }

    @Test
    void aRideChangedBeforeCanBeChangedAgain() {
        RecordingCommandExecutor executor = given(tourAndHotels(), stored(ride()), stored(changed()));

        new ChangeGroundTransfer(executor, resolver).changeGroundTransfer(UUID.randomUUID(),
                RIDE.id().toString(), request("hotel:" + LEONARDO.id(), ""));

        assertThat(executor.emitted)
                .hasSize(1);
    }

    @Test
    void aRideThatWasNeverPlannedIsRefused() {
        RecordingCommandExecutor executor = given(tourAndHotels());

        assertThatThrownBy(() -> new ChangeGroundTransfer(executor, resolver).changeGroundTransfer(
                UUID.randomUUID(), RIDE.id().toString(), request("hotel:" + LEONARDO.id(), "")))
                .isInstanceOf(GroundTransferNotFound.class);
    }

    @Test
    void aCancelledRideIsRefused() {
        RecordingCommandExecutor executor = given(tourAndHotels(), stored(ride()),
                                                  stored(new GroundTransferCancelled(RIDE)));

        assertThatThrownBy(() -> new ChangeGroundTransfer(executor, resolver).changeGroundTransfer(
                UUID.randomUUID(), RIDE.id().toString(), request("hotel:" + LEONARDO.id(), "")))
                .isInstanceOf(GroundTransferNotFound.class);
    }

    @Test
    void anotherRidesCancellationDoesNotRefuseThisOne() {
        RecordingCommandExecutor executor = given(tourAndHotels(), stored(ride()),
                stored(new GroundTransferCancelled(GroundTransferId.random())));

        new ChangeGroundTransfer(executor, resolver).changeGroundTransfer(UUID.randomUUID(),
                RIDE.id().toString(), request("hotel:" + LEONARDO.id(), ""));

        assertThat(executor.emitted)
                .hasSize(1);
    }

    @Test
    void theSamePlaceAtBothEndsIsRefusedAsThePlanFormRefusesIt() {
        RecordingCommandExecutor executor = given(tourAndHotels(), stored(ride()));

        assertThatThrownBy(() -> new ChangeGroundTransfer(executor, resolver).changeGroundTransfer(
                UUID.randomUUID(), RIDE.id().toString(),
                new ChangeGroundTransferRequest("hotel:" + LEONARDO.id(), "hotel:" + LEONARDO.id(), "",
                        LocalDate.of(2026, 11, 20), LocalTime.of(16, 0), LocalTime.of(17, 0))))
                .isInstanceOf(SameTransferEndpoints.class);
    }

    private static ChangeGroundTransferRequest request(String destination, String mode) {
        return new ChangeGroundTransferRequest("gathering:" + PALACE_TOUR.id(), destination, mode,
                LocalDate.of(2026, 11, 20), LocalTime.of(16, 0), LocalTime.of(17, 0));
    }

    private List<StoredEvent> tourAndHotels() {
        return List.of(
                stored(new GatheringPlanned(PALACE_TOUR, "Palace tour", "Sanssouci", PALACE,
                        berlin(20, 13, 0), berlin(20, 16, 0), false, "")),
                stored(new HotelBooked(MOTEL_ONE, "Motel One Berlin-Alexanderplatz", ALEXANDERPLATZ,
                        berlin(20, 15, 0), berlin(23, 11, 0), BookingIntent.FINAL, "", null)),
                stored(new HotelBooked(LEONARDO, "Leonardo Hotel Berlin Mitte", MITTE,
                        berlin(20, 15, 0), berlin(23, 11, 0), BookingIntent.FINAL, "", null)));
    }

    private static GroundTransferPlanned ride() {
        return new GroundTransferPlanned(RIDE,
                "", "Palace tour", PALACE,
                "", "Motel One Berlin-Alexanderplatz", ALEXANDERPLATZ,
                berlin(20, 16, 0), berlin(20, 17, 0), "",
                new EndpointSource(EndpointSource.Kind.GATHERING, PALACE_TOUR.id().toString()),
                new EndpointSource(EndpointSource.Kind.HOTEL, MOTEL_ONE.id().toString()),
                berlin(20, 16, 0), null);
    }

    private static GroundTransferChanged changed() {
        return new GroundTransferChanged(RIDE,
                "", "Palace tour", PALACE,
                "", "Leonardo Hotel Berlin Mitte", MITTE,
                berlin(20, 16, 0), berlin(20, 17, 0), "",
                new EndpointSource(EndpointSource.Kind.GATHERING, PALACE_TOUR.id().toString()),
                new EndpointSource(EndpointSource.Kind.HOTEL, LEONARDO.id().toString()),
                berlin(20, 16, 0), null);
    }

    private RecordingCommandExecutor given(List<StoredEvent> history, StoredEvent... more) {
        List<StoredEvent> all = new ArrayList<>(history);
        all.addAll(List.of(more));
        hotelDetails.handle(all.stream());
        trainDetails.handle(all.stream());
        gatheringDetails.handle(all.stream());
        conferences.handle(all.stream());
        transferEndpoints.handle(all.stream());
        return new RecordingCommandExecutor(all);
    }

    private static ZonedTimestamp berlin(int day, int hour, int minute) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 11, day, hour, minute), BERLIN);
    }

    private StoredEvent stored(Event event) {
        return new StoredEvent(sequence.incrementAndGet(), event.getClass(), UUID.randomUUID(),
                Instant.parse("2026-01-01T00:00:00Z"), event, UUID.randomUUID());
    }

    /**
     * A spy: records what the service emitted, and runs the command against the folded context so a
     * refusal propagates exactly as it would in production.
     */
    private static final class RecordingCommandExecutor extends CommandExecutor {
        private final List<StoredEvent> events;
        private List<? extends Event> emitted = List.of();

        RecordingCommandExecutor(List<StoredEvent> events) {
            super(null, null);
            this.events = events;
        }

        @Override
        public Stream<StoredEvent> eventsForDecision() {
            return events.stream();
        }

        @Override
        public <C extends DecisionContext> void execute(UUID commandId, Object request, C context,
                                                        DomainCommand<C> command) {
            this.emitted = command.execute(context).toList();
        }
    }
}
