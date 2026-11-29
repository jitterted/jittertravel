package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.ChangeGroundTransfer;
import dev.ted.jittertravel.application.GroundTransferDetailsView;
import dev.ted.jittertravel.application.GroundTransferDetailsViewProjector;
import dev.ted.jittertravel.application.GroundTransferEndpointChoices;
import dev.ted.jittertravel.application.GroundTransferEndpointOptions;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointGone;
import dev.ted.jittertravel.application.ScheduleGapProjector;
import dev.ted.jittertravel.application.TransferEndpointOption;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.InvalidGroundTransferDate;
import dev.ted.jittertravel.domain.LegContradiction;
import dev.ted.jittertravel.domain.RideOutsideEndpointDays;
import dev.ted.jittertravel.domain.TransferDoesNotFitItsEnds;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Thymeleaf half of Change Ground Transfer (mockup {@code ChangeGroundTransfer.html}): the page
 * renders filled in from the ride, the line under each end shows, the banner says what the ride is
 * now, and every input that can carry an error shows it.
 */
@Tag("spring")
@WebMvcTest(ChangeGroundTransferController.class)
@WithMockUser(roles = "OWNER")
class ChangeGroundTransferWebIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-11-18T10:00:00Z");
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final UUID RIDE = UUID.fromString("770e8400-e29b-41d4-a716-446655440000");
    private static final String TOUR = "gathering:11111111-1111-1111-1111-111111111111";
    private static final String MOTEL_ONE = "hotel:22222222-2222-2222-2222-222222222222";
    private static final String LEONARDO = "hotel:33333333-3333-3333-3333-333333333333";
    private static final OutdatedTransferEndpoint HOTEL_CANCELLED = new OutdatedTransferEndpoint(
            GroundTransferId.of(RIDE), "Palace tour → Motel One Berlin-Alexanderplatz",
            berlin(16, 0), berlin(17, 0), TransferSide.DESTINATION, EndpointSource.Kind.HOTEL,
            "Motel One Berlin-Alexanderplatz", new EndpointGone(EndpointGone.How.CANCELLED));

    @Autowired
    private MockMvcTester mockMvc;

    @MockitoBean
    ChangeGroundTransfer changeGroundTransfer;

    @MockitoBean
    GroundTransferEndpointOptions endpointOptions;

    @MockitoBean
    GroundTransferDetailsViewProjector details;

    @MockitoBean
    ScheduleGapProjector scheduleGapProjector;

    @MockitoBean
    Clock clock;

    @BeforeEach
    void setUp() {
        given(clock.instant()).willReturn(NOW);
        given(clock.getZone()).willReturn(ZoneId.of("UTC"));
        given(details.findById(GroundTransferId.of(RIDE))).willReturn(Optional.of(new GroundTransferDetailsView(
                GroundTransferId.of(RIDE), "Palace tour", "Motel One Berlin-Alexanderplatz",
                LocalDateTime.of(2026, 11, 20, 16, 0), LocalDateTime.of(2026, 11, 20, 17, 0), "Taxi",
                TOUR, MOTEL_ONE)));
        given(scheduleGapProjector.problems(any())).willReturn(List.of(HOTEL_CANCELLED));
        given(endpointOptions.choicesAt(any())).willReturn(new GroundTransferEndpointChoices(
                List.of(), List.of(), List.of(), List.of(),
                List.of(),
                List.of(new TransferEndpointOption(LEONARDO,
                        "Leonardo Hotel Berlin Mitte — Berlin · check in Fri Nov 20, 3:00 PM",
                        "Berlin", "2026-11-20", "15:00", "2026-11-20", "2026-11-23", false)),
                List.of(new TransferEndpointOption(TOUR, "Palace tour — Potsdam · ends Fri Nov 20, 4:00 PM",
                        "Potsdam", "2026-11-20", "16:00")),
                List.of()));
    }

    @Test
    void theFormOpensFilledInWithTheGoneEndEmptyAndALineUnderEachEnd() {
        assertThat(mockMvc.get().uri("/ground-transfers/{id}/change", RIDE))
                .hasStatusOk()
                .bodyText()
                .contains("<title>Change Ground Transfer</title>")
                .contains("<option value=\"" + TOUR + "\"")
                .contains("data-first-day=\"2026-11-20\" data-last-day=\"2026-11-20\" data-leg=\"false\""
                          + " data-date=\"2026-11-20\" data-time=\"16:00\" selected=\"selected\">Palace tour")
                .contains("data-first-day=\"2026-11-20\" data-last-day=\"2026-11-23\" data-leg=\"false\""
                          + " data-date=\"2026-11-20\" data-time=\"15:00\">Leonardo")
                .doesNotContain("data-time=\"15:00\" selected=\"selected\"")
                .contains("<span class=\"end-line end-line--problem\">Was Motel One Berlin-Alexanderplatz, which was canceled.</span>")
                .contains("<span class=\"end-line\">Unchanged.</span>")
                .contains("value=\"Taxi\"")
                .contains("<button type=\"submit\">Save changes</button>")
                .contains("action=\"/ground-transfers/" + RIDE + "/change\"");
    }

    @Test
    void reachedFromTheProblemTheBannerSaysWhatTheRideIsNow() {
        assertThat(mockMvc.get().uri("/ground-transfers/{id}/change?problem={key}&from=problems-list",
                        RIDE, ProblemKey.of(HOTEL_CANCELLED).value()))
                .hasStatusOk()
                .bodyText()
                .contains("<div class=\"problem-context-title\">Motel One Berlin-Alexanderplatz was canceled</div>")
                .contains("<div class=\"problem-context-detail\">Currently: Palace tour → Motel One Berlin-Alexanderplatz"
                          + " · Fri, Nov 20, 4:00–5:00 PM</div>");
    }

    @Test
    void aRefusalUnderToIsShown() {
        willThrow(new TransferDoesNotFitItsEnds(List.of(), List.of(new RideOutsideEndpointDays(
                TransferSide.DESTINATION, EndpointSource.Kind.HOTEL,
                LocalDate.of(2026, 11, 21), LocalDate.of(2026, 11, 23)))))
                .given(changeGroundTransfer).changeGroundTransfer(any(), anyString(), any());

        assertThat(submit())
                .hasStatusOk()
                .bodyText()
                .contains("<span class=\"error\">Hotel is Nov 21–23</span>");
    }

    @Test
    void aRefusalUnderTheDepartureTimeIsShown() {
        willThrow(new TransferDoesNotFitItsEnds(List.of(
                new LegContradiction(TransferSide.ORIGIN, "Leaves before Train arrives"))))
                .given(changeGroundTransfer).changeGroundTransfer(any(), anyString(), any());

        assertThat(submit())
                .bodyText()
                .contains("<span class=\"error\">Leaves before Train arrives</span>");
    }

    @Test
    void aRefusalUnderTheDateIsShown() {
        willThrow(new InvalidGroundTransferDate("Date must be within a day of both places"))
                .given(changeGroundTransfer).changeGroundTransfer(any(), anyString(), any());

        assertThat(submit())
                .bodyText()
                .contains("<span class=\"error\">Date must be within a day of both places</span>")
                .as("the lines stay under the ends after a refusal")
                .contains("Was Motel One Berlin-Alexanderplatz, which was canceled.");
    }

    @Test
    void aSavedChangeGoesBackToTheProblems() {
        assertThat(mockMvc.post().uri("/ground-transfers/{id}/change", RIDE).with(csrf())
                        .param("origin", TOUR).param("destination", LEONARDO).param("mode", "Taxi")
                        .param("date", "2026-11-20").param("departureTime", "16:00").param("arrivalTime", "17:00")
                        .param("from", "problems-list"))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/schedule-problems?view=list");
    }

    private MvcTestResult submit() {
        return mockMvc.post().uri("/ground-transfers/{id}/change", RIDE).with(csrf())
                .param("origin", TOUR).param("destination", LEONARDO).param("mode", "")
                .param("date", "2026-11-20").param("departureTime", "16:00").param("arrivalTime", "17:00")
                .exchange();
    }

    private static ZonedTimestamp berlin(int hour, int minute) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 11, 20, hour, minute), BERLIN);
    }
}
