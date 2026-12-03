package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.HotelBooking;
import dev.ted.jittertravel.application.HotelEmailView;
import dev.ted.jittertravel.domain.HotelConfirmationRead;
import dev.ted.jittertravel.application.HotelEmails;
import dev.ted.jittertravel.application.HotelEmailsProjector;
import dev.ted.jittertravel.domain.BookingEmailNotWaiting;
import dev.ted.jittertravel.domain.CheckInNotInFuture;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.InvalidCancelByDate;
import dev.ted.jittertravel.domain.InvalidHotelDateRange;
import dev.ted.jittertravel.domain.InvalidEnteredLocation;
import dev.ted.jittertravel.domain.InvalidLocationEntry;
import dev.ted.jittertravel.domain.LocationField;
import dev.ted.jittertravel.domain.LocationRole;
import dev.ted.jittertravel.domain.ZoneResolutionException;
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
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

@Tag("spring")
@WebMvcTest(BookHotelController.class)
@WithMockUser(roles = "OWNER")
class BookHotelWebIntegrationTest {

    @Autowired
    private MockMvcTester mockMvc;

    @MockitoBean
    HotelBooking hotelBooking;

    @MockitoBean
    HotelEmailsProjector hotelEmailsProjector;

    @MockitoBean
    HotelEmails hotelEmails;

    @MockitoBean
    Clock clock;

    @BeforeEach
    void setUp() {
        given(clock.instant()).willReturn(Instant.parse("2026-06-01T00:00:00Z"));
        given(clock.getZone()).willReturn(ZoneId.systemDefault());
    }

    @Test
    void getBookHotelFormRendersSuccessfully() {
        assertThat(mockMvc.get().uri("/book-hotel"))
                .hasStatusOk();
    }

    @Test
    void postValidHotelRedirectsToBookedHotels() {
        assertThat(mockMvc.post().uri("/book-hotel")
                .with(csrf())
                .param("hotelBookingId", "550e8400-e29b-41d4-a716-446655440000")
                .param("hotelName", "Grand Hotel")
                .param("street", "123 Main St")
                .param("city", "Springfield")
                .param("region", "IL")
                .param("country", "US")
                .param("postalCode", "62701")
                .param("checkIn", "2026-07-01T15:00")
                .param("checkOut", "2026-07-02T11:00")
                .param("bookingIntent", "TENTATIVE"))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/booked-hotels");
    }

    @Test
    void postWithCheckInInPastRendersFormAgain() {
        willThrow(new CheckInNotInFuture("Check-in must be in the future"))
                .given(hotelBooking).bookHotel(any(), any());

        assertThat(mockMvc.post().uri("/book-hotel")
                .with(csrf())
                .param("hotelBookingId", "550e8400-e29b-41d4-a716-446655440000")
                .param("hotelName", "Grand Hotel")
                .param("street", "123 Main St")
                .param("city", "Springfield")
                .param("country", "US")
                .param("postalCode", "62701")
                .param("checkIn", "2025-01-01T15:00")
                .param("checkOut", "2025-01-02T11:00")
                .param("bookingIntent", "TENTATIVE"))
                .hasStatusOk()
                .bodyText()
                .contains("<span class=\"error\">Check-in must be in the future</span>");
    }

    /**
     * The render half of the fresh-id rule: the hidden id in the re-rendered form is a new one,
     * not the refused one. {@code th:field} reads it through the binding result's target, so this
     * only holds while {@code RefusedForm} carries the errors onto a binding result whose target is
     * the fresh request — a claim only a real render can prove
     * ({@code docs/archived/ValidateBeforeTheWalPlan.md}).
     */
    @Test
    void aRefusedFormComesBackUnderAFreshId() {
        willThrow(new CheckInNotInFuture("Check-in must be in the future"))
                .given(hotelBooking).bookHotel(any(), any());

        assertThat(mockMvc.post().uri("/book-hotel")
                .with(csrf())
                .param("hotelBookingId", "550e8400-e29b-41d4-a716-446655440000")
                .param("hotelName", "Grand Hotel")
                .param("street", "123 Main St")
                .param("city", "Springfield")
                .param("country", "US")
                .param("postalCode", "62701")
                .param("checkIn", "2025-01-01T15:00")
                .param("checkOut", "2025-01-02T11:00")
                .param("bookingIntent", "TENTATIVE"))
                .hasStatusOk()
                .bodyText()
                .doesNotContain("name=\"hotelBookingId\" value=\"550e8400-e29b-41d4-a716-446655440000\"")
                .containsPattern("<input type=\"hidden\" id=\"hotelBookingId\" name=\"hotelBookingId\" value=\"[0-9a-f-]{36}\"/>")
                .as("the refusal still renders under its input: the fresh id is worthless if the errors were lost with it")
                .contains("<span class=\"error\">Check-in must be in the future</span>");
    }

    /** The time-zone picker lists the common zones, so a location that will not resolve has a way out. */
    @Test
    void theFormOffersTheCommonZones() {
        assertThat(mockMvc.get().uri("/book-hotel"))
                .hasStatusOk()
                .bodyText()
                .contains("<option value=\"UK\">United Kingdom</option>");
    }

    /**
     * A blank date fails at binding, before the service, and that early return still counts it —
     * the banner is not only for refusals the service raises.
     */
    @Test
    void aBlankCheckInIsCountedLikeAnyOtherProblemAndBooksNothing() {
        assertThat(mockMvc.post().uri("/book-hotel")
                .with(csrf())
                .param("hotelBookingId", "550e8400-e29b-41d4-a716-446655440000")
                .param("hotelName", "Grand Hotel")
                .param("street", "123 Main St")
                .param("city", "Springfield")
                .param("country", "US")
                .param("postalCode", "62701")
                .param("checkIn", "")
                .param("checkOut", "2026-07-02T11:00")
                .param("bookingIntent", "TENTATIVE"))
                .hasStatusOk()
                .bodyText()
                .contains("1 problem to fix below.");
        then(hotelBooking).should(never()).bookHotel(any(), any());
    }

    @Test
    void postWithUnparsableDateRendersFormInsteadOfThrowing() {
        assertThat(mockMvc.post().uri("/book-hotel")
                .with(csrf())
                .param("hotelBookingId", "550e8400-e29b-41d4-a716-446655440000")
                .param("hotelName", "Grand Hotel")
                .param("checkIn", "notadate")
                .param("checkOut", "2026-07-02T11:00")
                .param("bookingIntent", "TENTATIVE"))
                .hasStatusOk();
    }

    @Test
    void postWithCheckOutSameDayRendersFormAgain() {
        willThrow(new InvalidHotelDateRange("Check-out must be at least one day after check-in"))
                .given(hotelBooking).bookHotel(any(), any());

        assertThat(mockMvc.post().uri("/book-hotel")
                .with(csrf())
                .param("hotelBookingId", "550e8400-e29b-41d4-a716-446655440000")
                .param("hotelName", "Grand Hotel")
                .param("street", "123 Main St")
                .param("city", "Springfield")
                .param("country", "US")
                .param("postalCode", "62701")
                .param("checkIn", "2026-07-01T15:00")
                .param("checkOut", "2026-07-01T23:59")
                .param("bookingIntent", "TENTATIVE"))
                .hasStatusOk()
                .bodyText()
                .contains("<span class=\"error\">Check-out must be at least one day after check-in</span>");
    }

    @Test
    void aCancelByAfterCheckInErrorRendersUnderCancelBy() {
        willThrow(new InvalidCancelByDate("Cancel-by must not be after check-in"))
                .given(hotelBooking).bookHotel(any(), any());

        assertThat(mockMvc.post().uri("/book-hotel")
                .with(csrf())
                .param("hotelBookingId", "550e8400-e29b-41d4-a716-446655440000")
                .param("hotelName", "Grand Hotel")
                .param("city", "Springfield")
                .param("country", "US")
                .param("checkIn", "2026-07-01T15:00")
                .param("checkOut", "2026-07-02T11:00")
                .param("cancelBy", "2026-07-01T18:00")
                .param("bookingIntent", "TENTATIVE"))
                .hasStatusOk()
                .bodyText()
                .contains("<span class=\"error\">Cancel-by must not be after check-in</span>");
    }

    @Test
    void anUnresolvableZoneErrorRendersUnderTheZonePicker() {
        willThrow(new ZoneResolutionException("Springfield", "Freedonia"))
                .given(hotelBooking).bookHotel(any(), any());

        assertThat(mockMvc.post().uri("/book-hotel")
                .with(csrf())
                .param("hotelBookingId", "550e8400-e29b-41d4-a716-446655440000")
                .param("hotelName", "Grand Hotel")
                .param("city", "Springfield")
                .param("country", "Freedonia")
                .param("checkIn", "2026-07-01T15:00")
                .param("checkOut", "2026-07-02T11:00")
                .param("bookingIntent", "TENTATIVE"))
                .hasStatusOk()
                .bodyText()
                .contains("<span class=\"error\">Could not determine the time zone from the location — please choose one.</span>");
    }

    @Test
    void hotelNamePastedIntoTheCityErrorsOnTheCityField() {
        willThrow(new InvalidEnteredLocation(List.of(
                        new InvalidLocationEntry(LocationRole.STAY, LocationField.CITY,
                                "This looks like a station or venue name, not a city"))))
                .given(hotelBooking).bookHotel(any(), any());

        MvcTestResult result = mockMvc.post().uri("/book-hotel")
                .with(csrf())
                .param("hotelBookingId", "550e8400-e29b-41d4-a716-446655440000")
                .param("hotelName", "Grand Hotel")
                .param("street", "123 Main St")
                .param("city", "Grand Hotel")
                .param("country", "US")
                .param("postalCode", "62701")
                .param("checkIn", "2026-07-01T15:00")
                .param("checkOut", "2026-07-02T11:00")
                .param("bookingIntent", "TENTATIVE")
                .exchange();

        assertThat(result)
                .hasStatusOk()
                .model()
                .extractingBindingResult("bookHotel")
                .hasOnlyFieldErrors("city")
                .hasFieldErrorCode("city", "invalidLocation");
        // The field error is only half of it: the form has to be able to show it.
        assertThat(result)
                .bodyText()
                .contains("<span class=\"error\">This looks like a station or venue name, not a city</span>");
    }

    /**
     * The two blank-field cases below are what the inputs' HTML {@code required} used to hide, and
     * why dropping it costs nothing: the browser refused the submit and showed a bubble the server
     * never heard about, so the page came back untouched and read as having ignored the click.
     * {@code EnteredLocation} reports both blanks through the same field-level channel as every
     * other location problem, and the form can show them — which is the half that has to be
     * asserted, because a field error the form cannot render is half a fix.
     */
    @Test
    void missingHotelNameErrorsOnTheNameField() {
        willThrow(new InvalidEnteredLocation(List.of(
                        new InvalidLocationEntry(LocationRole.STAY, LocationField.VENUE_NAME,
                                "Name is required"))))
                .given(hotelBooking).bookHotel(any(), any());

        MvcTestResult result = mockMvc.post().uri("/book-hotel")
                .with(csrf())
                .param("hotelBookingId", "550e8400-e29b-41d4-a716-446655440000")
                .param("hotelName", "")
                .param("street", "123 Main St")
                .param("city", "Springfield")
                .param("country", "US")
                .param("postalCode", "62701")
                .param("checkIn", "2026-07-01T15:00")
                .param("checkOut", "2026-07-02T11:00")
                .param("bookingIntent", "TENTATIVE")
                .exchange();

        assertThat(result)
                .hasStatusOk()
                .model()
                .extractingBindingResult("bookHotel")
                .hasOnlyFieldErrors("hotelName");
        assertThat(result)
                .bodyText()
                .contains("<span class=\"error\">Name is required</span>");
    }

    @Test
    void aBlankCityErrorsOnTheCityField() {
        willThrow(new InvalidEnteredLocation(List.of(
                        new InvalidLocationEntry(LocationRole.STAY, LocationField.CITY,
                                "City is required"))))
                .given(hotelBooking).bookHotel(any(), any());

        MvcTestResult result = mockMvc.post().uri("/book-hotel")
                .with(csrf())
                .param("hotelBookingId", "550e8400-e29b-41d4-a716-446655440000")
                .param("hotelName", "Grand Hotel")
                .param("street", "123 Main St")
                .param("city", "")
                .param("country", "US")
                .param("postalCode", "62701")
                .param("checkIn", "2026-07-01T15:00")
                .param("checkOut", "2026-07-02T11:00")
                .param("bookingIntent", "TENTATIVE")
                .exchange();

        assertThat(result)
                .hasStatusOk()
                .model()
                .extractingBindingResult("bookHotel")
                .hasOnlyFieldErrors("city")
                .hasFieldErrorCode("city", "invalidLocation");
        assertThat(result)
                .bodyText()
                .contains("<span class=\"error\">City is required</span>");
    }

    /**
     * <strong>Rule 1 on the hotel form: every problem, in one response.</strong> A stay with
     * neither a name nor a city is the ordinary way this form arrives now that its HTML
     * {@code required} is gone, and reporting only the name would mean fixing it, submitting again,
     * and meeting a fresh error — which on screen is indistinguishable from the first fix having
     * done nothing. Both messages have to be in the one body, each under its own input.
     */
    @Test
    void aBlankNameAndABlankCityAreBothReportedInOneResponse() {
        willThrow(new InvalidEnteredLocation(List.of(
                        new InvalidLocationEntry(LocationRole.STAY, LocationField.VENUE_NAME,
                                "Name is required"),
                        new InvalidLocationEntry(LocationRole.STAY, LocationField.CITY,
                                "City is required"))))
                .given(hotelBooking).bookHotel(any(), any());

        MvcTestResult result = mockMvc.post().uri("/book-hotel")
                .with(csrf())
                .param("hotelBookingId", "550e8400-e29b-41d4-a716-446655440000")
                .param("hotelName", "")
                .param("street", "123 Main St")
                .param("city", "")
                .param("country", "US")
                .param("postalCode", "62701")
                .param("checkIn", "2026-07-01T15:00")
                .param("checkOut", "2026-07-02T11:00")
                .param("bookingIntent", "TENTATIVE")
                .exchange();

        assertThat(result)
                .hasStatusOk()
                .model()
                .extractingBindingResult("bookHotel")
                .hasFieldErrorCode("hotelName", "invalidLocation")
                .hasFieldErrorCode("city", "invalidLocation")
                .hasOnlyFieldErrors("hotelName", "city");
        assertThat(result)
                .bodyText()
                .contains("<span class=\"error\">Name is required</span>")
                .contains("<span class=\"error\">City is required</span>")
                // Rule 3: the count is the one global thing, and it is the only thing position
                // cannot say when the second marked input is below the fold.
                .contains("2 problems to fix below.");
    }

    @Test
    void aSingleProblemIsCountedInTheSingular() {
        willThrow(new InvalidEnteredLocation(List.of(
                        new InvalidLocationEntry(LocationRole.STAY, LocationField.CITY,
                                "City is required"))))
                .given(hotelBooking).bookHotel(any(), any());

        assertThat(mockMvc.post().uri("/book-hotel")
                .with(csrf())
                .param("hotelBookingId", "550e8400-e29b-41d4-a716-446655440000")
                .param("hotelName", "Grand Hotel")
                .param("street", "123 Main St")
                .param("city", "")
                .param("country", "US")
                .param("postalCode", "62701")
                .param("checkIn", "2026-07-01T15:00")
                .param("checkOut", "2026-07-02T11:00")
                .param("bookingIntent", "TENTATIVE"))
                .hasStatusOk()
                .bodyText()
                .contains("1 problem to fix below.")
                .doesNotContain("1 problems to fix below.");
    }

    @Test
    void aSubmitThatSucceedsGetsNoCountBanner() {
        assertThat(mockMvc.post().uri("/book-hotel")
                .with(csrf())
                .param("hotelBookingId", "550e8400-e29b-41d4-a716-446655440000")
                .param("hotelName", "Grand Hotel")
                .param("street", "123 Main St")
                .param("city", "Springfield")
                .param("country", "US")
                .param("postalCode", "62701")
                .param("checkIn", "2026-07-01T15:00")
                .param("checkOut", "2026-07-02T11:00")
                .param("bookingIntent", "TENTATIVE"))
                .hasStatus3xxRedirection();
    }

    /**
     * Record new from {@code /hotel-emails}: what the handler read fills the form, the address goes
     * into the paste box whole for Ted to Parse, and the banner says which email this is.
     */
    @Test
    void recordNewFromAnEmailOpensTheFormFilledInFromIt() {
        given(hotelEmailsProjector.find(HotelEmailFixtures.IHG_EMAIL))
                .willReturn(Optional.of(HotelEmailFixtures.ihgWaiting()));

        assertThat(mockMvc.get().uri("/book-hotel?email=" + HotelEmailFixtures.IHG_EMAIL.id()))
                .hasStatusOk()
                .bodyText()
                .as("The banner names the email")
                .contains("<strong>Filled in from the IHG email: Holiday Inn Lindenfeld - Bayside</strong>")
                .as("Saving will link it")
                .contains("<input type=\"hidden\" name=\"bookingEmailId\" value=\"" + HotelEmailFixtures.IHG_EMAIL.id() + "\"/>")
                .as("The hotel's name")
                .contains("value=\"Holiday Inn Lindenfeld - Bayside\"")
                .as("The email's dates at its own times")
                .contains("value=\"2026-12-09T15:00\"")
                .contains("value=\"2026-12-11T11:00\"")
                .as("The free-cancellation deadline")
                .contains("value=\"2026-12-03T18:00\"")
                .as("The address whole, in the paste box, waiting for Parse")
                .contains(">1200 Harbor View Road, Lindenfeld, CA 92000 United States</textarea>");
    }

    @Test
    void aCancellationIsNeverRecordedAsANewStay() {
        given(hotelEmailsProjector.find(HotelEmailFixtures.CANCELLATION_EMAIL))
                .willReturn(Optional.of(HotelEmailFixtures.marriottCancellationWaiting()));

        assertThat(mockMvc.get().uri("/book-hotel?email=" + HotelEmailFixtures.CANCELLATION_EMAIL.id()))
                .hasStatusOk()
                .bodyText()
                .as("A plain form: saving it would match the cancellation with a stay Ted picked")
                .doesNotContain("name=\"bookingEmailId\" value=\"" + HotelEmailFixtures.CANCELLATION_EMAIL.id() + "\"")
                .doesNotContain("Fairfield by Marriott Inn &amp; Suites Westbrook");
    }

    /**
     * A refusal must not lose the email: without the banner and the hidden id, the corrected
     * resubmit would book the stay and silently leave the email unlinked.
     */
    @Test
    void aRefusedFormRecordedFromAnEmailKeepsItsEmail() {
        given(hotelEmailsProjector.find(HotelEmailFixtures.IHG_EMAIL))
                .willReturn(Optional.of(HotelEmailFixtures.ihgWaiting()));
        willThrow(new CheckInNotInFuture("Check-in must be in the future"))
                .given(hotelBooking).bookHotel(any(), any());

        assertThat(mockMvc.post().uri("/book-hotel")
                .with(csrf())
                .param("bookingEmailId", HotelEmailFixtures.IHG_EMAIL.id().toString())
                .param("hotelBookingId", "550e8400-e29b-41d4-a716-446655440000")
                .param("hotelName", "Holiday Inn Lindenfeld - Bayside")
                .param("city", "Lindenfeld")
                .param("country", "US")
                .param("checkIn", "2025-12-09T15:00")
                .param("checkOut", "2025-12-11T11:00")
                .param("bookingIntent", "FINAL"))
                .hasStatusOk()
                .bodyText()
                .contains("<strong>Filled in from the IHG email: Holiday Inn Lindenfeld - Bayside</strong>")
                .contains("<input type=\"hidden\" name=\"bookingEmailId\" value=\"" + HotelEmailFixtures.IHG_EMAIL.id() + "\"/>");
    }

    @Test
    void aFormWithABlankDateRecordedFromAnEmailKeepsItsEmail() {
        given(hotelEmailsProjector.find(HotelEmailFixtures.IHG_EMAIL))
                .willReturn(Optional.of(HotelEmailFixtures.ihgWaiting()));

        assertThat(mockMvc.post().uri("/book-hotel")
                .with(csrf())
                .param("bookingEmailId", HotelEmailFixtures.IHG_EMAIL.id().toString())
                .param("hotelBookingId", "550e8400-e29b-41d4-a716-446655440000")
                .param("hotelName", "Holiday Inn Lindenfeld - Bayside")
                .param("checkIn", "")
                .param("checkOut", "2026-12-11T11:00")
                .param("bookingIntent", "FINAL"))
                .hasStatusOk()
                .bodyText()
                .contains("<input type=\"hidden\" name=\"bookingEmailId\" value=\"" + HotelEmailFixtures.IHG_EMAIL.id() + "\"/>");
    }

    @Test
    void anEmailThatStatesNoTimesGetsTheFormsUsualOnes() {
        HotelEmailView ihg = HotelEmailFixtures.ihgWaiting();
        HotelConfirmationRead read = ihg.confirmation();
        HotelEmailView noTimes = new HotelEmailView(ihg.bookingEmailId(), ihg.senderName(), ihg.senderAddress(),
                ihg.subject(), ihg.receivedAt(),
                new HotelConfirmationRead(read.bookingEmailId(), read.sender(), read.hotelName(), read.address(),
                        read.checkIn(), read.checkOut(), null, null, read.confirmationNumber(), null),
                ihg.outcome());
        given(hotelEmailsProjector.find(HotelEmailFixtures.IHG_EMAIL)).willReturn(Optional.of(noTimes));

        assertThat(mockMvc.get().uri("/book-hotel?email=" + HotelEmailFixtures.IHG_EMAIL.id()))
                .hasStatusOk()
                .bodyText()
                .as("Check-in 15:00 and check-out 11:00, as on any new stay")
                .contains("value=\"2026-12-09T15:00\"")
                .contains("value=\"2026-12-11T11:00\"");
    }

    @Test
    void savingAStayRecordedFromAnEmailLinksTheEmailToIt() {
        given(hotelEmailsProjector.find(HotelEmailFixtures.IHG_EMAIL))
                .willReturn(Optional.of(HotelEmailFixtures.ihgWaiting()));

        assertThat(mockMvc.post().uri("/book-hotel")
                .with(csrf())
                .param("bookingEmailId", HotelEmailFixtures.IHG_EMAIL.id().toString())
                .param("hotelBookingId", "550e8400-e29b-41d4-a716-446655440000")
                .param("hotelName", "Holiday Inn Lindenfeld - Bayside")
                .param("street", "1200 Harbor View Road")
                .param("city", "Lindenfeld")
                .param("region", "CA")
                .param("country", "US")
                .param("postalCode", "92000")
                .param("checkIn", "2026-12-09T15:00")
                .param("checkOut", "2026-12-11T11:00")
                .param("bookingIntent", "FINAL"))
                .as("Back to the list, where the email is now accounted for")
                .hasRedirectedUrl("/hotel-emails");
        then(hotelEmails).should().link(any(), eq(HotelEmailFixtures.IHG_EMAIL),
                eq(HotelBookingId.of(UUID.fromString("550e8400-e29b-41d4-a716-446655440000"))), any());
    }

    /** The stay is saved but the match refused: only Hotel Emails can say so, wherever Ted came from. */
    @Test
    void aRefusedMatchAfterRecordingGoesToHotelEmailsEvenFromTheProblem() {
        given(hotelEmailsProjector.find(HotelEmailFixtures.IHG_EMAIL))
                .willReturn(Optional.of(HotelEmailFixtures.ihgWaiting()));
        willThrow(new BookingEmailNotWaiting("already dismissed")).given(hotelEmails).link(any(), any(), any(), any());

        assertThat(mockMvc.post().uri("/book-hotel")
                .with(csrf())
                .param("bookingEmailId", HotelEmailFixtures.IHG_EMAIL.id().toString())
                .param("hotelBookingId", "550e8400-e29b-41d4-a716-446655440000")
                .param("hotelName", "Holiday Inn Lindenfeld - Bayside")
                .param("street", "1200 Harbor View Road")
                .param("city", "Lindenfeld")
                .param("region", "CA")
                .param("country", "US")
                .param("postalCode", "92000")
                .param("checkIn", "2026-12-09T15:00")
                .param("checkOut", "2026-12-11T11:00")
                .param("bookingIntent", "FINAL")
                .param("from", "problems-list"))
                .hasRedirectedUrl("/hotel-emails")
                .flash()
                .containsEntry(HotelEmailsController.DONE, "Recorded Holiday Inn Lindenfeld - Bayside. "
                        + "The IHG email was not matched with it: already dismissed");
    }

    /** Record as new from the "waiting to be handled" problem (D7): saved, it goes back to that report. */
    @Test
    void recordedFromTheProblemItGoesBackToScheduleProblems() {
        given(hotelEmailsProjector.find(HotelEmailFixtures.IHG_EMAIL))
                .willReturn(Optional.of(HotelEmailFixtures.ihgWaiting()));

        assertThat(mockMvc.post().uri("/book-hotel")
                .with(csrf())
                .param("bookingEmailId", HotelEmailFixtures.IHG_EMAIL.id().toString())
                .param("hotelBookingId", "550e8400-e29b-41d4-a716-446655440000")
                .param("hotelName", "Holiday Inn Lindenfeld - Bayside")
                .param("street", "1200 Harbor View Road")
                .param("city", "Lindenfeld")
                .param("region", "CA")
                .param("country", "US")
                .param("postalCode", "92000")
                .param("checkIn", "2026-12-09T15:00")
                .param("checkOut", "2026-12-11T11:00")
                .param("bookingIntent", "FINAL")
                .param("from", "problems-calendar"))
                .hasRedirectedUrl("/schedule-problems?view=calendar");
    }
}
