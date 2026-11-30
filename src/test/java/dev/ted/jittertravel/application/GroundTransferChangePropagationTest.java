package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.AirportCode;
import dev.ted.jittertravel.domain.ConferenceId;
import dev.ted.jittertravel.domain.ConferencePlanned;
import dev.ted.jittertravel.domain.Country;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.Event;
import dev.ted.jittertravel.domain.FlightBooked;
import dev.ted.jittertravel.domain.FlightId;
import dev.ted.jittertravel.domain.GroundTransferChanged;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.GroundTransferPlanned;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.StaticAirportCityResolver;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import dev.ted.jittertravel.infrastructure.StoredEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Lifecycle guard: every read model that shows a planned ground transfer must follow a
 * {@link GroundTransferChanged}, one case per projector — the sibling of
 * {@link GroundTransferCancellationPropagationTest}. A projector that forgets the branch keeps
 * showing the ride as it was before the change, and on {@link ScheduleGapProjector} goes on
 * asserting a movement between the old places.
 * <p>
 * The change moves the ride a day later and sends it to another hotel in another country, so each
 * read model has something of its own to get wrong.
 */
class GroundTransferChangePropagationTest {

    private static final ZoneId DENVER = ZoneId.of("America/Denver");
    private static final Address AIRPORT = new Address("", "Denver", "CO", "", "US", "Denver");
    private static final Address LONE_TREE = new Address("10345 Park Meadows Dr", "Lone Tree", "CO",
                                                         "80124", "US", "Lone Tree");
    private static final Address DOWNTOWN = new Address("1600 Stout St", "Denver", "CO",
                                                        "80202", "US", "Denver");
    private static final Address VANCOUVER = new Address("900 Canada Pl", "Vancouver", "BC",
                                                         "V6C 3L5", "CA", "Vancouver");

    private final GroundTransferId transferId = GroundTransferId.random();
    private final AtomicLong sequence = new AtomicLong();

    @Test
    void theCalendarShowsTheRideAsChanged() {
        GroundTransferCalendarProjector projector = new GroundTransferCalendarProjector();

        projector.handle(planThenChange(changedTo("Pan Pacific Vancouver", VANCOUVER, 15)));

        assertThat(projector.entries())
                .singleElement()
                .extracting(CalendarEntry::mainTitle, CalendarEntry::start)
                .containsExactly("🚕 DEN → Pan Pacific Vancouver", LocalDateTime.of(2026, 9, 15, 12, 0));
    }

    @Test
    void theItineraryMovesTheRideToItsNewDay() {
        ItineraryProjector projector = new ItineraryProjector();

        projector.handle(planThenChange(changedTo("Pan Pacific Vancouver", VANCOUVER, 15)));

        assertThat(projector.entriesForDate(LocalDate.of(2026, 9, 14)))
                .as("the ride left the day it was planned on")
                .isEmpty();
        assertThat(projector.entriesForDate(LocalDate.of(2026, 9, 15)))
                .singleElement()
                .isInstanceOf(GroundTransferItineraryEntry.class)
                .extracting("destination")
                .isEqualTo("Pan Pacific Vancouver");
    }

    @Test
    void theCancelPageNamesTheChangedRide() {
        GroundTransferDetailsViewProjector projector = new GroundTransferDetailsViewProjector();

        projector.handle(planThenChange(changedTo("Pan Pacific Vancouver", VANCOUVER, 15)));

        assertThat(projector.findById(transferId))
                .as("transfer " + transferId)
                .isPresent()
                .map(GroundTransferDetailsView::destination)
                .as("the destination the cancel page names")
                .hasValue("Pan Pacific Vancouver");
    }

    /** The cancel pages' list (M2): the ride leaves the old hotel's page and joins the new one's. */
    @Test
    void theCancelPagesListTheRideUnderItsNewEnd() {
        EndpointSource.Hotel loneTree = new EndpointSource.Hotel(HotelBookingId.random());
        EndpointSource.Hotel vancouver = new EndpointSource.Hotel(HotelBookingId.random());
        TransfersByEndpointProjector projector = new TransfersByEndpointProjector();

        projector.handle(Stream.of(
                stored(new GroundTransferPlanned(transferId, "DEN", "", AIRPORT, "", "Marriott Lone Tree", LONE_TREE,
                        at(14, 12, 0), at(14, 12, 45), "", EndpointSource.NONE, loneTree, null, null)),
                stored(new GroundTransferChanged(transferId, "DEN", "", AIRPORT, "", "Pan Pacific Vancouver", VANCOUVER,
                        at(15, 12, 0), at(15, 12, 45), "", EndpointSource.NONE, vancouver, null, null))));

        Instant beforeTheTrip = Instant.parse("2026-09-01T00:00:00Z");
        assertThat(projector.transfersReferencing(Set.of(loneTree), beforeTheTrip))
                .as("the old hotel's cancel page no longer lists it")
                .isEmpty();
        assertThat(projector.transfersReferencing(Set.of(vancouver), beforeTheTrip))
                .singleElement()
                .extracting(ReferencingTransfer::route)
                .isEqualTo("DEN → Pan Pacific Vancouver");
    }

    @Test
    void thePublicCalendarShowsTheChangedRoute() {
        PublicCalendarProjector projector = new PublicCalendarProjector();

        projector.handle(planThenChange(changedTo("Pan Pacific Vancouver", VANCOUVER, 15)));

        assertThat(projector.entries())
                .singleElement()
                .extracting(CalendarEntry::start)
                .isEqualTo(LocalDateTime.of(2026, 9, 15, 12, 0));
        assertThat(projector.entries().getFirst().subTitle().toString())
                .as("the route names the new city, and never the hotel")
                .contains("Vancouver")
                .doesNotContain("Pan Pacific");
    }

    @Test
    void thePlacesUsedIncludeTheChangedEnd() {
        PlacesUsedProjector projector = new PlacesUsedProjector();

        projector.handle(planThenChange(changedTo("Pan Pacific Vancouver", VANCOUVER, 15)));

        assertThat(projector.countries())
                .extracting(Country::code)
                .contains("CA");
    }

    @Test
    void scheduleProblemsFollowTheChangedRide() {
        // Planned to Lone Tree, the ride bridges the airport and the conference. Changed to a
        // Denver hotel it no longer does, and the gap must come back: the projector has to forget
        // the old movement, not keep both.
        ScheduleGapProjector projector = new ScheduleGapProjector(new StaticAirportCityResolver());

        projector.handle(Stream.of(stored(conference()), stored(flightToDenver()),
                stored(planned()), stored(changedTo("Hotel Teatro", DOWNTOWN, 14))));

        assertThat(projector.problems().stream()
                           .filter(ScheduleProblem.MissingTravel.class::isInstance)
                           .map(ScheduleProblem.MissingTravel.class::cast)
                           .toList())
                .as("with the ride changed to stay in Denver, the hop to Lone Tree is unbridged")
                .singleElement()
                .extracting(ScheduleProblem.MissingTravel::fromCity, ScheduleProblem.MissingTravel::toCity)
                .containsExactly("Denver", "Lone Tree");
    }

    private Stream<StoredEvent> planThenChange(GroundTransferChanged change) {
        return Stream.of(stored(planned()), stored(change));
    }

    private GroundTransferPlanned planned() {
        return new GroundTransferPlanned(transferId,
                "DEN", "", AIRPORT,
                "", "Marriott Lone Tree", LONE_TREE,
                at(14, 12, 0), at(14, 12, 45), "");
    }

    private GroundTransferChanged changedTo(String hotel, Address address, int day) {
        return new GroundTransferChanged(transferId,
                "DEN", "", AIRPORT,
                "", hotel, address,
                at(day, 12, 0), at(day, 12, 45), "",
                EndpointSource.NONE, EndpointSource.NONE, null, null);
    }

    private static FlightBooked flightToDenver() {
        return new FlightBooked(FlightId.random(), "United", "UA 59",
                AirportCode.of("SFO"), at(14, 9, 0),
                AirportCode.of("DEN"), at(14, 11, 30));
    }

    private static ConferencePlanned conference() {
        return new ConferencePlanned(ConferenceId.random(), "dev2next",
                at(14, 14, 0), at(18, 17, 0),
                "Lone Tree Center", LONE_TREE);
    }

    private static ZonedTimestamp at(int day, int hour, int minute) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 9, day, hour, minute), DENVER);
    }

    private StoredEvent stored(Event event) {
        return new StoredEvent(sequence.incrementAndGet(), event.getClass(), UUID.randomUUID(),
                Instant.parse("2026-01-01T00:00:00Z"), event, UUID.randomUUID());
    }
}
