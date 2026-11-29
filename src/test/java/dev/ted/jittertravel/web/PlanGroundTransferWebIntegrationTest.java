package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.GroundTransferEndpointChoices;
import dev.ted.jittertravel.application.GroundTransferEndpointOptions;
import dev.ted.jittertravel.application.GroundTransferPlanning;
import dev.ted.jittertravel.application.SameTransferEndpoints;
import dev.ted.jittertravel.application.ScheduleGapProjector;
import dev.ted.jittertravel.application.ScheduleProblem;
import dev.ted.jittertravel.application.TransferEndpointOption;
import dev.ted.jittertravel.application.TransferEndpointProjector;
import dev.ted.jittertravel.application.UnknownTransferEndpoint;
import dev.ted.jittertravel.domain.AirportCode;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.FlightBooked;
import dev.ted.jittertravel.domain.FlightId;
import dev.ted.jittertravel.domain.InvalidGroundTransferDate;
import dev.ted.jittertravel.domain.InvalidGroundTransferTimeRange;
import dev.ted.jittertravel.domain.LegContradiction;
import dev.ted.jittertravel.domain.RideOutsideEndpointDays;
import dev.ted.jittertravel.domain.StaticAirportCityResolver;
import dev.ted.jittertravel.domain.TransferDoesNotFitItsEnds;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZoneResolutionException;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import dev.ted.jittertravel.infrastructure.StoredEvent;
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
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

/**
 * The Thymeleaf half: the template actually renders, the option lists reach the two selects, and
 * <strong>every</strong> rejection comes back on the page hosting the form rather than as a 500 or
 * a redirect to somewhere that cannot show it.
 */
@Tag("spring")
@WebMvcTest(PlanGroundTransferController.class)
@WithMockUser(roles = "OWNER")
class PlanGroundTransferWebIntegrationTest {

    private static final String TRANSFER_ID = "770e8400-e29b-41d4-a716-446655440000";
    private static final String HOTEL_TOKEN = "hotel:99999999-9999-9999-9999-999999999999";
    private static final String TRIP_ID = "88888888-8888-8888-8888-888888888888";
    private static final Instant NOW = Instant.parse("2026-09-01T00:00:00Z");
    private static final String SEP_28_LEG = "11111111-1111-1111-1111-111111111111";
    private static final String OCT_15_LEG = "22222222-2222-2222-2222-222222222222";
    private static final ZoneId DENVER = ZoneId.of("America/Denver");
    private static final String TRAIN_ARRIVAL_TOKEN = "train:" + TRIP_ID + ":arrival";
    private static final String TRAIN_DEPARTURE_TOKEN = "train:" + TRIP_ID + ":departure";

    @Autowired
    private MockMvcTester mockMvc;

    @MockitoBean
    GroundTransferPlanning groundTransferPlanning;

    @MockitoBean
    GroundTransferEndpointOptions endpointOptions;

    /**
     * The form reads the report only to preselect from a {@code ?problem=} gap; none of these cases
     * sends one, so it answers with nothing. The preselection itself is covered by
     * {@link GroundTransferPreselectionTest} and end to end in
     * {@link ProblemContextBannerWebIntegrationTest}.
     */
    @MockitoBean
    ScheduleGapProjector scheduleGapProjector;

    @MockitoBean
    Clock clock;

    @BeforeEach
    void setUp() {
        given(clock.instant()).willReturn(NOW);
        given(clock.getZone()).willReturn(ZoneId.systemDefault());
        given(endpointOptions.choicesAt(any())).willReturn(new GroundTransferEndpointChoices(
                List.of(new TransferEndpointOption("airport:DEN",
                        "DEN — Denver · arrive Mon Sep 14, 11:30 AM (UA 59)",
                        "Denver", "2026-09-14", "11:30")),
                List.of(new TransferEndpointOption("airport:SFO",
                        "SFO — San Francisco · depart Fri Sep 18, 2:00 PM (UA 60)",
                        "San Francisco", "2026-09-18", "14:00")),
                List.of(new TransferEndpointOption(TRAIN_ARRIVAL_TOKEN,
                        "Hamburg Hbf — Hamburg · arrive Wed Sep 16, 11:00 AM (ICE 573)",
                        "Hamburg", "2026-09-16", "11:00")),
                List.of(new TransferEndpointOption(TRAIN_DEPARTURE_TOKEN,
                        "Berlin Hbf — Berlin · depart Wed Sep 16, 5:00 AM (ICE 573)",
                        "Berlin", "2026-09-16", "05:00")),
                List.of(new TransferEndpointOption(HOTEL_TOKEN,
                        "Marriott Lone Tree — Lone Tree · check out Fri Sep 18, 11:00 AM",
                        "Lone Tree", "2026-09-18", "11:00")),
                List.of(new TransferEndpointOption(HOTEL_TOKEN,
                        "Marriott Lone Tree — Lone Tree · check in Mon Sep 14, 3:00 PM",
                        "Lone Tree", "2026-09-14", "15:00"))));
    }

    /** A gathering ends on the From select and starts on the To select, each under its own optgroup. */
    @Test
    void aGatheringIsOfferedOnBothSelectsUnderItsOwnGroup() {
        given(endpointOptions.choicesAt(any())).willReturn(new GroundTransferEndpointChoices(
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(new TransferEndpointOption("gathering:g1",
                        "Dinner with the CTO — Denver · ends Tue Sep 15, 10:00 PM",
                        "Denver", "2026-09-15", "22:00")),
                List.of(new TransferEndpointOption("gathering:g1",
                        "Dinner with the CTO — Denver · starts Tue Sep 15, 7:00 PM",
                        "Denver", "2026-09-15", "19:00"))));

        assertThat(mockMvc.get().uri("/plan-ground-transfer"))
                .hasStatusOk()
                .bodyText()
                .contains("<optgroup label=\"Gatherings\">")
                .contains("Dinner with the CTO — Denver · ends Tue Sep 15, 10:00 PM")
                .contains("Dinner with the CTO — Denver · starts Tue Sep 15, 7:00 PM");
    }

    @Test
    void aConferenceIsOfferedOnBothSelectsUnderItsOwnGroup() {
        given(endpointOptions.choicesAt(any())).willReturn(new GroundTransferEndpointChoices(
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(),
                List.of(new TransferEndpointOption("conference:c1",
                        "Craft Conf — Denver · ends Thu Sep 17, 6:00 PM",
                        "Denver", "2026-09-17", "18:00")),
                List.of(new TransferEndpointOption("conference:c1",
                        "Craft Conf — Denver · starts Tue Sep 15, 8:00 AM",
                        "Denver", "2026-09-15", "08:00"))));

        assertThat(mockMvc.get().uri("/plan-ground-transfer"))
                .hasStatusOk()
                .bodyText()
                .contains("<optgroup label=\"Conferences\">")
                .contains("Craft Conf — Denver · ends Thu Sep 17, 6:00 PM")
                .contains("Craft Conf — Denver · starts Tue Sep 15, 8:00 AM");
    }

    @Test
    void aPrivateEventIsOfferedOnBothSelectsUnderItsOwnGroup() {
        given(endpointOptions.choicesAt(any())).willReturn(new GroundTransferEndpointChoices(
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(),
                List.of(new TransferEndpointOption("private-event:p1",
                        "Denver, CO, US · ends Tue Sep 15, 10:00 PM",
                        "Denver", "2026-09-15", "22:00")),
                List.of(new TransferEndpointOption("private-event:p1",
                        "Denver, CO, US · starts Tue Sep 15, 7:00 PM",
                        "Denver", "2026-09-15", "19:00"))));

        assertThat(mockMvc.get().uri("/plan-ground-transfer"))
                .hasStatusOk()
                .bodyText()
                .contains("<optgroup label=\"Private events\">")
                .contains("Denver, CO, US · ends Tue Sep 15, 10:00 PM")
                .contains("Denver, CO, US · starts Tue Sep 15, 7:00 PM");
    }

    @Test
    void planGroundTransferFormRendersSuccessfully() {
        assertThat(mockMvc.get().uri("/plan-ground-transfer"))
                .hasStatusOk();
    }

    /**
     * The endpoint selects are the whole form — Ted never types an address (D3) — so a Thymeleaf
     * mistake in the optgroup blocks would leave him with nothing to pick, and that only surfaces
     * at render time.
     */
    @Test
    void theFromSelectOffersArrivalsAndTheToSelectOffersDepartures() {
        assertThat(mockMvc.get().uri("/plan-ground-transfer"))
                .hasStatusOk()
                .bodyText()
                .contains("<optgroup label=\"Flight arrivals\">")
                .contains("<optgroup label=\"Flight departures\">")
                .contains("<optgroup label=\"Hotels\">")
                .as("the From select offers the stay by its check-out, the To select by its check-in")
                .contains("Marriott Lone Tree — Lone Tree · check out Fri Sep 18, 11:00 AM")
                .contains("Marriott Lone Tree — Lone Tree · check in Mon Sep 14, 3:00 PM");
    }

    /**
     * The data attributes are the contract between the option list and the inline prefill script:
     * without them a flight leg silently fills nothing in, and Ted is back to remembering the time
     * or opening another tab. The script's *behavior* is covered in the js tier.
     */
    @Test
    void eachFlightLegOptionCarriesTheDateAndTimeThePrefillScriptReads() {
        assertThat(mockMvc.get().uri("/plan-ground-transfer"))
                .hasStatusOk()
                .bodyText()
                .contains("data-date=\"2026-09-14\"")
                .contains("data-time=\"11:30\"")
                .contains("data-date=\"2026-09-18\"")
                .contains("data-time=\"14:00\"")
                .as("the leg is identified by its time and flight, not just its airport")
                .contains("DEN — Denver · arrive Mon Sep 14, 11:30 AM (UA 59)");
    }

    /**
     * A hotel carries the same contract as a leg since 2026-08-21 — its check-out on the "From"
     * side and its check-in on the "To" side. Without the attributes the option list and the
     * prefill script disagree silently.
     */
    @Test
    void eachHotelOptionCarriesTheMomentThatAppliesToItsEndOfTheHop() {
        assertThat(mockMvc.get().uri("/plan-ground-transfer"))
                .hasStatusOk()
                .bodyText()
                // The attribute pair pinned to the label it belongs to. The opening tag sits on the
                // line above in the template, so the value= attribute is not part of this string.
                .contains("data-date=\"2026-09-18\" data-time=\"11:00\">"
                          + "Marriott Lone Tree — Lone Tree · check out Fri Sep 18, 11:00 AM</option>")
                .contains("data-date=\"2026-09-14\" data-time=\"15:00\">"
                          + "Marriott Lone Tree — Lone Tree · check in Mon Sep 14, 3:00 PM</option>")
                .contains("<option value=\"" + HOTEL_TOKEN + "\"");
    }

    /**
     * The reported bug at the surface it was reported on: a station now has an optgroup to appear
     * in at each end, and its option carries the same prefill contract a flight leg does.
     */
    @Test
    void theSelectsOfferTrainStationsInTheirOwnOptgroups() {
        assertThat(mockMvc.get().uri("/plan-ground-transfer"))
                .hasStatusOk()
                .bodyText()
                .contains("<optgroup label=\"Train arrivals\">")
                .contains("<optgroup label=\"Train departures\">")
                .contains("<option value=\"" + TRAIN_ARRIVAL_TOKEN + "\"")
                .contains("<option value=\"" + TRAIN_DEPARTURE_TOKEN + "\"")
                .contains("data-date=\"2026-09-16\" data-time=\"11:00\">"
                          + "Hamburg Hbf — Hamburg · arrive Wed Sep 16, 11:00 AM (ICE 573)</option>");
    }

    /**
     * Ted's bug, 2026-09-12, and the reason an airport option's value carries its flight leg. The
     * fix link off the calendar named a Sep 28 Estes Park → Denver gap; the "To" select showed the
     * <em>Oct 15</em> DEN flight. Nothing had chosen it: both DEN departures carried the token
     * {@code airport:DEN}, so {@code th:field} marked both {@code selected="selected"} and a
     * single-select browser takes the last — while the value posted and the times filled in were
     * the right ones all along.
     * <p>
     * So the claim is about the <em>markup</em>, which is why it is here and not in
     * {@link GroundTransferPreselectionTest}: that one asserts the token on the request, and it was
     * green throughout.
     * <p>
     * The two options are minted by a <strong>real</strong> {@link TransferEndpointProjector} and
     * {@link GroundTransferEndpointOptions} from two real flights, rather than by two fixture
     * strings this test chose to differ — otherwise it would assert its own fixture's uniqueness
     * and stay green with the old one-token-per-airport rule restored.
     */
    @Test
    void withTwoLegsOutOfOneAirportOnlyTheLegTheGapNamesIsSelected() {
        String sep28 = "airport:DEN:" + SEP_28_LEG;
        String oct15 = "airport:DEN:" + OCT_15_LEG;
        TransferEndpointProjector endpoints =
                new TransferEndpointProjector(new StaticAirportCityResolver());
        endpoints.handle(Stream.of(
                // Two flights home out of Denver, three weeks apart. Estes Park is a conference
                // venue, so the "From" end has nothing of its own to offer.
                flightOutOfDenver(SEP_28_LEG, "1", "SFO", "2026-09-28T17:45"),
                flightOutOfDenver(OCT_15_LEG, "2", "LAX", "2026-10-15T08:00")));
        given(endpointOptions.choicesAt(any()))
                .willReturn(new GroundTransferEndpointOptions(endpoints).choicesAt(NOW));
        ScheduleProblem.MissingTravel gap = new ScheduleProblem.MissingTravel(
                "Estes Park", "", ZonedTimestamp.fromLocal(LocalDateTime.parse("2026-09-28T11:00"), DENVER),
                "Denver", "", ZonedTimestamp.fromLocal(LocalDateTime.parse("2026-09-28T17:45"), DENVER),
                ScheduleProblem.HomeEnd.NONE);
        given(scheduleGapProjector.problems(any())).willReturn(List.of(gap));
        given(scheduleGapProjector.context()).willReturn(List.of());

        assertThat(mockMvc.get().uri("/plan-ground-transfer")
                .param("date", "2026-09-28")
                .param("problem", ProblemKey.of(gap).value()))
                .hasStatusOk()
                .bodyText()
                .contains("<option value=\"" + sep28 + "\"")
                .as("the leg the gap names is the selected one")
                .contains("data-date=\"2026-09-28\" data-time=\"17:45\" selected=\"selected\">"
                          + "DEN — Denver · depart Mon Sep 28, 5:45 PM (UA 1)</option>")
                .contains("<option value=\"" + oct15 + "\"")
                .as("and the other leg through the same airport is offered with no selection of its"
                    + " own — one more selected attribute in this select and the browser takes the last")
                .contains("data-date=\"2026-10-15\" data-time=\"08:00\">"
                          + "DEN — Denver · depart Thu Oct 15, 8:00 AM (UA 2)</option>")
                .doesNotContain("data-time=\"08:00\" selected=\"selected\"");
    }

    @Test
    void aTrainStationTokenIsAcceptedAsAnEnd() {
        assertThat(post(TRAIN_ARRIVAL_TOKEN, HOTEL_TOKEN, "12:00", "12:45"))
                .hasStatus3xxRedirection();
    }

    @Test
    void withNothingBookedTheFormSaysSoRatherThanOfferingEmptySelects() {
        given(endpointOptions.choicesAt(any()))
                .willReturn(GroundTransferEndpointChoices.nothing());

        assertThat(mockMvc.get().uri("/plan-ground-transfer"))
                .hasStatusOk()
                .bodyText()
                .contains("Nothing to travel between yet")
                .doesNotContain("<optgroup label=\"Flight arrivals\">")
                .doesNotContain("<optgroup label=\"Flight departures\">")
                .doesNotContain("<optgroup label=\"Train arrivals\">")
                .doesNotContain("<optgroup label=\"Train departures\">");
    }

    /**
     * The one thing on this form Ted types rather than picks. A {@code th:field} that does not
     * bind fails at render time and nowhere else, which is why it is asserted here rather than in
     * a renderer test.
     */
    @Test
    void theFormOffersOneFreeTextFieldForHowTheHopIsMade() {
        assertThat(mockMvc.get().uri("/plan-ground-transfer"))
                .hasStatusOk()
                .bodyText()
                .contains("<input type=\"text\" placeholder=\"Piccadilly Line\""
                          + " id=\"mode\" name=\"mode\" value=\"\"/>")
                .as("and it says plainly that this one stays behind the login")
                .contains("it never reaches the public calendar");
    }

    @Test
    void planGroundTransferPostRedirectsToCalendar() {
        assertThat(post("airport:DEN", HOTEL_TOKEN, "12:00", "12:45"))
                .hasStatus3xxRedirection();
    }

    /** The typed mode rides the same POST as the rest of the form. */
    @Test
    void theTypedModeIsPostedWithTheRestOfTheForm() {
        assertThat(mockMvc.post().uri("/plan-ground-transfer")
                .with(csrf())
                .param("groundTransferId", TRANSFER_ID)
                .param("origin", "airport:DEN")
                .param("destination", HOTEL_TOKEN)
                .param("date", "2026-09-14")
                .param("departureTime", "12:00")
                .param("arrivalTime", "12:45")
                .param("mode", "A16 hotel shuttle")
                .exchange())
                .hasStatus3xxRedirection();

        then(groundTransferPlanning).should().planGroundTransfer(argThat(
                request -> "A16 hotel shuttle".equals(request.mode())));
    }

    @Test
    void anEndpointThatNoLongerResolvesRerendersTheFormWithTheReason() {
        willThrow(new UnknownTransferEndpoint(
                "That hotel booking is no longer available — it may have been canceled"))
                .given(groundTransferPlanning).planGroundTransfer(any());

        assertThat(post("airport:DEN", HOTEL_TOKEN, "12:00", "12:45"))
                .hasStatusOk()
                .bodyText()
                .as("the form comes back with the reason, not a redirect to a page that cannot show it")
                .contains("That hotel booking is no longer available");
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
        willThrow(new SameTransferEndpoints("A transfer needs two different places"))
                .given(groundTransferPlanning).planGroundTransfer(any());

        assertThat(post("airport:DEN", "airport:DEN", "12:00", "12:45"))
                .hasStatusOk()
                .bodyText()
                .doesNotContain("name=\"groundTransferId\" value=\"" + TRANSFER_ID + "\"")
                .containsPattern("<input type=\"hidden\" id=\"groundTransferId\" name=\"groundTransferId\" value=\"[0-9a-f-]{36}\"/>")
                .as("the refusal still renders under its input: the fresh id is worthless if the errors were lost with it")
                .contains("<span class=\"error\">A transfer needs two different places</span>");
    }

    @Test
    void identicalEndpointsRerenderTheFormWithTheReason() {
        willThrow(new SameTransferEndpoints("A transfer needs two different places"))
                .given(groundTransferPlanning).planGroundTransfer(any());

        assertThat(post("airport:DEN", "airport:DEN", "12:00", "12:45"))
                .hasStatusOk()
                .bodyText()
                .contains("A transfer needs two different places");
    }

    @Test
    void anUnresolvableZoneRerendersTheFormWithTheReason() {
        willThrow(new ZoneResolutionException("Springfield, Freedonia"))
                .given(groundTransferPlanning).planGroundTransfer(any());

        assertThat(post("airport:DEN", HOTEL_TOKEN, "12:00", "12:45"))
                .hasStatusOk()
                .bodyText()
                .contains("Could not determine the time zone of one of those places");
    }

    @Test
    void anInvertedTimeRangeRerendersTheFormWithTheReason() {
        willThrow(new InvalidGroundTransferTimeRange("Arrival time must be after departure time"))
                .given(groundTransferPlanning).planGroundTransfer(any());

        assertThat(post("airport:DEN", HOTEL_TOKEN, "12:45", "12:00"))
                .hasStatusOk()
                .bodyText()
                .contains("Arrival time must be after departure time");
    }

    /**
     * A blank date never reaches the service: the advice marks it required, and the handler must
     * return before calling the planning service with a null (CLAUDE.md, rule 2 of the blank-date
     * rules). Pins that the early return exists, since a service stub would swallow the call.
     */
    @Test
    void aBlankDateRerendersTheFormWithRequiredUnderItAndPlansNothing() {
        MvcTestResult result = mockMvc.post().uri("/plan-ground-transfer")
                .with(csrf())
                .param("groundTransferId", TRANSFER_ID)
                .param("origin", "airport:DEN")
                .param("destination", HOTEL_TOKEN)
                .param("date", "")
                .param("departureTime", "12:00")
                .param("arrivalTime", "12:45")
                .exchange();

        assertThat(result)
                .hasStatusOk()
                .bodyText()
                .contains("<span class=\"error\">Required</span>");
        then(groundTransferPlanning).shouldHaveNoInteractions();
    }

    /** Lands on the date input, the one place Ted can fix it, and the error can be seen there. */
    @Test
    void aDateThatFitsNeitherPlaceRerendersTheFormWithTheReasonUnderTheDate() {
        willThrow(new InvalidGroundTransferDate("Date must be within a day of both places"))
                .given(groundTransferPlanning).planGroundTransfer(any());

        assertThat(post("airport:DEN", HOTEL_TOKEN, "12:00", "12:45"))
                .hasStatusOk()
                .bodyText()
                .contains("<span class=\"error\">Date must be within a day of both places</span>");
    }

    /** M4: leaving before the train gets in is the departure time's fault, and shows under it. */
    @Test
    void leavingBeforeTheTrainArrivesShowsUnderTheDepartureTime() {
        willThrow(new TransferDoesNotFitItsEnds(List.of(
                new LegContradiction(TransferSide.ORIGIN, "Leaves before Train arrives"))))
                .given(groundTransferPlanning).planGroundTransfer(any());

        assertThat(post("airport:DEN", HOTEL_TOKEN, "12:00", "12:45"))
                .hasStatusOk()
                .bodyText()
                .contains("<span class=\"error\">Leaves before Train arrives</span>");
    }

    /** M4: reaching the flight after it leaves is the arrival time's fault, and shows under it. */
    @Test
    void arrivingAfterTheFlightDepartsShowsUnderTheArrivalTime() {
        willThrow(new TransferDoesNotFitItsEnds(List.of(
                new LegContradiction(TransferSide.DESTINATION, "Arrives after Flight departs"))))
                .given(groundTransferPlanning).planGroundTransfer(any());

        assertThat(post("airport:DEN", HOTEL_TOKEN, "12:00", "12:45"))
                .hasStatusOk()
                .bodyText()
                .contains("<span class=\"error\">Arrives after Flight departs</span>");
    }

    /** A hotel whose stay is over by the ride's day: shown in the From field, before To begins. */
    @Test
    void aFromEndOutsideItsDaysShowsUnderFrom() throws Exception {
        willThrow(new TransferDoesNotFitItsEnds(List.of(), List.of(new RideOutsideEndpointDays(
                TransferSide.ORIGIN, EndpointSource.Kind.HOTEL,
                LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 23)))))
                .given(groundTransferPlanning).planGroundTransfer(any());

        String body = post("airport:DEN", HOTEL_TOKEN, "12:00", "12:45")
                .getResponse().getContentAsString();

        assertThat(body.substring(body.indexOf("name=\"origin\""), body.indexOf("name=\"destination\"")))
                .as("between the From select and the To select")
                .contains("<span class=\"error\">Hotel is Nov 20–23</span>");
    }

    /** The conference picked for the day before it starts: shown in the To field, before Mode. */
    @Test
    void aToEndOutsideItsDaysShowsUnderTo() throws Exception {
        willThrow(new TransferDoesNotFitItsEnds(List.of(), List.of(new RideOutsideEndpointDays(
                TransferSide.DESTINATION, EndpointSource.Kind.CONFERENCE,
                LocalDate.of(2026, 8, 27), LocalDate.of(2026, 8, 30)))))
                .given(groundTransferPlanning).planGroundTransfer(any());

        String body = post("airport:DEN", HOTEL_TOKEN, "12:00", "12:45")
                .getResponse().getContentAsString();

        assertThat(body.substring(body.indexOf("name=\"destination\""), body.indexOf("name=\"mode\"")))
                .as("between the To select and the Mode input")
                .contains("<span class=\"error\">Conference is Aug 27–30</span>");
    }

    /**
     * One flight leaving Denver, whose departure row is the "To" option under test. The flight id is
     * fixed so the token it mints can be spelled out in the assertions.
     */
    private static StoredEvent flightOutOfDenver(String flightId, String flightNumber,
                                                 String to, String departsAt) {
        FlightBooked booked = new FlightBooked(
                FlightId.of(UUID.fromString(flightId)), "UA", flightNumber,
                AirportCode.of("DEN"),
                ZonedTimestamp.fromLocal(LocalDateTime.parse(departsAt), DENVER),
                AirportCode.of(to),
                ZonedTimestamp.fromLocal(LocalDateTime.parse(departsAt).plusHours(3), DENVER));
        return new StoredEvent(1, FlightBooked.class, UUID.randomUUID(), NOW, booked,
                UUID.randomUUID());
    }

    private MvcTestResult post(
            String origin, String destination, String departureTime, String arrivalTime) {
        return mockMvc.post().uri("/plan-ground-transfer")
                .with(csrf())
                .param("groundTransferId", TRANSFER_ID)
                .param("origin", origin)
                .param("destination", destination)
                .param("date", "2026-09-14")
                .param("departureTime", departureTime)
                .param("arrivalTime", arrivalTime)
                .exchange();
    }
}
