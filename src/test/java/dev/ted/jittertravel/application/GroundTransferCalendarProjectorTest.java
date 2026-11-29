package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.Event;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.GroundTransferPlanned;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import dev.ted.jittertravel.infrastructure.StoredEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class GroundTransferCalendarProjectorTest {

    private static final ZoneId DENVER = ZoneId.of("America/Denver");
    private static final ZonedTimestamp DEPARTS = at(12, 0);
    private static final ZonedTimestamp ARRIVES = at(12, 45);
    private static final Address AIRPORT = new Address("", "Denver", "", "", "", "Denver");
    private static final Address HOTEL = new Address("10345 Park Meadows Dr", "Lone Tree", "CO",
                                                     "80124", "US", "Lone Tree");

    private final GroundTransferCalendarProjector projector = new GroundTransferCalendarProjector();

    @Test
    void anAirportToHotelTransferBecomesOneEntryOnTheTransferDay() {
        projector.handle(Stream.of(stored(airportToHotel())));

        assertThat(projector.entries())
                .singleElement()
                .extracting(CalendarEntry::kind, CalendarEntry::start, CalendarEntry::end)
                .containsExactly(EntryKind.GROUND_TRANSFER,
                                 LocalDateTime.of(2026, 9, 14, 12, 0),
                                 LocalDateTime.of(2026, 9, 14, 12, 45));
    }

    @Test
    void theOwnerTitleLeadsWithTheTaxiAndNamesBothEndsAsTedKnowsThem() {
        projector.handle(Stream.of(stored(airportToHotel())));

        assertThat(projector.entries().getFirst().mainTitle())
                .as("the taxi leads the title as the plane leads a flight's")
                .isEqualTo("\uD83D\uDE95 DEN → Marriott Lone Tree");
    }

    /**
     * The owner's whole subtitle is the times, for a transfer with no mode recorded. Naming the
     * same journey a second time as cities was noise on the entry (Ted, 2026-08-20) — the title
     * already says where it goes.
     */
    @Test
    void theOwnerSubtitleIsJustTheTimes() {
        projector.handle(Stream.of(stored(airportToHotel())));

        assertThat(projector.entries().getFirst().subTitle())
                .containsExactly(new SubtitleLine.Range(DEPARTS, ARRIVES));
    }

    /**
     * The publishable route used to ride along on this entry, in a field no renderer read, because
     * the redactor could not derive a city from a hotel name. {@code PublicCalendarProjector} now
     * builds it from the event, so the owner's entry carries nothing on the public calendar's
     * behalf — and the route must not have leaked into the owner's subtitle on the way out.
     */
    @Test
    void theOwnerSubtitleIsTheTimesAloneNotTheJourneySpelledOutTwice() {
        projector.handle(Stream.of(stored(airportToHotel())));

        assertThat(projector.entries().getFirst().subTitle())
                .containsExactly(new SubtitleLine.Range(DEPARTS, ARRIVES))
                .doesNotContain(new SubtitleLine.Text("DEN → Lone Tree, CO, US"));
    }

    /**
     * How the hop is made is Ted's own note — a line name, a shuttle, a taxi — and it is what he
     * acts on, so it takes the title and the route drops under the times (Ted, 2026-10-10).
     * Owner-only: the anonymous calendar is a separate read model that never sees this field.
     */
    @Test
    void aRecordedModeIsTheTitleAndTheRouteMovesUnderTheTimes() {
        projector.handle(Stream.of(stored(new GroundTransferPlanned(GroundTransferId.random(),
                "DEN", "", AIRPORT,
                "", "Marriott Lone Tree", HOTEL,
                DEPARTS, ARRIVES, "A16 hotel shuttle"))));

        CalendarEntry entry = projector.entries().getFirst();
        assertThat(entry.mainTitle())
                .as("the mode leads, after the taxi")
                .isEqualTo("🚕 A16 hotel shuttle");
        assertThat(entry.subTitle())
                .as("times first, then the route the title no longer carries")
                .containsExactly(new SubtitleLine.Range(DEPARTS, ARRIVES),
                                 new SubtitleLine.Text("DEN → Marriott Lone Tree"));
    }

    @Test
    void aHotelToAirportTransferReadsTheOtherWayRound() {
        projector.handle(Stream.of(stored(new GroundTransferPlanned(GroundTransferId.random(),
                "", "Marriott Lone Tree", HOTEL,
                "DEN", "", AIRPORT,
                DEPARTS, ARRIVES, ""))));

        CalendarEntry entry = projector.entries().getFirst();
        assertThat(entry.mainTitle())
                .isEqualTo("\uD83D\uDE95 Marriott Lone Tree → DEN");
    }

    @Test
    void aTransferCarriesNoTitleLinkAndNoContinuation() {
        projector.handle(Stream.of(stored(airportToHotel())));

        CalendarEntry entry = projector.entries().getFirst();
        // Not expressible: EntryDetails.GroundTransfer has no maps URL — the only links it can
        // carry are the change and cancel ones asserted below.
        assertThat(entry.details())
                .isInstanceOf(EntryDetails.GroundTransfer.class);
        assertThat(entry.continuationTitle()).isNull();
        assertThat(entry.continuationSubTitle()).isNull();
    }

    /** Since slice 5 a transfer can be changed, so the owner gets a pencil as well as the bin. */
    @Test
    void theOwnerActionsAreChangeAndCancelForThisTransfer() {
        GroundTransferId transferId = GroundTransferId.of(
                UUID.fromString("11111111-2222-3333-4444-555555555555"));

        projector.handle(Stream.of(stored(new GroundTransferPlanned(transferId,
                "DEN", "", AIRPORT,
                "", "Marriott Lone Tree", HOTEL,
                DEPARTS, ARRIVES, ""))));

        assertThat(details(projector.entries().getFirst()).editPath())
                .isEqualTo("/ground-transfers/11111111-2222-3333-4444-555555555555/change");
        assertThat(details(projector.entries().getFirst()).cancelPath())
                .isEqualTo("/ground-transfers/11111111-2222-3333-4444-555555555555/cancel");
    }

    /** Every entry this projector emits is a transfer, so the cast is the test's own assertion. */
    private static EntryDetails.GroundTransfer details(CalendarEntry entry) {
        return (EntryDetails.GroundTransfer) entry.details();
    }

    private static GroundTransferPlanned airportToHotel() {
        return new GroundTransferPlanned(GroundTransferId.random(),
                "DEN", "", AIRPORT,
                "", "Marriott Lone Tree", HOTEL,
                DEPARTS, ARRIVES, "");
    }

    private static ZonedTimestamp at(int hour, int minute) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 9, 14, hour, minute), DENVER);
    }

    private static StoredEvent stored(Event event) {
        return new StoredEvent(1, event.getClass(), UUID.randomUUID(),
                Instant.parse("2026-01-01T00:00:00Z"), event, UUID.randomUUID());
    }
}
