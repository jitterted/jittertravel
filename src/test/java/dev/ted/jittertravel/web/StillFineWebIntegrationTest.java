package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.AcceptTransferEndpointMove;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointTimeMoved;
import dev.ted.jittertravel.application.ScheduleGapProjector;
import dev.ted.jittertravel.domain.EndpointMove;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.GroundTransferId;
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

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

/**
 * The Thymeleaf half of Still fine: the page renders the ride and the move, carries the end and the
 * way back through its POST, and the POST lands back on the report. Only a real render shows a
 * template mistake.
 */
@Tag("spring")
@WebMvcTest(AcceptTransferEndpointMoveController.class)
@WithMockUser(roles = "OWNER")
class StillFineWebIntegrationTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final UUID RIDE = UUID.fromString("770e8400-e29b-41d4-a716-446655440000");

    @Autowired
    private MockMvcTester mockMvc;

    @MockitoBean
    AcceptTransferEndpointMove acceptTransferEndpointMove;

    @MockitoBean
    ScheduleGapProjector scheduleGapProjector;

    @BeforeEach
    void setUp() {
        given(scheduleGapProjector.outdatedTransferEndpoint(GroundTransferId.of(RIDE), TransferSide.ORIGIN))
                .willReturn(Optional.of(new OutdatedTransferEndpoint(GroundTransferId.of(RIDE),
                        "BER → Leonardo Hotel Berlin Mitte", berlin(19, 30), berlin(20, 15),
                        TransferSide.ORIGIN, EndpointSource.Kind.FLIGHT_ARRIVAL, "LH 1234",
                        new EndpointTimeMoved(berlin(18, 0), berlin(15, 0), EndpointMove.MOVED_THE_SAME_DAY))));
    }

    @Test
    void thePageNamesTheRideAndHoldsTheButton() {
        assertThat(mockMvc.get().uri("/ground-transfers/{id}/still-fine?end=origin&from=problems-calendar", RIDE))
                .hasStatusOk()
                .bodyText()
                .contains("<title>Still Fine</title>")
                .contains("<h1>Keep this ride as it is?</h1>")
                .contains("<div class=\"name\">BER → Leonardo Hotel Berlin Mitte</div>")
                .contains("<div class=\"line\">Fri, Nov 20, 7:30 PM → 8:15 PM</div>")
                .contains("<div class=\"line\">Flight LH 1234 now arrives 3:00 PM instead of 6:00 PM</div>")
                .contains("<form action=\"/ground-transfers/" + RIDE + "/still-fine\" method=\"post\">")
                .contains("<input type=\"hidden\" name=\"end\" value=\"origin\">")
                .contains("<input type=\"hidden\" name=\"from\" value=\"problems-calendar\"/>")
                .contains("<button type=\"submit\" class=\"confirm\">&#10003; Still fine</button>")
                .contains("<a class=\"back-link\" href=\"/schedule-problems?view=calendar\">Back to schedule problems</a>");
    }

    @Test
    void keepingItGoesBackToTheReport() {
        assertThat(mockMvc.post().uri("/ground-transfers/{id}/still-fine", RIDE)
                           .param("end", "origin")
                           .param("from", "problems-list")
                           .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/schedule-problems?view=list")
                .flash().containsEntry(AcceptTransferEndpointMoveController.KEPT,
                        "Kept BER → Leonardo Hotel Berlin Mitte, Fri, Nov 20, 7:30 PM, with Flight LH 1234 arriving 3:00 PM.");
    }

    private static ZonedTimestamp berlin(int hour, int minute) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 11, 20, hour, minute), BERLIN);
    }
}
