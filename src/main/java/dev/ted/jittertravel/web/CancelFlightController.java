package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.CancelFlight;
import dev.ted.jittertravel.application.FlightDetailsView;
import dev.ted.jittertravel.application.FlightDetailsViewProjector;
import dev.ted.jittertravel.application.ReadOnlyModeException;
import dev.ted.jittertravel.application.TransfersByEndpointProjector;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.FlightId;
import dev.ted.jittertravel.domain.FlightNotFound;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Cancels a booked flight on its own page: GET renders the confirmation, POST performs it. Mirrors
 * {@link CancelTrainController} — red button, no typed word, and every miss navigates to
 * {@code /booked-flights} in silence (the list is j2html and cannot render a flash).
 * <p>
 * Reached from an overlapping-travel fix link too, so it carries the problem-context banner and
 * the {@code from} origin as {@link CancelTrainController} does: only a successful cancel returns
 * to the report, and a miss goes to the list because nothing was fixed.
 */
@Controller
public class CancelFlightController {

    private static final Logger log = LoggerFactory.getLogger(CancelFlightController.class);

    private final CancelFlight cancelFlight;
    private final FlightDetailsViewProjector detailsProjector;
    private final TransfersByEndpointProjector transfersByEndpoint;
    private final Clock clock;

    public CancelFlightController(CancelFlight cancelFlight,
                                  FlightDetailsViewProjector detailsProjector,
                                  TransfersByEndpointProjector transfersByEndpoint,
                                  Clock clock) {
        this.cancelFlight = cancelFlight;
        this.detailsProjector = detailsProjector;
        this.transfersByEndpoint = transfersByEndpoint;
        this.clock = clock;
    }

    /** With no origin — reached from {@code /booked-flights} or a typed URL — both ways out lead there. */
    private static final WayBack TO_THE_LIST = new WayBack("/booked-flights", "the list");

    @GetMapping("/booked-flights/{flightId}/cancel")
    public String cancelFlightForm(@PathVariable("flightId") String flightIdString,
                                   @RequestParam(value = "from", required = false) String from,
                                   @RequestParam(value = "day", required = false) String day,
                                   Model model) {
        Optional<FlightDetailsView> maybe = lookup(flightIdString);
        if (maybe.isEmpty()) {
            return "redirect:/booked-flights";
        }
        model.addAttribute("flight", maybe.get());
        // What the cancel leaves behind (M2): the rides to its departure and from its arrival.
        FlightId flightId = maybe.get().flightId();
        model.addAttribute("transfersLeftBehind", TransfersLeftBehind.of(
                transfersByEndpoint.transfersReferencing(
                        Set.of(new EndpointSource.FlightDeparture(flightId), new EndpointSource.FlightArrival(flightId)),
                        clock.instant()),
                TransfersLeftBehind.Thing.FLIGHT));
        model.addAttribute("reason", "");
        model.addAttribute("wayBack", LinkOrigin.wayBack(from, day, TO_THE_LIST));
        return "cancel-flight";
    }

    @PostMapping("/booked-flights/{flightId}/cancel")
    public String cancelFlight(@PathVariable("flightId") String flightIdString,
                               @RequestParam(value = "reason", required = false) String reason,
                               @RequestParam(value = "from", required = false) String from,
                               @RequestParam(value = "day", required = false) String day) {
        Optional<FlightDetailsView> maybe = lookup(flightIdString);
        if (maybe.isEmpty()) {
            return "redirect:/booked-flights";
        }

        try {
            // The nondeterministic inputs, the commandId and the time, are captured here at the
            // boundary.
            cancelFlight.cancelFlight(UUID.randomUUID(),
                    new CancelFlightRequest(maybe.get().flightId().id(), reason),
                    Instant.now(clock));
        } catch (FlightNotFound e) {
            // Already cancelled in another tab: nothing left to cancel.
            return "redirect:/booked-flights";
        } catch (ReadOnlyModeException e) {
            log.warn("Attempted to cancel flight while in read-only mode", e);
            return "redirect:/read-only";
        }

        return "redirect:" + LinkOrigin.wayBack(from, day, TO_THE_LIST).href();
    }

    private Optional<FlightDetailsView> lookup(String flightIdString) {
        try {
            return detailsProjector.findById(FlightId.of(UUID.fromString(flightIdString)));
        } catch (IllegalArgumentException malformedUuid) {
            return Optional.empty();
        }
    }
}
