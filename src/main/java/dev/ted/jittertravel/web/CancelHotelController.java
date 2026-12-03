package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.CancelHotel;
import dev.ted.jittertravel.application.HotelDetailsView;
import dev.ted.jittertravel.application.HotelDetailsViewProjector;
import dev.ted.jittertravel.application.HotelEmailView;
import dev.ted.jittertravel.application.HotelEmails;
import dev.ted.jittertravel.application.HotelEmailsProjector;
import dev.ted.jittertravel.application.ReadOnlyModeException;
import dev.ted.jittertravel.application.StayChoice;
import dev.ted.jittertravel.application.TransfersByEndpointProjector;
import dev.ted.jittertravel.application.ViewerTodayZone;
import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.BookingEmailNotWaiting;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.HotelBookingNotFound;
import dev.ted.jittertravel.domain.NotThisCancellationsStay;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.util.WebUtils;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

import java.time.Clock;
import java.time.ZoneId;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Cancels a booked hotel stay on its own dedicated page: GET renders the confirmation, POST
 * performs it. It is deliberately separate from the edit page — a dedicated page makes the action
 * discoverable (reached by a "Cancel" link on {@code /booked-hotels}, the bin on {@code /calendar}
 * and {@code /itinerary}, and a duplicate-hotel fix link) and gives the confirmation somewhere to
 * explain what cancelling does.
 * <p>
 * Both ways out — "Keep it" and a successful cancel — go where the link was clicked, through one
 * {@link WayBack} ({@link LinkOrigin}); with no origin, to the list.
 * <p>
 * <strong>Reached from a cancellation email</strong> ({@code ?email=}, D8 in
 * {@code docs/BookingEmailReconciliationPlan.md}, mockup {@code docs/mockups/CancelHotelFromEmail.html}
 * option A): the email's card sits above the stay, the reason is filled in, and the one submit
 * cancels the stay and then matches the email with it. Cancel first, so a refused match leaves the
 * stay cancelled and the email waiting, where its row then offers Match with this cancelled stay.
 * Both ways out go back to Hotel Emails, or to the origin when the link named one: the "cancelled by
 * email" problem on {@code /schedule-problems} links here too. A refused match always lands on Hotel
 * Emails, the one page that can say so. An {@code email} that is not a waiting cancellation naming this
 * stay is ignored, and the page is the ordinary one.
 * <p>
 * Its own controller rather than a branch of {@link ChangeHotelController}: one slice per
 * controller, and cancelling has nothing to do with the edit form's binding and validation.
 */
@Controller
public class CancelHotelController {

    private final CancelHotel cancelHotel;
    private final HotelDetailsViewProjector detailsProjector;
    private final TransfersByEndpointProjector transfersByEndpoint;
    private final HotelEmailsProjector hotelEmailsProjector;
    private final HotelEmails hotelEmails;
    private final ViewerTodayZone viewerTodayZone;
    private final Clock clock;

    public CancelHotelController(CancelHotel cancelHotel,
                                 HotelDetailsViewProjector detailsProjector,
                                 TransfersByEndpointProjector transfersByEndpoint,
                                 HotelEmailsProjector hotelEmailsProjector,
                                 HotelEmails hotelEmails,
                                 ViewerTodayZone viewerTodayZone,
                                 Clock clock) {
        this.cancelHotel = cancelHotel;
        this.detailsProjector = detailsProjector;
        this.transfersByEndpoint = transfersByEndpoint;
        this.hotelEmailsProjector = hotelEmailsProjector;
        this.hotelEmails = hotelEmails;
        this.viewerTodayZone = viewerTodayZone;
        this.clock = clock;
    }

    /** With no origin — reached from {@code /booked-hotels} or a typed URL — both ways out lead there. */
    private static final WayBack TO_THE_LIST = new WayBack("/booked-hotels", "the list");
    /** Reached from a cancellation email's row: both ways out lead back to it. */
    private static final WayBack TO_HOTEL_EMAILS = new WayBack(HotelEmailsController.PAGE, "Hotel Emails");

    @GetMapping("/booked-hotels/{hotelBookingId}/cancel")
    public String cancelHotelForm(@PathVariable("hotelBookingId") String hotelBookingIdString,
                                  @RequestParam(value = "from", required = false) String from,
                                  @RequestParam(value = "day", required = false) String day,
                                  @RequestParam(value = "email", required = false) String email,
                                  HttpServletRequest request,
                                  Model model) {
        Optional<HotelDetailsView> maybe = lookup(hotelBookingIdString);
        if (maybe.isEmpty()) {
            // Stale cancel link for a booking that's already gone: the view-only list can't render a
            // flash, so navigate there silently rather than attach a message that gets dropped.
            return "redirect:/booked-hotels";
        }
        model.addAttribute("booking", maybe.get());
        // What the cancel leaves behind (M2): the rides planned to or from this hotel.
        model.addAttribute("transfersLeftBehind", TransfersLeftBehind.of(
                transfersByEndpoint.transfersReferencing(
                        Set.of(new EndpointSource.Hotel(maybe.get().hotelBookingId())), clock.instant()),
                TransfersLeftBehind.Thing.HOTEL));
        Optional<HotelEmailView> cancellation = cancellationNaming(email, maybe.get().hotelBookingId());
        if (cancellation.isPresent()) {
            HotelEmailCard card = HotelEmailCard.of(cancellation.get(), viewerZone(request));
            model.addAttribute("emailCard", card);
            model.addAttribute("reason", "Cancelled by email from " + card.senderLabel());
            // From the email's row, or from its problem on /schedule-problems, which names itself.
            model.addAttribute("wayBack", LinkOrigin.wayBack(from, day, TO_HOTEL_EMAILS));
        } else {
            model.addAttribute("reason", "");
            model.addAttribute("wayBack", LinkOrigin.wayBack(from, day, TO_THE_LIST));
        }
        return "cancel-hotel";
    }

    @PostMapping("/booked-hotels/{hotelBookingId}/cancel")
    public String cancelHotel(@PathVariable("hotelBookingId") String hotelBookingIdString,
                              @RequestParam(value = "reason", required = false) String reason,
                              @RequestParam(value = "from", required = false) String from,
                              @RequestParam(value = "day", required = false) String day,
                              @RequestParam(value = "email", required = false) String email,
                              RedirectAttributes redirectAttributes) {
        UUID hotelBookingId;
        try {
            hotelBookingId = UUID.fromString(hotelBookingIdString);
        } catch (IllegalArgumentException malformedUuid) {
            // Malformed id in the path: nothing to cancel, and the view-only list can't render a
            // flash, so navigate there silently.
            return "redirect:/booked-hotels";
        }
        Optional<HotelEmailView> cancellation = cancellationNaming(email, HotelBookingId.of(hotelBookingId));

        try {
            // The commandId, the one nondeterministic input, is captured here at the boundary.
            cancelHotel.cancelHotel(UUID.randomUUID(),
                    new CancelHotelRequest(hotelBookingId, reason));
        } catch (HotelBookingNotFound e) {
            if (cancellation.isPresent()) {
                redirectAttributes.addFlashAttribute(HotelEmailsController.DONE,
                        "That stay was already cancelled. Nothing was changed.");
                return "redirect:" + HotelEmailsController.PAGE;
            }
            // The booking is already gone (e.g. cancelled in another tab); there is nothing left to
            // cancel, and the view-only list can't render a flash, so fall back to it silently.
            return "redirect:/booked-hotels";
        }

        if (cancellation.isPresent()) {
            return matchAfterCancelling(cancellation.get(), HotelBookingId.of(hotelBookingId),
                    LinkOrigin.wayBack(from, day, TO_HOTEL_EMAILS).href(), redirectAttributes);
        }
        // Only the success path goes back where the link was clicked: a stale link or an
        // already-cancelled miss has fixed nothing, so it still goes to the list.
        return "redirect:" + LinkOrigin.wayBack(from, day, TO_THE_LIST).href();
    }

    /**
     * The stay is cancelled by now, so a refusal here costs only the match: the email stays waiting
     * and its row offers Match with this cancelled stay. A success goes back where the link was
     * clicked, Hotel Emails or Schedule Problems; a refusal always goes to Hotel Emails, which says
     * so and is where the email is left to deal with.
     */
    private String matchAfterCancelling(HotelEmailView cancellation, HotelBookingId stay, String successHref,
                                        RedirectAttributes redirectAttributes) {
        String sender = HotelEmailCard.of(cancellation, ZoneId.of("UTC")).senderLabel();
        String stayName = hotelEmailsProjector.find(cancellation.bookingEmailId())
                .flatMap(email -> hotelEmailsProjector.cancellationOffer(email.bookingEmailId()))
                .flatMap(offer -> offer.stays().stream().filter(choice -> choice.hotelBookingId().equals(stay)).findFirst())
                .map(StayChoice::hotelName)
                .orElse("the stay");
        try {
            hotelEmails.matchCancellation(UUID.randomUUID(), cancellation.bookingEmailId(), stay, clock.instant());
            redirectAttributes.addFlashAttribute(HotelEmailsController.DONE,
                    "Cancelled " + stayName + " and matched the " + sender + " email with it.");
            return "redirect:" + successHref;
        } catch (BookingEmailNotWaiting | NotThisCancellationsStay | ReadOnlyModeException notMatched) {
            redirectAttributes.addFlashAttribute(HotelEmailsController.DONE,
                    "Cancelled " + stayName + ". The " + sender + " email was not matched with it: "
                    + notMatched.getMessage());
        }
        return "redirect:" + HotelEmailsController.PAGE;
    }

    /** The email, when it is a waiting cancellation that names this stay; otherwise nothing. */
    private Optional<HotelEmailView> cancellationNaming(String email, HotelBookingId stay) {
        if (email == null || email.isBlank()) {
            return Optional.empty();
        }
        try {
            BookingEmailId bookingEmailId = BookingEmailId.of(UUID.fromString(email));
            return hotelEmailsProjector.find(bookingEmailId)
                    .filter(HotelEmailView::waiting)
                    .filter(view -> hotelEmailsProjector.cancellationOffer(bookingEmailId)
                            .map(offer -> offer.stays().stream()
                                    .anyMatch(choice -> choice.hotelBookingId().equals(stay)))
                            .orElse(false));
        } catch (IllegalArgumentException malformedUuid) {
            return Optional.empty();
        }
    }

    private ZoneId viewerZone(HttpServletRequest request) {
        Cookie zoneCookie = WebUtils.getCookie(request, ViewerTodayZone.COOKIE_NAME);
        return viewerTodayZone.resolve(zoneCookie == null ? null : zoneCookie.getValue());
    }

    private Optional<HotelDetailsView> lookup(String hotelBookingIdString) {
        try {
            return detailsProjector.findById(HotelBookingId.of(UUID.fromString(hotelBookingIdString)));
        } catch (IllegalArgumentException malformedUuid) {
            return Optional.empty();
        }
    }

}
