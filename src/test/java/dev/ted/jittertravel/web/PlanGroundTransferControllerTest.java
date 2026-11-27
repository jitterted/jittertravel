package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.GroundTransferEndpointChoices;
import dev.ted.jittertravel.application.GroundTransferPlanning;
import dev.ted.jittertravel.application.SameTransferEndpoints;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.InvalidGroundTransferDate;
import dev.ted.jittertravel.domain.RideOutsideEndpointDays;
import dev.ted.jittertravel.domain.InvalidGroundTransferTimeRange;
import dev.ted.jittertravel.domain.LegContradiction;
import dev.ted.jittertravel.domain.TransferDoesNotFitItsEnds;
import dev.ted.jittertravel.domain.TransferSide;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.ui.ConcurrentModel;
import org.springframework.ui.Model;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class PlanGroundTransferControllerTest {

    /** No endpoints offered: these cases are about the defaults, not about preselection. */
    private static final GroundTransferEndpointChoices NO_CHOICES =
            GroundTransferEndpointChoices.nothing();

    private static final Clock FIXED_CLOCK = Clock.fixed(
            LocalDateTime.of(2026, 5, 31, 10, 0)
                    .atZone(ZoneId.systemDefault())
                    .toInstant(),
            ZoneId.systemDefault());

    @Test
    void getPlanGroundTransferFormDefaultsToTodayWithAShortMiddayHop() {
        // Today, not a week out like a gathering: a transfer is normally added to a trip already
        // under way, which is why the command has no future-date rule at all (D6).
        PlanGroundTransferController controller =
                new PlanGroundTransferController(null, null, null, FIXED_CLOCK);
        Model model = new ConcurrentModel();

        controller.planGroundTransferForm(model, NO_CHOICES, null, null);

        PlanGroundTransferRequest request = (PlanGroundTransferRequest) model.getAttribute("planGroundTransfer");
        assertThat(request.date()).isEqualTo(LocalDate.of(2026, 5, 31));
        assertThat(request.departureTime()).isEqualTo(LocalTime.of(12, 0));
        assertThat(request.arrivalTime()).isEqualTo(LocalTime.of(12, 45));
    }

    @Test
    void getPlanGroundTransferFormWithDateSeedsThatDayAndKeepsTheDefaultTimes() {
        PlanGroundTransferController controller =
                new PlanGroundTransferController(null, null, null, FIXED_CLOCK);
        Model model = new ConcurrentModel();

        controller.planGroundTransferForm(model, NO_CHOICES, LocalDate.of(2026, 9, 14), null);

        PlanGroundTransferRequest request = (PlanGroundTransferRequest) model.getAttribute("planGroundTransfer");
        assertThat(request.date()).isEqualTo(LocalDate.of(2026, 9, 14));
        assertThat(request.departureTime()).isEqualTo(LocalTime.of(12, 0));
        assertThat(request.arrivalTime()).isEqualTo(LocalTime.of(12, 45));
    }

    @Test
    void eachFormGetsItsOwnGroundTransferId() {
        PlanGroundTransferController controller =
                new PlanGroundTransferController(null, null, null, FIXED_CLOCK);
        Model first = new ConcurrentModel();
        Model second = new ConcurrentModel();

        controller.planGroundTransferForm(first, NO_CHOICES, null, null);
        controller.planGroundTransferForm(second, NO_CHOICES, null, null);

        assertThat(((PlanGroundTransferRequest) first.getAttribute("planGroundTransfer")).groundTransferId())
                .isNotEqualTo(((PlanGroundTransferRequest) second.getAttribute("planGroundTransfer")).groundTransferId());
    }

    /**
     * The attempt that was refused retires its id. A refusal recorded in the command log has
     * written a row under it, so a corrected resubmit wearing the same id collides with that row
     * ({@code docs/archived/ValidateBeforeTheWalPlan.md}). Everything else Ted typed comes back with it.
     */
    @Test
    void aRefusedFormIsReRenderedUnderAFreshId() {
        PlanGroundTransferController controller = new PlanGroundTransferController(
                refusing(new SameTransferEndpoints("A transfer needs two different places")),
                null, null, FIXED_CLOCK);
        PlanGroundTransferRequest request = new PlanGroundTransferRequest(
                UUID.randomUUID().toString(), "airport:DEN", "airport:DEN", "taxi",
                LocalDate.of(2026, 9, 14), LocalTime.of(12, 0), LocalTime.of(12, 45));
        BindingResult bindingResult = new BeanPropertyBindingResult(request, "planGroundTransfer");
        Model model = new ConcurrentModel();

        controller.planGroundTransferSubmit(request, bindingResult, null, null, model);

        PlanGroundTransferRequest reRendered =
                (PlanGroundTransferRequest) model.getAttribute("planGroundTransfer");
        assertThat(UUID.fromString(reRendered.groundTransferId()))
                .as("a corrected resubmit is a new command, never a collision with the refused one")
                .isNotEqualTo(UUID.fromString(request.groundTransferId()));
        assertThat(reRendered.mode())
                .as("the form keeps what was typed")
                .isEqualTo(request.mode());
        Object carried = model.getAttribute(BindingResult.MODEL_KEY_PREFIX + "planGroundTransfer");
        assertThat(carried)
                .as("th:field finds the errors through the binding result Spring keys by the attribute name")
                .isInstanceOf(BindingResult.class);
        BindingResult carriedOver = (BindingResult) carried;
        assertThat(carriedOver.getTarget())
                .as("and reads every value through its target, so that must be the re-rendered request")
                .isSameAs(reRendered);
        assertThat(carriedOver.getFieldErrors("destination"))
                .as("the refusal still lands under the input that fixes it")
                .hasSize(1);
    }

    /** From the calendar's day menu it goes back to that day; with no origin, to the calendar. */
    @Test
    void aPlannedTransferReturnsToTheDayItWasStartedFrom() {
        PlanGroundTransferController controller = new PlanGroundTransferController(
                new GroundTransferPlanning(null, null) {
                    @Override
                    public void planGroundTransfer(PlanGroundTransferRequest request) {
                    }
                },
                null, null, FIXED_CLOCK);
        PlanGroundTransferRequest request = new PlanGroundTransferRequest(
                UUID.randomUUID().toString(), "airport:DEN", "hotel:abc", "taxi",
                LocalDate.of(2026, 9, 14), LocalTime.of(12, 0), LocalTime.of(12, 45));

        String view = controller.planGroundTransferSubmit(request,
                new BeanPropertyBindingResult(request, "planGroundTransfer"),
                "calendar", "2026-09-14", new ConcurrentModel());

        assertThat(view)
                .as("where a planned transfer lands")
                .isEqualTo("redirect:/calendar?day=2026-09-14");
    }

    static Stream<Arguments> refusalsAndTheInputThatFixesEach() {
        return Stream.of(
                Arguments.of(new SameTransferEndpoints("A transfer needs two different places"),
                             List.of("destination")),
                Arguments.of(new InvalidGroundTransferTimeRange("Arrival time must be after departure time"),
                             List.of("arrivalTime")),
                Arguments.of(new InvalidGroundTransferDate("Date must be within a day of both places"),
                             List.of("date")),
                Arguments.of(new TransferDoesNotFitItsEnds(List.of(
                                     new LegContradiction(TransferSide.ORIGIN, "Leaves before Train arrives"))),
                             List.of("departureTime")),
                Arguments.of(new TransferDoesNotFitItsEnds(List.of(
                                     new LegContradiction(TransferSide.DESTINATION, "Arrives after Flight departs"))),
                             List.of("arrivalTime")),
                Arguments.of(new TransferDoesNotFitItsEnds(List.of(
                                     new LegContradiction(TransferSide.ORIGIN, "Leaves before Train arrives"),
                                     new LegContradiction(TransferSide.DESTINATION, "Arrives after Flight departs"))),
                             List.of("departureTime", "arrivalTime")),
                Arguments.of(new TransferDoesNotFitItsEnds(List.of(), List.of(
                                     outside(TransferSide.ORIGIN, EndpointSource.Kind.HOTEL))),
                             List.of("origin")),
                Arguments.of(new TransferDoesNotFitItsEnds(List.of(), List.of(
                                     outside(TransferSide.DESTINATION, EndpointSource.Kind.CONFERENCE))),
                             List.of("destination")),
                Arguments.of(new TransferDoesNotFitItsEnds(
                                     List.of(new LegContradiction(TransferSide.ORIGIN, "Leaves before Train arrives")),
                                     List.of(outside(TransferSide.DESTINATION, EndpointSource.Kind.GATHERING))),
                             List.of("departureTime", "destination")));
    }

    private static RideOutsideEndpointDays outside(TransferSide side, EndpointSource.Kind kind) {
        return new RideOutsideEndpointDays(side, kind, LocalDate.of(2026, 8, 27), LocalDate.of(2026, 8, 30));
    }

    /** The sentence Ted approved (2026-11-27): the kind as the form groups it, and its days. */
    static Stream<Arguments> endpointKindsAndHowTheirDaysRead() {
        return Stream.of(
                Arguments.of(EndpointSource.Kind.HOTEL, LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 23),
                             "Hotel is Nov 20–23"),
                Arguments.of(EndpointSource.Kind.CONFERENCE, LocalDate.of(2026, 8, 27), LocalDate.of(2026, 8, 30),
                             "Conference is Aug 27–30"),
                Arguments.of(EndpointSource.Kind.GATHERING, LocalDate.of(2026, 10, 3), LocalDate.of(2026, 10, 3),
                             "Gathering is Oct 3"),
                Arguments.of(EndpointSource.Kind.PRIVATE_EVENT, LocalDate.of(2026, 9, 30), LocalDate.of(2026, 10, 1),
                             "Private event is Sep 30 – Oct 1"));
    }

    @ParameterizedTest
    @MethodSource("endpointKindsAndHowTheirDaysRead")
    void anEndOutsideItsDaysSaysWhichKindAndWhatItsDaysAre(EndpointSource.Kind kind, LocalDate first,
                                                           LocalDate last, String message) {
        PlanGroundTransferController controller = new PlanGroundTransferController(
                refusing(new TransferDoesNotFitItsEnds(List.of(), List.of(
                        new RideOutsideEndpointDays(TransferSide.DESTINATION, kind, first, last)))),
                null, null, FIXED_CLOCK);
        PlanGroundTransferRequest request = new PlanGroundTransferRequest(
                UUID.randomUUID().toString(), "hotel:abc", "conference:def", "taxi",
                LocalDate.of(2026, 8, 26), LocalTime.of(12, 0), LocalTime.of(12, 45));
        BindingResult bindingResult = new BeanPropertyBindingResult(request, "planGroundTransfer");
        Model model = new ConcurrentModel();

        controller.planGroundTransferSubmit(request, bindingResult, null, null, model);

        BindingResult carriedOver = (BindingResult) model.getAttribute(
                BindingResult.MODEL_KEY_PREFIX + "planGroundTransfer");
        assertThat(carriedOver.getFieldErrors("destination"))
                .as("one line under To")
                .extracting(FieldError::getDefaultMessage)
                .containsExactly(message);
    }

    /** The table is the specification: a new {@code catch} is a new row. */
    @ParameterizedTest
    @MethodSource("refusalsAndTheInputThatFixesEach")
    void eachRefusalLandsOnTheInputThatFixesIt(RuntimeException refusal, List<String> fields) {
        PlanGroundTransferController controller =
                new PlanGroundTransferController(refusing(refusal), null, null, FIXED_CLOCK);
        PlanGroundTransferRequest request = new PlanGroundTransferRequest(
                UUID.randomUUID().toString(), "train:abc:arrival", "airport:DEN:def", "taxi",
                LocalDate.of(2026, 9, 14), LocalTime.of(12, 0), LocalTime.of(12, 45));
        BindingResult bindingResult = new BeanPropertyBindingResult(request, "planGroundTransfer");
        Model model = new ConcurrentModel();

        String view = controller.planGroundTransferSubmit(request, bindingResult, null, null, model);

        assertThat(view)
                .as("the form is re-rendered, not redirected away from")
                .isEqualTo("plan-ground-transfer");
        BindingResult carriedOver = (BindingResult) model.getAttribute(
                BindingResult.MODEL_KEY_PREFIX + "planGroundTransfer");
        assertThat(carriedOver.getFieldErrors())
                .as("each problem under the input that fixes it, and nowhere else")
                .extracting(FieldError::getField)
                .containsExactlyElementsOf(fields);
    }

    /** A service whose every transfer is refused with {@code refusal}. */
    private static GroundTransferPlanning refusing(RuntimeException refusal) {
        return new GroundTransferPlanning(null, null) {
            @Override
            public void planGroundTransfer(PlanGroundTransferRequest request) {
                throw refusal;
            }
        };
    }
}
