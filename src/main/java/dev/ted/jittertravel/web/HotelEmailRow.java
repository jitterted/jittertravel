package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.HotelEmailView;

import java.time.ZoneId;
import java.util.List;

/**
 * One row of {@code /hotel-emails}, with everything it offers decided here, so the template only
 * draws it. What a row offers is the part worth testing, and a template is where mutation testing
 * cannot see.
 * <p>
 * <strong>The three action slots are the same on every waiting row</strong>: Match with stay,
 * Record as new, Dismiss. A slot a row does not use is {@linkplain Action#held() held} by an
 * invisible copy of its words, so the actions after it stay where they are on every other row (the
 * action-affordance rules). A handled row offers none.
 * <p>
 * <strong>A cancellation offers Dismiss alone, for now</strong>: it is matched with its stay by
 * confirmation number, never by Ted's pick, and recording one "as new" means nothing (slice 2
 * decisions, 2026-12-02). Its own actions arrive with D8.
 *
 * @param card         the email in the words every hotel-emails surface uses
 * @param handled      matched or dismissed, which mutes the row
 * @param downloadable whether its delivery is still held in memory, for the Download JSON link
 * @param offersPrompt whether to offer the prompt for writing a handler, and Read again beside it: a
 *                     waiting email no handler read
 * @param actions      the three slots, in order; empty on a handled row
 * @param outcome      what was done with it, or {@code null} while it waits
 */
public record HotelEmailRow(
        HotelEmailCard card,
        boolean handled,
        String base,
        boolean downloadable,
        boolean offersPrompt,
        List<Action> actions,
        Outcome outcome
) {

    public HotelEmailRow {
        actions = List.copyOf(actions);
    }

    /** One action slot: a link, or {@code href} empty for a slot held empty. */
    public record Action(String label, String href) {
        static Action link(String label, String href) {
            return new Action(label, href);
        }

        static Action heldEmpty(String label) {
            return new Action(label, "");
        }

        public boolean held() {
            return href.isEmpty();
        }
    }

    /**
     * {@code Matched with Fairfield Westbrook, 9 Dec – 11 Dec 2026 · 1 Dec, 12:10}.
     *
     * @param done     {@code Matched} or {@code Dismissed}
     * @param stay     the stay it was matched with, empty for a dismissal
     * @param stayHref where the stay's name links, empty when there is no stay to link to
     */
    public record Outcome(String done, String stay, String stayHref, String when) {
    }

    static HotelEmailRow of(HotelEmailView email, ZoneId zone, boolean downloadable) {
        HotelEmailCard card = HotelEmailCard.of(email, zone);
        String base = HotelEmailsController.PAGE + "/" + card.bookingEmailId();
        return new HotelEmailRow(card, !email.waiting(), base, downloadable,
                !card.recognised() && email.waiting(),
                actions(email, card, base), outcome(email.outcome(), zone));
    }

    private static List<Action> actions(HotelEmailView email, HotelEmailCard card, String base) {
        if (!email.waiting()) {
            return List.of();
        }
        Action dismiss = Action.link("Dismiss", base + "/dismiss");
        if (email.cancellationRead().isPresent()) {
            return List.of(Action.heldEmpty("Match with stay"), Action.heldEmpty("Record as new"), dismiss);
        }
        return List.of(Action.link("Match with stay", base + "/link"),
                Action.link("Record as new", "/book-hotel?email=" + card.bookingEmailId()),
                dismiss);
    }

    private static Outcome outcome(HotelEmailView.Outcome outcome, ZoneId zone) {
        return switch (outcome) {
            case HotelEmailView.Waiting waiting -> null;
            case HotelEmailView.Linked linked -> new Outcome("Matched",
                    linked.stay().map(HotelEmailCard::stay).orElse("a stay"),
                    linked.stay().isPresent() ? "/booked-hotels?filter=all" : "",
                    HotelEmailCard.when(linked.linkedAt(), zone));
            case HotelEmailView.Dismissed dismissed -> new Outcome("Dismissed", "", "",
                    HotelEmailCard.when(dismissed.dismissedAt(), zone));
        };
    }
}
