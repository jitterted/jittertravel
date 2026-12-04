# Nav Status Bar — the top nav says when something needs attention

**Status: `open` — stub written 2026-12-03 (Ted); nothing decided beyond the scope below, nothing
built. Needs a mockup of every state before any code.**

## Why

Ted rarely opens the home page: he lives on `/calendar` and moves around with the nav bar
(`Page.viewNav`), 2026-12-02. Every "something needs attention" signal the app has today is on the
home page, so he mostly does not see them. `GeneralController` puts five there:

| Signal | Today |
|---|---|
| Read-only mode | `readonly-banner` on `index.html` |
| Commands still pending | `pending-banner`, `persister.countPendingCommands()` |
| Post-deploy tasks outstanding | `oneOffTasks.outstanding()` |
| Schedule problems | `scheduleProblemCount`, the home card |
| Hotel emails waiting | `hotelEmailsProjector.waitingCount()`, the home card (`/hotel-emails` has no nav link at all) |

And slice 3 of `BookingEmailReconciliationPlan.md` adds a sixth that has no home anywhere: **the
morning reminder email was parked or its send is unconfirmed** (O9). Slice 3 shows it on Settings
only, beside the Brevo key, until this bar exists (Ted, 2026-12-03); this bar is meant to be where
it is actually seen.

## The scope line: Schedule Problems is for the schedule

Raised by Ted, 2026-12-03, and the reason this plan exists rather than one more section on
`/schedule-problems`. That page answers "is my travel plan wrong somewhere?". A waiting hotel email
(D7) and a stay cancelled by email (D8) pass that test — each is a stay the app may have wrong. "The
reminder email did not go out", read-only mode and a pending command do not: they are the app
reporting on itself. **Operational state goes in the status bar, never in Schedule Problems.**

## The coupling question, asked first — it reverted the last attempt

A state-aware Schedule Problems nav link was built and **reverted on 2026-08-18** (see
`Cleanup_Tasks.md`, the shared nav bar entry): showing it only when problems existed meant threading a
`hasScheduleProblems` flag through `Page.viewNav` and all eight view renderers, and injecting
`ScheduleGapProjector` into seven controllers with no other interest in it. Ted's call: too much
coupling, test setup and constructor noise for the gain (memory: weigh coupling against UX gain).
A status bar fed the same way multiplies that by every source in the table above.

**The shape floated 2026-12-03, not yet agreed: the bar fetches its own status.** `Page.viewNav`
renders an empty slot and a few lines of script; the script asks one OWNER-only endpoint (say
`GET /status`) what to show and fills the slot. Only that endpoint knows the sources, so a new
source touches one class, and no renderer or controller changes. What it costs:

- one more request per page view, and the bar filling in a moment after the page;
- an inline script, so a `js`-tier test, and its comments ship (CLAUDE.md, "A comment never reaches
  the browser" — the script must not name a private surface);
- the Thymeleaf form pages have their own breadcrumb, not `Page.viewNav`, so they get no bar unless
  the "one common `<head>` and nav bar" cleanup item lands first or alongside.

The alternative to weigh against it is a server-side value supplied once per request (an advice or a
request-scoped bean) that `Page.viewNav` reads — no extra request, but j2html renderers are static and
take what they are passed, which is where the August coupling came from.

## Constraints already known

- **OWNER only, and hidden — not greyed — for anyone else.** For anonymous and FAMILY viewers the
  slot and the script are not rendered at all: a greyed or empty status slot on the anonymous
  `/calendar` tells a stranger the surface exists (CLAUDE.md, "Action affordances", the split about
  authorization; and the redaction rules, which win).
- **`/status` is a new route**, so it goes into `SecurityConfig` as OWNER-only and into the
  `policy()` matrix of `AuthorizationMatrixTest` in the same change (redaction rule 3).
- **No hover-only affordance**: the iPad has no pointer. Whatever marks a signal is visible at rest.
- **Problem colouring**: amber for something to look at; **red only for something irreversible**
  (CLAUDE.md, "Destructive actions"). Read-only mode and a parked reminder are both recoverable.
- **The iPad viewport is 820 px wide**; the nav already wraps. No horizontal scrolling, ever.
- **Zooming out is lossy on purpose**: the bar is a summary — a count or a word and a link to where
  the detail lives, never the detail itself.

## Open questions

1. Fetch-its-own-status or a per-request server value (above). Ask Ted with both costs named.
2. Which of the six signals go on the bar, and does the home page keep its banners and cards or lose
   them once the bar carries them?
3. What a signal looks like: a count on an existing nav link (Schedule Problems 3), a separate chip,
   or a strip under the bar. Mockup, options side by side.
4. Does `/hotel-emails` get a nav link of its own?
5. Does a family-email send failure (`family.notification.failed`, invisible today) join the
   parked-reminder signal?
