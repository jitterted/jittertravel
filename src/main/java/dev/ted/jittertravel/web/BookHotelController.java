package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.HotelBooking;
import dev.ted.jittertravel.application.HotelEmailView;
import dev.ted.jittertravel.application.HotelEmails;
import dev.ted.jittertravel.application.HotelEmailsProjector;
import dev.ted.jittertravel.application.ReadOnlyModeException;
import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.BookingEmailNotWaiting;
import dev.ted.jittertravel.domain.CheckInNotInFuture;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.HotelBookingNotFound;
import dev.ted.jittertravel.domain.HotelConfirmationRead;
import dev.ted.jittertravel.domain.CommonZone;
import dev.ted.jittertravel.domain.InvalidCancelByDate;
import dev.ted.jittertravel.domain.InvalidEnteredLocation;
import dev.ted.jittertravel.domain.InvalidHotelDateRange;
import dev.ted.jittertravel.domain.ZoneResolutionException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

@Controller
public class BookHotelController {
    private final HotelBooking hotelBooking;
    private final Clock clock;
    private final HotelEmailsProjector hotelEmailsProjector;
    private final HotelEmails hotelEmails;

    public BookHotelController(HotelBooking hotelBooking, Clock clock,
                               HotelEmailsProjector hotelEmailsProjector, HotelEmails hotelEmails) {
        this.hotelBooking = hotelBooking;
        this.clock = clock;
        this.hotelEmailsProjector = hotelEmailsProjector;
        this.hotelEmails = hotelEmails;
    }

    @ModelAttribute("commonZones")
    public CommonZone[] commonZones() {
        return CommonZone.values();
    }

    /**
     * {@code ?date=} comes from the calendar day-menu; {@code ?city=&country=&checkIn=&checkOut=}
     * come from a "Book hotel" fix link on {@code /schedule-problems}, which knows exactly which
     * city and which nights are uncovered, and the country of whatever placed Ted there. Every
     * parameter is optional and every absent-value default is unchanged, so the index nav card and
     * the day-menu link behave exactly as before.
     * <p>
     * No zone is prefilled: the night sweep carries a city and a country, never a zone (F5 in
     * {@code docs/archived/ProblemCalendarPlan.md}) — the command derives one from the country.
     */
    @GetMapping("/book-hotel")
    public String bookHotelForm(Model model,
                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                @RequestParam(required = false) String city,
                                @RequestParam(required = false) String country,
                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkIn,
                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkOut,
                                @RequestParam(required = false) String email) {
        Optional<HotelEmailView> fromEmail = waitingEmail(email);
        if (fromEmail.isPresent()) {
            prefillFromEmail(model, fromEmail.get());
            return "book-hotel";
        }
        // checkIn wins over date when both are present: it is the more specific statement of the
        // same thing, and only the fix link sends it.
        LocalDate arrival = firstPresent(checkIn, date, LocalDate.now(clock).plusWeeks(2));
        // The gap's own checkout when the fix link supplies one, otherwise one night.
        LocalDate departure = checkOut != null && checkOut.isAfter(arrival)
                ? checkOut
                : arrival.plusDays(1);
        BookHotelRequest request = new BookHotelRequest(
                UUID.randomUUID().toString(), null,
                null, blankToNull(city), null, blankToNull(country), null, null, null, null,
                arrival.atTime(15, 0), departure.atTime(11, 0), null, null);
        model.addAttribute("bookHotel", request);
        return "book-hotel";
    }

    /**
     * Record new from {@code /hotel-emails} (plan D4, D15): the form filled in from what the
     * email's handler read, and a banner naming the email. The address goes into the paste box as
     * one string, exactly as the email wrote it, and Ted presses Parse; nothing here splits it
     * (Ted, 2026-12-01). A field the handler did not read keeps the form's usual default. An email
     * no handler read still opens the form, with its banner and nothing filled in.
     */
    private void prefillFromEmail(Model model, HotelEmailView email) {
        LocalDate arrival = LocalDate.now(clock).plusWeeks(2);
        BookHotelRequest request = new BookHotelRequest(
                UUID.randomUUID().toString(), null, null, null, null, null, null, null, null, null,
                arrival.atTime(15, 0), arrival.plusDays(1).atTime(11, 0), null, null);
        Optional<HotelConfirmationRead> read = email.confirmationRead();
        if (read.isPresent()) {
            HotelConfirmationRead confirmation = read.get();
            request = new BookHotelRequest(
                    request.hotelBookingId(), confirmation.hotelName(), null, null, null, null, null, null, null, null,
                    confirmation.checkIn().atTime(timeOr(confirmation.checkInTime(), LocalTime.of(15, 0))),
                    confirmation.checkOut().atTime(timeOr(confirmation.checkOutTime(), LocalTime.of(11, 0))),
                    confirmation.freeCancellationUntil(), null);
            model.addAttribute("rawAddress", confirmation.address());
        }
        model.addAttribute("bookHotel", request);
        addEmailBanner(model, email);
    }

    private static LocalTime timeOr(LocalTime read, LocalTime fallback) {
        return read == null ? fallback : read;
    }

    private void addEmailBanner(Model model, HotelEmailView email) {
        // The email's arrival time is shown in UTC here: this form has no viewer zone of its own,
        // and the banner only has to say which email this is.
        HotelEmailCard card = HotelEmailCard.of(email, ZoneOffset.UTC);
        model.addAttribute("bookingEmailId", card.bookingEmailId());
        model.addAttribute("bookingEmailSource", card.recognized()
                ? "Filled in from the " + card.senderLabel() + " email: " + card.title()
                : "Recording the stay in the email from " + card.senderLabel() + ": " + card.title());
    }

    private Optional<HotelEmailView> waitingEmail(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();
        }
        try {
            return hotelEmailsProjector.find(BookingEmailId.of(UUID.fromString(id)))
                    .filter(HotelEmailView::matchableByPick);
        } catch (IllegalArgumentException notAnId) {
            return Optional.empty();
        }
    }

    private static LocalDate firstPresent(LocalDate preferred, LocalDate fallback, LocalDate absent) {
        if (preferred != null) {
            return preferred;
        }
        return fallback != null ? fallback : absent;
    }

    /** A prefill parameter that arrived blank seeds nothing, exactly as the setter skipped it. */
    private static String blankToNull(String prefill) {
        return prefill == null || prefill.isBlank() ? null : prefill;
    }

    @PostMapping("/book-hotel")
    public String bookHotelSubmit(@ModelAttribute("bookHotel") BookHotelRequest request,
                                  BindingResult bindingResult,
                                  @RequestParam(value = "from", required = false) String from,
                                  @RequestParam(value = "day", required = false) String day,
                                  @RequestParam(value = "bookingEmailId", required = false) String bookingEmailId,
                                  Model model,
                                  RedirectAttributes redirectAttributes) {
        HotelFormErrors errors = new HotelFormErrors(bindingResult);
        Optional<HotelEmailView> fromEmail = waitingEmail(bookingEmailId);
        // Binding already failed: a date left blank, or one that would not parse. Those values are
        // null on the request, so calling the service would only reach the write path with them.
        if (bindingResult.hasErrors()) {
            errors.summarize();
            fromEmail.ifPresent(email -> addEmailBanner(model, email));
            return "book-hotel";
        }
        try {
            // now is captured at the boundary as an Instant; the zone is resolved inward.
            hotelBooking.bookHotel(request, Instant.now(clock));
        } catch (CheckInNotInFuture e) {
            bindingResult.rejectValue("checkIn", "future", e.getMessage());
        } catch (InvalidHotelDateRange e) {
            bindingResult.rejectValue("checkOut", "minOneDay", e.getMessage());
        } catch (InvalidCancelByDate e) {
            bindingResult.rejectValue("cancelBy", "notAfterCheckIn", e.getMessage());
        } catch (InvalidEnteredLocation e) {
            // Every problem the stay has, in one response — a blank name and a blank city are two
            // mistakes in one submit, and reporting only the first reads as the fix having done
            // nothing.
            errors.reject(e);
        } catch (ZoneResolutionException e) {
            bindingResult.rejectValue("zone", "zoneUnresolved",
                    "Could not determine the time zone from the location — please choose one.");
        }
        errors.summarize();

        if (bindingResult.hasErrors()) {
            // The attempt that was refused retires its id, so the corrected resubmit cannot collide
            // with the command row a domain refusal left behind — see RefusedForm.
            RefusedForm.reRenderUnderFreshId(model, "bookHotel",
                    request.withHotelBookingId(UUID.randomUUID().toString()), bindingResult);
            fromEmail.ifPresent(email -> addEmailBanner(model, email));
            return "book-hotel";
        }

        if (fromEmail.isPresent()) {
            return linkEmailToNewStay(fromEmail.get(), request, LinkOrigin.returnTo(from, day, HotelEmailsController.PAGE),
                    redirectAttributes);
        }
        return "redirect:" + LinkOrigin.returnTo(from, day, "/booked-hotels");
    }

    /**
     * Saving a stay recorded from an email links the email to it (mockup, "Record new"): the stay is
     * the email's whole reason for being recorded, so asking again would be a second step that
     * could only be answered one way. The stay is already booked when this runs, so a link refused
     * now (the email accounted for in another tab) is said on the list rather than undoing it.
     * <p>
     * Success goes to {@code successHref}: Schedule Problems when the "waiting to be handled"
     * problem's fix opened the form (D7), Hotel Emails otherwise.
     */
    private String linkEmailToNewStay(HotelEmailView email, BookHotelRequest request, String successHref,
                                      RedirectAttributes redirectAttributes) {
        String sender = HotelEmailCard.of(email, ZoneOffset.UTC).senderLabel();
        try {
            hotelEmails.link(UUID.randomUUID(), email.bookingEmailId(),
                    HotelBookingId.of(UUID.fromString(request.hotelBookingId())), Instant.now(clock));
            redirectAttributes.addFlashAttribute(HotelEmailsController.DONE,
                    "Recorded " + request.hotelName() + " and matched the " + sender + " email with it.");
            return "redirect:" + successHref;
        } catch (BookingEmailNotWaiting | HotelBookingNotFound | ReadOnlyModeException notLinked) {
            redirectAttributes.addFlashAttribute(HotelEmailsController.DONE,
                    "Recorded " + request.hotelName() + ". The " + sender
                    + " email was not matched with it: " + notLinked.getMessage());
        }
        return "redirect:" + HotelEmailsController.PAGE;
    }

}
