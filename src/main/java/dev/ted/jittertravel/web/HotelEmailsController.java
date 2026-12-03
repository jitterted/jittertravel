package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.CancellationOffer;
import dev.ted.jittertravel.application.HotelEmailView;
import dev.ted.jittertravel.application.HotelEmails;
import dev.ted.jittertravel.application.RecentDeliveries;
import dev.ted.jittertravel.application.HotelEmailsProjector;
import dev.ted.jittertravel.application.ReadOnlyModeException;
import dev.ted.jittertravel.application.StayChoice;
import dev.ted.jittertravel.application.ViewerTodayZone;
import dev.ted.jittertravel.domain.BookingEmailAlreadyRead;
import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.BookingEmailNotWaiting;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.HotelBookingNotFound;
import dev.ted.jittertravel.domain.NotThisCancellationsStay;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.util.WebUtils;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The OWNER pages for forwarded hotel emails ({@code docs/BookingEmailReconciliationPlan.md}
 * slice 1, mockup {@code docs/mockups/BookingEmailList.html}): the list, the page that links an
 * email to a stay, the page that dismisses one, and the prompt for writing a handler. Record new is
 * {@code /book-hotel?email=…}, in {@link BookHotelController}.
 * <p>
 * I/O only: what an email is and whether it may be linked is decided in {@link HotelEmails}. A
 * refused action re-renders its own page with the reason, never redirects to one that cannot show
 * it. An email that is not waiting any more (linked in another tab, a back button) sends a GET to
 * the All list, where its outcome is shown.
 */
@Controller
public class HotelEmailsController {

    public static final String PAGE = "/hotel-emails";
    public static final String FORWARD_TO = "hotel@inbound.jittertravel.com";
    /** The flash attribute holding the green line the list shows after an action. */
    static final String DONE = "hotelEmailDone";

    private static final MediaType HTML = new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8);
    /** One or more {@code Fwd:} / {@code Fw:} at the start, as forwarding stacks them, any case. */
    private static final Pattern FORWARD_PREFIX = Pattern.compile("^\\s*(?:fwd?\\s*:\\s*)+", Pattern.CASE_INSENSITIVE);
    private static final DateTimeFormatter ARRIVAL =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

    private final HotelEmailsProjector projector;
    private final HotelEmails hotelEmails;
    private final RecentDeliveries recentDeliveries;
    private final ViewerTodayZone viewerTodayZone;
    private final Clock clock;

    public HotelEmailsController(HotelEmailsProjector projector, HotelEmails hotelEmails,
                                 RecentDeliveries recentDeliveries,
                                 ViewerTodayZone viewerTodayZone, Clock clock) {
        this.projector = projector;
        this.hotelEmails = hotelEmails;
        this.recentDeliveries = recentDeliveries;
        this.viewerTodayZone = viewerTodayZone;
        this.clock = clock;
    }

    /** A stay on the link page, in {@link HotelEmailCard}'s words. */
    public record StayRow(String hotelBookingId, String hotelName, String place, String dates) {
        static StayRow of(StayChoice stay) {
            String place = stay.country().isBlank() ? stay.city() : stay.city() + ", " + stay.country();
            return new StayRow(stay.hotelBookingId().id().toString(), stay.hotelName(), place,
                    HotelEmailCard.dates(stay.checkIn(), stay.checkOut()));
        }
    }

    /**
     * The list. The shared view nav is j2html's {@link Page#viewNav}, handed in as markup, so the
     * bar has one definition however a page is drawn.
     */
    @GetMapping(PAGE)
    public String list(@RequestParam(required = false) String show, HttpServletRequest request, Model model) {
        boolean showAll = "all".equals(show);
        Object done = model.getAttribute(DONE);
        ZoneId zone = viewerZone(request);
        Set<BookingEmailId> held = recentDeliveries.held();
        List<HotelEmailRow> rows = (showAll ? projector.all() : projector.waiting()).stream()
                .map(email -> HotelEmailRow.of(email, projector.cancellationOffer(email.bookingEmailId()), zone,
                        held.contains(email.bookingEmailId())))
                .toList();
        model.addAttribute("viewNav", Page.viewNav(Page.NavAudience.OWNER, PAGE).render());
        model.addAttribute("forwardTo", FORWARD_TO);
        model.addAttribute("showAll", showAll);
        model.addAttribute("totalCount", projector.all().size());
        model.addAttribute("done", done == null ? "" : done.toString());
        model.addAttribute("rows", rows);
        return "hotel-emails";
    }

    @GetMapping(PAGE + "/{id}/link")
    public String linkPage(@PathVariable String id, HttpServletRequest request, Model model) {
        Optional<HotelEmailView> email = find(id).filter(HotelEmailView::matchableByPick);
        if (email.isEmpty()) {
            return "redirect:" + PAGE + "?show=all";
        }
        prepareLinkPage(model, email.get(), request);
        return "hotel-email-link";
    }

    @PostMapping(PAGE + "/{id}/link")
    public String link(@PathVariable String id, @RequestParam String hotelBookingId,
                       HttpServletRequest request, Model model, RedirectAttributes redirectAttributes) {
        Optional<HotelEmailView> email = find(id);
        Optional<HotelBookingId> stay = parse(hotelBookingId).map(HotelBookingId::of);
        // A cancellation is never matched by a pick; only a hand-made POST gets here with one.
        if (email.isEmpty() || stay.isEmpty() || email.get().cancellationRead().isPresent()) {
            return "redirect:" + PAGE + "?show=all";
        }
        try {
            hotelEmails.link(UUID.randomUUID(), email.get().bookingEmailId(), stay.get(), Instant.now(clock));
        } catch (BookingEmailNotWaiting refused) {
            return refusedLink(model, email.get(), request, "This email has already been matched or dismissed.");
        } catch (HotelBookingNotFound refused) {
            return refusedLink(model, email.get(), request,
                    "That stay is no longer booked. Pick another, or record a new one.");
        } catch (ReadOnlyModeException readOnly) {
            return refusedLink(model, email.get(), request, readOnlyMessage());
        }
        String linkedTo = matchedStay(email.get());
        redirectAttributes.addFlashAttribute(DONE, "Matched the "
                + HotelEmailCard.of(email.get(), viewerZone(request)).senderLabel() + " email with " + linkedTo + ".");
        return "redirect:" + wayBack(request).href();
    }

    @GetMapping(PAGE + "/{id}/dismiss")
    public String dismissPage(@PathVariable String id, HttpServletRequest request, Model model) {
        Optional<HotelEmailView> email = waiting(id);
        if (email.isEmpty()) {
            return "redirect:" + PAGE + "?show=all";
        }
        model.addAttribute("card", HotelEmailCard.of(email.get(), viewerZone(request)));
        model.addAttribute("wayBack", wayBack(request));
        return "hotel-email-dismiss";
    }

    @PostMapping(PAGE + "/{id}/dismiss")
    public String dismiss(@PathVariable String id, HttpServletRequest request, Model model,
                          RedirectAttributes redirectAttributes) {
        Optional<HotelEmailView> email = find(id);
        if (email.isEmpty()) {
            return "redirect:" + PAGE + "?show=all";
        }
        HotelEmailCard card = HotelEmailCard.of(email.get(), viewerZone(request));
        model.addAttribute("wayBack", wayBack(request));
        try {
            hotelEmails.dismiss(UUID.randomUUID(), email.get().bookingEmailId(), Instant.now(clock));
        } catch (BookingEmailNotWaiting refused) {
            model.addAttribute("card", card);
            model.addAttribute("error", "This email has already been matched or dismissed.");
            return "hotel-email-dismiss";
        } catch (ReadOnlyModeException readOnly) {
            model.addAttribute("card", card);
            model.addAttribute("error", readOnlyMessage());
            return "hotel-email-dismiss";
        }
        redirectAttributes.addFlashAttribute(DONE, "Dismissed the " + card.senderLabel() + " email: "
                + card.title() + ".");
        return "redirect:" + wayBack(request).href();
    }

    /**
     * Match with cancelled stay (D8): one click from a cancellation's row, or from the choose page,
     * matching it with a stay already cancelled here. Every outcome is a sentence on the list.
     */
    @PostMapping(PAGE + "/{id}/match-cancelled")
    public String matchCancelled(@PathVariable String id, @RequestParam(required = false) String stay,
                                 HttpServletRequest request, RedirectAttributes redirectAttributes) {
        Optional<HotelEmailView> email = find(id).filter(found -> found.cancellationRead().isPresent());
        Optional<HotelBookingId> stayId = parse(stay == null ? "" : stay).map(HotelBookingId::of);
        if (email.isEmpty() || stayId.isEmpty()) {
            return "redirect:" + PAGE + "?show=all";
        }
        String outcome;
        try {
            hotelEmails.matchCancellation(UUID.randomUUID(), email.get().bookingEmailId(), stayId.get(),
                    Instant.now(clock));
            redirectAttributes.addFlashAttribute(DONE, "Matched the "
                    + HotelEmailCard.of(email.get(), viewerZone(request)).senderLabel()
                    + " cancellation with " + matchedStay(email.get()) + ".");
            // Back where the fix link was clicked (D7); a refusal below stays on Hotel Emails, the
            // only page that can say so.
            return "redirect:" + wayBack(request).href();
        } catch (BookingEmailNotWaiting refused) {
            outcome = "This email has already been matched or dismissed.";
        } catch (NotThisCancellationsStay refused) {
            outcome = "That stay is not the one this cancellation names any more. Nothing was matched.";
        } catch (ReadOnlyModeException readOnly) {
            outcome = readOnlyMessage();
        }
        redirectAttributes.addFlashAttribute(DONE, outcome);
        return "redirect:" + PAGE;
    }

    /**
     * Choose the stay (D8): a cancellation whose nights two or more stays share, the double booking
     * this feature exists to catch. Each stay offers what its row would have: cancel it, or match
     * with it once cancelled.
     */
    @GetMapping(PAGE + "/{id}/choose")
    public String choosePage(@PathVariable String id, HttpServletRequest request, Model model) {
        Optional<HotelEmailView> email = waiting(id);
        Optional<CancellationOffer> offer = email.flatMap(found -> projector.cancellationOffer(found.bookingEmailId()));
        if (email.isEmpty() || offer.isEmpty() || offer.get().stays().size() < 2) {
            return "redirect:" + PAGE;
        }
        HotelEmailCard card = HotelEmailCard.of(email.get(), viewerZone(request));
        String base = PAGE + "/" + card.bookingEmailId();
        String origin = originParams(request);
        model.addAttribute("card", card);
        model.addAttribute("wayBack", wayBack(request));
        model.addAttribute("stays", offer.get().stays().stream()
                .map(stay -> new ChoosableStay(StayRow.of(stay), stay.cancelled(),
                        stay.cancelled() ? HotelEmailRow.matchCancelledHref(base, stay)
                                         : HotelEmailRow.cancelHref(stay, card) + origin))
                .toList());
        return "hotel-email-choose";
    }

    /**
     * The choose page's way onward to the Cancel page keeps the origin it was opened with, so
     * that page's success also goes back to Schedule Problems (D7). Empty for an ordinary visit.
     */
    private static String originParams(HttpServletRequest request) {
        String from = request.getParameter("from");
        if (from == null || from.isBlank()) {
            return "";
        }
        String day = request.getParameter("day");
        return "&from=" + URLEncoder.encode(from, StandardCharsets.UTF_8)
               + (day == null || day.isBlank() ? "" : "&day=" + URLEncoder.encode(day, StandardCharsets.UTF_8));
    }

    /** A stay on the choose page, with the one thing its button does. */
    public record ChoosableStay(StayRow stay, boolean cancelled, String href) {
    }

    private String matchedStay(HotelEmailView email) {
        return projector.find(email.bookingEmailId())
                .map(HotelEmailView::outcome)
                .filter(HotelEmailView.Linked.class::isInstance)
                .map(HotelEmailView.Linked.class::cast)
                .flatMap(HotelEmailView.Linked::stay)
                .map(HotelEmailCard::stay)
                .orElse("the stay");
    }

    /**
     * Reads a waiting, unrecognized email again with today's handlers, then returns to the list,
     * where it now shows as what it was read as, or still as Not recognized. Every outcome,
     * refusals included, is a sentence on the list: there is no page of its own to re-render.
     */
    @PostMapping(PAGE + "/{id}/read-again")
    public String readAgain(@PathVariable String id, HttpServletRequest request,
                            RedirectAttributes redirectAttributes) {
        Optional<HotelEmailView> email = find(id);
        if (email.isEmpty()) {
            return "redirect:" + PAGE + "?show=all";
        }
        BookingEmailId bookingEmailId = email.get().bookingEmailId();
        String outcome;
        try {
            outcome = switch (hotelEmails.readAgain(UUID.randomUUID(), bookingEmailId)) {
                case RECOGNIZED -> projector.find(bookingEmailId)
                        .map(read -> HotelEmailCard.of(read, viewerZone(request)))
                        .filter(HotelEmailCard::recognized)
                        .map(card -> "Read again: it is a " + card.senderLabel() + " "
                                     + card.chip().toLowerCase(Locale.ENGLISH) + ".")
                        .orElse("Read again: it is now recognized.");
                case STILL_NOT_RECOGNIZED -> "Read again: still not recognized. No handler reads "
                        + HotelEmailCard.of(email.get(), viewerZone(request)).senderLabel() + " yet.";
                case TEXT_GONE -> "The text of this email is no longer kept, so it cannot be read again. "
                        + "Forward it again instead.";
            };
        } catch (BookingEmailNotWaiting | BookingEmailAlreadyRead refused) {
            outcome = "This email has already been read, matched or dismissed.";
        } catch (ReadOnlyModeException readOnly) {
            outcome = readOnlyMessage();
        }
        redirectAttributes.addFlashAttribute(DONE, outcome);
        return "redirect:" + PAGE;
    }

    /**
     * One email exactly as Brevo delivered it, as a file to save, while it is still held in memory
     * ({@link RecentDeliveries}). Named for its arrival and its subject, so a folder of them reads
     * without renaming each one (Ted, 2026-12-01).
     */
    @GetMapping(PAGE + "/{id}.json")
    public ResponseEntity<String> download(@PathVariable String id) {
        Optional<HotelEmailView> email = find(id);
        Optional<String> json = email.flatMap(found -> recentDeliveries.find(found.bookingEmailId()));
        if (json.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .contentType(new MediaType(MediaType.APPLICATION_JSON, StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(fileName(email.get()))
                        .build().toString())
                .body(json.get());
    }

    /**
     * {@code brevo-delivery-2026-12-01T195535Z-Your-reservation-at-Holiday-Inn-is-confirmed.json}:
     * the arrival in UTC, then the subject without any leading {@code Fwd:} or {@code Fw:} (Ted,
     * 2026-12-01: the forward is how it arrived, not what it is), with accents folded and everything but letters and
     * digits turned into single hyphens, cut at 100 characters so a long subject cannot make a name
     * the file system refuses.
     */
    static String fileName(HotelEmailView email) {
        String subject = Normalizer.normalize(FORWARD_PREFIX.matcher(email.subject()).replaceFirst(""), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replaceAll("[^A-Za-z0-9]+", "-")
                .replaceAll("^-|-$", "");
        if (subject.length() > 100) {
            subject = subject.substring(0, 100).replaceAll("-$", "");
        }
        String arrival = ARRIVAL.format(email.receivedAt());
        return "brevo-delivery-" + arrival + (subject.isEmpty() ? "" : "-" + subject) + ".json";
    }

    @GetMapping(PAGE + "/{id}/prompt")
    public ResponseEntity<String> prompt(@PathVariable String id) {
        Optional<HotelEmailView> email = find(id);
        if (email.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        String body = hotelEmails.source(email.get().bookingEmailId())
                .map(source -> HandlerPromptRenderer.render(email.get().senderAddress(),
                        HandlerPrompt.text(email.get(), source)))
                .orElseGet(() -> HandlerPromptRenderer.renderMissing(email.get().senderAddress()));
        return ResponseEntity.ok().contentType(HTML).body(body);
    }

    private String refusedLink(Model model, HotelEmailView email, HttpServletRequest request, String error) {
        prepareLinkPage(model, email, request);
        model.addAttribute("error", error);
        return "hotel-email-link";
    }

    private static final WayBack TO_HOTEL_EMAILS = new WayBack(PAGE, "Hotel Emails");

    /**
     * Where a page reached from a fix link goes back to, and where its success lands: Schedule
     * Problems when the "waiting to be handled" problem opened it (D7), Hotel Emails otherwise.
     * Read off the request, as {@code ?from=} on the GET and the hidden input on the POST.
     */
    private static WayBack wayBack(HttpServletRequest request) {
        return LinkOrigin.wayBack(request.getParameter("from"), request.getParameter("day"), TO_HOTEL_EMAILS);
    }

    private void prepareLinkPage(Model model, HotelEmailView email, HttpServletRequest request) {
        model.addAttribute("wayBack", wayBack(request));
        model.addAttribute("card", HotelEmailCard.of(email, viewerZone(request)));
        List<StayRow> stays = projector.upcomingStays(Instant.now(clock)).stream().map(StayRow::of).toList();
        model.addAttribute("stays", stays);
    }

    private Optional<HotelEmailView> waiting(String id) {
        return find(id).filter(HotelEmailView::waiting);
    }

    private Optional<HotelEmailView> find(String id) {
        return parse(id).map(BookingEmailId::of).flatMap(projector::find);
    }

    private static Optional<UUID> parse(String id) {
        try {
            return Optional.of(UUID.fromString(id));
        } catch (IllegalArgumentException notAnId) {
            return Optional.empty();
        }
    }

    private static String readOnlyMessage() {
        return "JitterTravel is in read-only mode, so nothing can be saved right now.";
    }

    private ZoneId viewerZone(HttpServletRequest request) {
        Cookie zoneCookie = WebUtils.getCookie(request, ViewerTodayZone.COOKIE_NAME);
        return viewerTodayZone.resolve(zoneCookie == null ? null : zoneCookie.getValue());
    }
}
