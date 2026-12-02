package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.BookingEmailSources;
import dev.ted.jittertravel.application.HotelEmails;
import dev.ted.jittertravel.application.HotelEmailsProjector;
import dev.ted.jittertravel.application.ViewerTodayZone;
import dev.ted.jittertravel.domain.BookingEmailNotWaiting;
import dev.ted.jittertravel.domain.HotelBookingNotFound;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

/**
 * The hotel-emails pages through a real render: Thymeleaf mistakes surface only there. What the
 * rows say is {@link HotelEmailsRendererTest}'s; what may be linked is {@code HotelEmailsTest}'s.
 */
@Tag("spring")
@WebMvcTest(HotelEmailsController.class)
@Import(RecentDeliveries.class)
@WithMockUser(roles = "OWNER")
class HotelEmailsWebIntegrationTest {

    private static final String IHG = HotelEmailFixtures.IHG_EMAIL.id().toString();
    private static final String UNKNOWN = HotelEmailFixtures.UNKNOWN_EMAIL.id().toString();

    @TestConfiguration
    static class TestBeans {
        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2026-12-01T20:00:00Z"), ZoneOffset.UTC);
        }

        @Bean
        ViewerTodayZone viewerTodayZone() {
            return new ViewerTodayZone(ZoneId.of("America/Los_Angeles"));
        }
    }

    @Autowired
    MockMvcTester mockMvc;

    @MockitoBean
    HotelEmailsProjector projector;

    @MockitoBean
    HotelEmails hotelEmails;

    @Autowired
    RecentDeliveries recentDeliveries;

    @Test
    void theListRenders() {
        given(projector.waiting()).willReturn(List.of(HotelEmailFixtures.ihgWaiting()));

        assertThat(mockMvc.get().uri("/hotel-emails"))
                .hasStatusOk()
                .bodyText()
                .contains("<h1>Hotel Emails</h1>")
                .contains("<a href=\"/hotel-emails/" + IHG + "/link\">Match with stay</a>");
    }

    @Test
    void theLinkPageOffersEachUpcomingStayWithItsOwnButton() {
        given(projector.find(HotelEmailFixtures.IHG_EMAIL)).willReturn(Optional.of(HotelEmailFixtures.ihgWaiting()));
        given(projector.upcomingStays(any())).willReturn(List.of(HotelEmailFixtures.westbrook()));

        assertThat(mockMvc.get().uri("/hotel-emails/" + IHG + "/link"))
                .hasStatusOk()
                .bodyText()
                .as("The email, in the list's own words")
                .contains("<span>Holiday Inn Lindenfeld - Bayside</span>")
                .contains("<div class=\"email-card-line\">via IHG · received 1 Dec, 11:55</div>")
                .as("The stay and its button")
                .contains("<div class=\"stay-name\">Fairfield Westbrook</div>")
                .contains("<div class=\"stay-line\">Westbrook, US · 9 Dec – 11 Dec 2026</div>")
                .contains("<input type=\"hidden\" name=\"hotelBookingId\" value=\"33333333-3333-3333-3333-333333333333\"/>")
                .contains("<h1>Match with which stay?</h1>")
                .contains("<button type=\"submit\" class=\"link-button\">Match</button>")
                .as("And the way out when it is none of them")
                .contains("<a href=\"/book-hotel?email=" + IHG + "\">Record as new</a>");
    }

    @Test
    void linkingReturnsToTheListWithAGreenLine() {
        given(projector.find(HotelEmailFixtures.IHG_EMAIL)).willReturn(Optional.of(HotelEmailFixtures.ihgWaiting()));

        assertThat(mockMvc.post().uri("/hotel-emails/" + IHG + "/link").with(csrf())
                .param("hotelBookingId", HotelEmailFixtures.STAY.id().toString()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/hotel-emails")
                .flash()
                .as("The stub projector still shows it waiting, so the stay is named generically")
                .containsEntry(HotelEmailsController.DONE, "Matched the IHG email with the stay.");
        then(hotelEmails).should().link(any(), eq(HotelEmailFixtures.IHG_EMAIL), eq(HotelEmailFixtures.STAY), any());
    }

    @Test
    void aRefusedLinkStaysOnThePageAndSaysWhy() {
        given(projector.find(HotelEmailFixtures.IHG_EMAIL)).willReturn(Optional.of(HotelEmailFixtures.ihgWaiting()));
        willThrow(new HotelBookingNotFound("gone")).given(hotelEmails).link(any(), any(), any(), any());

        assertThat(mockMvc.post().uri("/hotel-emails/" + IHG + "/link").with(csrf())
                .param("hotelBookingId", HotelEmailFixtures.STAY.id().toString()))
                .hasStatusOk()
                .bodyText()
                .contains("<div class=\"error-banner\" role=\"alert\">That stay is no longer booked. Pick another, or record a new one.</div>");
    }

    @Test
    void anEmailNoLongerWaitingSendsTheLinkPageToAll() {
        given(projector.find(HotelEmailFixtures.IHG_EMAIL)).willReturn(Optional.of(HotelEmailFixtures.ihgLinked()));

        assertThat(mockMvc.get().uri("/hotel-emails/" + IHG + "/link"))
                .as("Its outcome is shown there")
                .hasRedirectedUrl("/hotel-emails?show=all");
    }

    @Test
    void aCancellationHasNoMatchPageAndCannotBeMatchedByAHandMadePost() {
        given(projector.find(HotelEmailFixtures.CANCELLATION_EMAIL))
                .willReturn(Optional.of(HotelEmailFixtures.marriottCancellationWaiting()));
        String id = HotelEmailFixtures.CANCELLATION_EMAIL.id().toString();

        assertThat(mockMvc.get().uri("/hotel-emails/" + id + "/link"))
                .as("Matched by confirmation number, never by a pick")
                .hasRedirectedUrl("/hotel-emails?show=all");
        assertThat(mockMvc.post().uri("/hotel-emails/" + id + "/link").with(csrf())
                .param("hotelBookingId", HotelEmailFixtures.STAY.id().toString()))
                .hasRedirectedUrl("/hotel-emails?show=all");
        then(hotelEmails).shouldHaveNoInteractions();
    }

    @Test
    void theDismissPageSaysWhatDismissingDoes() {
        given(projector.find(HotelEmailFixtures.UNKNOWN_EMAIL)).willReturn(Optional.of(HotelEmailFixtures.unknownWaiting()));

        assertThat(mockMvc.get().uri("/hotel-emails/" + UNKNOWN + "/dismiss"))
                .hasStatusOk()
                .bodyText()
                .contains("<h1>Dismiss this email?</h1>")
                .contains("<span class=\"email-card-chip unrecognised\">Not recognised</span>")
                .contains("It leaves the list and its stored text is deleted. The email itself stays in Gmail.")
                .contains("<button type=\"submit\" class=\"dismiss\">Dismiss</button>");
    }

    @Test
    void dismissingReturnsToTheListWithAGreenLine() {
        given(projector.find(HotelEmailFixtures.UNKNOWN_EMAIL)).willReturn(Optional.of(HotelEmailFixtures.unknownWaiting()));

        assertThat(mockMvc.post().uri("/hotel-emails/" + UNKNOWN + "/dismiss").with(csrf()))
                .hasRedirectedUrl("/hotel-emails")
                .flash()
                .containsEntry(HotelEmailsController.DONE,
                        "Dismissed the booking@strandhotel-moewe.example email: "
                        + "Your Booking at Strandhotel Möwe from 3 Mar 2027 - 6 Mar 2027.");
    }

    @Test
    void aRefusedDismissalStaysOnThePageAndSaysWhy() {
        given(projector.find(HotelEmailFixtures.UNKNOWN_EMAIL)).willReturn(Optional.of(HotelEmailFixtures.unknownWaiting()));
        willThrow(new BookingEmailNotWaiting("done")).given(hotelEmails).dismiss(any(), any(), any());

        assertThat(mockMvc.post().uri("/hotel-emails/" + UNKNOWN + "/dismiss").with(csrf()))
                .hasStatusOk()
                .bodyText()
                .contains("<div class=\"error-banner\" role=\"alert\">This email has already been matched or dismissed.</div>");
    }

    @Test
    void aHeldDeliveryDownloadsAsAFileNamedForItsSubject() {
        given(projector.find(HotelEmailFixtures.UNKNOWN_EMAIL)).willReturn(Optional.of(HotelEmailFixtures.unknownWaiting()));
        recentDeliveries.keep(HotelEmailFixtures.UNKNOWN_EMAIL, "{\"Subject\": \"Your Booking\"}");

        assertThat(mockMvc.get().uri("/hotel-emails/" + UNKNOWN + ".json"))
                .hasStatusOk()
                .hasHeader("Content-Disposition", "attachment; filename=\"brevo-delivery-2026-12-01T195500Z-"
                        + "Your-Booking-at-Strandhotel-Mowe-from-3-Mar-2027-6-Mar-2027.json\"")
                .bodyText()
                .isEqualTo("{\"Subject\": \"Your Booking\"}");
    }

    @Test
    void thePromptCarriesTheEmailsText() {
        given(projector.find(HotelEmailFixtures.UNKNOWN_EMAIL)).willReturn(Optional.of(HotelEmailFixtures.unknownWaiting()));
        given(hotelEmails.source(HotelEmailFixtures.UNKNOWN_EMAIL)).willReturn(Optional.of(
                new BookingEmailSources.Source(HotelEmailFixtures.RECEIVED, "Arrival 3 Mar 2027", "")));

        assertThat(mockMvc.get().uri("/hotel-emails/" + UNKNOWN + "/prompt"))
                .hasStatusOk()
                .bodyText()
                .contains("<h1>Write a handler for strandhotel-moewe.example</h1>")
                .contains("Sender: Strandhotel Möwe &lt;booking@strandhotel-moewe.example&gt;")
                .contains("Arrival 3 Mar 2027")
                .contains("<button id=\"prompt-copy\" type=\"button\" class=\"prompt-copy\">Copy prompt</button>");
    }

    @Test
    void withTheTextGoneThePromptPageSaysSo() {
        given(projector.find(HotelEmailFixtures.UNKNOWN_EMAIL)).willReturn(Optional.of(HotelEmailFixtures.unknownWaiting()));

        assertThat(mockMvc.get().uri("/hotel-emails/" + UNKNOWN + "/prompt"))
                .hasStatusOk()
                .bodyText()
                .contains("The text of this email is no longer kept")
                .doesNotContain("<button id=\"prompt-copy\"");
    }
}
