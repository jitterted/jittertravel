package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.AddToHomeArea;
import dev.ted.jittertravel.application.ReadOnlyModeException;
import dev.ted.jittertravel.application.ScheduleGapProjector;
import dev.ted.jittertravel.application.ScheduleProblem;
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
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

/** The page a "Home area" fix opens (mockup C2), rendered by Thymeleaf, and its POST. */
@Tag("spring")
@WebMvcTest(AddToHomeAreaController.class)
@WithMockUser(roles = "OWNER")
class AddToHomeAreaWebIntegrationTest {

    private static final Instant NOW = Instant.parse("2027-03-01T12:00:00Z");

    private static final ScheduleProblem.MissingHotel MISSING_BED = new ScheduleProblem.MissingHotel(
            "Redwood Shores", "US", LocalDate.of(2027, 3, 23), LocalDate.of(2027, 4, 1), "JavaOne 2027");

    @Autowired
    MockMvcTester mockMvc;

    @MockitoBean
    AddToHomeArea addToHomeArea;

    @MockitoBean
    ScheduleGapProjector scheduleGapProjector;

    @MockitoBean
    Clock clock;

    @BeforeEach
    void setUp() {
        given(clock.instant()).willReturn(NOW);
        given(clock.getZone()).willReturn(ZoneId.of("UTC"));
    }

    @Test
    void thePageNamesThePlaceAndListsWhatTheTapClears() {
        given(scheduleGapProjector.clearedByAddingToHomeArea("Redwood Shores", NOW))
                .willReturn(List.of(MISSING_BED));

        assertThat(mockMvc.get().uri("/home-area/add").param("place", "Redwood Shores"))
                .hasStatusOk()
                .bodyText()
                .contains("<h1>Add Redwood Shores to home area</h1>")
                .contains("<p>This clears 1 problem:</p>")
                .contains("<li>No hotel — Redwood Shores, Mar 23 – Apr 1</li>")
                .contains("A hotel you book there still counts.")
                .contains("<input type=\"hidden\" name=\"place\" value=\"Redwood Shores\"/>")
                .contains("<button type=\"submit\" class=\"save\">Add to home area</button>");
    }

    @Test
    void severalClearedProblemsAreCounted() {
        given(scheduleGapProjector.clearedByAddingToHomeArea("Redwood Shores", NOW))
                .willReturn(List.of(MISSING_BED, MISSING_BED, MISSING_BED));

        assertThat(mockMvc.get().uri("/home-area/add").param("place", "Redwood Shores"))
                .bodyText()
                .contains("<p>This clears 3 problems:</p>");
    }

    @Test
    void withNothingToClearTheCountIsLeftOut() {
        given(scheduleGapProjector.clearedByAddingToHomeArea(any(), any())).willReturn(List.of());

        assertThat(mockMvc.get().uri("/home-area/add").param("place", "Redwood Shores"))
                .hasStatusOk()
                .bodyText()
                .doesNotContain("This clears");
    }

    @Test
    void aLinkWithNoPlaceGoesBackToTheReport() {
        assertThat(mockMvc.get().uri("/home-area/add").param("place", " "))
                .hasStatus3xxRedirection()
                .hasHeader("Location", "/schedule-problems");
    }

    @Test
    void addingRecordsThePlaceAtTheClocksTimeAndReturnsToTheSurfaceItCameFrom() {
        assertThat(mockMvc.post().uri("/home-area/add")
                .with(csrf())
                .param("place", "Redwood Shores")
                .param("from", "problems-list"))
                .hasStatus3xxRedirection()
                .hasHeader("Location", "/schedule-problems?view=list");

        verify(addToHomeArea).add(any(), eq("Redwood Shores"), eq(NOW));
    }

    @Test
    void addingFromTheItineraryReturnsToItsDay() {
        assertThat(mockMvc.post().uri("/home-area/add")
                .with(csrf())
                .param("place", "Redwood Shores")
                .param("from", "itinerary")
                .param("day", "2027-03-22"))
                .hasHeader("Location", "/itinerary?date=2027-03-22");
    }

    @Test
    void aBlankPlaceIsReportedOnThePage() {
        doThrow(new IllegalArgumentException("No place to add to the home area"))
                .when(addToHomeArea).add(any(), eq(""), any());

        assertThat(mockMvc.post().uri("/home-area/add")
                .with(csrf())
                .param("place", ""))
                .hasStatusOk()
                .bodyText()
                .contains("<p class=\"error\">No place to add. Reopen it from Schedule Problems.</p>");
    }

    @Test
    void anyOtherFailureIsReportedOnThePageRatherThanAsABlank500() {
        given(scheduleGapProjector.clearedByAddingToHomeArea("Redwood Shores", NOW))
                .willReturn(List.of(MISSING_BED));
        doThrow(new IllegalStateException("database unreachable"))
                .when(addToHomeArea).add(any(), any(), any());

        assertThat(mockMvc.post().uri("/home-area/add")
                .with(csrf())
                .param("place", "Redwood Shores"))
                .hasStatusOk()
                .bodyText()
                .contains("<p class=\"error\">Could not add Redwood Shores: database unreachable</p>")
                .as("the page still says what the tap would clear")
                .contains("<li>No hotel — Redwood Shores, Mar 23 – Apr 1</li>");
    }

    @Test
    void readOnlyModeRedirectsToTheReadOnlyPage() {
        doThrow(new ReadOnlyModeException("read-only"))
                .when(addToHomeArea).add(any(), any(), any());

        assertThat(mockMvc.post().uri("/home-area/add")
                .with(csrf())
                .param("place", "Redwood Shores"))
                .hasStatus3xxRedirection()
                .hasHeader("Location", "/read-only");
    }

    @Test
    void theGetWritesNothing() {
        mockMvc.get().uri("/home-area/add").param("place", "Redwood Shores").exchange();

        verify(addToHomeArea, never()).add(any(), any(), any());
    }
}
