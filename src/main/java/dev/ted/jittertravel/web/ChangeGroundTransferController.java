package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.ChangeGroundTransfer;
import dev.ted.jittertravel.application.GroundTransferDetailsView;
import dev.ted.jittertravel.application.GroundTransferDetailsViewProjector;
import dev.ted.jittertravel.application.GroundTransferEndpointChoices;
import dev.ted.jittertravel.application.GroundTransferEndpointOptions;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint;
import dev.ted.jittertravel.application.SameTransferEndpoints;
import dev.ted.jittertravel.application.ScheduleGapProjector;
import dev.ted.jittertravel.application.UnknownTransferEndpoint;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.GroundTransferNotFound;
import dev.ted.jittertravel.domain.InvalidGroundTransferDate;
import dev.ted.jittertravel.domain.InvalidGroundTransferTimeRange;
import dev.ted.jittertravel.domain.TransferDoesNotFitItsEnds;
import dev.ted.jittertravel.domain.ZoneResolutionException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Change Ground Transfer, at {@code /ground-transfers/{id}/change} (plan M5 and D2g; mockup
 * {@code docs/mockups/ChangeGroundTransfer.html}). The plan form with the ride filled in, reached
 * from the pencil on the ride's card and from <strong>Change transfer</strong> on an outdated ride.
 * OWNER-only in {@code SecurityConfig}.
 * <p>
 * The lines under the ends come from the same report Schedule Problems shows, as of now, so the form
 * says exactly what the card that sent Ted here said. A refused save is reported under the input that
 * fixes it, by the plan form's own mapping ({@link GroundTransferFormErrors}).
 */
@Controller
public class ChangeGroundTransferController {

    private static final String VIEW = "change-ground-transfer";

    private final ChangeGroundTransfer changeGroundTransfer;
    private final GroundTransferEndpointOptions endpointOptions;
    private final GroundTransferDetailsViewProjector details;
    private final ScheduleGapProjector scheduleGapProjector;
    private final Clock clock;

    public ChangeGroundTransferController(ChangeGroundTransfer changeGroundTransfer,
                                          GroundTransferEndpointOptions endpointOptions,
                                          GroundTransferDetailsViewProjector details,
                                          ScheduleGapProjector scheduleGapProjector,
                                          Clock clock) {
        this.changeGroundTransfer = changeGroundTransfer;
        this.endpointOptions = endpointOptions;
        this.details = details;
        this.scheduleGapProjector = scheduleGapProjector;
        this.clock = clock;
    }

    /** The plan form's lists, on the GET and on a re-rendered POST alike. */
    @ModelAttribute("endpointChoices")
    public GroundTransferEndpointChoices endpointChoices() {
        return endpointOptions.choicesAt(Instant.now(clock));
    }

    @GetMapping("/ground-transfers/{groundTransferId}/change")
    public String changeGroundTransferForm(@PathVariable("groundTransferId") String groundTransferId,
                                           Model model) {
        Optional<GroundTransferDetailsView> ride = lookup(groundTransferId);
        if (ride.isEmpty()) {
            // A stale link for a ride that is gone: the itinerary cannot show a flash, as on Cancel.
            return "redirect:/itinerary";
        }
        ChangeGroundTransferForm form = ChangeGroundTransferForm.of(ride.get(), outdatedEndsOf(ride.get()));
        model.addAttribute("changeGroundTransfer", form.request());
        addTheLines(model, form, groundTransferId);
        return VIEW;
    }

    @PostMapping("/ground-transfers/{groundTransferId}/change")
    public String changeGroundTransferSubmit(@PathVariable("groundTransferId") String groundTransferId,
                                             @ModelAttribute("changeGroundTransfer") ChangeGroundTransferRequest request,
                                             BindingResult bindingResult,
                                             @RequestParam(value = "from", required = false) String from,
                                             @RequestParam(value = "day", required = false) String day,
                                             Model model) {
        if (!bindingResult.hasErrors()) {
            try {
                // The command id, the one nondeterministic input, is captured here at the boundary.
                // Which ride is changed comes from the path, never from the form.
                changeGroundTransfer.changeGroundTransfer(UUID.randomUUID(), groundTransferId, request);
            } catch (SameTransferEndpoints | InvalidGroundTransferTimeRange | InvalidGroundTransferDate
                     | TransferDoesNotFitItsEnds | UnknownTransferEndpoint | ZoneResolutionException e) {
                GroundTransferFormErrors.reject(e, bindingResult);
            } catch (GroundTransferNotFound e) {
                // Cancelled in another tab between GET and POST: said on the form, never by a redirect.
                bindingResult.reject("notFound", "This transfer was canceled, so there is nothing to change.");
            }
        }
        if (bindingResult.hasErrors()) {
            // What was submitted comes back with its errors. No fresh id is needed, unlike the plan
            // form: the ride's id is the path's, and every POST mints its own command id.
            model.addAttribute("changeGroundTransfer", request);
            model.addAttribute(BindingResult.MODEL_KEY_PREFIX + "changeGroundTransfer", bindingResult);
            lookup(groundTransferId)
                    .map(ride -> ChangeGroundTransferForm.of(ride, outdatedEndsOf(ride)))
                    .ifPresent(form -> addTheLines(model, form, groundTransferId));
            return VIEW;
        }
        return "redirect:" + LinkOrigin.returnTo(from, day, "/calendar");
    }

    private void addTheLines(Model model, ChangeGroundTransferForm form, String groundTransferId) {
        model.addAttribute("originLine", form.originLine());
        model.addAttribute("destinationLine", form.destinationLine());
        model.addAttribute("groundTransferId", groundTransferId);
    }

    /** The report as of now, captured here at the boundary: the same cut Schedule Problems applies. */
    private List<OutdatedTransferEndpoint> outdatedEndsOf(GroundTransferDetailsView ride) {
        return scheduleGapProjector.problems(clock.instant()).stream()
                .filter(OutdatedTransferEndpoint.class::isInstance)
                .map(OutdatedTransferEndpoint.class::cast)
                .filter(outdated -> outdated.groundTransferId().equals(ride.groundTransferId()))
                .toList();
    }

    private Optional<GroundTransferDetailsView> lookup(String groundTransferId) {
        try {
            return details.findById(GroundTransferId.of(UUID.fromString(groundTransferId)));
        } catch (IllegalArgumentException notAnId) {
            return Optional.empty();
        }
    }
}
