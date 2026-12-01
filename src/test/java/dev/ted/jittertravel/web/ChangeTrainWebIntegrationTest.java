package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.ChangeTrain;
import dev.ted.jittertravel.application.TrainDetailsView;
import dev.ted.jittertravel.application.TrainDetailsViewProjector;
import dev.ted.jittertravel.application.TransfersByEndpointProjector;
import dev.ted.jittertravel.domain.DepartureNotInFuture;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.InvalidLocationEntry;
import dev.ted.jittertravel.domain.InvalidTrainEntry;
import dev.ted.jittertravel.domain.LocationField;
import dev.ted.jittertravel.domain.LocationRole;
import dev.ted.jittertravel.domain.TrainNotFound;
import dev.ted.jittertravel.domain.TrainStationAddress;
import dev.ted.jittertravel.domain.TrainTripId;
import dev.ted.jittertravel.domain.UnresolvedStationZone;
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
@WebMvcTest(ChangeTrainController.class)
@WithMockUser(roles = "OWNER")
class ChangeTrainWebIntegrationTest {

    private static final ZoneId LONDON = ZoneId.of("Europe/London");

    @Autowired
    private MockMvcTester mockMvc;

    @MockitoBean
    ChangeTrain changeTrain;

    @MockitoBean
    TrainDetailsViewProjector detailsProjector;

    @MockitoBean
    Clock clock;

    @MockitoBean
    TransfersByEndpointProjector transfersByEndpoint;

    @BeforeEach
    void setUp() {
        given(clock.instant()).willReturn(Instant.parse("2026-06-01T00:00:00Z"));
        given(clock.getZone()).willReturn(ZoneId.systemDefault());
    }

    /** New times can contradict a ride, so the rides meeting either end are listed first. */
    @Test
    void theRidesMeetingTheTrainAreListedAboveTheForm() throws Exception {
        String tripId = UUID.randomUUID().toString();
        TrainTripId trip = TrainTripId.of(UUID.fromString(tripId));
        given(detailsProjector.findById(any())).willReturn(Optional.of(detailsFor(tripId)));
        given(transfersByEndpoint.transfersReferencing(eq(Set.of(
                new EndpointSource.TrainDeparture(trip), new EndpointSource.TrainArrival(trip))), any()))
                .willReturn(TransfersLeftBehindTest.oneRideTo());

        String body = mockMvc.get().uri("/booked-trains/" + tripId).exchange()
                .getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(body)
                .contains(TransfersLeftBehindTest.title("1 ground transfer meets this train"))
                .contains(TransfersLeftBehindTest.ONE_RIDE_LINE)
                .contains("<span>If the new times no longer match, Schedule Problems will list it until you change or cancel it.</span>");
        TransfersLeftBehindTest.assertLineIsAbove(body, "action=\"/booked-trains/" + tripId + "\"");
    }

    @Test
    void withNoRidesThereIsNoLine() {
        String tripId = UUID.randomUUID().toString();
        given(detailsProjector.findById(any())).willReturn(Optional.of(detailsFor(tripId)));

        assertThat(mockMvc.get().uri("/booked-trains/" + tripId))
                .hasStatusOk()
                .bodyText()
                .doesNotContain(TransfersLeftBehindTest.NO_LINE);
    }

    @Test
    void getWithKnownTripIdRendersChangeForm() {
        String tripId = UUID.randomUUID().toString();
        given(detailsProjector.findById(any())).willReturn(Optional.of(detailsFor(tripId)));

        assertThat(mockMvc.get().uri("/booked-trains/" + tripId))
                .hasStatusOk();
    }

    /**
     * Which trip is being changed is path data: the template reads the URI template variable, which
     * Thymeleaf merges into the context on its own, so the form's action names the trip while the
     * page submits no id of its own. Both halves matter — a hidden field would let a crafted POST
     * re-target another trip, and an unresolved {@code ${tripId}} would quietly render an action of
     * {@code /booked-trains/} rather than fail, which is why the id is asserted and not merely its
     * absence.
     */
    @Test
    void theFormPostsBackToThePathAndCarriesNoIdOfItsOwn() {
        String tripId = UUID.randomUUID().toString();
        given(detailsProjector.findById(any())).willReturn(Optional.of(detailsFor(tripId)));

        assertThat(mockMvc.get().uri("/booked-trains/" + tripId))
                .hasStatusOk()
                .bodyText()
                .contains("action=\"/booked-trains/" + tripId + "\"")
                .doesNotContain("name=\"tripId\"");
    }

    /** The pencil on the calendar names its day, and the form carries it through the save. */
    @Test
    void anEditStartedFromTheCalendarCarriesThatDayThroughTheForm() {
        String tripId = UUID.randomUUID().toString();
        given(detailsProjector.findById(any())).willReturn(Optional.of(detailsFor(tripId)));

        assertThat(mockMvc.get().uri("/booked-trains/" + tripId + "?from=calendar&day=2026-07-01"))
                .hasStatusOk()
                .bodyText()
                .contains("<input type=\"hidden\" name=\"from\" value=\"calendar\"/>")
                .contains("<input type=\"hidden\" name=\"day\" value=\"2026-07-01\"/>");
    }

    @Test
    void aSavedEditStartedFromTheCalendarReturnsToThatDay() {
        assertThat(mockMvc.post().uri("/booked-trains/" + UUID.randomUUID())
                .with(csrf())
                .param("from", "calendar")
                .param("day", "2026-07-01")
                .param("serviceId", "Avanti - 9M12")
                .param("departureStationName", "London Kings Cross")
                .param("departureCityName", "London")
                .param("departureCountry", "UK")
                .param("departureMapsUrl", "")
                .param("departureDateTime", "2026-07-01T10:30")
                .param("arrivalStationName", "Edinburgh Waverley")
                .param("arrivalCityName", "Edinburgh")
                .param("arrivalCountry", "UK")
                .param("arrivalMapsUrl", "")
                .param("arrivalDateTime", "2026-07-01T15:00"))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/calendar?day=2026-07-01");
    }

    @Test
    void getOnUnknownTripIdRedirectsToBookedTrains() {
        given(detailsProjector.findById(any())).willReturn(Optional.empty());

        assertThat(mockMvc.get().uri("/booked-trains/" + UUID.randomUUID()))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/booked-trains");
    }

    @Test
    void postWithKnownTripIdRedirectsToBookedTrains() {
        String tripId = UUID.randomUUID().toString();

        assertThat(mockMvc.post().uri("/booked-trains/" + tripId)
                .with(csrf())
                .param("serviceId", "Avanti - 9M12")
                .param("departureStationName", "London Kings Cross")
                .param("departureCityName", "London")
                .param("departureCountry", "UK")
                .param("departureMapsUrl", "")
                .param("departureDateTime", "2026-07-01T10:30")
                .param("arrivalStationName", "Edinburgh Waverley")
                .param("arrivalCityName", "Edinburgh")
                .param("arrivalCountry", "UK")
                .param("arrivalMapsUrl", "")
                .param("arrivalDateTime", "2026-07-01T15:00"))
                .hasStatus3xxRedirection()
                .hasRedirectedUrl("/booked-trains");

        // Which trip was changed comes from the path. The request carries no id at all, so this is
        // the only thing that decides it, and a form that grew one could no longer override it.
        then(changeTrain).should().changeTrain(any(), eq(tripId), any(), any());
    }

    @Test
    void postOnUnknownTripIdReRendersFormWithError() {
        String tripId = UUID.randomUUID().toString();
        willThrow(new TrainNotFound("No train exists with that tripId"))
                .given(changeTrain).changeTrain(any(), any(), any(), any());

        // The trip vanished between GET and POST; the error must render on the form, never be
        // handed to the view-only /booked-trains list, which silently drops flash messages.
        assertThat(mockMvc.post().uri("/booked-trains/" + tripId)
                .with(csrf())
                .param("departureStationName", "London")
                .param("departureCityName", "London")
                .param("departureCountry", "UK")
                .param("departureDateTime", "2026-07-01T09:00")
                .param("arrivalStationName", "Manchester")
                .param("arrivalCityName", "Manchester")
                .param("arrivalCountry", "UK")
                .param("arrivalDateTime", "2026-07-01T13:00"))
                .hasStatusOk()
                .bodyText()
                .contains("No train exists with that tripId")
                // The re-render is the other leg of the path-id arrangement: a resubmit has to go
                // back to the same trip, and nothing on the page carries the id but this URL.
                .contains("action=\"/booked-trains/" + tripId + "\"");
    }

    @Test
    void postWithPastDepartureRendersFormAgain() {
        willThrow(new DepartureNotInFuture("Departure date/time must be in the future"))
                .given(changeTrain).changeTrain(any(), any(), any(), any());

        assertThat(mockMvc.post().uri("/booked-trains/" + UUID.randomUUID())
                .with(csrf())
                .param("departureStationName", "London")
                .param("departureCityName", "London")
                .param("departureCountry", "UK")
                .param("departureDateTime", "2020-01-01T09:00")
                .param("arrivalStationName", "Manchester")
                .param("arrivalCityName", "Manchester")
                .param("arrivalCountry", "UK")
                .param("arrivalDateTime", "2020-01-01T13:00"))
                .hasStatusOk();
    }

    @Test
    void stationPastedIntoTheDepartureCityErrorsOnThatCityField() {
        willThrow(new InvalidTrainEntry(List.of(
                new InvalidLocationEntry(LocationRole.DEPARTURE, LocationField.CITY,
                        "Venue name, not a city")), List.of()))
                .given(changeTrain).changeTrain(any(), any(), any(), any());

        MvcTestResult result = mockMvc.post().uri("/booked-trains/" + UUID.randomUUID())
                .with(csrf())
                .param("departureStationName", "Frankfurt (Main) Hbf")
                .param("departureCityName", "Frankfurt (Main) Hbf")
                .param("departureCountry", "DE")
                .param("departureDateTime", "2026-07-01T09:00")
                .param("arrivalStationName", "Manchester Piccadilly")
                .param("arrivalCityName", "Manchester")
                .param("arrivalCountry", "UK")
                .param("arrivalDateTime", "2026-07-01T13:00")
                .exchange();

        assertThat(result)
                .hasStatusOk()
                .model()
                .extractingBindingResult("changeTrain")
                .hasOnlyFieldErrors("departureCityName")
                .hasFieldErrorCode("departureCityName", "invalidLocation");
        // The field error is only half of it: the form has to be able to show it.
        assertThat(result)
                .bodyText()
                .contains("<span class=\"error\">Venue name, not a city</span>");
    }

    /** The render check for a station's Country picker on the change form: its error span exists. */
    @Test
    void aRefusedStationCountryRendersUnderThatEndsCountry() {
        willThrow(new InvalidTrainEntry(List.of(
                new InvalidLocationEntry(LocationRole.DEPARTURE, LocationField.COUNTRY,
                        "Unknown country")), List.of()))
                .given(changeTrain).changeTrain(any(), any(), any(), any());

        MvcTestResult result = mockMvc.post().uri("/booked-trains/" + UUID.randomUUID())
                .with(csrf())
                .param("departureStationName", "Frankfurt Hbf")
                .param("departureCityName", "Frankfurt")
                .param("departureCountry", "Germany")
                .param("departureDateTime", "2026-07-01T09:00")
                .param("arrivalStationName", "Manchester Piccadilly")
                .param("arrivalCityName", "Manchester")
                .param("arrivalCountry", "GB")
                .param("arrivalDateTime", "2026-07-01T13:00")
                .exchange();

        assertThat(result)
                .hasStatusOk()
                .model()
                .extractingBindingResult("changeTrain")
                .hasOnlyFieldErrors("departureCountry")
                .hasFieldErrorCode("departureCountry", "invalidLocation");
        assertThat(result)
                .bodyText()
                .contains("<span class=\"error\">Unknown country</span>");
    }

    @Test
    void aBlankCountryErrorsOnThatCountryFieldOnTheChangeFormToo() {
        // change-train.html has its own copy of the fieldsets, so it needs its own copy of the
        // spans — a field error the form cannot render is half a fix.
        willThrow(new InvalidTrainEntry(List.of(), List.of(
                new UnresolvedStationZone(LocationRole.ARRIVAL,
                        UnresolvedStationZone.Cause.COUNTRY_MISSING))))
                .given(changeTrain).changeTrain(any(), any(), any(), any());

        MvcTestResult result = mockMvc.post().uri("/booked-trains/" + UUID.randomUUID())
                .with(csrf())
                .param("departureStationName", "Aschaffenburg Hbf")
                .param("departureCityName", "Aschaffenburg")
                .param("departureCountry", "Germany")
                .param("departureDateTime", "2026-07-01T09:00")
                .param("arrivalStationName", "Frankfurt (Main) Hbf")
                .param("arrivalCityName", "Frankfurt")
                .param("arrivalCountry", "")
                .param("arrivalDateTime", "2026-07-01T13:00")
                .exchange();

        assertThat(result)
                .hasStatusOk()
                .model()
                .extractingBindingResult("changeTrain")
                .hasOnlyFieldErrors("arrivalCountry")
                .hasFieldErrorCode("arrivalCountry", "zoneUnresolved");
        assertThat(result)
                .bodyText()
                .contains("<span class=\"error\">Country or time zone required</span>")
                .contains("1 problem to fix below.");
    }

    @Test
    void anUnrecognisedCountryErrorsOnTheZoneSelectOnTheChangeFormToo() {
        willThrow(new InvalidTrainEntry(List.of(), List.of(
                new UnresolvedStationZone(LocationRole.DEPARTURE,
                        UnresolvedStationZone.Cause.COUNTRY_UNRECOGNISED))))
                .given(changeTrain).changeTrain(any(), any(), any(), any());

        MvcTestResult result = mockMvc.post().uri("/booked-trains/" + UUID.randomUUID())
                .with(csrf())
                .param("departureStationName", "Aschaffenburg Hbf")
                .param("departureCityName", "Aschaffenburg")
                .param("departureCountry", "DE")
                .param("departureDateTime", "2026-07-01T09:00")
                .param("arrivalStationName", "Frankfurt (Main) Hbf")
                .param("arrivalCityName", "Frankfurt")
                .param("arrivalCountry", "Germany")
                .param("arrivalDateTime", "2026-07-01T13:00")
                .exchange();

        assertThat(result)
                .hasStatusOk()
                .model()
                .extractingBindingResult("changeTrain")
                .hasOnlyFieldErrors("departureZone");
        assertThat(result)
                .bodyText()
                .contains("<span class=\"error\">No time zone known for this country — pick one</span>");
    }

    private static TrainDetailsView detailsFor(String tripId) {
        return new TrainDetailsView(
                TrainTripId.of(UUID.fromString(tripId)),
                new TrainStationAddress("London Euston", "London", "UK", ""),
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 7, 1, 9, 0), LONDON),
                new TrainStationAddress("Manchester Piccadilly", "Manchester", "UK", ""),
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 7, 1, 13, 0), LONDON),
                "LNER - Azuma 1A34");
    }
}
