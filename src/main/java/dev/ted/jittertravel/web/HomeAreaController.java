package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.ReadOnlyModeException;
import dev.ted.jittertravel.application.RemoveFromHomeArea;
import dev.ted.jittertravel.application.ScheduleGapProjector;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * {@code /home-area}: the places that need no hotel and no travel from home, and the way back from
 * a "Home area" tap (docs/HomeAreaPlan.md D4, mockup D1).
 * <p>
 * Added places each get a Remove button that posts at once. It is not red and has no typed word:
 * removing records {@code PlaceRemovedFromHomeArea}, destroys nothing, and the next problem's
 * "Home area" fix puts the place back. The configured cities are listed but cannot be removed
 * here, because they come from {@code jittertravel.home-cities}.
 * <p>
 * OWNER-only: the list says roughly where Ted lives (D5).
 */
@Controller
public class HomeAreaController {

    private static final Logger log = LoggerFactory.getLogger(HomeAreaController.class);

    private final ScheduleGapProjector scheduleGapProjector;
    private final RemoveFromHomeArea removeFromHomeArea;
    private final Clock clock;

    public HomeAreaController(ScheduleGapProjector scheduleGapProjector,
                              RemoveFromHomeArea removeFromHomeArea,
                              Clock clock) {
        this.scheduleGapProjector = scheduleGapProjector;
        this.removeFromHomeArea = removeFromHomeArea;
        this.clock = clock;
    }

    @GetMapping("/home-area")
    public String homeArea(Model model) {
        populate(model);
        return "home-area";
    }

    @PostMapping("/home-area/remove")
    public String remove(@RequestParam(value = "place", required = false) String place, Model model) {
        try {
            // The commandId and the time are captured here at the boundary.
            removeFromHomeArea.remove(UUID.randomUUID(), place, Instant.now(clock));
        } catch (ReadOnlyModeException e) {
            log.warn("Attempted to remove a place from the home area while in read-only mode", e);
            return "redirect:/read-only";
        } catch (IllegalArgumentException blankPlace) {
            // Only a crafted POST sends no place; say so on the page, writing nothing.
            populate(model);
            model.addAttribute("error", "No place to remove.");
            return "home-area";
        } catch (RuntimeException e) {
            log.error("Failed to remove a place from the home area", e);
            populate(model);
            model.addAttribute("error", "Could not remove " + place + ": " + e.getMessage());
            return "home-area";
        }
        return "redirect:/home-area";
    }

    private void populate(Model model) {
        model.addAttribute("added", scheduleGapProjector.addedHomePlaces());
        model.addAttribute("configured", scheduleGapProjector.configuredHomeCities());
    }
}
