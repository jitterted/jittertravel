package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.HotelEmailsProjector;
import dev.ted.jittertravel.application.OneOffTasks;
import dev.ted.jittertravel.application.ScheduleGapProjector;
import dev.ted.jittertravel.infrastructure.EventStore;
import dev.ted.jittertravel.infrastructure.PostgresPersister;
import jakarta.annotation.Nullable;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.info.BuildProperties;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

@Controller
class GeneralController {

    private static final DateTimeFormatter BUILD_TIME_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.of("America/New_York"));

    private final PostgresPersister persister;
    private final ScheduleGapProjector scheduleGapProjector;
    private final OneOffTasks oneOffTasks;
    private final HotelEmailsProjector hotelEmailsProjector;
    private final EventStore eventStore;
    private final Clock clock;
    @Nullable
    private final BuildProperties buildProperties;

    GeneralController(PostgresPersister persister,
                      ScheduleGapProjector scheduleGapProjector,
                      OneOffTasks oneOffTasks,
                      HotelEmailsProjector hotelEmailsProjector,
                      EventStore eventStore,
                      Clock clock,
                      @Nullable BuildProperties buildProperties) {
        this.persister = persister;
        this.scheduleGapProjector = scheduleGapProjector;
        this.oneOffTasks = oneOffTasks;
        this.hotelEmailsProjector = hotelEmailsProjector;
        this.eventStore = eventStore;
        this.clock = clock;
        this.buildProperties = buildProperties;
    }

    @GetMapping("/")
    public String home(Model model, HttpServletRequest request) {
        // Nav visibility mirrors the route rules in SecurityConfig: roles come from the
        // authenticated user (locally you log in via the secured chain, just like production).
        boolean isOwner = request.isUserInRole("OWNER");
        boolean isFamily = request.isUserInRole("FAMILY");

        boolean showItineraryNav = isOwner || isFamily;
        // Calendar is always visible (anonymous viewers are served PublicCalendarProjector's
        // entries, which never held a private value).

        // Read-only mode means a boot replay or a save failed and writes are now disabled: the
        // page can be silently stale/empty, so surface it to every viewer as a top-of-page banner.
        // Sign out renders only for someone who is signed in. Anonymous viewers get nothing at
        // all rather than a disabled control: the affordances rule greys an action a viewer could
        // trigger later, and hides one they could never trigger. Derived from getRemoteUser()
        // rather than the two role flags so a future role is signed out too, not stranded.
        model.addAttribute("signedIn", request.getRemoteUser() != null);
        model.addAttribute("readOnly", eventStore.isReadOnly());
        model.addAttribute("showDataEntryNav", isOwner);
        model.addAttribute("showBookingsNav", isOwner);
        model.addAttribute("showItineraryNav", showItineraryNav);
        // OWNER-only, like the card that reads it (the /schedule-problems report is OWNER-gated).
        // Count only the still-actionable problems (past ones dropped); now captured at the boundary.
        if (isOwner) {
            model.addAttribute("scheduleProblemCount",
                    scheduleGapProjector.problems(Instant.now(clock)).size());
            // Forwarded hotel emails not yet linked or dismissed; OWNER-only like their pages.
            model.addAttribute("hotelEmailsWaiting", hotelEmailsProjector.waitingCount());
        }
        // Post-deploy chores: OWNER-only, because the banner names migrations and pending data
        // work. The attribute stays absent for everyone else, so the banner cannot render for them
        // even if the template's condition is later loosened.
        if (isOwner) {
            model.addAttribute("outstandingTaskCount", oneOffTasks.outstanding().size());
        }
        // Pending commands are admin internals too — the banner names a count and links into
        // /admin/pending-commands — so it is OWNER-only for the same reason as the task banner.
        if (isOwner) {
            model.addAttribute("pendingCount", persister.countPendingCommands());
        }
        model.addAttribute("buildTime", BUILD_TIME_FORMATTER.format(buildProperties.getTime()));
        return "index";
    }

    @GetMapping("/read-only")
    public String readOnly() {
        return "read-only";
    }

}
