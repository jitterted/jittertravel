package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.CancelHotel;
import dev.ted.jittertravel.application.CancellationOffer;
import dev.ted.jittertravel.application.HotelDetailsView;
import dev.ted.jittertravel.application.HotelDetailsViewProjector;
import dev.ted.jittertravel.application.HotelEmails;
import dev.ted.jittertravel.application.HotelEmailsProjector;
import dev.ted.jittertravel.application.StayChoice;
import dev.ted.jittertravel.application.TransfersByEndpointProjector;
import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.BookingEmailNotWaiting;
import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.HotelBookingNotFound;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

@Tag("spring")
@WebMvcTest(CancelHotelController.class)
@Import(WebTodayTestConfig.class)
@WithMockUser(roles = "OWNER")
class CancelHotelControllerTest {

    @Autowired
    private MockMvcTester mockMvc;

    @MockitoBean
    CancelHotel cancelHotel;

    @MockitoBean
    HotelDetailsViewProjector detailsProjector;

    @MockitoBean
    TransfersByEndpointProjector transfersByEndpoint;

    @MockitoBean
    HotelEmailsProjector hotelEmailsProjector;

    @MockitoBean
    HotelEmails hotelEmails;

    private static final String EMAIL = HotelEmailFixtures.CANCELLATION_EMAIL.id().toString();

    /** The cancellation email names this stay (D8): its row's Cancel link lands here. */
    private void cancellationNames(UUID bookingId, boolean byNumber) {
        HotelBookingId stay = HotelBookingId.of(bookingId);
        given(hotelEmailsProjector.find(HotelEmailFixtures.CANCELLATION_EMAIL))
                .willReturn(Optional.of(HotelEmailFixtures.marriottCancellationWaiting()));
        StayChoice westbrook = HotelEmailFixtures.westbrook();
        given(hotelEmailsProjector.cancellationOffer(HotelEmailFixtures.CANCELLATION_EMAIL))
                .willReturn(Optional.of(new CancellationOffer(byNumber, List.of(new StayChoice(stay,
                        westbrook.hotelName(), westbrook.city(), westbrook.country(), westbrook.checkIn(),
                        westbrook.checkOut(), westbrook.checkOutAt(), false)))));
    }

    @Test
    void reachedFromACancellationEmailTheEmailSitsAboveTheStayAndTheReasonIsFilledIn() throws Exception {
        UUID bookingId = UUID.randomUUID();
        given(detailsProjector.findById(any())).willReturn(Optional.of(viewFor(bookingId)));
        cancellationNames(bookingId, false);

        String body = mockMvc.get().uri("/booked-hotels/" + bookingId + "/cancel?email=" + EMAIL).exchange()
                .getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(body)
                .as("The email's card, in the list's words")
                .contains("<span>Fairfield by Marriott Inn &amp; Suites Westbrook</span>")
                .contains("<div class=\"label\">The email</div>")
                .contains("<div class=\"label\">The stay it cancels</div>")
                .as("The reason names the sender")
                .contains("value=\"Cancelled by email from Marriott\"")
                .as("The form carries the email, and says what the submit also does")
                .contains("<input type=\"hidden\" name=\"email\" value=\"" + EMAIL + "\"/>")
                .contains("<p class=\"consequence\">Cancelling also matches the email with this stay.</p>")
                .as("Both ways out lead back to Hotel Emails")
                .contains("href=\"/hotel-emails\">Keep it — back to Hotel Emails</a>");
        assertThat(body.indexOf("The email</div>"))
                .as("Option A: the email above the stay")
                .isLessThan(body.indexOf("<div class=\"name\">Grand Hotel</div>"));
    }

    @Test
    void anEmailThatDoesNotNameThisStayLeavesThePageAsItIs() {
        UUID bookingId = UUID.randomUUID();
        given(detailsProjector.findById(any())).willReturn(Optional.of(viewFor(bookingId)));
        cancellationNames(UUID.randomUUID(), true);

        assertThat(mockMvc.get().uri("/booked-hotels/" + bookingId + "/cancel?email=" + EMAIL))
                .bodyText()
                .doesNotContain("<div class=\"label\">The email</div>")
                .doesNotContain("name=\"email\"")
                .doesNotContain("Cancelled by email from")
                .contains("Keep it — back to the list");
    }

    @Test
    void cancellingFromAnEmailCancelsThenMatchesAndGoesBackToHotelEmails() {
        UUID bookingId = UUID.randomUUID();
        cancellationNames(bookingId, true);

        assertThat(mockMvc.post().uri("/booked-hotels/" + bookingId + "/cancel")
                .param("reason", "Cancelled by email from Marriott")
                .param("email", EMAIL)
                .with(csrf()))
                .hasRedirectedUrl("/hotel-emails")
                .flash().containsEntry(HotelEmailsController.DONE,
                        "Cancelled Fairfield Westbrook and matched the Marriott email with it.");
        InOrder order = inOrder(cancelHotel, hotelEmails);
        order.verify(cancelHotel).cancelHotel(any(), eq(new CancelHotelRequest(bookingId, "Cancelled by email from Marriott")));
        order.verify(hotelEmails).matchCancellation(any(), eq(HotelEmailFixtures.CANCELLATION_EMAIL),
                eq(HotelBookingId.of(bookingId)), eq(WebTodayTestConfig.FIXED_INSTANT));
    }

    /** Matched by nights alone, an email can offer more than one stay: the message names the one cancelled. */
    @Test
    void ofTwoStaysOfferedTheMessageNamesTheOneCancelled() {
        UUID cancelledId = UUID.randomUUID();
        StayChoice westbrook = HotelEmailFixtures.westbrook();
        StayChoice otherStay = new StayChoice(HotelBookingId.of(UUID.randomUUID()), "Harbourside Inn",
                westbrook.city(), westbrook.country(), westbrook.checkIn(), westbrook.checkOut(),
                westbrook.checkOutAt(), false);
        StayChoice cancelledStay = new StayChoice(HotelBookingId.of(cancelledId), "Fairfield Westbrook",
                westbrook.city(), westbrook.country(), westbrook.checkIn(), westbrook.checkOut(),
                westbrook.checkOutAt(), false);
        given(hotelEmailsProjector.find(HotelEmailFixtures.CANCELLATION_EMAIL))
                .willReturn(Optional.of(HotelEmailFixtures.marriottCancellationWaiting()));
        given(hotelEmailsProjector.cancellationOffer(HotelEmailFixtures.CANCELLATION_EMAIL))
                .willReturn(Optional.of(new CancellationOffer(false, List.of(otherStay, cancelledStay))));

        assertThat(mockMvc.post().uri("/booked-hotels/" + cancelledId + "/cancel")
                .param("reason", "Cancelled by email from Marriott")
                .param("email", EMAIL)
                .with(csrf()))
                .flash().containsEntry(HotelEmailsController.DONE,
                        "Cancelled Fairfield Westbrook and matched the Marriott email with it.");
    }

    /** The "cancelled by email" problem's fix link (D8) names its origin, and the page goes back there. */
    @Test
    void reachedFromTheProblemBothWaysOutLeadBackToScheduleProblems() {
        UUID bookingId = UUID.randomUUID();
        given(detailsProjector.findById(any())).willReturn(Optional.of(viewFor(bookingId)));
        cancellationNames(bookingId, true);

        assertThat(mockMvc.get().uri("/booked-hotels/" + bookingId + "/cancel?email=" + EMAIL + "&from=problems-list"))
                .bodyText()
                .contains("<div class=\"label\">The email</div>")
                .contains("href=\"/schedule-problems?view=list\">Keep it — back to schedule problems</a>");
        assertThat(mockMvc.post().uri("/booked-hotels/" + bookingId + "/cancel")
                .param("email", EMAIL)
                .param("from", "problems-list")
                .with(csrf()))
                .hasRedirectedUrl("/schedule-problems?view=list");
    }

    @Test
    void aRefusedMatchFromTheProblemStillGoesToHotelEmailsWhichSaysSo() {
        UUID bookingId = UUID.randomUUID();
        cancellationNames(bookingId, true);
        willThrow(new BookingEmailNotWaiting("already matched"))
                .given(hotelEmails).matchCancellation(any(), any(), any(), any());

        assertThat(mockMvc.post().uri("/booked-hotels/" + bookingId + "/cancel")
                .param("email", EMAIL)
                .param("from", "problems-list")
                .with(csrf()))
                .hasRedirectedUrl("/hotel-emails")
                .flash().containsKey(HotelEmailsController.DONE);
    }

    @Test
    void aRefusedMatchAfterCancellingSaysTheStayIsCancelledAndTheEmailNotMatched() {
        UUID bookingId = UUID.randomUUID();
        cancellationNames(bookingId, true);
        willThrow(new BookingEmailNotWaiting("already matched"))
                .given(hotelEmails).matchCancellation(any(), any(), any(), any());

        assertThat(mockMvc.post().uri("/booked-hotels/" + bookingId + "/cancel")
                .param("email", EMAIL)
                .with(csrf()))
                .hasRedirectedUrl("/hotel-emails")
                .flash().containsEntry(HotelEmailsController.DONE,
                        "Cancelled Fairfield Westbrook. The Marriott email was not matched with it: already matched");
    }

    @Test
    void aStayAlreadyCancelledFromAnEmailSaysNothingChanged() {
        UUID bookingId = UUID.randomUUID();
        cancellationNames(bookingId, true);
        willThrow(new HotelBookingNotFound("gone")).given(cancelHotel).cancelHotel(any(), any());

        assertThat(mockMvc.post().uri("/booked-hotels/" + bookingId + "/cancel")
                .param("email", EMAIL)
                .with(csrf()))
                .hasRedirectedUrl("/hotel-emails")
                .flash().containsEntry(HotelEmailsController.DONE, "That stay was already cancelled. Nothing was changed.");
        then(hotelEmails).shouldHaveNoInteractions();
    }

    /** M2: the rides planned to or from this hotel, above the reason field. */
    @Test
    void theRidesLeftBehindAreListedAboveTheReason() throws Exception {
        UUID bookingId = UUID.randomUUID();
        given(detailsProjector.findById(any())).willReturn(Optional.of(viewFor(bookingId)));
        given(transfersByEndpoint.transfersReferencing(
                eq(Set.of(new EndpointSource.Hotel(HotelBookingId.of(bookingId)))), any()))
                .willReturn(TransfersLeftBehindTest.oneRideTo());

        String body = mockMvc.get().uri("/booked-hotels/" + bookingId + "/cancel").exchange()
                .getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(body)
                .contains(TransfersLeftBehindTest.title("1 ground transfer goes to this hotel"))
                .contains(TransfersLeftBehindTest.ONE_RIDE_LINE)
                .contains("<span>It stays planned. Schedule Problems will list it until you change or cancel it.</span>");
        assertThat(body.indexOf(TransfersLeftBehindTest.NO_LINE))
                .as("above the reason field")
                .isLessThan(body.indexOf("name=\"reason\""));
    }

    @Test
    void withNoRidesLeftBehindThereIsNoLine() {
        given(detailsProjector.findById(any())).willReturn(Optional.of(viewFor(UUID.randomUUID())));

        assertThat(mockMvc.get().uri("/booked-hotels/" + UUID.randomUUID() + "/cancel"))
                .hasStatusOk()
                .bodyText()
                .doesNotContain(TransfersLeftBehindTest.NO_LINE);
    }

    private static HotelDetailsView viewFor(UUID bookingId) {
        return new HotelDetailsView(
                HotelBookingId.of(bookingId),
                "Grand Hotel",
                new Address("123 Unter den Linden", "Berlin", "", "10117", "Germany", "Berlin"),
                LocalDateTime.of(2026, 7, 1, 15, 0),
                LocalDateTime.of(2026, 7, 5, 11, 0),
                BookingIntent.TENTATIVE,
                "https://maps.example/grand",
                LocalDateTime.of(2026, 6, 24, 18, 0));
    }

    @Test
    void getRendersCancelConfirmationPageForKnownBooking() {
        UUID bookingId = UUID.randomUUID();
        given(detailsProjector.findById(any())).willReturn(Optional.of(viewFor(bookingId)));

        assertThat(mockMvc.get().uri("/booked-hotels/" + bookingId + "/cancel"))
                .hasStatusOk()
                .bodyText()
                .contains("Grand Hotel")
                .contains("Berlin, Germany");
    }

    @Test
    void getOnUnknownBookingRedirectsToList() {
        given(detailsProjector.findById(any())).willReturn(Optional.empty());

        assertThat(mockMvc.get().uri("/booked-hotels/" + UUID.randomUUID() + "/cancel"))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/booked-hotels");
    }

    @Test
    void cancellingRedirectsBackToTheList() {
        assertThat(mockMvc.post().uri("/booked-hotels/" + UUID.randomUUID() + "/cancel")
                .with(csrf())
                .param("reason", "Trip called off"))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/booked-hotels");
    }

    // -------------------------------------------------------------------------
    // Both ways out go where the link was clicked (docs/archived/CancelReturnsWhereYouCameFromPlan.md)
    // -------------------------------------------------------------------------

    @Test
    void cancellingFromACalendarBinReturnsToTheDayItWasOn() {
        assertThat(mockMvc.post().uri("/booked-hotels/" + UUID.randomUUID() + "/cancel")
                .with(csrf())
                .param("from", "calendar")
                .param("day", "2026-07-03"))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/calendar?day=2026-07-03");
    }

    @Test
    void keepItFromACalendarBinLeadsBackToThatDayAndTheFormCarriesBoth() {
        UUID bookingId = UUID.randomUUID();
        given(detailsProjector.findById(any())).willReturn(Optional.of(viewFor(bookingId)));

        assertThat(mockMvc.get().uri("/booked-hotels/" + bookingId + "/cancel?from=calendar&day=2026-07-03"))
                .hasStatusOk()
                .bodyText()
                .contains("<a class=\"keep-link\" href=\"/calendar?day=2026-07-03\">Keep it — back to the calendar</a>")
                .contains("<input type=\"hidden\" name=\"from\" value=\"calendar\"")
                .contains("<input type=\"hidden\" name=\"day\" value=\"2026-07-03\"");
    }

    @Test
    void keepItWithNoOriginLeadsToTheListNotTheEditPage() {
        UUID bookingId = UUID.randomUUID();
        given(detailsProjector.findById(any())).willReturn(Optional.of(viewFor(bookingId)));

        assertThat(mockMvc.get().uri("/booked-hotels/" + bookingId + "/cancel"))
                .hasStatusOk()
                .bodyText()
                .contains("<a class=\"keep-link\" href=\"/booked-hotels\">Keep it — back to the list</a>")
                .doesNotContain("name=\"day\"");
    }

    @Test
    void requestCarriesThePathIdAndTheReason() {
        UUID bookingId = UUID.randomUUID();

        mockMvc.post().uri("/booked-hotels/" + bookingId + "/cancel")
                .with(csrf())
                .param("reason", "Trip called off")
                .exchange();

        then(cancelHotel).should().cancelHotel(any(),
                eq(new CancelHotelRequest(bookingId, "Trip called off")));
    }

    @Test
    void omittedReasonBecomesEmptyRatherThanNull() {
        UUID bookingId = UUID.randomUUID();

        mockMvc.post().uri("/booked-hotels/" + bookingId + "/cancel")
                .with(csrf())
                .exchange();

        then(cancelHotel).should().cancelHotel(any(),
                eq(new CancelHotelRequest(bookingId, "")));
    }

    @Test
    void alreadyGoneBookingRedirectsToListInsteadOfThrowing() {
        willThrow(new HotelBookingNotFound("No hotel booking found to cancel"))
                .given(cancelHotel).cancelHotel(any(), any());

        assertThat(mockMvc.post().uri("/booked-hotels/" + UUID.randomUUID() + "/cancel")
                .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/booked-hotels");
    }

    @Test
    void malformedBookingIdRedirectsInsteadOfThrowing() {
        assertThat(mockMvc.post().uri("/booked-hotels/not-a-uuid/cancel")
                .with(csrf()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/booked-hotels");

        then(cancelHotel).shouldHaveNoInteractions();
    }
}
