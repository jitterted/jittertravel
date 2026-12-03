package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.BookingEmailSources;
import dev.ted.jittertravel.application.CancellationOffer;
import dev.ted.jittertravel.application.StayChoice;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.NotThisCancellationsStay;
import dev.ted.jittertravel.application.HotelEmails;
import dev.ted.jittertravel.application.HotelEmailView;
import dev.ted.jittertravel.application.HotelEmailsProjector;
import dev.ted.jittertravel.application.RecentDeliveries;
import dev.ted.jittertravel.application.ViewerTodayZone;
import dev.ted.jittertravel.domain.BookingEmailAlreadyRead;
import dev.ted.jittertravel.domain.BookingEmailNotWaiting;
import dev.ted.jittertravel.domain.HotelBookingNotFound;
import org.junit.jupiter.api.AfterEach;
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
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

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

    /** One bean for the whole class: whatever a test held is forgotten, as matching it would. */
    @AfterEach
    void forgetHeldDeliveries() {
        recentDeliveries.held().forEach(recentDeliveries::forget);
    }

    @Test
    void theListRendersUnderTheSharedNavBar() {
        assertThat(mockMvc.get().uri("/hotel-emails"))
                .hasStatusOk()
                .bodyText()
                .contains("<title>Hotel Emails</title>")
                .contains("<h1>Hotel Emails</h1>")
                .as("The same bar as every view page, with this page current")
                .contains("<nav class=\"view-nav\">")
                .contains("<span class=\"active\" aria-current=\"page\">Hotel Emails</span>");
    }

    @Test
    void aRecognizedRowShowsWhatWasReadAndItsThreeActions() {
        given(projector.waiting()).willReturn(List.of(HotelEmailFixtures.ihgWaiting()));

        assertThat(mockMvc.get().uri("/hotel-emails"))
                .bodyText()
                .as("Chip and hotel name")
                .contains("<div class=\"hotel-email-title\"><span class=\"hotel-email-chip confirmation\">Confirmation</span>Holiday Inn Lindenfeld - Bayside</div>")
                .as("Each detail line, the number on a line of its own, then the origin")
                .contains("<div class=\"hotel-email-line\">1200 Harbor View Road, Lindenfeld, CA 92000 United States</div>")
                .contains("<div class=\"hotel-email-line\">9 Dec – 11 Dec 2026 · 2 nights · Free cancellation until 3 Dec, 18:00</div>")
                .contains("<div class=\"hotel-email-line hotel-email-number\">Confirmation 61234567</div>")
                .contains("<div class=\"hotel-email-line\">via IHG · received 1 Dec, 11:55</div>")
                .as("Match with stay, Record as new, Dismiss, in that order")
                .contains("<div class=\"hotel-email-actions\">"
                          + "<a href=\"/hotel-emails/" + IHG + "/link\">Match with stay</a>"
                          + "<a href=\"/book-hotel?email=" + IHG + "\">Record as new</a>"
                          + "<a href=\"/hotel-emails/" + IHG + "/dismiss\">Dismiss</a></div>")
                .doesNotContain("Get the prompt to write one");
    }

    @Test
    void anUnrecognizedRowOffersThePromptOnItsSubLine() {
        given(projector.waiting()).willReturn(List.of(HotelEmailFixtures.unknownWaiting()));

        assertThat(mockMvc.get().uri("/hotel-emails"))
                .bodyText()
                .contains("<span class=\"hotel-email-chip unrecognized\">Not recognized</span>Your Booking at Strandhotel Möwe from 3 Mar 2027 - 6 Mar 2027")
                .contains("<div class=\"hotel-email-line\">No handler reads this sender yet. "
                          + "<a href=\"/hotel-emails/" + UNKNOWN + "/prompt\" class=\"hotel-email-prompt-link\">Get the prompt to write one</a>")
                .as("Read again beside it: a one-button form, with its CSRF token")
                .contains("<form class=\"read-again\" method=\"post\" action=\"/hotel-emails/" + UNKNOWN + "/read-again\">"
                          + "<input type=\"hidden\" name=\"_csrf\"")
                .contains("<button type=\"submit\">Read again</button></form></div>");
    }

    @Test
    void aRecognizedRowIsNotOfferedReadAgain() {
        given(projector.waiting()).willReturn(List.of(HotelEmailFixtures.ihgWaiting(),
                HotelEmailFixtures.marriottCancellationWaiting()));

        assertThat(mockMvc.get().uri("/hotel-emails"))
                .bodyText()
                .doesNotContain("class=\"read-again\"");
    }

    @Test
    void readingAgainReturnsToTheListSayingWhatItIsNow() {
        given(projector.find(HotelEmailFixtures.UNKNOWN_EMAIL)).willReturn(
                Optional.of(HotelEmailFixtures.unknownWaiting()),
                Optional.of(HotelEmailFixtures.marriottCancellationWaiting()));
        given(hotelEmails.readAgain(any(), eq(HotelEmailFixtures.UNKNOWN_EMAIL))).willReturn(HotelEmails.ReadAgain.RECOGNIZED);

        assertThat(mockMvc.post().uri("/hotel-emails/" + UNKNOWN + "/read-again").with(csrf()))
                .hasRedirectedUrl("/hotel-emails")
                .flash()
                .as("The projector now has its reading")
                .containsEntry(HotelEmailsController.DONE, "Read again: it is a Marriott cancellation.");
    }

    @Test
    void readingAgainSaysSoWhenItIsStillNotRecognized() {
        given(projector.find(HotelEmailFixtures.UNKNOWN_EMAIL)).willReturn(Optional.of(HotelEmailFixtures.unknownWaiting()));
        given(hotelEmails.readAgain(any(), any())).willReturn(HotelEmails.ReadAgain.STILL_NOT_RECOGNIZED);

        assertThat(mockMvc.post().uri("/hotel-emails/" + UNKNOWN + "/read-again").with(csrf()))
                .flash()
                .containsEntry(HotelEmailsController.DONE,
                        "Read again: still not recognized. No handler reads booking@strandhotel-moewe.example yet.");
    }

    @Test
    void readingAgainWithTheTextGoneSaysToForwardItAgain() {
        given(projector.find(HotelEmailFixtures.UNKNOWN_EMAIL)).willReturn(Optional.of(HotelEmailFixtures.unknownWaiting()));
        given(hotelEmails.readAgain(any(), any())).willReturn(HotelEmails.ReadAgain.TEXT_GONE);

        assertThat(mockMvc.post().uri("/hotel-emails/" + UNKNOWN + "/read-again").with(csrf()))
                .flash()
                .containsEntry(HotelEmailsController.DONE,
                        "The text of this email is no longer kept, so it cannot be read again. Forward it again instead.");
    }

    @Test
    void aRefusedReadAgainSaysWhyOnTheList() {
        given(projector.find(HotelEmailFixtures.UNKNOWN_EMAIL)).willReturn(Optional.of(HotelEmailFixtures.unknownWaiting()));
        willThrow(new BookingEmailAlreadyRead("read")).given(hotelEmails).readAgain(any(), any());

        assertThat(mockMvc.post().uri("/hotel-emails/" + UNKNOWN + "/read-again").with(csrf()))
                .hasRedirectedUrl("/hotel-emails")
                .flash()
                .containsEntry(HotelEmailsController.DONE, "This email has already been read, matched or dismissed.");
    }

    @Test
    void readingAgainAnEmailThatDoesNotExistGoesToAll() {
        assertThat(mockMvc.post().uri("/hotel-emails/" + UNKNOWN + "/read-again").with(csrf()))
                .hasRedirectedUrl("/hotel-emails?show=all");
        then(hotelEmails).shouldHaveNoInteractions();
    }

    private static final String CANCELLATION = HotelEmailFixtures.CANCELLATION_EMAIL.id().toString();
    private static final String STAY = HotelEmailFixtures.STAY.id().toString();

    private static StayChoice cancelled(StayChoice stay) {
        return new StayChoice(stay.hotelBookingId(), stay.hotelName(), stay.city(), stay.country(),
                stay.checkIn(), stay.checkOut(), stay.checkOutAt(), true);
    }

    private void cancellationWaitingWith(CancellationOffer offer) {
        given(projector.waiting()).willReturn(List.of(HotelEmailFixtures.marriottCancellationWaiting()));
        given(projector.find(HotelEmailFixtures.CANCELLATION_EMAIL))
                .willReturn(Optional.of(HotelEmailFixtures.marriottCancellationWaiting()));
        given(projector.cancellationOffer(HotelEmailFixtures.CANCELLATION_EMAIL)).willReturn(Optional.of(offer));
    }

    @Test
    void aCancellationWhoseStayIsStillBookedShowsItAndARedCancelLink() {
        cancellationWaitingWith(new CancellationOffer(true, List.of(HotelEmailFixtures.westbrook())));

        assertThat(mockMvc.get().uri("/hotel-emails"))
                .bodyText()
                .contains("<div class=\"hotel-email-line hotel-email-stay\"><strong>Still booked:</strong> Fairfield Westbrook, 9 Dec – 11 Dec 2026</div>")
                .contains("<div class=\"hotel-email-actions\">"
                          + "<a href=\"/booked-hotels/" + STAY + "/cancel?email=" + CANCELLATION + "\" class=\"danger\">Cancel this matched stay</a>"
                          + "<span class=\"held-slot\" aria-hidden=\"true\">Record as new</span>"
                          + "<a href=\"/hotel-emails/" + CANCELLATION + "/dismiss\">Dismiss</a></div>");
    }

    @Test
    void aCancellationWhoseStayIsAlreadyCancelledIsMatchedByAOneClickForm() {
        cancellationWaitingWith(new CancellationOffer(true, List.of(cancelled(HotelEmailFixtures.westbrook()))));

        assertThat(mockMvc.get().uri("/hotel-emails"))
                .bodyText()
                .contains("<form class=\"row-action\" method=\"post\" action=\"/hotel-emails/" + CANCELLATION
                          + "/match-cancelled?stay=" + STAY + "\"><input type=\"hidden\" name=\"_csrf\"")
                .contains("<button type=\"submit\">Match with this cancelled stay</button></form>");
    }

    @Test
    void matchingWithACancelledStaySaysWhichStayOnTheList() {
        given(projector.find(HotelEmailFixtures.CANCELLATION_EMAIL)).willReturn(
                Optional.of(HotelEmailFixtures.marriottCancellationWaiting()),
                Optional.of(new HotelEmailView(HotelEmailFixtures.CANCELLATION_EMAIL, "", "", "",
                        HotelEmailFixtures.RECEIVED, null,
                        HotelEmailFixtures.marriottCancellationWaiting().cancellationRead().orElseThrow(),
                        new HotelEmailView.Linked(Optional.of(HotelEmailFixtures.westbrook()), HotelEmailFixtures.RECEIVED))));

        assertThat(mockMvc.post().uri("/hotel-emails/" + CANCELLATION + "/match-cancelled?stay=" + STAY).with(csrf()))
                .hasRedirectedUrl("/hotel-emails")
                .flash()
                .containsEntry(HotelEmailsController.DONE,
                        "Matched the Marriott cancellation with Fairfield Westbrook, 9 Dec – 11 Dec 2026.");
        then(hotelEmails).should().matchCancellation(any(), eq(HotelEmailFixtures.CANCELLATION_EMAIL),
                eq(HotelEmailFixtures.STAY), eq(Instant.parse("2026-12-01T20:00:00Z")));
    }

    @Test
    void aRefusedMatchWithACancelledStaySaysNothingWasMatched() {
        given(projector.find(HotelEmailFixtures.CANCELLATION_EMAIL))
                .willReturn(Optional.of(HotelEmailFixtures.marriottCancellationWaiting()));
        willThrow(new NotThisCancellationsStay("no")).given(hotelEmails).matchCancellation(any(), any(), any(), any());

        assertThat(mockMvc.post().uri("/hotel-emails/" + CANCELLATION + "/match-cancelled?stay=" + STAY).with(csrf()))
                .flash()
                .containsEntry(HotelEmailsController.DONE,
                        "That stay is not the one this cancellation names any more. Nothing was matched.");
    }

    @Test
    void matchingAnEmailThatIsNotACancellationGoesToAll() {
        given(projector.find(HotelEmailFixtures.IHG_EMAIL)).willReturn(Optional.of(HotelEmailFixtures.ihgWaiting()));

        assertThat(mockMvc.post().uri("/hotel-emails/" + IHG + "/match-cancelled?stay=" + STAY).with(csrf()))
                .hasRedirectedUrl("/hotel-emails?show=all");
        then(hotelEmails).shouldHaveNoInteractions();
    }

    @Test
    void twoStaysWithTheNightsAreChosenBetweenOnTheirOwnPage() {
        StayChoice other = new StayChoice(HotelBookingId.of(UUID.fromString("55555555-5555-5555-5555-555555555555")),
                "Westbrook Harbor Inn", "Westbrook", "US", HotelEmailFixtures.westbrook().checkIn(),
                HotelEmailFixtures.westbrook().checkOut(), HotelEmailFixtures.westbrook().checkOutAt(), true);
        cancellationWaitingWith(new CancellationOffer(false, List.of(HotelEmailFixtures.westbrook(), other)));

        assertThat(mockMvc.get().uri("/hotel-emails"))
                .bodyText()
                .as("The why above the link, in the first slot")
                .contains("<div class=\"hotel-email-actions\"><span class=\"explained-action\">"
                          + "<span class=\"action-context\">2 stays have these nights</span>"
                          + "<a href=\"/hotel-emails/" + CANCELLATION + "/choose\">Choose the matching stay</a></span>")
                .as("And not said again on a line of the email")
                .doesNotContain("<div class=\"hotel-email-line hotel-email-stay\">");
        assertThat(mockMvc.get().uri("/hotel-emails/" + CANCELLATION + "/choose"))
                .hasStatusOk()
                .bodyText()
                .contains("<h1>Which stay does this cancel?</h1>")
                .contains("<span>Fairfield by Marriott Inn &amp; Suites Westbrook</span>")
                .as("Each number on a line of its own")
                .contains("<div class=\"email-card-line email-card-number\">Confirmation 0X1234ABCD</div>")
                .contains("<div class=\"email-card-line email-card-number\">Cancellation 0C5678WXYZ</div>")
                .contains("<p class=\"intro\">These stays match the nights in the cancellation email, "
                          + "but don't match any of their confirmation numbers.</p>")
                .as("A booked one is cancelled on its Cancel page, in red")
                .contains("<a class=\"cancel-button\" href=\"/booked-hotels/" + STAY + "/cancel?email=" + CANCELLATION
                          + "\">Match and Cancel this stay</a>")
                .as("A cancelled one is matched in one click")
                .contains("<div class=\"stay-line\">Westbrook, US · 9 Dec – 11 Dec 2026 · already marked as cancelled</div>")
                .contains("<form method=\"post\" action=\"/hotel-emails/" + CANCELLATION
                          + "/match-cancelled?stay=55555555-5555-5555-5555-555555555555\">")
                .contains("<button type=\"submit\" class=\"match-button\">Match with this cancelled stay</button>");
    }

    @Test
    void theChoosePageWithOneStayGoesBackToTheList() {
        cancellationWaitingWith(new CancellationOffer(true, List.of(HotelEmailFixtures.westbrook())));

        assertThat(mockMvc.get().uri("/hotel-emails/" + CANCELLATION + "/choose"))
                .hasRedirectedUrl("/hotel-emails");
    }

    @Test
    void aHeldSlotIsDrawnInvisibleWithItsWords() {
        given(projector.waiting()).willReturn(List.of(HotelEmailFixtures.marriottCancellationWaiting()));
        String id = HotelEmailFixtures.CANCELLATION_EMAIL.id().toString();

        assertThat(mockMvc.get().uri("/hotel-emails"))
                .bodyText()
                .contains("<div class=\"hotel-email-actions\">"
                          + "<span class=\"held-slot\" aria-hidden=\"true\">Match with stay</span>"
                          + "<span class=\"held-slot\" aria-hidden=\"true\">Record as new</span>"
                          + "<a href=\"/hotel-emails/" + id + "/dismiss\">Dismiss</a></div>");
    }

    @Test
    void aHandledRowShowsItsOutcomeAndNoActions() {
        given(projector.all()).willReturn(List.of(HotelEmailFixtures.ihgLinked(), HotelEmailFixtures.unknownDismissed()));

        assertThat(mockMvc.get().uri("/hotel-emails?show=all"))
                .bodyText()
                .contains("<div class=\"hotel-email-outcome\"><span class=\"done\">Matched</span> with "
                          + "<a href=\"/booked-hotels?filter=all\">Fairfield Westbrook, 9 Dec – 11 Dec 2026</a> · 1 Dec, 12:10</div>")
                .contains("<div class=\"hotel-email-outcome\"><span class=\"done\">Dismissed</span> · 1 Dec, 12:12</div>")
                .as("Marked, so its title mutes")
                .contains("<div class=\"hotel-email handled\" id=\"email-" + HotelEmailFixtures.IHG_EMAIL.id() + "\">")
                .doesNotContain("<div class=\"hotel-email-actions\">");
    }

    @Test
    void aMatchWithAnUnknownStayNamesItPlainly() {
        HotelEmailView waiting = HotelEmailFixtures.ihgWaiting();
        given(projector.all()).willReturn(List.of(new HotelEmailView(waiting.bookingEmailId(), waiting.senderName(),
                waiting.senderAddress(), waiting.subject(), waiting.receivedAt(), waiting.confirmation(),
                new HotelEmailView.Linked(Optional.empty(), Instant.parse("2026-12-01T20:10:00Z")))));

        assertThat(mockMvc.get().uri("/hotel-emails?show=all"))
                .bodyText()
                .contains("<div class=\"hotel-email-outcome\"><span class=\"done\">Matched</span> with a stay · 1 Dec, 12:10</div>");
    }

    @Test
    void theToolbarSaysWhereToForwardAndWhichListIsShown() {
        assertThat(mockMvc.get().uri("/hotel-emails"))
                .bodyText()
                .contains("<span>Forward to <strong>hotel@inbound.jittertravel.com</strong></span>")
                .as("Waiting is current; All is a link")
                .contains("<div class=\"hotel-emails-show\"><span class=\"active\" aria-current=\"page\">Waiting</span>"
                          + "<a href=\"/hotel-emails?show=all\">All</a></div>");
        assertThat(mockMvc.get().uri("/hotel-emails?show=all"))
                .bodyText()
                .as("All is current; Waiting is a link")
                .contains("<div class=\"hotel-emails-show\"><a href=\"/hotel-emails\">Waiting</a>"
                          + "<span class=\"active\" aria-current=\"page\">All</span></div>");
    }

    @Test
    void nothingWaitingSaysSoAndOffersTheRest() {
        given(projector.all()).willReturn(Collections.nCopies(14, HotelEmailFixtures.unknownDismissed()));

        assertThat(mockMvc.get().uri("/hotel-emails"))
                .bodyText()
                .contains("<div class=\"hotel-email-list hotel-emails-empty\"><strong>Every hotel email is accounted for.</strong>"
                          + "New ones appear here as they are forwarded. <a href=\"/hotel-emails?show=all\">See all 14</a></div>");
    }

    @Test
    void nothingEverForwardedSaysHowToStart() {
        assertThat(mockMvc.get().uri("/hotel-emails"))
                .bodyText()
                .as("No See all link to an empty list")
                .contains("<strong>Every hotel email is accounted for.</strong>New ones appear here as they are forwarded. </div>");
        assertThat(mockMvc.get().uri("/hotel-emails?show=all"))
                .bodyText()
                .contains("<div class=\"hotel-email-list hotel-emails-empty\"><strong>No hotel emails yet.</strong>"
                          + "Forward a booking confirmation to hotel@inbound.jittertravel.com and it appears here.</div>");
    }

    @Test
    void aDeliveryStillHeldOffersItsJsonOnTheReceivedLine() {
        given(projector.waiting()).willReturn(List.of(HotelEmailFixtures.ihgWaiting(),
                HotelEmailFixtures.marriottCancellationWaiting()));
        recentDeliveries.keep(HotelEmailFixtures.IHG_EMAIL, "{}");

        assertThat(mockMvc.get().uri("/hotel-emails"))
                .bodyText()
                .contains("<div class=\"hotel-email-line\">via IHG · received 1 Dec, 11:55 · "
                          + "<a href=\"/hotel-emails/" + IHG + ".json\" class=\"hotel-email-download\">Download JSON</a></div>")
                .as("Not held: no link to a 404")
                .contains("<div class=\"hotel-email-line\">via Marriott · received 1 Dec, 11:55</div>");
    }

    @Test
    void aFinishedActionLeavesAGreenLine() {
        assertThat(mockMvc.get().uri("/hotel-emails").flashAttr(HotelEmailsController.DONE, "Matched the IHG email with Fairfield Westbrook."))
                .bodyText()
                .contains("<div class=\"hotel-emails-done\" role=\"status\">Matched the IHG email with Fairfield Westbrook.</div>");
        assertThat(mockMvc.get().uri("/hotel-emails"))
                .bodyText()
                .as("Only after an action")
                .doesNotContain("class=\"hotel-emails-done\"");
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
                .contains("<span class=\"email-card-chip unrecognized\">Not recognized</span>")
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

    /** Reached from the "waiting to be handled" problem (D7), the way out and the success both go back there. */
    @Test
    void reachedFromTheProblemTheMatchPageLeadsBackToScheduleProblems() {
        given(projector.find(HotelEmailFixtures.IHG_EMAIL)).willReturn(Optional.of(HotelEmailFixtures.ihgWaiting()));
        given(projector.upcomingStays(any())).willReturn(List.of(HotelEmailFixtures.westbrook()));

        assertThat(mockMvc.get().uri("/hotel-emails/" + IHG + "/link?from=problems-list"))
                .bodyText()
                .contains("<a href=\"/schedule-problems?view=list\">back to schedule problems</a>")
                .contains("<input type=\"hidden\" name=\"from\" value=\"problems-list\"/>");
        assertThat(mockMvc.post().uri("/hotel-emails/" + IHG + "/link").with(csrf())
                .param("hotelBookingId", HotelEmailFixtures.STAY.id().toString())
                .param("from", "problems-list"))
                .hasRedirectedUrl("/schedule-problems?view=list");
    }

    @Test
    void reachedFromTheProblemTheDismissPageLeadsBackToScheduleProblems() {
        given(projector.find(HotelEmailFixtures.UNKNOWN_EMAIL)).willReturn(Optional.of(HotelEmailFixtures.unknownWaiting()));

        assertThat(mockMvc.get().uri("/hotel-emails/" + UNKNOWN + "/dismiss?from=problems-calendar"))
                .bodyText()
                .contains("<a class=\"back-link\" href=\"/schedule-problems?view=calendar\">Back to schedule problems</a>")
                .contains("<input type=\"hidden\" name=\"from\" value=\"problems-calendar\"/>");
        assertThat(mockMvc.post().uri("/hotel-emails/" + UNKNOWN + "/dismiss").with(csrf())
                .param("from", "problems-calendar"))
                .hasRedirectedUrl("/schedule-problems?view=calendar");
    }

    @Test
    void reachedFromTheProblemAOneClickMatchGoesBackButARefusalStaysOnTheList() {
        given(projector.find(HotelEmailFixtures.CANCELLATION_EMAIL))
                .willReturn(Optional.of(HotelEmailFixtures.marriottCancellationWaiting()));

        assertThat(mockMvc.post().uri("/hotel-emails/" + CANCELLATION + "/match-cancelled?stay=" + STAY).with(csrf())
                .param("from", "problems-list"))
                .hasRedirectedUrl("/schedule-problems?view=list");

        willThrow(new NotThisCancellationsStay("no")).given(hotelEmails).matchCancellation(any(), any(), any(), any());
        assertThat(mockMvc.post().uri("/hotel-emails/" + CANCELLATION + "/match-cancelled?stay=" + STAY).with(csrf())
                .param("from", "problems-list"))
                .as("Hotel Emails is the only page that can say why")
                .hasRedirectedUrl("/hotel-emails");
    }

    @Test
    void reachedFromTheProblemTheChoosePageCarriesItsOriginOnToTheCancelPage() {
        StayChoice other = new StayChoice(HotelBookingId.of(UUID.fromString("55555555-5555-5555-5555-555555555555")),
                "Westbrook Harbor Inn", "Westbrook", "US", HotelEmailFixtures.westbrook().checkIn(),
                HotelEmailFixtures.westbrook().checkOut(), HotelEmailFixtures.westbrook().checkOutAt(), true);
        cancellationWaitingWith(new CancellationOffer(false, List.of(HotelEmailFixtures.westbrook(), other)));

        assertThat(mockMvc.get().uri("/hotel-emails/" + CANCELLATION + "/choose?from=problems-list"))
                .bodyText()
                .contains("<a class=\"cancel-button\" href=\"/booked-hotels/" + STAY + "/cancel?email=" + CANCELLATION
                          + "&amp;from=problems-list\">Match and Cancel this stay</a>")
                .doesNotContain("&amp;day=")
                .contains("<input type=\"hidden\" name=\"from\" value=\"problems-list\"/>")
                .contains("<a href=\"/schedule-problems?view=list\">back to schedule problems</a>");
    }

    @Test
    void reachedFromTheCalendarTheChoosePageCarriesTheDayOnToo() {
        StayChoice other = new StayChoice(HotelBookingId.of(UUID.fromString("55555555-5555-5555-5555-555555555555")),
                "Westbrook Harbor Inn", "Westbrook", "US", HotelEmailFixtures.westbrook().checkIn(),
                HotelEmailFixtures.westbrook().checkOut(), HotelEmailFixtures.westbrook().checkOutAt(), true);
        cancellationWaitingWith(new CancellationOffer(false, List.of(HotelEmailFixtures.westbrook(), other)));

        assertThat(mockMvc.get().uri("/hotel-emails/" + CANCELLATION + "/choose?from=calendar&day=2026-12-09"))
                .bodyText()
                .contains("href=\"/booked-hotels/" + STAY + "/cancel?email=" + CANCELLATION
                          + "&amp;from=calendar&amp;day=2026-12-09\"");
    }

    @Test
    void theListMarksEachRowSoAFixCanOpenItThere() {
        given(projector.waiting()).willReturn(List.of(HotelEmailFixtures.ihgWaiting()));

        assertThat(mockMvc.get().uri("/hotel-emails"))
                .bodyText()
                .contains("<div class=\"hotel-email\" id=\"email-" + IHG + "\">");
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
