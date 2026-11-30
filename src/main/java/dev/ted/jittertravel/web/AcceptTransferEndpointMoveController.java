package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.AcceptTransferEndpointMove;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointTimeMoved;
import dev.ted.jittertravel.application.ScheduleGapProjector;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.NoEndpointMoveToAccept;
import dev.ted.jittertravel.domain.TransferSide;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * "Still fine" ({@code docs/GroundTransferEndpointReferencesPlan.md}, D2d): GET shows the ride and the
 * move being accepted, POST records it.
 * <p>
 * <strong>Two taps, not one</strong> (Ted, 2026-11-28). M7 drew a one-tap button on the Schedule
 * Problems card, but that page is j2html and POST forms live in Thymeleaf, so renderers never handle
 * the CSRF token. The card links here like Change transfer and Cancel transfer do, and this page
 * holds the button.
 * <p>
 * The page is offered only for an end the schedule reports as moved more than two hours on the same
 * day; anything else (a stale tab, an edited URL, an end that has since moved again) goes back where
 * the link was clicked, having done nothing. The POST's refusal is the command's, so it holds even
 * for a request this controller would not have offered.
 */
@Controller
public class AcceptTransferEndpointMoveController {

    static final String VIEW = "still-fine";

    /** The flash attribute the schedule problems page and the itinerary show as their green line. */
    static final String KEPT = "kept";

    /**
     * Which ride was kept, flashed beside {@link #KEPT}: the itinerary draws the line on that ride's
     * card, where its strip was (mockup M7, 4a). The report ignores it, because there the card is gone.
     */
    static final String KEPT_RIDE = "keptRide";

    private static final WayBack TO_THE_REPORT = new WayBack("/schedule-problems", "schedule problems");

    private final AcceptTransferEndpointMove acceptTransferEndpointMove;
    private final ScheduleGapProjector scheduleGapProjector;

    public AcceptTransferEndpointMoveController(AcceptTransferEndpointMove acceptTransferEndpointMove,
                                                ScheduleGapProjector scheduleGapProjector) {
        this.acceptTransferEndpointMove = acceptTransferEndpointMove;
        this.scheduleGapProjector = scheduleGapProjector;
    }

    @GetMapping("/ground-transfers/{groundTransferId}/still-fine")
    public String stillFineForm(@PathVariable("groundTransferId") String groundTransferId,
                                @RequestParam(value = "end", required = false) String end,
                                @RequestParam(value = "from", required = false) String from,
                                @RequestParam(value = "day", required = false) String day,
                                Model model) {
        WayBack wayBack = LinkOrigin.wayBack(from, day, TO_THE_REPORT);
        Optional<OutdatedTransferEndpoint> keepable = keepable(groundTransferId, end);
        if (keepable.isEmpty()) {
            return "redirect:" + wayBack.href();
        }
        OutdatedTransferEndpoint outdated = keepable.get();
        model.addAttribute("route", outdated.route());
        model.addAttribute("when", OutdatedEndpointSentence.rideWhen(outdated));
        model.addAttribute("sentence", OutdatedEndpointSentence.of(outdated));
        model.addAttribute("groundTransferId", groundTransferId);
        model.addAttribute("end", outdated.side().name().toLowerCase(Locale.ROOT));
        model.addAttribute("wayBack", wayBack);
        return VIEW;
    }

    @PostMapping("/ground-transfers/{groundTransferId}/still-fine")
    public String stillFine(@PathVariable("groundTransferId") String groundTransferId,
                            @RequestParam(value = "end", required = false) String end,
                            @RequestParam(value = "from", required = false) String from,
                            @RequestParam(value = "day", required = false) String day,
                            RedirectAttributes redirectAttributes) {
        WayBack wayBack = LinkOrigin.wayBack(from, day, TO_THE_REPORT);
        Optional<OutdatedTransferEndpoint> keepable = keepable(groundTransferId, end);
        if (keepable.isEmpty()) {
            return "redirect:" + wayBack.href();
        }
        OutdatedTransferEndpoint outdated = keepable.get();
        // Said before it is kept: once it is, the report no longer holds the end to describe.
        String kept = OutdatedEndpointSentence.kept(outdated);
        try {
            // The command id, the one nondeterministic input, is captured here at the boundary.
            acceptTransferEndpointMove.accept(UUID.randomUUID(), new AcceptTransferEndpointMoveRequest(
                    outdated.groundTransferId().id(), outdated.side()));
        } catch (NoEndpointMoveToAccept e) {
            // Moved again, or kept in another tab, between this check and the command's: nothing
            // was kept, so there is nothing to say.
            return "redirect:" + wayBack.href();
        }
        redirectAttributes.addFlashAttribute(KEPT, kept);
        redirectAttributes.addFlashAttribute(KEPT_RIDE, outdated.groundTransferId().id().toString());
        return "redirect:" + wayBack.href();
    }

    /** The reported end, when its move is one Still fine may keep; empty for anything else. */
    private Optional<OutdatedTransferEndpoint> keepable(String groundTransferId, String end) {
        Optional<TransferSide> side = sideOf(end);
        Optional<GroundTransferId> id = idOf(groundTransferId);
        if (side.isEmpty() || id.isEmpty()) {
            return Optional.empty();
        }
        return scheduleGapProjector.outdatedTransferEndpoint(id.get(), side.get())
                .filter(outdated -> outdated.reason() instanceof EndpointTimeMoved moved
                                    && moved.move().canBeKeptAsItIs());
    }

    private static Optional<TransferSide> sideOf(String end) {
        if (end == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(TransferSide.valueOf(end.toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException notAnEnd) {
            return Optional.empty();
        }
    }

    private static Optional<GroundTransferId> idOf(String groundTransferId) {
        try {
            return Optional.of(GroundTransferId.of(UUID.fromString(groundTransferId)));
        } catch (IllegalArgumentException notAnId) {
            return Optional.empty();
        }
    }
}
