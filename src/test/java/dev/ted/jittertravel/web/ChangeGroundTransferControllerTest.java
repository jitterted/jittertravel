package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.ChangeGroundTransfer;
import dev.ted.jittertravel.application.GroundTransferDetailsViewProjector;
import dev.ted.jittertravel.application.SameTransferEndpoints;
import dev.ted.jittertravel.application.ScheduleGapProjector;
import dev.ted.jittertravel.application.UnknownTransferEndpoint;
import dev.ted.jittertravel.domain.ZoneResolutionException;
import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.Event;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.GroundTransferNotFound;
import dev.ted.jittertravel.domain.GroundTransferPlanned;
import dev.ted.jittertravel.domain.HotelBooked;
import dev.ted.jittertravel.domain.HotelBookingCancelled;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.InvalidGroundTransferDate;
import dev.ted.jittertravel.domain.InvalidGroundTransferTimeRange;
import dev.ted.jittertravel.domain.LegContradiction;
import dev.ted.jittertravel.domain.RideOutsideEndpointDays;
import dev.ted.jittertravel.domain.StaticAirportCityResolver;
import dev.ted.jittertravel.domain.TransferDoesNotFitItsEnds;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import dev.ted.jittertravel.infrastructure.StoredEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.ui.ConcurrentModel;
import org.springframework.ui.Model;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class ChangeGroundTransferControllerTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Clock BEFORE_THE_RIDE = Clock.fixed(Instant.parse("2026-11-18T10:00:00Z"), ZoneOffset.UTC);
    private static final GroundTransferId RIDE = GroundTransferId.random();
    private static final HotelBookingId MOTEL_ONE = HotelBookingId.random();
    private static final Address PALACE = new Address("Maulbeerallee", "Potsdam", "", "14469", "DE", "Potsdam");
    private static final Address ALEXANDERPLATZ = new Address("Dircksenstr. 36", "Berlin", "", "10179", "DE", "Berlin");

    private final AtomicLong sequence = new AtomicLong();
    private final GroundTransferDetailsViewProjector details = new GroundTransferDetailsViewProjector();
    private final ScheduleGapProjector scheduleGaps = new ScheduleGapProjector(new StaticAirportCityResolver());

    @Test
    void theFormOpensOnTheRideWithALineUnderEachEnd() {
        given(stored(hotel()), stored(ride()), stored(new HotelBookingCancelled(MOTEL_ONE, "")));
        Model model = new ConcurrentModel();

        String view = controller(null).changeGroundTransferForm(RIDE.id().toString(), model);

        assertThat(view)
                .isEqualTo("change-ground-transfer");
        ChangeGroundTransferRequest request = (ChangeGroundTransferRequest) model.getAttribute("changeGroundTransfer");
        assertThat(request.destination())
                .as("the cancelled hotel is no longer a choice, so To opens empty")
                .isEmpty();
        assertThat(request.departureTime())
                .isEqualTo(LocalTime.of(16, 0));
        assertThat(model.getAttribute("destinationLine"))
                .isEqualTo(EndLine.problem("Was Motel One Berlin-Alexanderplatz, which was canceled."));
        assertThat(model.getAttribute("originLine"))
                .isEqualTo(EndLine.problem("Was Palace tour. Pick it again so a later change to it is noticed."));
    }

    @Test
    void anotherRidesOutdatedEndSaysNothingUnderThisOne() {
        GroundTransferPlanned otherRide = new GroundTransferPlanned(GroundTransferId.random(),
                "", "Palace tour", PALACE,
                "", "Motel One Berlin-Alexanderplatz", ALEXANDERPLATZ,
                berlin(20, 18, 0), berlin(20, 19, 0), "",
                EndpointSource.NONE, new EndpointSource(EndpointSource.Kind.HOTEL, MOTEL_ONE.id().toString()),
                null, null);
        given(stored(hotel()), stored(otherRide), stored(new HotelBookingCancelled(MOTEL_ONE, "")),
              stored(new GroundTransferPlanned(RIDE,
                      "", "Palace tour", PALACE,
                      "", "Somewhere else", ALEXANDERPLATZ,
                      berlin(20, 16, 0), berlin(20, 17, 0), "",
                      new EndpointSource(EndpointSource.Kind.GATHERING, UUID.randomUUID().toString()),
                      new EndpointSource(EndpointSource.Kind.HOTEL, UUID.randomUUID().toString()),
                      null, null)));
        Model model = new ConcurrentModel();

        controller(null).changeGroundTransferForm(RIDE.id().toString(), model);

        assertThat(model.getAttribute("destinationLine"))
                .as("the cancelled hotel is the other ride's end, not this one's")
                .isEqualTo(EndLine.NONE);
    }

    /** The two refusals that name no input are said above the form, as on the plan form. */
    @Test
    void anEndThatCannotBeResolvedIsSaidAboveTheForm() {
        given(stored(hotel()), stored(ride()));
        BindingResult unknown = new BeanPropertyBindingResult(aRequest(), "changeGroundTransfer");
        BindingResult noZone = new BeanPropertyBindingResult(aRequest(), "changeGroundTransfer");

        controller(refusing(new UnknownTransferEndpoint("Not a hotel: hotel:def")))
                .changeGroundTransferSubmit(RIDE.id().toString(), aRequest(), unknown, null, null, new ConcurrentModel());
        controller(refusing(new ZoneResolutionException("XXX")))
                .changeGroundTransferSubmit(RIDE.id().toString(), aRequest(), noZone, null, null, new ConcurrentModel());

        assertThat(unknown.getGlobalErrors())
                .extracting(ObjectError::getDefaultMessage)
                .containsExactly("Not a hotel: hotel:def");
        assertThat(noZone.getGlobalErrors())
                .extracting(ObjectError::getDefaultMessage)
                .containsExactly("Could not determine the time zone of one of those places — "
                                 + "pick a different endpoint, or fix the hotel's address first.");
    }

    @Test
    void aRideThatIsNotPlannedGoesBackToTheItinerary() {
        String view = controller(null).changeGroundTransferForm(UUID.randomUUID().toString(), new ConcurrentModel());

        assertThat(view)
                .isEqualTo("redirect:/itinerary");
    }

    @Test
    void aSavedChangeGoesBackWhereItWasOpenedFrom() {
        given(stored(hotel()), stored(ride()));

        String view = controller(accepting()).changeGroundTransferSubmit(RIDE.id().toString(), aRequest(),
                new BeanPropertyBindingResult(aRequest(), "changeGroundTransfer"),
                "problems-list", null, new ConcurrentModel());

        assertThat(view)
                .isEqualTo("redirect:/schedule-problems?view=list");
    }

    @Test
    void aRideCancelledInAnotherTabIsSaidOnTheForm() {
        given(stored(hotel()), stored(ride()));
        BindingResult bindingResult = new BeanPropertyBindingResult(aRequest(), "changeGroundTransfer");
        Model model = new ConcurrentModel();

        String view = controller(refusing(new GroundTransferNotFound("No ground transfer found to change")))
                .changeGroundTransferSubmit(RIDE.id().toString(), aRequest(), bindingResult, null, null, model);

        assertThat(view)
                .as("errors render on the form page, never by a redirect that drops them")
                .isEqualTo("change-ground-transfer");
        assertThat(bindingResult.getGlobalErrors())
                .extracting(ObjectError::getDefaultMessage)
                .containsExactly("This transfer was canceled, so there is nothing to change.");
    }

    @Test
    void aRefusedFormKeepsTheLinesUnderItsEnds() {
        given(stored(hotel()), stored(ride()), stored(new HotelBookingCancelled(MOTEL_ONE, "")));
        Model model = new ConcurrentModel();

        controller(refusing(new InvalidGroundTransferDate("Date must be within a day of both places")))
                .changeGroundTransferSubmit(RIDE.id().toString(), aRequest(),
                        new BeanPropertyBindingResult(aRequest(), "changeGroundTransfer"), null, null, model);

        assertThat(model.getAttribute("destinationLine"))
                .isEqualTo(EndLine.problem("Was Motel One Berlin-Alexanderplatz, which was canceled."));
        assertThat(model.getAttribute("changeGroundTransfer"))
                .as("what was submitted comes back, not the ride as stored")
                .isEqualTo(aRequest());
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
                Arguments.of(new TransferDoesNotFitItsEnds(List.of(), List.of(
                                     new RideOutsideEndpointDays(TransferSide.DESTINATION, EndpointSource.Kind.HOTEL,
                                             LocalDate.of(2026, 11, 21), LocalDate.of(2026, 11, 23)))),
                             List.of("destination")));
    }

    /** The plan form's table: the two forms share their mapping, so a row here proves the change uses it. */
    @ParameterizedTest
    @MethodSource("refusalsAndTheInputThatFixesEach")
    void eachRefusalLandsOnTheInputThatFixesIt(RuntimeException refusal, List<String> fields) {
        given(stored(hotel()), stored(ride()));
        BindingResult bindingResult = new BeanPropertyBindingResult(aRequest(), "changeGroundTransfer");

        String view = controller(refusing(refusal)).changeGroundTransferSubmit(RIDE.id().toString(), aRequest(),
                bindingResult, null, null, new ConcurrentModel());

        assertThat(view)
                .isEqualTo("change-ground-transfer");
        assertThat(bindingResult.getFieldErrors())
                .extracting(FieldError::getField)
                .containsExactlyElementsOf(fields);
    }

    private ChangeGroundTransferController controller(ChangeGroundTransfer service) {
        return new ChangeGroundTransferController(service, null, details, scheduleGaps, BEFORE_THE_RIDE);
    }

    private static ChangeGroundTransferRequest aRequest() {
        return new ChangeGroundTransferRequest("gathering:abc", "hotel:def", "",
                LocalDate.of(2026, 11, 20), LocalTime.of(16, 0), LocalTime.of(17, 0));
    }

    /** A stub: every change is accepted, and nothing else happens. */
    private static ChangeGroundTransfer accepting() {
        return new ChangeGroundTransfer(null, null) {
            @Override
            public void changeGroundTransfer(UUID commandId, String groundTransferId,
                                             ChangeGroundTransferRequest request) {
            }
        };
    }

    /** A stub: every change is refused with {@code refusal}. */
    private static ChangeGroundTransfer refusing(RuntimeException refusal) {
        return new ChangeGroundTransfer(null, null) {
            @Override
            public void changeGroundTransfer(UUID commandId, String groundTransferId,
                                             ChangeGroundTransferRequest request) {
                throw refusal;
            }
        };
    }

    private void given(StoredEvent... events) {
        details.handle(Stream.of(events));
        scheduleGaps.handle(Stream.of(events));
    }

    private static HotelBooked hotel() {
        return new HotelBooked(MOTEL_ONE, "Motel One Berlin-Alexanderplatz", ALEXANDERPLATZ,
                berlin(20, 15, 0), berlin(23, 11, 0), BookingIntent.FINAL, "", null);
    }

    /** The origin was entered before sources existed; the destination points at the hotel. */
    private static GroundTransferPlanned ride() {
        return new GroundTransferPlanned(RIDE,
                "", "Palace tour", PALACE,
                "", "Motel One Berlin-Alexanderplatz", ALEXANDERPLATZ,
                berlin(20, 16, 0), berlin(20, 17, 0), "",
                EndpointSource.NONE, new EndpointSource(EndpointSource.Kind.HOTEL, MOTEL_ONE.id().toString()),
                null, null);
    }

    private static ZonedTimestamp berlin(int day, int hour, int minute) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 11, day, hour, minute), BERLIN);
    }

    private StoredEvent stored(Event event) {
        return new StoredEvent(sequence.incrementAndGet(), event.getClass(), UUID.randomUUID(),
                Instant.parse("2026-01-01T00:00:00Z"), event, UUID.randomUUID());
    }
}
