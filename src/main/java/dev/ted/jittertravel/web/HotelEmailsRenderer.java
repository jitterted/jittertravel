package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.HotelEmailView;
import dev.ted.jittertravel.domain.BookingEmailId;
import j2html.tags.DomContent;

import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import static j2html.TagCreator.*;

/**
 * {@code /hotel-emails}: every forwarded hotel email waiting to be accounted for, each with Match with
 * stay ("Link" until 2026-12-02: Ted found it ambiguous), Record as new and Dismiss; or, under All, every email with what was done with it. Drawn from the
 * approved mockup, {@code docs/mockups/BookingEmailList.html} (D1 A, D2 A, D4 A).
 * <p>
 * <strong>The three actions are links, in the same place on every waiting row</strong>, recognised
 * or not (the action-affordance rules). Dismiss opens its own one-button page because it deletes an
 * unrecognised email's stored text at once with no undo in the app. The prompt for an unrecognised
 * sender hangs off the row's sub-line rather than being a fourth action, which would tip the row
 * past three.
 */
public class HotelEmailsRenderer {

    public static final String FORWARD_TO = "hotel@inbound.jittertravel.com";

    private static final String CSS = """
            .hotel-emails-toolbar {
                display: flex; flex-wrap: wrap; justify-content: space-between; align-items: baseline;
                gap: 0.5rem 1rem; margin-bottom: 0.75rem; font-size: 0.9rem; color: var(--muted-text);
            }
            .hotel-emails-toolbar strong { color: var(--text-color); }
            .hotel-emails-show { display: flex; gap: 0.75rem; }
            .hotel-emails-show .active { font-weight: 600; color: var(--text-color); }
            .hotel-emails-show a { color: var(--accent-color); text-decoration: none; }
            .hotel-email-list {
                background: var(--surface, #fff); border: 1px solid var(--border-color);
                border-radius: 8px; overflow: hidden;
            }
            /* The actions column has a fixed width so Match with stay, Record as new and Dismiss sit
               in the same place on every row, recognised or not. */
            .hotel-email {
                display: grid; grid-template-columns: minmax(0, 1fr) 19rem; gap: 0.25rem 1.25rem;
                padding: 0.85rem 1rem; border-bottom: 1px solid var(--border-color);
            }
            .hotel-email:last-child { border-bottom: none; }
            .hotel-email-main { display: grid; gap: 0.2rem; min-width: 0; }
            .hotel-email-title {
                font-weight: 600; display: flex; flex-wrap: wrap; gap: 0.25rem 0.6rem; align-items: baseline;
                overflow-wrap: anywhere;
            }
            .hotel-email-line { font-size: 0.88rem; color: var(--muted-text); overflow-wrap: anywhere; }
            .hotel-email-chip {
                display: inline-block; padding: 0 0.5rem; border-radius: 999px;
                font-size: 0.72rem; font-weight: 600; background: #e0e7ff; color: #3730a3;
            }
            .hotel-email-chip.unrecognised { background: #f1f3f5; color: #495057; border: 1px solid #ced4da; }
            /* Underlined at rest: an affordance never relies on :hover. */
            .hotel-email-prompt-link { color: var(--accent-color); text-decoration: underline; }
            .hotel-email-download { color: var(--accent-color); text-decoration: none; }
            .hotel-email-actions { display: flex; gap: 0.9rem; align-items: baseline; font-size: 0.9rem; padding-top: 0.1rem; }
            .hotel-email-actions a { color: var(--accent-color); text-decoration: none; }
            /* Holds an absent action's width, so the ones after it do not move. */
            .hotel-email-actions .held-slot { visibility: hidden; }
            .hotel-email.handled .hotel-email-title { color: var(--muted-text); }
            .hotel-email-outcome { font-size: 0.85rem; }
            .hotel-email-outcome .done { color: #166534; font-weight: 600; }
            .hotel-email-outcome a { color: var(--accent-color); }
            .hotel-emails-done {
                padding: 0.6rem 0.9rem; margin-bottom: 0.9rem; border-radius: 6px;
                background: #dcfce7; border-left: 4px solid #16a34a; color: #14532d; font-size: 0.92rem;
            }
            .hotel-emails-empty { padding: 1.5rem 1rem; color: var(--muted-text); }
            .hotel-emails-empty strong { display: block; color: var(--text-color); font-size: 1.05rem; margin-bottom: 0.25rem; }
            .hotel-emails-empty a { color: var(--accent-color); }
            """;

    /**
     * @param showAll   whether every email is shown, or only the waiting ones
     * @param totalCount every email received, for the empty state's "See all" link
     * @param done      the sentence a just-finished Link, Record as new or Dismiss left, or blank
     * @param downloadable emails whose delivery is still held in memory, which get a Download JSON link
     */
    public static String render(List<HotelEmailView> emails, boolean showAll, int totalCount,
                                String done, ZoneId viewerZone, Set<BookingEmailId> downloadable) {
        return "<!DOCTYPE html>\n" + html(
                Page.head("Hotel Emails", CSS),
                body(
                        div().withClass("page").with(
                                Page.viewNav(Page.NavAudience.OWNER, HotelEmailsController.PAGE),
                                h1("Hotel Emails"),
                                iff(!done.isBlank(), div(done).withClass("hotel-emails-done").attr("role", "status")),
                                toolbar(showAll),
                                emails.isEmpty()
                                        ? empty(showAll, totalCount)
                                        : div(each(emails, email -> row(email, viewerZone,
                                                downloadable.contains(email.bookingEmailId()))))
                                                .withClass("hotel-email-list")
                        )
                )
        ).withLang("en").render();
    }

    private static DomContent toolbar(boolean showAll) {
        return div().withClass("hotel-emails-toolbar").with(
                span(text("Forward to "), strong(FORWARD_TO)),
                div().withClass("hotel-emails-show").with(
                        showAll ? a("Waiting").withHref(HotelEmailsController.PAGE)
                                : span("Waiting").withClass("active").attr("aria-current", "page"),
                        showAll ? span("All").withClass("active").attr("aria-current", "page")
                                : a("All").withHref(HotelEmailsController.PAGE + "?show=all")));
    }

    private static DomContent empty(boolean showAll, int totalCount) {
        if (showAll) {
            return div(strong("No hotel emails yet."),
                    text("Forward a booking confirmation to " + FORWARD_TO + " and it appears here."))
                    .withClass("hotel-email-list hotel-emails-empty");
        }
        return div(strong("Every hotel email is accounted for."),
                text("New ones appear here as they are forwarded. "),
                iff(totalCount > 0, a("See all " + totalCount).withHref(HotelEmailsController.PAGE + "?show=all")))
                .withClass("hotel-email-list hotel-emails-empty");
    }

    /**
     * The Download JSON link sits on the "received …" line rather than among the actions: it is
     * about the delivery, not a way of accounting for it, and a fourth action would tip the row
     * past three links. Shown only while the delivery is still held, on handled rows too.
     */
    private static DomContent row(HotelEmailView email, ZoneId zone, boolean downloadable) {
        HotelEmailCard card = HotelEmailCard.of(email, zone);
        String base = HotelEmailsController.PAGE + "/" + card.bookingEmailId();
        return div().withClasses("hotel-email", iff(!email.waiting(), "handled")).with(
                div().withClass("hotel-email-main").with(
                        div(span(card.chip()).withClasses("hotel-email-chip", iff(!card.recognised(), "unrecognised")),
                                text(card.title())).withClass("hotel-email-title"),
                        each(card.details(), detail -> div(detail).withClass("hotel-email-line")),
                        div(text(card.origin()),
                                iff(downloadable, text(" · ")),
                                iff(downloadable, a("Download JSON").withHref(base + ".json")
                                        .withClass("hotel-email-download")))
                                .withClass("hotel-email-line"),
                        iff(!card.recognised() && email.waiting(), div(
                                text("No handler reads this sender yet. "),
                                a("Get the prompt to write one").withHref(base + "/prompt")
                                        .withClass("hotel-email-prompt-link")).withClass("hotel-email-line")),
                        outcome(email.outcome(), zone)),
                actions(email, card, base));
    }

    /**
     * Match with stay, Record as new and Dismiss on a waiting confirmation or unrecognised email.
     * <p>
     * <strong>A cancellation offers Dismiss alone, for now</strong>: it is matched with its stay by
     * confirmation number, never by Ted's pick, and recording one "as new" means nothing (slice 2
     * decisions, 2026-12-02). Its own actions arrive with D8. The two empty slots are held by
     * invisible copies of their words, so Dismiss stays where it is on every other row (the
     * action-affordance rules).
     */
    private static DomContent actions(HotelEmailView email, HotelEmailCard card, String base) {
        if (!email.waiting()) {
            return div();
        }
        if (email.cancellationRead().isPresent()) {
            return div(heldSlot("Match with stay"), heldSlot("Record as new"),
                    a("Dismiss").withHref(base + "/dismiss")).withClass("hotel-email-actions");
        }
        return div(a("Match with stay").withHref(base + "/link"),
                a("Record as new").withHref("/book-hotel?email=" + card.bookingEmailId()),
                a("Dismiss").withHref(base + "/dismiss")).withClass("hotel-email-actions");
    }

    private static DomContent heldSlot(String words) {
        return span(words).withClass("held-slot").attr("aria-hidden", "true");
    }

    private static DomContent outcome(HotelEmailView.Outcome outcome, ZoneId zone) {
        return switch (outcome) {
            case HotelEmailView.Waiting waiting -> text("");
            case HotelEmailView.Linked linked -> div(span("Matched").withClass("done"), text(" with "),
                    linked.stay()
                            .<DomContent>map(stay -> a(HotelEmailCard.stay(stay)).withHref("/booked-hotels?filter=all"))
                            .orElse(text("a stay")),
                    text(" · " + HotelEmailCard.when(linked.linkedAt(), zone)))
                    .withClass("hotel-email-outcome");
            case HotelEmailView.Dismissed dismissed -> div(span("Dismissed").withClass("done"),
                    text(" · " + HotelEmailCard.when(dismissed.dismissedAt(), zone)))
                    .withClass("hotel-email-outcome");
        };
    }
}
