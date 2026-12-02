package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.HotelBookingDetailsView;
import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.EmailMessageId;
import dev.ted.jittertravel.domain.HotelEmailSender;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import j2html.tags.DomContent;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import static j2html.TagCreator.*;

/**
 * {@code /booked-hotels/{id}/details}: one hotel booking, read-only, from the approved mockup
 * {@code docs/mockups/HotelBookingDetails.html}. OWNER-only.
 * <p>
 * <strong>The way to the booking on the hotel's site is the email, not a stored link</strong> (D1).
 * The emails' own "Manage" links carry a per-reservation token, which would then live in the event
 * log and every backup. So the page offers the confirmation email: an "Open in Gmail" link built from
 * its {@code Message-ID}, which works on the Mac, where booking management happens, and a Copy button
 * for the confirmation number, to paste into the Gmail app's search on the iPad, where no Gmail link
 * opened the email (Ted, 2026-12-01).
 */
public class HotelBookingDetailsRenderer {

    private static final DateTimeFormatter WHEN =
            DateTimeFormatter.ofPattern("EEE, MMM d, yyyy, h:mm a", Locale.ENGLISH);
    private static final DateTimeFormatter WHEN_SHORT = DateTimeFormatter.ofPattern("EEE, MMM d, h:mm a", Locale.ENGLISH);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH);
    private static final DateTimeFormatter DAY_YEAR = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter ZONE = DateTimeFormatter.ofPattern("zzz", Locale.ENGLISH);
    private static final DateTimeFormatter RECEIVED = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH);

    private static final String CSS = """
            .page { max-width: 760px; }
            .details-sub { color: var(--muted-text); margin: -0.5rem 0 1rem; }
            .details-badge {
                display: inline-block; font-size: 0.72rem; font-weight: 600; text-transform: uppercase;
                letter-spacing: 0.05em; padding: 2px 8px; border-radius: 999px; vertical-align: middle;
                margin-left: 0.5rem;
            }
            .details-badge.final { background: #dcfce7; color: #166534; }
            .details-badge.tentative { background: #fef3c7; color: #92400e; }
            .details-badge.canceled { background: #f1f1f1; color: #6b7280; }
            .details-facts {
                display: grid; grid-template-columns: 9.5rem minmax(0, 1fr); gap: 0.5rem 1rem; margin: 0 0 1rem;
                border: 1px solid var(--border-color); border-radius: 8px; padding: 0.9rem 1rem;
            }
            .details-facts dt { color: var(--muted-text); font-size: 0.85rem; padding-top: 2px; }
            .details-facts dd { margin: 0; overflow-wrap: anywhere; }
            .details-zone { color: var(--muted-text); font-size: 0.85rem; }
            /* Visible at rest, never by hover alone: accent colour, and an arrow on links that leave the app. */
            .details-link { color: var(--accent-color); text-decoration: underline; }
            .details-copy {
                background: var(--accent-color); color: #fff; border: none; border-radius: 6px;
                padding: 0.15rem 0.7rem; font: inherit; font-size: 0.8rem; font-weight: 600; cursor: pointer;
                margin-left: 0.4rem;
            }
            .details-copied { color: #166534; font-size: 0.85rem; margin-left: 0.4rem; }
            .details-actions { display: flex; flex-wrap: wrap; gap: 0.5rem 1.5rem; align-items: center; margin-bottom: 1.25rem; }
            .details-actions a { display: inline-flex; align-items: center; gap: 0.35rem; text-decoration: none; font-weight: 600; }
            .details-actions svg { width: 1.1em; height: 1.1em; flex: none; }
            .details-edit { color: var(--accent-color); }
            .details-cancel { color: #b00; }
            .details-emails-title { font-size: 1.05rem; margin: 0 0 0.5rem; }
            .details-emails { border: 1px solid var(--border-color); border-radius: 8px; }
            .details-email { padding: 0.6rem 0.9rem; border-bottom: 1px solid var(--border-color); font-size: 0.9rem; }
            .details-email:last-child { border-bottom: none; }
            .details-chip {
                display: inline-block; padding: 0 0.5rem; border-radius: 999px; font-size: 0.72rem;
                font-weight: 600; background: #e0e7ff; color: #3730a3; margin-right: 0.5rem;
            }
            .details-chip.unrecognised { background: #f1f3f5; color: #495057; border: 1px solid #ced4da; }
            """;

    /** Copies the confirmation number, and says so; on a refusal, selects it and says that instead. */
    static final String COPY_SCRIPT = """
            document.getElementById('details-copy').addEventListener('click', async () => {
                const number = document.getElementById('details-confirmation');
                const said = document.getElementById('details-copied');
                try {
                    await navigator.clipboard.writeText(number.textContent);
                    said.textContent = 'Copied';
                } catch (refused) {
                    const range = document.createRange();
                    range.selectNodeContents(number);
                    const selection = window.getSelection();
                    selection.removeAllRanges();
                    selection.addRange(range);
                    said.textContent = 'Selected: copy it from the menu';
                }
                said.hidden = false;
            });
            """;

    /**
     * @param gmailAccount the Gmail address the confirmation emails live in, for the "Open in Gmail"
     *                     link; blank leaves the link out
     * @param viewerZone   for when each email arrived; the stay's own times are in the hotel's zone
     */
    static String render(HotelBookingDetailsView stay, String gmailAccount, ZoneId viewerZone) {
        return "<!DOCTYPE html>\n" + html(
                Page.head(stay.hotelName(), CSS),
                body(div().withClass("page").with(
                        Page.viewNav(Page.NavAudience.OWNER, ""),
                        h1(text(stay.hotelName()), badge(stay)),
                        p(nights(stay)).withClass("details-sub"),
                        facts(stay, gmailAccount),
                        iff(!stay.cancelled(), actions(stay)),
                        iff(!stay.emails().isEmpty(), emails(stay, gmailAccount, viewerZone)),
                        iff(stay.confirmation().isPresent(), script(rawHtml(COPY_SCRIPT)))))
        ).withLang("en").render();
    }

    private static DomContent badge(HotelBookingDetailsView stay) {
        if (stay.cancelled()) {
            return span("Canceled").withClasses("details-badge", "canceled");
        }
        return stay.bookingIntent() == BookingIntent.FINAL
                ? span("Final").withClasses("details-badge", "final")
                : span("Tentative").withClasses("details-badge", "tentative");
    }

    private static String nights(HotelBookingDetailsView stay) {
        long nights = ChronoUnit.DAYS.between(stay.checkIn().atEntryZone().toLocalDate(),
                stay.checkOut().atEntryZone().toLocalDate());
        boolean sameYear = stay.checkIn().atEntryZone().getYear() == stay.checkOut().atEntryZone().getYear();
        return nights + (nights == 1 ? " night · " : " nights · ")
               + (sameYear ? DAY : DAY_YEAR).format(stay.checkIn().atEntryZone()) + " – "
               + DAY_YEAR.format(stay.checkOut().atEntryZone());
    }

    private static DomContent facts(HotelBookingDetailsView stay, String gmailAccount) {
        List<DomContent> rows = new ArrayList<>();
        rows.add(dt("Address"));
        rows.add(dd(address(stay)));
        rows.add(dt("Check-in"));
        rows.add(dd(when(stay.checkIn())));
        rows.add(dt("Check-out"));
        rows.add(dd(when(stay.checkOut())));
        if (stay.cancelBy() != null) {
            rows.add(dt("Free cancellation"));
            rows.add(dd("until " + WHEN_SHORT.format(stay.cancelBy().atEntryZone())));
        }
        if (stay.cancelled()) {
            rows.add(dt("Canceled"));
            rows.add(dd(stay.cancellationReason().isBlank() ? "No reason given" : stay.cancellationReason()));
        }
        stay.total().ifPresent(total -> {
            rows.add(dt("Total"));
            rows.add(dd(BookedHotelsRenderer.total(total)));
        });
        stay.bookedVia().ifPresent(sender -> {
            rows.add(dt("Booked via"));
            rows.add(dd(senderName(sender)));
        });
        stay.confirmation().ifPresent(email -> {
            rows.add(dt("Confirmation"));
            rows.add(dd(
                    span(email.confirmationNumber()).withId("details-confirmation"),
                    button("Copy").withId("details-copy").withType("button").withClass("details-copy"),
                    span().withId("details-copied").withClass("details-copied").attr("role", "status").isHidden(),
                    iff(!gmailAccount.isBlank(), each(text(" · "),
                            gmailLink("Open the " + label(email) + " email in Gmail", email.messageId(), gmailAccount)))));
        });
        return dl(each(rows, row -> row)).withClass("details-facts");
    }

    private static DomContent address(HotelBookingDetailsView stay) {
        Address address = stay.address();
        String cityLine = Stream.of(address.city(), address.region()).filter(part -> !part.isBlank())
                .reduce((city, region) -> city + ", " + region).orElse("");
        if (!address.postalCode().isBlank()) {
            cityLine = cityLine + " " + address.postalCode();
        }
        if (!address.country().isBlank()) {
            cityLine = cityLine + ", " + address.country();
        }
        return each(
                iff(!address.street().isBlank(), each(text(address.street()), br())),
                text(cityLine),
                iff(!stay.cancelled(), each(br(), a(text("Open in Google Maps"), rawHtml(" &#8599;"))
                        .withHref(stay.mapsUrl()).withTarget("_blank").withRel("noopener")
                        .withClass("details-link"))));
    }

    private static DomContent when(ZonedTimestamp timestamp) {
        return each(text(WHEN.format(timestamp.atEntryZone()) + " "),
                span(ZONE.format(timestamp.atEntryZone())).withClass("details-zone"));
    }

    private static DomContent actions(HotelBookingDetailsView stay) {
        String base = "/booked-hotels/" + stay.hotelBookingId().id();
        // Icon and words both (Ted, 2026-12-01): a bare "Cancel" on a page of its own read as "close
        // this page". The words name the booking; the icons mean what they mean app-wide.
        return div(a(ActionIcons.pencil(), text("Edit booking")).withHref(base).withClass("details-edit"),
                a(ActionIcons.bin(), text("Cancel booking")).withHref(base + "/cancel").withClass("details-cancel"))
                .withClass("details-actions");
    }

    private static DomContent emails(HotelBookingDetailsView stay, String gmailAccount, ZoneId viewerZone) {
        return each(
                h2("Hotel emails").withClass("details-emails-title"),
                div(each(stay.emails(), email -> div(
                        email.sender() == null
                                ? span("Not recognised").withClasses("details-chip", "unrecognised")
                                : span("Confirmation").withClass("details-chip"),
                        text((email.sender() == null ? "from " + email.senderAddress() : "via " + label(email))
                             + " · received " + RECEIVED.format(email.receivedAt().atZone(viewerZone))),
                        iff(!gmailAccount.isBlank(), each(text(" · "),
                                gmailLink("Open in Gmail", email.messageId(), gmailAccount)))
                ).withClass("details-email"))).withClass("details-emails"));
    }

    /**
     * {@code ?authuser=} names the account by address, so the link opens the right mailbox whatever
     * order the browser signed in to its accounts; {@code u/1} worked on Ted's Mac only by that order
     * (2026-12-01). The search is by the original {@code Message-ID}, brackets dropped.
     * <p>
     * It lands on the one-result search, not the email: opening the email itself needs Gmail's own
     * id for it (the {@code FMfcgz…} at the end of Gmail's URL), which nothing a forward carries can
     * give, and which only the Gmail API could look up, an inbox credential D2 rules out.
     */
    static String gmailUrl(EmailMessageId messageId, String gmailAccount) {
        String id = messageId.value().replaceAll("^<|>$", "");
        return "https://mail.google.com/mail/?authuser=" + URLEncoder.encode(gmailAccount, StandardCharsets.UTF_8)
               + "#search/rfc822msgid%3A" + URLEncoder.encode(id, StandardCharsets.UTF_8);
    }

    private static DomContent gmailLink(String text, EmailMessageId messageId, String gmailAccount) {
        return a(text(text), rawHtml(" &#8599;")).withHref(gmailUrl(messageId, gmailAccount))
                .withTarget("_blank").withRel("noopener").withClass("details-link");
    }

    private static String label(HotelBookingDetailsView.LinkedEmail email) {
        return email.sender() == null ? email.senderAddress() : senderName(email.sender());
    }

    private static String senderName(HotelEmailSender sender) {
        return HotelEmailCard.senderName(sender);
    }
}
