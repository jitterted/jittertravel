package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.ReadOnlyModeException;
import dev.ted.jittertravel.application.RemoveFromHomeArea;
import dev.ted.jittertravel.application.ScheduleGapProjector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

/** {@code /home-area} (mockup D1), rendered by Thymeleaf, and its Remove. */
@Tag("spring")
@WebMvcTest(HomeAreaController.class)
@WithMockUser(roles = "OWNER")
class HomeAreaWebIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-11-28T19:00:00Z");

    @Autowired
    MockMvcTester mockMvc;

    @MockitoBean
    ScheduleGapProjector scheduleGapProjector;

    @MockitoBean
    RemoveFromHomeArea removeFromHomeArea;

    @MockitoBean
    Clock clock;

    @BeforeEach
    void setUp() {
        given(clock.instant()).willReturn(NOW);
        given(clock.getZone()).willReturn(ZoneId.of("UTC"));
        given(scheduleGapProjector.configuredHomeCities())
                .willReturn(List.of("San Francisco", "San Jose", "Oakland"));
    }

    @Test
    void eachAddedPlaceHasARemoveButtonAndEachConfiguredCitySaysSo() {
        given(scheduleGapProjector.addedHomePlaces()).willReturn(List.of("Redwood Shores"));

        assertThat(mockMvc.get().uri("/home-area"))
                .hasStatusOk()
                .bodyText()
                .contains("<h1>Home area</h1>")
                .contains("<span>Redwood Shores</span>")
                .contains("<input type=\"hidden\" name=\"place\" value=\"Redwood Shores\"/>")
                .contains("<button type=\"submit\" class=\"remove\">Remove</button>")
                .contains("<span>San Francisco</span>")
                .contains("<span class=\"configured\">Configured</span>")
                .doesNotContain("None yet.");
    }

    @Test
    void withNothingAddedThePageSaysWhereToAddFrom() {
        given(scheduleGapProjector.addedHomePlaces()).willReturn(List.of());

        assertThat(mockMvc.get().uri("/home-area"))
                .hasStatusOk()
                .bodyText()
                .contains("None yet. A missing hotel on Schedule Problems offers Home area.")
                .doesNotContain("class=\"remove\"");
    }

    @Test
    void removingRecordsItAtTheClocksTimeAndComesBackToTheList() {
        assertThat(mockMvc.post().uri("/home-area/remove")
                .with(csrf())
                .param("place", "Redwood Shores"))
                .hasStatus3xxRedirection()
                .hasHeader("Location", "/home-area");

        verify(removeFromHomeArea).remove(any(), eq("Redwood Shores"), eq(NOW));
    }

    @Test
    void aBlankPlaceIsReportedOnThePage() {
        given(scheduleGapProjector.addedHomePlaces()).willReturn(List.of());
        doThrow(new IllegalArgumentException("No place to remove from the home area"))
                .when(removeFromHomeArea).remove(any(), any(), any());

        assertThat(mockMvc.post().uri("/home-area/remove")
                .with(csrf())
                .param("place", ""))
                .hasStatusOk()
                .bodyText()
                .contains("<p class=\"error\">No place to remove.</p>");
    }

    @Test
    void anyOtherFailureIsReportedOnThePageRatherThanAsABlank500() {
        given(scheduleGapProjector.addedHomePlaces()).willReturn(List.of("Redwood Shores"));
        doThrow(new IllegalStateException("database unreachable"))
                .when(removeFromHomeArea).remove(any(), any(), any());

        assertThat(mockMvc.post().uri("/home-area/remove")
                .with(csrf())
                .param("place", "Redwood Shores"))
                .hasStatusOk()
                .bodyText()
                .contains("<p class=\"error\">Could not remove Redwood Shores: database unreachable</p>")
                .as("the list is still there, so the Remove can be tried again")
                .contains("<span>Redwood Shores</span>");
    }

    @Test
    void readOnlyModeRedirectsToTheReadOnlyPage() {
        doThrow(new ReadOnlyModeException("read-only"))
                .when(removeFromHomeArea).remove(any(), any(), any());

        assertThat(mockMvc.post().uri("/home-area/remove")
                .with(csrf())
                .param("place", "Redwood Shores"))
                .hasStatus3xxRedirection()
                .hasHeader("Location", "/read-only");
    }
}
