package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.ItineraryDay;
import dev.ted.jittertravel.application.ItineraryProjector;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint;
import dev.ted.jittertravel.application.ScheduleGapProjector;
import dev.ted.jittertravel.application.ViewerTodayZone;
import dev.ted.jittertravel.application.ViewerZonePolicy;
import dev.ted.jittertravel.application.ZoneDisplay;
import dev.ted.jittertravel.domain.GroundTransferId;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.util.WebUtils;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Controller
public class ItineraryController {

    private final ItineraryProjector itineraryProjector;
    private final ScheduleGapProjector scheduleGapProjector;
    private final Clock clock;
    private final ViewerZonePolicy viewerZonePolicy;
    private final ViewerTodayZone viewerTodayZone;

    public ItineraryController(ItineraryProjector itineraryProjector,
                               ScheduleGapProjector scheduleGapProjector,
                               Clock clock,
                               ViewerZonePolicy viewerZonePolicy, ViewerTodayZone viewerTodayZone) {
        this.itineraryProjector = itineraryProjector;
        this.scheduleGapProjector = scheduleGapProjector;
        this.clock = clock;
        this.viewerZonePolicy = viewerZonePolicy;
        this.viewerTodayZone = viewerTodayZone;
    }

    @GetMapping("/itinerary")
    public ResponseEntity<String> itinerary(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) String tz,
            HttpServletRequest request,
            Model model) {
        // now is captured here at the boundary.
        Instant now = clock.instant();
        LocalDate today = LocalDate.ofInstant(now, todayZone(request));
        boolean isOwner = request.isUserInRole("OWNER");
        ZoneDisplay zoneDisplay = viewerZonePolicy.forViewer(isOwner, request.isUserInRole("FAMILY"), tz);
        if (date == null) {
            date = today;
        }
        // The same ends Schedule Problems lists, so a ride that has already happened has no strip
        // here either: it can no longer be fixed.
        List<OutdatedTransferEndpoint> outdatedEnds = scheduleGapProjector.problems(now).stream()
                .filter(OutdatedTransferEndpoint.class::isInstance)
                .map(OutdatedTransferEndpoint.class::cast)
                .toList();
        List<ItineraryDay> days = List.of(
                dayFor(date),
                dayFor(date.plusDays(1)),
                dayFor(date.plusDays(2))
        );
        // Past the three days on screen: an entry inside them is already visible.
        Optional<LocalDate> nextEntryDate = itineraryProjector.firstEntryDateOnOrAfter(date.plusDays(3));
        // Composed here, a layer above the two read models (R12); the renderer puts each end on
        // its own ride's card, so an end whose ride is not on these days is simply never drawn.
        String html = ItineraryRenderer.render(days, date.minusDays(1), date.plusDays(1), today,
                nextEntryDate, isOwner, zoneDisplay, outdatedEnds, keptRide(model));
        return ResponseEntity.ok()
                .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                .body(html);
    }

    private ItineraryDay dayFor(LocalDate date) {
        return new ItineraryDay(date,
                itineraryProjector.entriesForDate(date),
                itineraryProjector.ongoingStayOn(date),
                scheduleGapProjector.missingHotelOn(date),
                scheduleGapProjector.atHomeOn(date));
    }

    /**
     * The flash a Still fine leaves (M7) when it was tapped from this page: present on the one
     * request after the POST, then gone. Both halves or nothing, since the line belongs on a card.
     */
    private static Optional<ItineraryRenderer.KeptRide> keptRide(Model model) {
        Object sentence = model.getAttribute(AcceptTransferEndpointMoveController.KEPT);
        Object ride = model.getAttribute(AcceptTransferEndpointMoveController.KEPT_RIDE);
        if (sentence == null || ride == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(new ItineraryRenderer.KeptRide(
                    GroundTransferId.of(UUID.fromString(ride.toString())), sentence.toString()));
        } catch (IllegalArgumentException notARide) {
            return Optional.empty();
        }
    }

    private ZoneId todayZone(HttpServletRequest request) {
        Cookie zoneCookie = WebUtils.getCookie(request, ViewerTodayZone.COOKIE_NAME);
        return viewerTodayZone.resolve(zoneCookie == null ? null : zoneCookie.getValue());
    }
}
