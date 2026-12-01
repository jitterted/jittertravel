# State machine gaps

A running list of places where a state machine in JitterTravel was not clearly defined: a move or a
state nobody had decided about, so the code decided by accident. Ted is collecting these (started
2026-11-30). Add an entry whenever one is found, fixed or not, in the same change that finds it.

Each entry says which machine, what was undefined, how it surfaced, and where it stands. The
machines themselves are mapped elsewhere. The conference one is `ConferenceStateMachine.md`.

| # | Found | Machine | What was not defined | Status |
| --- | --- | --- | --- | --- |
| 1 | 2026-09-06 | Conference: actions per state | Whether a committed (`GOING`) conference still has talk moves. `ConferenceActions` returned early on `GOING`, reading the two axes as one, so a submitted or invited talk on a conference Ted had a ticket for could never be resolved. | Fixed 2026-09-06. Written up in `ConferenceStateMachine.md`, "The bug this doc exists because of". |
| 2 | 2026-11-30 | Conference: attendance axis | What a withdrawal does to attendance where acceptance is the way in. The auto-drop was defined for `TalkRejected` only. `withdrawn()` kept the commitment on every format, which is right for a call for papers and wrong for `ACCEPTANCE_REQUIRED`: a withdrawn talk is no accepted talk, so there is no going. Surfaced while wording the Record Talk "ground transfers left behind" line, which said only "If the talk was rejected". | Fixed 2026-11-30 in `ConferenceState.withdrawn()`. `TransferEndpointProjector`, which follows only the events that can drop a conference, needed `TalkWithdrawn` too, and `ConferenceLifecyclePropagationTest` caught it. |
| 3 | 2026-11-30 | Conference: actions per state | Whether Ted can buy a ticket while a talk is out with the organizers. The domain allows it (`ConfirmConferenceAttendanceCommand` refuses nothing but a missing conference). But `WATCHING` + `SUBMITTED` offers only Accepted · Rejected · Withdrawn on both the `/conferences` row and the detail page. The three-move budget's rule 3 argued Decline away ("not going means pulling it first"), and nobody asked about *going*. Ted found it trying to record a ticket bought while waiting to hear at a call-for-papers conference. | Open: waiting on how to fit a fourth move into the row. |
| 4 | 2026-11-30 | Conference: actions per state | Whether time is part of the machine. The actions are chosen from commitment, talk state and format only, so Submitted is still offered on `/conferences` after the recorded CFP closing date has passed. | Open: waiting on whether to remove it after the deadline, and where. |
