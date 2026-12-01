package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.ChangeHotel;
import dev.ted.jittertravel.application.HotelDetailsView;
import dev.ted.jittertravel.application.HotelDetailsViewProjector;
import dev.ted.jittertravel.application.TransfersByEndpointProjector;
import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.CheckInNotInFuture;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.HotelBookingNotFound;
import dev.ted.jittertravel.domain.InvalidHotelDateRange;
import dev.ted.jittertravel.domain.InvalidEnteredLocation;
import dev.ted.jittertravel.domain.InvalidLocationEntry;
import dev.ted.jittertravel.domain.LocationField;
import dev.ted.jittertravel.domain.LocationRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

@Tag("spring")
@WebMvcTest(ChangeHotelController.class)
@WithMockUser(roles = "OWNER")
class ChangeHotelControllerTest {

    @Autowired
    private MockMvcTester mockMvc;

    @MockitoBean
    ChangeHotel changeHotel;

    @MockitoBean
    HotelDetailsViewProjector detailsProjector;

    @MockitoBean
    Clock clock;

    @MockitoBean
    TransfersByEndpointProjector transfersByEndpoint;

    @BeforeEach
    void setUp() {
        given(clock.instant()).willReturn(Instant.parse("2026-06-01T00:00:00Z"));
        given(clock.getZone()).willReturn(ZoneId.systemDefault());
    }

    @Test
    void getWithKnownBookingIdRendersChangeForm() {
        String bookingId = UUID.randomUUID().toString();
        given(detailsProjector.findById(any())).willReturn(Optional.of(detailsFor(bookingId)));

        assertThat(mockMvc.get().uri("/booked-hotels/" + bookingId))
                .hasStatusOk()
                .bodyText()
                // The change page is edit-only: cancelling is a separate action reached from the
                // /booked-hotels list, so this page hosts no cancel affordance of its own.
                .doesNotContain("Cancel this booking")
                .doesNotContain("/cancel")
                // The note explaining that (change-hotel.html) is written as a Thymeleaf parser
                // comment, which the template engine removes before the response is written. This
                // is the case that proves the mechanism the templates rely on — see
                // TemplateCommentsAreParserLevelTest, which requires every comment to be written
                // that way but cannot itself show that the engine honours it.
                .doesNotContain("Thymeleaf parser comment")
                .doesNotContain("<!--");
    }

    /**
     * Which booking is being changed is path data: the template reads the URI template variable,
     * so the form's action names it while the page submits no id of its own. Both halves matter —
     * a hidden field would let a crafted POST re-target another booking, and an unresolved
     * {@code ${hotelBookingId}} would quietly render an action of {@code /booked-hotels/} rather
     * than fail, which is why the id is asserted and not merely its absence.
     */
    @Test
    void theFormPostsBackToThePathAndCarriesNoIdOfItsOwn() {
        String bookingId = UUID.randomUUID().toString();
        given(detailsProjector.findById(any())).willReturn(Optional.of(detailsFor(bookingId)));

        assertThat(mockMvc.get().uri("/booked-hotels/" + bookingId))
                .hasStatusOk()
                .bodyText()
                .contains("action=\"/booked-hotels/" + bookingId + "\"")
                .doesNotContain("name=\"hotelBookingId\"");
    }

    /** The pencil on the itinerary names its day, and the form carries it through the save. */
    @Test
    void anEditStartedFromTheItineraryCarriesThatDayThroughTheForm() {
        String bookingId = UUID.randomUUID().toString();
        given(detailsProjector.findById(any())).willReturn(Optional.of(detailsFor(bookingId)));

        assertThat(mockMvc.get().uri("/booked-hotels/" + bookingId + "?from=itinerary&day=2026-08-03"))
                .hasStatusOk()
                .bodyText()
                .contains("<input type=\"hidden\" name=\"from\" value=\"itinerary\"/>")
                .contains("<input type=\"hidden\" name=\"day\" value=\"2026-08-03\"/>");
    }

    @Test
    void aSavedEditStartedFromTheItineraryReturnsToThatDay() {
        assertThat(mockMvc.post().uri("/booked-hotels/" + UUID.randomUUID())
                .with(csrf())
                .param("from", "itinerary")
                .param("day", "2026-08-03")
                .param("hotelName", "Bavaria Inn")
                .param("street", "1 Marienplatz")
                .param("city", "Munich")
                .param("region", "")
                .param("country", "Germany")
                .param("postalCode", "80331")
                .param("locationForMatching", "Munich")
                .param("mapsUrl", "")
                .param("checkIn", "2026-08-02T16:00")
                .param("checkOut", "2026-08-06T10:00")
                .param("bookingIntent", "FINAL"))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/itinerary?date=2026-08-03");
    }

    @Test
    void getOnUnknownBookingIdRedirectsToBookedHotels() {
        given(detailsProjector.findById(any())).willReturn(Optional.empty());

        assertThat(mockMvc.get().uri("/booked-hotels/" + UUID.randomUUID()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/booked-hotels");
    }

    @Test
    void postWithKnownBookingIdRedirectsToBookedHotels() {
        String bookingId = UUID.randomUUID().toString();

        assertThat(mockMvc.post().uri("/booked-hotels/" + bookingId)
                .with(csrf())
                .param("hotelName", "Bavaria Inn")
                .param("street", "1 Marienplatz")
                .param("city", "Munich")
                .param("region", "")
                .param("country", "Germany")
                .param("postalCode", "80331")
                .param("locationForMatching", "Munich")
                .param("mapsUrl", "")
                .param("checkIn", "2026-08-02T16:00")
                .param("checkOut", "2026-08-06T10:00")
                .param("bookingIntent", "FINAL"))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/booked-hotels");

        // Which booking was changed comes from the path. The request carries no id at all, so this
        // is the only thing that decides it, and a form that grew one could no longer override it.
        then(changeHotel).should().changeHotel(any(), eq(bookingId), any(), any());
    }

    /** New dates can leave a ride outside the stay, so the rides to and from it are listed first. */
    @Test
    void theRidesToAndFromTheHotelAreListedAboveTheForm() throws Exception {
        String bookingId = UUID.randomUUID().toString();
        given(detailsProjector.findById(any())).willReturn(Optional.of(detailsFor(bookingId)));
        given(transfersByEndpoint.transfersReferencing(
                eq(Set.of(new EndpointSource.Hotel(HotelBookingId.of(UUID.fromString(bookingId))))), any()))
                .willReturn(TransfersLeftBehindTest.oneRideTo());

        String body = mockMvc.get().uri("/booked-hotels/" + bookingId).exchange()
                .getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(body)
                .contains(TransfersLeftBehindTest.title("1 ground transfer goes to this hotel"))
                .contains(TransfersLeftBehindTest.ONE_RIDE_LINE)
                .contains("<span>If the new dates no longer match, Schedule Problems will list it until you change or cancel it.</span>");
        TransfersLeftBehindTest.assertLineIsAbove(body, "action=\"/booked-hotels/" + bookingId + "\"");
    }

    @Test
    void aRejectedSubmitStillListsTheRides() {
        given(transfersByEndpoint.transfersReferencing(any(), any())).willReturn(TransfersLeftBehindTest.oneRideTo());
        willThrow(new HotelBookingNotFound("No hotel booking exists with that id"))
                .given(changeHotel).changeHotel(any(), any(), any(), any());

        assertThat(mockMvc.post().uri("/booked-hotels/" + UUID.randomUUID())
                .with(csrf())
                .param("hotelName", "Grand Hotel")
                .param("city", "Berlin")
                .param("country", "Germany")
                .param("checkIn", "2026-08-02T16:00")
                .param("checkOut", "2026-08-06T10:00")
                .param("bookingIntent", "FINAL"))
                .hasStatusOk()
                .bodyText()
                .contains(TransfersLeftBehindTest.title("1 ground transfer goes to this hotel"));
    }

    @Test
    void withNoRidesThereIsNoLine() {
        String bookingId = UUID.randomUUID().toString();
        given(detailsProjector.findById(any())).willReturn(Optional.of(detailsFor(bookingId)));

        assertThat(mockMvc.get().uri("/booked-hotels/" + bookingId))
                .hasStatusOk()
                .bodyText()
                .doesNotContain(TransfersLeftBehindTest.NO_LINE);
    }

    @Test
    void postOnUnknownBookingIdReRendersFormWithError() {
        String bookingId = UUID.randomUUID().toString();
        willThrow(new HotelBookingNotFound("No hotel booking exists with that id"))
                .given(changeHotel).changeHotel(any(), any(), any(), any());

        // The booking vanished between GET and POST; the error must render on the form, never be
        // handed to the view-only /booked-hotels list, which silently drops flash messages.
        assertThat(mockMvc.post().uri("/booked-hotels/" + bookingId)
                .with(csrf())
                .param("hotelName", "Grand Hotel")
                .param("city", "Berlin")
                .param("country", "Germany")
                .param("checkIn", "2026-08-02T16:00")
                .param("checkOut", "2026-08-06T10:00")
                .param("bookingIntent", "FINAL"))
                .hasStatusOk()
                .bodyText()
                .contains("No hotel booking exists with that id")
                // A whole-form failure is its own global message, and it is not a problem to fix
                // below — nothing on the page is marked, so a count would point at nothing. It
                // shares the banner with the count rather than sitting in a list of its own, which
                // is where this page used to put it: at the bottom, under the submit button.
                .doesNotContain("to fix below.")
                // The re-render is the other leg of the path-id arrangement: a resubmit has to go
                // back to the same booking, and nothing on the page carries the id but this URL.
                .contains("action=\"/booked-hotels/" + bookingId + "\"");
    }

    @Test
    void postWithPastCheckInRendersFormAgain() {
        willThrow(new CheckInNotInFuture("Check-in date/time must be in the future"))
                .given(changeHotel).changeHotel(any(), any(), any(), any());

        assertThat(mockMvc.post().uri("/booked-hotels/" + UUID.randomUUID())
                .with(csrf())
                .param("hotelName", "Grand Hotel")
                .param("city", "Berlin")
                .param("country", "Germany")
                .param("checkIn", "2020-01-01T15:00")
                .param("checkOut", "2020-01-05T11:00")
                .param("bookingIntent", "FINAL"))
                .hasStatusOk();
    }

    @Test
    void postWithUnparsableDateRendersFormInsteadOfThrowing() {
        // A bad datetime value makes Spring add a typeMismatch binding error and leave the field
        // null; the controller must short-circuit to the form, not call the service with null.
        assertThat(mockMvc.post().uri("/booked-hotels/" + UUID.randomUUID())
                .with(csrf())
                .param("hotelName", "Grand Hotel")
                .param("city", "Berlin")
                .param("country", "Germany")
                .param("checkIn", "notadate")
                .param("checkOut", "2026-08-06T10:00")
                .param("bookingIntent", "FINAL"))
                .hasStatusOk();
    }

    @Test
    void postWithInvalidDateRangeRendersFormAgain() {
        willThrow(new InvalidHotelDateRange("Check-out must be at least one calendar day after check-in"))
                .given(changeHotel).changeHotel(any(), any(), any(), any());

        assertThat(mockMvc.post().uri("/booked-hotels/" + UUID.randomUUID())
                .with(csrf())
                .param("hotelName", "Grand Hotel")
                .param("city", "Berlin")
                .param("country", "Germany")
                .param("checkIn", "2026-08-02T16:00")
                .param("checkOut", "2026-08-02T23:00")
                .param("bookingIntent", "FINAL"))
                .hasStatusOk();
    }

    @Test
    void hotelNamePastedIntoTheCityErrorsOnTheCityField() {
        willThrow(new InvalidEnteredLocation(List.of(
                        new InvalidLocationEntry(LocationRole.STAY, LocationField.CITY,
                                "This looks like a station or venue name, not a city"))))
                .given(changeHotel).changeHotel(any(), any(), any(), any());

        MvcTestResult result = mockMvc.post().uri("/booked-hotels/" + UUID.randomUUID())
                .with(csrf())
                .param("hotelName", "Grand Hotel")
                .param("city", "Grand Hotel")
                .param("country", "Germany")
                .param("checkIn", "2026-08-02T16:00")
                .param("checkOut", "2026-08-06T10:00")
                .param("bookingIntent", "FINAL")
                .exchange();

        assertThat(result)
                .hasStatusOk()
                .model()
                .extractingBindingResult("changeHotel")
                .hasOnlyFieldErrors("city")
                .hasFieldErrorCode("city", "invalidLocation");
        // The field error is only half of it: the form has to be able to show it.
        assertThat(result)
                .bodyText()
                .contains("<span class=\"error\">This looks like a station or venue name, not a city</span>");
    }

    /**
     * The two blank-field cases below are what the inputs' HTML {@code required} used to hide. The
     * change form has its own copy of the fieldsets, so it needs its own copy of the proof that a
     * blank name and a blank city each reach the input that fixes them.
     */
    @Test
    void aBlankHotelNameErrorsOnTheHotelNameField() {
        willThrow(new InvalidEnteredLocation(List.of(
                        new InvalidLocationEntry(LocationRole.STAY, LocationField.VENUE_NAME,
                                "Name is required"))))
                .given(changeHotel).changeHotel(any(), any(), any(), any());

        MvcTestResult result = mockMvc.post().uri("/booked-hotels/" + UUID.randomUUID())
                .with(csrf())
                .param("hotelName", "")
                .param("city", "Berlin")
                .param("country", "Germany")
                .param("checkIn", "2026-08-02T16:00")
                .param("checkOut", "2026-08-06T10:00")
                .param("bookingIntent", "FINAL")
                .exchange();

        assertThat(result)
                .hasStatusOk()
                .model()
                .extractingBindingResult("changeHotel")
                .hasOnlyFieldErrors("hotelName")
                .hasFieldErrorCode("hotelName", "invalidLocation");
        assertThat(result)
                .bodyText()
                .contains("<span class=\"error\">Name is required</span>");
    }

    @Test
    void aBlankCityErrorsOnTheCityField() {
        willThrow(new InvalidEnteredLocation(List.of(
                        new InvalidLocationEntry(LocationRole.STAY, LocationField.CITY,
                                "City is required"))))
                .given(changeHotel).changeHotel(any(), any(), any(), any());

        MvcTestResult result = mockMvc.post().uri("/booked-hotels/" + UUID.randomUUID())
                .with(csrf())
                .param("hotelName", "Grand Hotel")
                .param("city", "")
                .param("country", "Germany")
                .param("checkIn", "2026-08-02T16:00")
                .param("checkOut", "2026-08-06T10:00")
                .param("bookingIntent", "FINAL")
                .exchange();

        assertThat(result)
                .hasStatusOk()
                .model()
                .extractingBindingResult("changeHotel")
                .hasOnlyFieldErrors("city")
                .hasFieldErrorCode("city", "invalidLocation");
        assertThat(result)
                .bodyText()
                .contains("<span class=\"error\">City is required</span>");
    }

    /** The render check for the Country and Region inputs: each one's error span exists. */
    @Test
    void aRefusedCountryAndStateRenderUnderTheirInputs() {
        willThrow(new InvalidEnteredLocation(List.of(
                        new InvalidLocationEntry(LocationRole.STAY, LocationField.COUNTRY,
                                "Unknown country"),
                        new InvalidLocationEntry(LocationRole.STAY, LocationField.REGION,
                                "State required for United States"))))
                .given(changeHotel).changeHotel(any(), any(), any(), any());

        MvcTestResult result = mockMvc.post().uri("/booked-hotels/" + UUID.randomUUID())
                .with(csrf())
                .param("hotelName", "Grand Hotel")
                .param("city", "Springfield")
                .param("region", "")
                .param("country", "US")
                .param("checkIn", "2026-08-02T16:00")
                .param("checkOut", "2026-08-06T10:00")
                .param("bookingIntent", "FINAL")
                .exchange();

        assertThat(result)
                .hasStatusOk()
                .model()
                .extractingBindingResult("changeHotel")
                .hasFieldErrorCode("country", "invalidLocation")
                .hasFieldErrorCode("region", "invalidLocation");
        assertThat(result)
                .bodyText()
                .contains("<span class=\"error\">Unknown country</span>")
                .contains("<span class=\"error\">State required for United States</span>");
    }

    /**
     * <strong>Rule 1 on the change form too.</strong> It has its own copy of the fieldsets, so it
     * needs its own proof that two problems arrive in one body rather than one at a time.
     */
    @Test
    void aBlankNameAndABlankCityAreBothReportedInOneResponse() {
        willThrow(new InvalidEnteredLocation(List.of(
                        new InvalidLocationEntry(LocationRole.STAY, LocationField.VENUE_NAME,
                                "Name is required"),
                        new InvalidLocationEntry(LocationRole.STAY, LocationField.CITY,
                                "City is required"))))
                .given(changeHotel).changeHotel(any(), any(), any(), any());

        MvcTestResult result = mockMvc.post().uri("/booked-hotels/" + UUID.randomUUID())
                .with(csrf())
                .param("hotelName", "")
                .param("city", "")
                .param("country", "Germany")
                .param("checkIn", "2026-08-02T16:00")
                .param("checkOut", "2026-08-06T10:00")
                .param("bookingIntent", "FINAL")
                .exchange();

        assertThat(result)
                .hasStatusOk()
                .model()
                .extractingBindingResult("changeHotel")
                .hasFieldErrorCode("hotelName", "invalidLocation")
                .hasFieldErrorCode("city", "invalidLocation")
                .hasOnlyFieldErrors("hotelName", "city");
        assertThat(result)
                .bodyText()
                .contains("<span class=\"error\">Name is required</span>")
                .contains("<span class=\"error\">City is required</span>")
                .contains("2 problems to fix below.");
    }

    @Test
    void aSingleProblemIsCountedInTheSingular() {
        willThrow(new InvalidEnteredLocation(List.of(
                        new InvalidLocationEntry(LocationRole.STAY, LocationField.CITY,
                                "City is required"))))
                .given(changeHotel).changeHotel(any(), any(), any(), any());

        assertThat(mockMvc.post().uri("/booked-hotels/" + UUID.randomUUID())
                .with(csrf())
                .param("hotelName", "Grand Hotel")
                .param("city", "")
                .param("country", "Germany")
                .param("checkIn", "2026-08-02T16:00")
                .param("checkOut", "2026-08-06T10:00")
                .param("bookingIntent", "FINAL"))
                .hasStatusOk()
                .bodyText()
                .contains("1 problem to fix below.")
                .doesNotContain("1 problems to fix below.");
    }

    private static HotelDetailsView detailsFor(String bookingId) {
        return new HotelDetailsView(
                HotelBookingId.of(UUID.fromString(bookingId)),
                "Grand Hotel",
                new Address("123 Unter den Linden", "Berlin", "", "10117", "Germany", "Berlin"),
                LocalDateTime.of(2026, 7, 1, 15, 0),
                LocalDateTime.of(2026, 7, 5, 11, 0),
                BookingIntent.TENTATIVE,
                "https://maps.example/grand",
                LocalDateTime.of(2026, 6, 24, 18, 0));
    }
}
