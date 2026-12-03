package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.CancellationOffer;
import dev.ted.jittertravel.application.HotelEmailView;
import dev.ted.jittertravel.application.StayChoice;

import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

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
 * <strong>A cancellation is never matched by Ted's pick</strong>, and recording one "as new" means
 * nothing (slice 2 decisions, 2026-12-02). Its first slot acts on the stay it names (D8): cancel it,
 * match with it once cancelled, or choose between stays sharing its nights. The first slot's labels
 * differ in length, so the template gives the slots fixed widths.
 *
 * @param card         the email in the words every hotel-emails surface uses
 * @param handled      matched or dismissed, which mutes the row
 * @param downloadable whether its delivery is still held in memory, for the Download JSON link
 * @param offersPrompt whether to offer the prompt for writing a handler, and Read again beside it: a
 *                     waiting email no handler read
 * @param stayLine     for a waiting cancellation, which stay it names and in what state; otherwise {@code null},
 *                     and {@code null} too when several stays share its nights, which its action says
 * @param actions      the three slots, in order; empty on a handled row
 * @param outcome      what was done with it, or {@code null} while it waits
 */
public record HotelEmailRow(
        HotelEmailCard card,
        boolean handled,
        String base,
        boolean downloadable,
        boolean offersPrompt,
        StayLine stayLine,
        List<Action> actions,
        Outcome outcome
) {

    public HotelEmailRow {
        actions = List.copyOf(actions);
    }

    /**
     * One action slot: a link, a one-click form, or a slot held empty ({@code href} empty).
     *
     * @param post    a one-click write, drawn as a form so it carries its CSRF token
     * @param danger  red: it cancels a stay, which has no undo in the app
     * @param context a line drawn above the link, saying why it is offered; usually empty
     */
    public record Action(String label, String href, boolean post, boolean danger, String context) {
        static Action link(String label, String href) {
            return new Action(label, href, false, false, "");
        }

        static Action explained(String context, String label, String href) {
            return new Action(label, href, false, false, context);
        }

        static Action cancelling(String label, String href) {
            return new Action(label, href, false, true, "");
        }

        static Action oneClick(String label, String href) {
            return new Action(label, href, true, false, "");
        }

        static Action heldEmpty(String label) {
            return new Action(label, "", false, false, "");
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

    /** A row for an email that is not a cancellation, or one whose stays are not asked about. */
    static HotelEmailRow of(HotelEmailView email, ZoneId zone, boolean downloadable) {
        return of(email, Optional.empty(), zone, downloadable);
    }

    /**
     * @param offer the stays a cancellation names (D8); empty for any other email
     */
    static HotelEmailRow of(HotelEmailView email, Optional<CancellationOffer> offer, ZoneId zone,
                            boolean downloadable) {
        HotelEmailCard card = HotelEmailCard.of(email, zone);
        String base = HotelEmailsController.PAGE + "/" + card.bookingEmailId();
        boolean waitingCancellation = email.waiting() && email.cancellationRead().isPresent();
        return new HotelEmailRow(card, !email.waiting(), base, downloadable,
                !card.recognized() && email.waiting(),
                waitingCancellation ? stayLine(offer) : null,
                actions(email, offer, card, base), outcome(email.outcome(), zone));
    }

    private static List<Action> actions(HotelEmailView email, Optional<CancellationOffer> offer,
                                        HotelEmailCard card, String base) {
        if (!email.waiting()) {
            return List.of();
        }
        Action dismiss = Action.link("Dismiss", base + "/dismiss");
        if (email.cancellationRead().isPresent()) {
            return List.of(cancellationAction(offer, card, base), Action.heldEmpty("Record as new"), dismiss);
        }
        return List.of(Action.link("Match with stay", base + "/link"),
                Action.link("Record as new", "/book-hotel?email=" + card.bookingEmailId()),
                dismiss);
    }

    /**
     * The first slot of a cancellation (D8, mockup {@code docs/mockups/BookingEmailCancellations.html}):
     * cancel the stay it names, match it with that stay when it is already cancelled, choose between
     * stays sharing its nights, or nothing when no stay is named.
     */
    private static Action cancellationAction(Optional<CancellationOffer> offer, HotelEmailCard card, String base) {
        List<StayChoice> stays = offer.map(CancellationOffer::stays).orElse(List.of());
        if (stays.isEmpty()) {
            return Action.heldEmpty("Match with stay");
        }
        if (stays.size() > 1) {
            // The why sits above the link, in its slot, rather than on a line of the email (Ted, 2026-12-02).
            return Action.explained(stays.size() + " stays have these nights", "Choose the matching stay",
                    base + "/choose");
        }
        StayChoice stay = stays.getFirst();
        if (stay.cancelled()) {
            return Action.oneClick("Match with this cancelled stay", matchCancelledHref(base, stay));
        }
        return Action.cancelling(offer.get().byNumber() ? "Cancel this matched stay" : "Match and Cancel this stay",
                cancelHref(stay, card));
    }

    static String cancelHref(StayChoice stay, HotelEmailCard card) {
        return "/booked-hotels/" + stay.hotelBookingId().id() + "/cancel?email=" + card.bookingEmailId();
    }

    static String matchCancelledHref(String base, StayChoice stay) {
        return base + "/match-cancelled?stay=" + stay.hotelBookingId().id();
    }

    /**
     * {@code **Still booked:** Fairfield Westbrook, 9 Dec – 11 Dec 2026}, in the words of
     * {@code docs/mockups/BookingEmailCancellations.html}, its lead in bold.
     */
    public record StayLine(String lead, String rest) {
    }

    private static StayLine stayLine(Optional<CancellationOffer> offer) {
        List<StayChoice> stays = offer.map(CancellationOffer::stays).orElse(List.of());
        if (stays.isEmpty()) {
            return new StayLine("No stay", " has these nights or this confirmation number");
        }
        if (stays.size() > 1) {
            return null; // said above the action instead
        }
        StayChoice stay = stays.getFirst();
        // No "here": Ted found it confusing (2026-12-02).
        String state = stay.cancelled() ? "already marked as cancelled:" : "still booked:";
        String lead = offer.get().byNumber()
                ? Character.toUpperCase(state.charAt(0)) + state.substring(1)
                : "Same nights, " + state;
        return new StayLine(lead, " " + HotelEmailCard.stay(stay));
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
