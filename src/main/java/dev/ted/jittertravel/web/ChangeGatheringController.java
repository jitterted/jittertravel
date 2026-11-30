package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.ChangeGathering;
import dev.ted.jittertravel.application.GatheringDetailsView;
import dev.ted.jittertravel.application.GatheringDetailsViewProjector;
import dev.ted.jittertravel.application.TransfersByEndpointProjector;
import dev.ted.jittertravel.domain.CommonZone;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.GatheringDateNotInFuture;
import dev.ted.jittertravel.domain.GatheringId;
import dev.ted.jittertravel.domain.InvalidEnteredLocation;
import dev.ted.jittertravel.domain.GatheringNotFound;
import dev.ted.jittertravel.domain.InvalidGatheringTimeRange;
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
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Controller
public class ChangeGatheringController {

    private final ChangeGathering changeGathering;
    private final GatheringDetailsViewProjector detailsProjector;
    private final TransfersByEndpointProjector transfersByEndpoint;
    private final Clock clock;

    public ChangeGatheringController(ChangeGathering changeGathering,
                                     GatheringDetailsViewProjector detailsProjector,
                                     TransfersByEndpointProjector transfersByEndpoint,
                                     Clock clock) {
        this.changeGathering = changeGathering;
        this.detailsProjector = detailsProjector;
        this.transfersByEndpoint = transfersByEndpoint;
        this.clock = clock;
    }

    @ModelAttribute("commonZones")
    public CommonZone[] commonZones() {
        return CommonZone.values();
    }

    /**
     * The rides planned to or from this gathering, which a venue change would leave at the old
     * building (M6's M2 line). On every render of the form, a rejected submit included; null when
     * there are none, or the id is not one.
     */
    @ModelAttribute("transfersLeftBehind")
    public TransfersLeftBehind transfersLeftBehind(@PathVariable("gatheringId") String gatheringIdString) {
        GatheringId gatheringId;
        try {
            gatheringId = GatheringId.of(UUID.fromString(gatheringIdString));
        } catch (IllegalArgumentException malformedUuid) {
            return null;
        }
        return TransfersLeftBehind.of(
                transfersByEndpoint.transfersReferencing(
                        Set.of(new EndpointSource.Gathering(gatheringId)), clock.instant()),
                TransfersLeftBehind.Thing.VENUE);
    }

    @GetMapping("/planned-gatherings/{gatheringId}")
    public String changeGatheringForm(@PathVariable("gatheringId") String gatheringIdString,
                                      Model model) {
        Optional<GatheringDetailsView> maybe = lookup(gatheringIdString);
        if (maybe.isEmpty()) {
            // Stale edit link for a gathering that's already gone: the view-only list can't render a
            // flash, so navigate there silently rather than attach a message that gets dropped.
            return "redirect:/planned-gatherings";
        }

        model.addAttribute("changeGathering", toRequest(maybe.get()));
        return "change-gathering";
    }

    @PostMapping("/planned-gatherings/{gatheringId}")
    public String changeGatheringSubmit(@PathVariable("gatheringId") String gatheringIdString,
                                        @ModelAttribute("changeGathering") ChangeGatheringRequest command,
                                        BindingResult bindingResult,
                                        @RequestParam(value = "from", required = false) String from,
                                        @RequestParam(value = "day", required = false) String day) {
        // A date or time left blank, or one that would not parse, is null on the request.
        if (bindingResult.hasErrors()) {
            return "change-gathering";
        }

        try {
            // Nondeterministic inputs (commandId, now) are captured here at the boundary.
            // The gathering comes from the path, never from the form: the request has no id
            // component, so there is nothing on the page a crafted POST could re-target.
            changeGathering.changeGathering(UUID.randomUUID(), gatheringIdString, command,
                                               Instant.now(clock));
        } catch (GatheringNotFound e) {
            // The gathering vanished between GET and POST (e.g. removed in another tab). Report it on
            // the form itself — never by redirecting to the view-only list, which drops the flash.
            bindingResult.reject("notFound", e.getMessage());
        } catch (InvalidEnteredLocation e) {
            new VenueLocationErrors(bindingResult, "country", "region").reject(e);
        } catch (GatheringDateNotInFuture e) {
            bindingResult.rejectValue("date", "future", e.getMessage());
        } catch (InvalidGatheringTimeRange e) {
            bindingResult.rejectValue("endTime", "afterStartTime", e.getMessage());
        } catch (ZoneResolutionException e) {
            bindingResult.rejectValue("zone", "zoneUnresolved",
                    "Could not determine the time zone from the location — please choose one.");
        }

        if (bindingResult.hasErrors()) {
            return "change-gathering";
        }

        return "redirect:" + LinkOrigin.returnTo(from, day, "/planned-gatherings");
    }

    private Optional<GatheringDetailsView> lookup(String gatheringIdString) {
        try {
            return detailsProjector.findById(GatheringId.of(UUID.fromString(gatheringIdString)));
        } catch (IllegalArgumentException malformedUuid) {
            return Optional.empty();
        }
    }

    private static ChangeGatheringRequest toRequest(GatheringDetailsView view) {
        // Prefill from the venue-zone wall-clock, so re-opening the form shows the time that was
        // entered rather than one shifted into the server's zone. The zone picker is left on
        // "derive from location" (as the hotel edit form does); an explicit pick is only needed
        // again if the location still doesn't resolve.
        return new ChangeGatheringRequest(
                view.title(), view.venueName(),
                view.location().street(), view.location().city(), view.location().region(),
                view.location().postalCode(), view.location().country(),
                view.location().locationForMatching(), null,
                view.startsAt().localDateTime().toLocalDate(),
                view.startsAt().localDateTime().toLocalTime(),
                view.endsAt().localDateTime().toLocalTime(),
                view.speaking(), view.infoUrl());
    }
}
