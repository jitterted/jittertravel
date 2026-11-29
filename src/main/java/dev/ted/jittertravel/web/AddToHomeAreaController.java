package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.AddToHomeArea;
import dev.ted.jittertravel.application.ReadOnlyModeException;
import dev.ted.jittertravel.application.ScheduleGapProjector;
import dev.ted.jittertravel.domain.Place;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The page a "Home area" fix opens, and the button on it (docs/HomeAreaPlan.md D2, mockup C2).
 * <p>
 * A <em>recording</em> surface: Ted already knows the place is within a drive of home. So it
 * carries identification (the place, and the problem banner) and consequences (what the tap
 * clears), and nothing else. Not red and no typed word: adding a place destroys nothing, and
 * {@code /home-area} (slice 3) takes it back out.
 * <p>
 * OWNER-only: the place and the cleared problems say roughly where Ted lives (D5).
 */
@Controller
public class AddToHomeAreaController {

    private static final Logger log = LoggerFactory.getLogger(AddToHomeAreaController.class);

    private final AddToHomeArea addToHomeArea;
    private final ScheduleGapProjector scheduleGapProjector;
    private final Clock clock;

    public AddToHomeAreaController(AddToHomeArea addToHomeArea,
                                   ScheduleGapProjector scheduleGapProjector,
                                   Clock clock) {
        this.addToHomeArea = addToHomeArea;
        this.scheduleGapProjector = scheduleGapProjector;
        this.clock = clock;
    }

    @GetMapping("/home-area/add")
    public String addForm(@RequestParam(value = "place", required = false) String place, Model model) {
        String normalized = new Place(place).value();
        if (normalized.isEmpty()) {
            // A hand-edited link with no place: there is nothing to confirm.
            return "redirect:/schedule-problems";
        }
        populate(model, normalized);
        return "home-area-add";
    }

    @PostMapping("/home-area/add")
    public String add(@RequestParam(value = "place", required = false) String place,
                      @RequestParam(value = "from", required = false) String from,
                      @RequestParam(value = "day", required = false) String day,
                      Model model) {
        String normalized = new Place(place).value();
        try {
            // The commandId and the time are captured here at the boundary.
            addToHomeArea.add(UUID.randomUUID(), normalized, Instant.now(clock));
        } catch (ReadOnlyModeException e) {
            log.warn("Attempted to add a place to the home area while in read-only mode", e);
            return "redirect:/read-only";
        } catch (IllegalArgumentException blankPlace) {
            // Only a crafted POST sends no place. Say so on the page, never by redirecting to the
            // report, which has nowhere to show a message.
            populate(model, normalized);
            model.addAttribute("error", "No place to add. Reopen it from Schedule Problems.");
            return "home-area-add";
        } catch (RuntimeException e) {
            // The append failed or the database went away: land on the page, not a blank 500.
            log.error("Failed to add a place to the home area", e);
            populate(model, normalized);
            model.addAttribute("error", "Could not add " + normalized + ": " + e.getMessage());
            return "home-area-add";
        }
        return "redirect:" + LinkOrigin.returnTo(from, day, "/schedule-problems");
    }

    private void populate(Model model, String place) {
        List<String> clears = scheduleGapProjector.clearedByAddingToHomeArea(place, Instant.now(clock)).stream()
                .map(ClearedProblem::from)
                .map(ClearedProblem::line)
                .toList();
        model.addAttribute("place", place);
        model.addAttribute("clears", clears);
    }
}
