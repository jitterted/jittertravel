package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.AttendanceCommitment;
import dev.ted.jittertravel.domain.AttendanceBasis;
import dev.ted.jittertravel.domain.ConferenceFormat;
import dev.ted.jittertravel.domain.ConferenceId;
import dev.ted.jittertravel.domain.SpeakingStatus;
import j2html.tags.DomContent;

import java.util.ArrayList;
import java.util.List;

import static j2html.TagCreator.a;

/**
 * The moves one conference offers right now, in one place because two surfaces offer them: the
 * {@code /conferences} dashboard row and the conference's own detail page. It lived on
 * {@code ConferencesRenderer} until the detail page arrived and made it a second copy waiting to
 * drift — and drifting here would mean two pages disagreeing about which transitions are legal.
 * <p>
 * <strong>The state machine decides what is offered, and an inapplicable move is absent rather than
 * greyed.</strong> That is the deliberate exception to CLAUDE.md's "an unavailable action is shown
 * disabled, with the reason", taken with Ted on 2026-08-22: that rule is about an action that has
 * been or will be available to this viewer, while most moves here are not merely unavailable-for-now
 * but meaningless — "Accepted" on a conference nothing was submitted to names an event that could
 * never be true. Recording the CFP deadline is deliberately <em>not</em> a move: a closing date is a
 * property of the conference, and keeping it out is what lets every state fit in three actions.
 * <p>
 * <strong>Two axes, and committing does not close the other one.</strong> A conference moves on an
 * attendance axis and a talk axis independently — {@code ConferenceState.submitted()} and
 * {@code invited()} both carry the commitment through untouched — so {@code GOING} is not a terminal
 * state. Ted buys an early-bird ticket, then submits; the organizers ask him to keynote something he
 * was already attending. The talk-side moves are therefore chosen by {@code speakingStatus} alone,
 * and {@code commitment} only decides whether the attendance-side ones (Ticket Bought, Invitation
 * Accepted, Decline) are still worth offering. Reading it the other way round — an early return on
 * {@code GOING} that offered nothing but Decline — is how this shipped on 2026-09-06 and it stranded
 * every conference Ted had a ticket for and a talk out to: no surface could record the acceptance,
 * and the badge for a talk he actually gave could never be earned. See
 * {@code docs/ConferenceStateMachine.md}.
 * <p>
 * <strong>No axis offers more than three</strong>, which is what keeps these links rather than a
 * menu (CLAUDE.md's dropdown rule) and what lets the dashboard's Actions column be a fixed 240px:
 * the dashboard draws the talk moves on one line and the attendance moves on the next (Ted,
 * 2026-11-30), so the budget is per line. {@code ConferenceActionsTest} pins it. It was three per
 * <em>state</em> until then, and that is what left Ticket Bought off a call-for-papers conference
 * with a talk out (docs/StateMachineGaps.md, #3). {@code SUBMITTED} still drops Decline — see the
 * comment there.
 * <p>
 * <strong>Time enters in one place</strong>: once the recorded CFP's closing day has passed,
 * Submitted is no longer offered here (Ted, 2026-11-30, #4). The Record Talk page still offers it,
 * because recording lags the act, and the detail page's standing "Record talk news" link reaches it.
 * <p>
 * Every action is a link to a page that hosts the actual POST form, never a POST from here — this
 * is j2html, and the project keeps POST forms in Thymeleaf so renderers stay clear of Spring's CSRF
 * plumbing. The link carries the choice, so the page opens with it already selected and the second
 * click is a confirmation rather than a decision.
 * <p>
 * The labels are past tense, because that is what this app does: it records what has already
 * happened in the world. "Ticket Bought", not "Buy ticket" (Ted, 2026-08-22).
 */
public final class ConferenceActions {

    /**
     * The two link styles, shared by both callers so a move looks the same wherever it is offered.
     * Layout is <em>not</em> here: the dashboard packs these into a fixed column, one line per axis,
     * and the detail page puts each axis's moves on its own track, which is each page's business.
     */
    public static final String CSS = """
            /* Action labels are nowrap units, and each line of the dashboard's 240px column is
               budgeted for three of them — the reason they are one or two short words. */
            .conf-action { color: var(--accent-color); text-decoration: none; white-space: nowrap; font-size: 0.8125rem; }
            .conf-action:hover { text-decoration: underline; }
            .conf-decline { color: #b00; text-decoration: none; white-space: nowrap; font-size: 0.8125rem; }
            .conf-decline:hover { text-decoration: underline; }
            """;

    private ConferenceActions() {
    }

    /**
     * The legal moves split by the axis each one moves — the talk's, and attendance's. Both surfaces
     * keep the split: the detail page puts each move on the track of the state it changes, and the
     * dashboard row draws the talk moves on its first line and the attendance moves on its second.
     * <p>
     * <strong>Classified by the command a move posts, not by what it is about.</strong> The
     * {@code /talk} moves are the talk's; {@code /confirm} and {@code /decline} are attendance's.
     * That is why "Invitation Accepted" is an <em>attendance</em> move despite being talk-shaped: it
     * writes {@code ConferenceAttendanceConfirmed}, so the row it changes is the row it belongs on,
     * and it stays beside the Decline that is the other answer to the same offer.
     */
    public record Moves(List<DomContent> talk, List<DomContent> attendance) {
    }

    /**
     * @param cfpClosingDayPassed whether the recorded CFP's closing day is over in its own zone
     *                            ({@code CfpDeadlineView.cfpClosingDayPassed}); false when no
     *                            deadline is recorded, since then nothing says submitting is over.
     */
    public static Moves movesByAxis(ConferenceId conferenceId,
                                    AttendanceCommitment commitment,
                                    SpeakingStatus speakingStatus,
                                    ConferenceFormat format,
                                    boolean cfpClosingDayPassed) {
        String base = "/conferences/" + conferenceId.id();
        List<DomContent> talk = new ArrayList<>();
        List<DomContent> attendance = new ArrayList<>();
        // A dropped conference has no live action: the domain refuses every command against a
        // declined conference, so there is nothing here that could be triggered — not even in a
        // disabled form, which would promise a capability that does not exist. Going after all
        // means planning it again.
        if (commitment == AttendanceCommitment.NOT_GOING) {
            return new Moves(List.of(), List.of());
        }
        boolean committed = commitment == AttendanceCommitment.GOING;
        switch (speakingStatus) {
            // Submitted and waiting: what the organizers say, and pulling it. Decline is
            // deliberately absent: while a talk is out with the organizers, not going means
            // pulling it first, whether or not a ticket is already bought. Going is another matter
            // (#3): at a call for papers Ted may buy a ticket while he waits to hear. Not where
            // acceptance is the way in, where a ticket does not get him in.
            case SUBMITTED -> {
                talk.add(talkLink(base, TalkOutcome.ACCEPTED, "Accepted",
                        committed ? "They said yes."
                                  : "They said yes. This also records that you are going."));
                talk.add(talkLink(base, TalkOutcome.REJECTED, "Rejected", "They said no."));
                talk.add(talkLink(base, TalkOutcome.WITHDRAWN, "Withdrawn", "You pulled it."));
                if (!committed && format == ConferenceFormat.CALL_FOR_PAPERS) {
                    attendance.add(confirmLink(base, AttendanceBasis.TICKET_PURCHASED, "Ticket Bought",
                            "Going as an attendee, whatever they say."));
                }
            }
            // An open offer. Saying yes is a confirmation naming the invitation as the reason,
            // which is what separates speaking there from merely attending — so it is still the
            // move on a conference Ted was already attending on a bought ticket, where it is what
            // turns an attendee into a speaker.
            case INVITED -> {
                attendance.add(confirmLink(base, AttendanceBasis.SPEAKING_INVITED, "Invitation Accepted",
                        committed ? "Say yes. You were already going; now you are speaking."
                                  : "Say yes: you are going, and you are speaking."));
                attendance.add(declineLink(base));
            }
            // Turned down. Buying a ticket anyway is the go-anyway case, and only where he is not
            // already going: on an ACCEPTANCE_REQUIRED conference a rejection drops it outright,
            // so this state is a CALL_FOR_PAPERS one.
            case REJECTED -> {
                if (!committed) {
                    attendance.add(confirmLink(base, AttendanceBasis.TICKET_PURCHASED, "Ticket Bought",
                            "Going as an attendee after all."));
                }
                attendance.add(declineLink(base));
            }
            // Nothing outstanding: submitting is on the table again wherever there is a CFP, and
            // that is independent of attending — a ticket bought early does not stop him
            // submitting, and the CFP panel offers the submission page in exactly these two states.
            // Until the CFP's closing day is over (#4); a submission recorded late goes through
            // the Record Talk page instead.
            case NOT_SPEAKING, WITHDRAWN -> {
                if (format != ConferenceFormat.OPEN_SPACE && !cfpClosingDayPassed) {
                    talk.add(talkLink(base, TalkOutcome.SUBMITTED, "Submitted",
                            "Record that you submitted a talk."));
                }
                if (!committed) {
                    attendance.add(confirmLink(base, AttendanceBasis.TICKET_PURCHASED, "Ticket Bought",
                            "Going as an attendee."));
                }
                attendance.add(declineLink(base));
            }
            // A talk in the program. Accepting commits attendance on its own, so this state is
            // always GOING; pulling the talk is the one talk-side move left. It changes nothing
            // about attending, which is why Decline is still beside it, except where acceptance
            // was the way in: there it drops the conference, and the title says so.
            case ACCEPTED -> {
                talk.add(talkLink(base, TalkOutcome.WITHDRAWN, "Withdrawn",
                        format == ConferenceFormat.ACCEPTANCE_REQUIRED
                                ? "Record that you pulled your talk. Acceptance was the way in, so you are no longer going."
                                : "Record that you pulled your talk. You are still going."));
                attendance.add(declineLink(base));
            }
        }
        return new Moves(List.copyOf(talk), List.copyOf(attendance));
    }

    private static DomContent talkLink(String base, TalkOutcome outcome, String label, String title) {
        return a(label).withClass("conf-action")
                       .withTitle(title)
                       .withHref(base + "/talk?outcome=" + outcome.name());
    }

    private static DomContent confirmLink(String base, AttendanceBasis basis, String label, String title) {
        return a(label).withClass("conf-action")
                       .withTitle(title)
                       .withHref(base + "/confirm?basis=" + basis.name());
    }

    private static DomContent declineLink(String base) {
        return a("Decline").withClass("conf-decline")
                           .withTitle("Record that you are not going.")
                           .withHref(base + "/decline");
    }
}
