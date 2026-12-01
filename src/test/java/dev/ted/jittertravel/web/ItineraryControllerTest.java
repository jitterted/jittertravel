package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.GroundTransferItineraryEntry;
import dev.ted.jittertravel.application.ItineraryProjector;
import dev.ted.jittertravel.application.OngoingStay;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint;
import dev.ted.jittertravel.application.ScheduleGapProjector;
import dev.ted.jittertravel.application.ScheduleProblem;
import dev.ted.jittertravel.application.ViewerZonePolicy;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

@Tag("spring")
@WebMvcTest(ItineraryController.class)
@Import({ViewerZonePolicy.class, WebTodayTestConfig.class})
@WithMockUser(roles = "FAMILY")
class ItineraryControllerTest {

    // WebTodayTestConfig pins the clock to 2026-06-25T12:00Z; with no viewerZone cookie the
    // fallback zone (America/Los_Angeles) makes "today" = 2026-06-25.
    private static final LocalDate TODAY = LocalDate.of(2026, 6, 25);

    @Autowired
    MockMvcTester mockMvc;

    @MockitoBean
    ItineraryProjector projector;

    @MockitoBean
    ScheduleGapProjector gapProjector;

    @Test
    void itineraryUrlMapsToOkWithHtmlContentType() {
        assertThat(mockMvc.get().uri("/itinerary"))
                .hasStatusOk()
                .hasContentTypeCompatibleWith(MediaType.TEXT_HTML);
    }

    @Test
    void withNoDateTheItineraryStartsOnTodayEvenWhenTodayHasNoEntries() {
        given(projector.firstEntryDateOnOrAfter(TODAY)).willReturn(Optional.of(TODAY.plusDays(1)));

        assertThat(mockMvc.get().uri("/itinerary"))
                .hasStatusOk()
                .bodyText()
                .contains("<a href=\"/itinerary?date=2026-06-24\">&larr; Previous</a>");
    }

    @Test
    void nextEntryLinkSearchesFromTheDayAfterTheThreeOnScreen() {
        given(projector.firstEntryDateOnOrAfter(TODAY.plusDays(3))).willReturn(Optional.of(LocalDate.of(2026, 7, 14)));

        assertThat(mockMvc.get().uri("/itinerary"))
                .hasStatusOk()
                .bodyText()
                .contains("<a class=\"next-entry-link\" href=\"/itinerary?date=2026-07-14\">Next entry &rArr;</a>");
    }

    @Test
    void eventlessDayRendersTheOngoingStayTheProjectorReportsForThatDay() {
        LocalDate requested = LocalDate.of(2026, 6, 1);
        given(projector.entriesForDate(requested)).willReturn(List.of());
        given(projector.ongoingStayOn(requested))
                .willReturn(Optional.of(new OngoingStay("Grand Hotel Frankfurt", "Frankfurt", "DE")));

        assertThat(mockMvc.get().uri("/itinerary?date=2026-06-01"))
                .hasStatusOk()
                .bodyText()
                .contains("<span>In Frankfurt, DE</span>")
                .contains("<div class=\"whereabouts-detail\">Grand Hotel Frankfurt</div>");
    }

    @Test
    void aDayTheGapProjectorCallsHomeRendersTheHomeRow() {
        LocalDate requested = LocalDate.of(2026, 6, 1);
        given(projector.entriesForDate(requested)).willReturn(List.of());
        given(gapProjector.atHomeOn(requested)).willReturn(true);

        assertThat(mockMvc.get().uri("/itinerary?date=2026-06-01"))
                .hasStatusOk()
                .bodyText()
                .contains("<span>You&rsquo;re Home</span>");
    }

    @Test
    void aDayTheGapProjectorCallsBedlessRendersWhereHeIsAndTheBookingLink() {
        LocalDate requested = LocalDate.of(2026, 6, 1);
        given(projector.entriesForDate(requested)).willReturn(List.of());
        given(gapProjector.missingHotelOn(requested)).willReturn(Optional.of(
                new ScheduleProblem.MissingHotel("Denver", "", requested, requested.plusDays(4), "ExploreDDD")));

        assertThat(mockMvc.get().uri("/itinerary?date=2026-06-01"))
                .hasStatusOk()
                .bodyText()
                .contains("<span>In Denver</span>")
                .contains("<div class=\"whereabouts-detail\">No hotel booked</div>");
    }

    @Test
    @WithMockUser(roles = "OWNER")
    void theOwnerGetsTheBookHotelLinkOnABedlessDay() {
        LocalDate requested = LocalDate.of(2026, 6, 1);
        given(projector.entriesForDate(requested)).willReturn(List.of());
        given(gapProjector.missingHotelOn(requested)).willReturn(Optional.of(
                new ScheduleProblem.MissingHotel("Denver", "", requested, requested.plusDays(4), "ExploreDDD")));

        assertThat(mockMvc.get().uri("/itinerary?date=2026-06-01"))
                .hasStatusOk()
                .bodyText()
                .contains("<a href=\"/book-hotel?city=Denver&amp;checkIn=2026-06-01&amp;checkOut=2026-06-05"
                          + "&amp;problem=hotel%7CDenver%7C2026-06-01%7C2026-06-05&amp;from=itinerary"
                          + "&amp;day=2026-06-01\">");
    }

    // --- Outdated ground transfer ends (slice 6, mockup M3) ---

    private static final ZoneId DENVER = ZoneId.of("America/Denver");
    private static final GroundTransferId RIDE =
            GroundTransferId.of(UUID.fromString("11111111-2222-3333-4444-555555555555"));

    @Test
    void anOutdatedEndReachesItsRidesCardAndNoOtherProblemDoes() {
        LocalDate requested = LocalDate.of(2026, 6, 1);
        given(projector.entriesForDate(requested)).willReturn(List.of(ride(RIDE)));
        given(gapProjector.problems(any(Instant.class))).willReturn(List.of(
                hotelCancelled(RIDE, "Marriott Lone Tree"),
                hotelCancelled(GroundTransferId.of(UUID.fromString("99999999-2222-3333-4444-555555555555")),
                        "A ride not on these days"),
                new ScheduleProblem.MissingHotel("Denver", "", requested, requested.plusDays(4), "ExploreDDD")));

        assertThat(mockMvc.get().uri("/itinerary?date=2026-06-01"))
                .hasStatusOk()
                .bodyText()
                .contains("<span>Marriott Lone Tree was canceled.</span>")
                .doesNotContain("A ride not on these days");
    }

    /** The flash the Still fine POST leaves (M7, 4a): the green line on the kept ride's card. */
    @Test
    @WithMockUser(roles = "OWNER")
    void theKeptLineFromStillFineIsDrawnOnTheKeptRide() {
        LocalDate requested = LocalDate.of(2026, 6, 1);
        given(projector.entriesForDate(requested)).willReturn(List.of(ride(RIDE)));

        assertThat(mockMvc.get().uri("/itinerary?date=2026-06-01")
                .flashAttr(AcceptTransferEndpointMoveController.KEPT, "Kept DEN → Marriott Lone Tree.")
                .flashAttr(AcceptTransferEndpointMoveController.KEPT_RIDE, RIDE.id().toString()))
                .hasStatusOk()
                .bodyText()
                .contains("<div class=\"kept-note\">Kept DEN → Marriott Lone Tree.</div>");
    }

    @Test
    @WithMockUser(roles = "OWNER")
    void aKeptLineWithNoRideIsNotDrawn() {
        LocalDate requested = LocalDate.of(2026, 6, 1);
        given(projector.entriesForDate(requested)).willReturn(List.of(ride(RIDE)));

        assertThat(mockMvc.get().uri("/itinerary?date=2026-06-01")
                .flashAttr(AcceptTransferEndpointMoveController.KEPT, "Kept DEN → Marriott Lone Tree."))
                .hasStatusOk()
                .bodyText()
                .doesNotContain("<div class=\"kept-note\">");
    }

    /** A flash whose ride is not an id (only reachable by tampering) draws no line and is no 500. */
    @Test
    @WithMockUser(roles = "OWNER")
    void aKeptLineWhoseRideIsNotAnIdIsNotDrawn() {
        LocalDate requested = LocalDate.of(2026, 6, 1);
        given(projector.entriesForDate(requested)).willReturn(List.of(ride(RIDE)));

        assertThat(mockMvc.get().uri("/itinerary?date=2026-06-01")
                .flashAttr(AcceptTransferEndpointMoveController.KEPT, "Kept DEN → Marriott Lone Tree.")
                .flashAttr(AcceptTransferEndpointMoveController.KEPT_RIDE, "not-a-ride"))
                .hasStatusOk()
                .bodyText()
                .doesNotContain("<div class=\"kept-note\">");
    }

    @Test
    @WithMockUser(roles = "OWNER")
    void aRideWithNoKeptSentenceDrawsNoLine() {
        LocalDate requested = LocalDate.of(2026, 6, 1);
        given(projector.entriesForDate(requested)).willReturn(List.of(ride(RIDE)));

        assertThat(mockMvc.get().uri("/itinerary?date=2026-06-01")
                .flashAttr(AcceptTransferEndpointMoveController.KEPT_RIDE, RIDE.id().toString()))
                .hasStatusOk()
                .bodyText()
                .doesNotContain("<div class=\"kept-note\">");
    }

    /**
     * Family gets the sentence through the real controller and role check, and no fix: not the
     * links, and no greyed stand-in for them (a control family could never use is not shown).
     */
    @Test
    void familySeesTheOutdatedSentenceWithNoFixLinks() {
        LocalDate requested = LocalDate.of(2026, 6, 1);
        given(projector.entriesForDate(requested)).willReturn(List.of(ride(RIDE)));
        given(gapProjector.problems(any(Instant.class))).willReturn(List.of(
                hotelCancelled(RIDE, "Marriott Lone Tree")));

        assertThat(mockMvc.get().uri("/itinerary?date=2026-06-01"))
                .hasStatusOk()
                .bodyText()
                .contains("<span>Marriott Lone Tree was canceled.</span>")
                .doesNotContain("<span class=\"strip-actions\">")
                .doesNotContain("href=\"/ground-transfers/" + RIDE.id() + "/change");
    }

    private static GroundTransferItineraryEntry ride(GroundTransferId id) {
        return new GroundTransferItineraryEntry(id, "DEN", "Marriott Lone Tree",
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 6, 1, 12, 0), DENVER),
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 6, 1, 12, 45), DENVER), "");
    }

    private static OutdatedTransferEndpoint hotelCancelled(GroundTransferId id, String hotel) {
        return new OutdatedTransferEndpoint(id, "DEN → " + hotel,
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 6, 1, 12, 0), DENVER),
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 6, 1, 12, 45), DENVER),
                TransferSide.DESTINATION, EndpointSource.Kind.HOTEL, hotel,
                new OutdatedTransferEndpoint.EndpointGone(OutdatedTransferEndpoint.EndpointGone.How.CANCELLED));
    }

    @Test
    void itineraryWithDateParamUsesProvidedDate() {
        LocalDate requested = LocalDate.of(2026, 6, 1);
        given(projector.entriesForDate(requested)).willReturn(List.of());
        given(projector.entriesForDate(requested.plusDays(1))).willReturn(List.of());
        given(projector.entriesForDate(requested.plusDays(2))).willReturn(List.of());

        assertThat(mockMvc.get().uri("/itinerary?date=2026-06-01"))
                .hasStatusOk();
    }
}
