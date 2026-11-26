# Conference detail page + Change Conference

> **Status: `partial` — slices 1 and 2 shipped (2026-09-04, 2026-09-05); slice 4 folded into
> slice 2; slice 3 brought back as dates only (2026-09-22), the rest of it still deferred.** See
> "Slice 3a" under Slices. Written after Ted asked where the details for a planned conference
> are and whether the gap was tracked. It was not: `Cleanup_Tasks.md` (Deferred) tracks *"No way to
> change a conference"*, which is the **edit** half; nothing named the **view** half at all.

## Slice 3 (Change Conference) is deferred, and that removed most of this plan's hard parts

**Ted, 2026-09-04:** *"the main thing i'd want to change is 'CFP not recorded' for conferences that
now have CFP info available. Seems like that's more a CFP flow than a conference change? if so, we
can defer the 'change' form and only implement the detail view."*

Right, and more strongly than stated: that flow **already exists and is already wired to that exact
state.** `ConferencesRenderer.cfpLine` renders "CFP date unknown" as a link to
`/conferences/{id}/cfp`, and Ted-2026-08-22's own note says the deadline line *is* the affordance
for recording or changing a CFP. Nothing needed building for the case that prompted the question.
(It was invisible — muted text with a hover-only underline — which is why he could not find it;
fixed separately in `628c22d`, and the rule is now in CLAUDE.md.)

**Four of this plan's decisions were only decisions because a change form existed. All dissolve:**

- **Q1** (one page or two) — with no form, `/conferences/{id}` is unambiguously the detail page.
- **Q2** (does a venue-zone change re-stamp a recorded CFP deadline) — no venue change, no trap.
- **D4** (`ConferenceChanged` as a full snapshot silently resetting `format`) — no event.
- **D5** (extending `EnteredLocation` validation to conferences) — the city never becomes typeable.

**What is being deferred is not nothing.** `infoUrl` shipped on `ConferencePlanned` on 2026-08-22,
so **every conference planned before that date carries `infoUrl = ""` with no way to give it one** —
those titles link nowhere, for every viewer. That is real production data, and it is the one
concrete trigger slice 3 has today. **Bring slice 3 back** when Ted hits a moved venue, a wrong
date, or wants one of those links; the plan below is written and still correct.

**Knock-on for the entry points, and it needs deciding before slice 2:** B1 and C1 both recommend an
**edit pencil**, and `CalendarViewBuilder`'s own comment says *"a pencil always means 'edit this
booking'"*. With no change form the pencil would be the app's first lying affordance. Those two
entry points need a different icon, or the title/name link instead. See Q5.

## The problem, in three findings

1. **There is no `/conferences/{conferenceId}`.** Conferences have only action sub-routes —
   `/cfp`, `/confirm`, `/decline`, `/talk`. Flights, hotels, trains and gatherings all answer at
   `/{collection}/{id}`.
2. **The venue is carried and never shown.** `ConferenceView` holds `venueName` and `venueAddress`;
   `ConferencesRenderer` renders neither. The table is Name / Going? / Dates / City / Actions.
   `PlannedGatheringsRenderer` and `PlannedPrivateEventsRenderer` both show their venue name — the
   conference dashboard is the odd one out, and no projector change is needed to fix it. Today the
   only place the venue is visible is `/itinerary`.
3. **A conference is the only planned kind you cannot correct.** No `ChangeConferenceController` to
   match `ChangeGathering`, so name, dates, venue, `format` and `infoUrl` are fixed at plan time.

**And the CFP is legible only in pieces.** The deadline is a sub-line under the name; the submission
URL hides behind the `Submitted` action; `SpeakingStatus`, `ConferenceFormat` and the basis live in
`ConferenceState` and never reach a view *by design* (they are the private half). There is
nowhere that answers "what is going on with this conference" in one look.

---

## What the codebase already decides for us

Read these before proposing anything; three of them close options that look open.

- **`/{collection}/{id}` *is* the change form, everywhere.** `ChangeHotelController`,
  `ChangeFlightController`, `ChangeTrainController` and `ChangeGatheringController` each own the
  `GET` **and** `POST` at `/{collection}/{id}`. **There is no read-only detail page anywhere in this
  app.** So "a detail page" is a new *kind* of surface here, not a missing instance of an existing
  one — which is D1.
- **`/conferences/*` is already `hasRole("OWNER")`** in `SecurityConfig` (single `*` matches one
  segment). A new `/conferences/{id}` route needs **no new matcher** — but it still needs its
  `AuthorizationMatrixTest` row, and that test is the thing that proves the gate, not the config.
- **The Actions column is budgeted for exactly three links.** `ConferencesRenderer` is
  `table-layout: fixed` with a 240px Actions column "budgeted for three of them", and the state
  machine already spends all three (`Submitted · Ticket Bought · Decline`). **A "Details" link
  cannot be appended there** without either a fourth link — which CLAUDE.md's dropdown rule turns
  into a menu — or re-budgeting the column. This kills the obvious answer, so the entry point has
  to come from somewhere else. See Options below.
- **`EntryDetails.Conference` has no `editPath`**, while `Gathering`, `Flight`, `Lodging` and
  `Train` all do; `CalendarViewBuilder.ownerActions` has an explicit `Conference _ -> List.of()`
  arm saying so. Adding one is safe **only** on the owner record: CLAUDE.md's redaction rule 1 says
  an `EntryDetails.Publishable` has no slot for an edit path, and that is what makes the allow-list
  a compiler check. `PublicConference` is a separate record, so this is legal — but it must be said
  out loud and pinned by both redaction tiers, because it is exactly the shape of change that
  erodes the rule.
- **The j2html/Thymeleaf split argues for two pages, not one.** Read-only views are j2html; POST
  forms are Thymeleaf, which keeps renderers clear of CSRF. A combined view+form page has to be
  Thymeleaf throughout, which drags the whole CFP/talk presentation into a template.

---

## Decisions

### D1. Two pages: a j2html detail view at `/conferences/{id}`, a Thymeleaf form at `/conferences/{id}/change`

The house pattern is one page, and this deliberately departs from it. Four reasons, in order of
weight:

1. **The CFP state is the reason the detail page was asked for, and it is read-only.** Deadline,
   submission URL, where the talk stands, the format, the commitment and its basis — none of it is
   editable on this page (each has its own action route already). A form page whose largest section
   is not part of the form is a form page in name only.
2. **The split matches the j2html/Thymeleaf rule** rather than fighting it.
3. **It is the direction the repo is already moving.** `Cleanup_Tasks.md` (Open) carries "split
   every page that combines an Edit and a Cancel form"; Cancel Hotel was split out in `f5971ef`.
   Merging view + edit here would be adding a combined page while another item removes them.
4. **Change Conference is rare; looking one up is not.** Conferences are corrected when a venue
   moves; they are *consulted* whenever Ted wonders what he committed to.

**The cost, stated plainly:** conferences become the only kind where `/{id}` is not the edit form,
so someone reading the routes sees an inconsistency. Accepted, because the alternative is a
Thymeleaf page carrying six read-only panels. **If Ted prefers consistency over this, the fallback
is a single Thymeleaf `/conferences/{id}` with the CFP panel above the form** — say so and it
collapses to one slice.

### D2. The detail page is a *reference* surface, and that decides its contents

CLAUDE.md splits **recording** surfaces (report an act already done; want identification and
consequences only) from **decision-support** surfaces (carry whatever makes the choice answerable).
A detail page is neither: it is the place Ted goes to *re-read what he already recorded*. So the
rule to apply is its parent — **show what identifies the conference and what state it is in; put
nothing here that exists to help him decide, because the deciding happens on the action pages.**

Concretely it carries:

| Section | Fields | Source |
|---|---|---|
| Identity | name (linked to `infoUrl`), venue name, full street address, city, country | `ConferencePlanned` |
| When | start/end as `ZonedTimeTag` in the venue zone, day count | `ConferencePlanned` |
| Attendance | commitment chip (`WATCHING`/`GOING`/`NOT_GOING`), and the **basis** when confirmed | `ConferenceState` |
| Format | `CALL_FOR_PAPERS` / `ACCEPTANCE_REQUIRED` / `OPEN_SPACE`, in words | `ConferencePlanned.format` |
| CFP | see D3 | `CfpOpened` |
| Talk | `SpeakingStatus` in words, and what it means for attendance | `ConferenceState` |
| Actions | the same state-machine links `/conferences` offers, plus **Change** | `ConferencesRenderer.actions` |

**The basis is publishable here and nowhere else.** `AttendanceBasis` is on CLAUDE.md's private
list because it re-states the submission outcome. This page is OWNER-only behind
`hasRole("OWNER")`, so it may show it — but it must reach the page through a **new OWNER-only view
record**, never by adding a field to anything a calendar projector touches. Do not widen
`ConferenceView`'s contract to serve this page if that view is reachable from a calendar path;
check before reusing it.

### D3. The CFP panel answers four distinct absences, and they are not the same

This is the part worth getting right, because `null` means four different things today and the
dashboard already distinguishes two of them:

| State | What the panel says |
|---|---|
| `format` is `OPEN_SPACE` / no CFP concept | "No call for papers — open space format." No deadline row at all. |
| `format` is `CALL_FOR_PAPERS` but no `CfpOpened` recorded | **"CFP not recorded"** — an open question for Ted, with a *Record CFP* link. This is the "go and find the date" case. |
| `CfpOpened` recorded, `closesOn` in the future | "Open — closes {date}, in N days", plus the submission URL as a link if one is recorded. |
| `CfpOpened` recorded, `closesOn` past | "Closed {date}" — and this is where `SpeakingStatus` carries the weight: closed with `NOT_SPEAKING` means the window was missed. |

**`closesOn` is required, so a submission URL cannot exist without a deadline** (`CfpOpened`'s own
javadoc). The panel therefore never has to render a URL with no date, and a test should pin that
rather than leaving it as a happy accident.

**The zone trap, and it is a real one.** `CfpOpened.closesOn` is a `ZonedTimestamp` in the
*conference's venue zone*, derived from the dates already on `ConferencePlanned` — deliberately, so
one conference has one zone. **Changing a conference's venue to another zone therefore leaves a
stored CFP deadline in the old zone**, and nothing recomputes it. See Q2.

### D4. `ConferenceChanged`, a full snapshot, following `GatheringChanged`

Past-tense fact, per the event-naming rule. It carries **every** field of `ConferencePlanned` —
`name`, `startDate`, `endDate`, `venueName`, `venueAddress`, `format`, `infoUrl` — and the
projectors take the last one.

**The full-snapshot trap is live here and has bitten this repo before** (`HotelChanged`'s javadoc
records it for `cancelBy`). Two fields will be silently cleared by an edit unless the form
round-trips them:

- **`format`** — behavioural, non-null, and *not* an obvious thing to put on a change form. If the
  form omits it, every edited conference silently becomes `CALL_FOR_PAPERS`, which for an
  `ACCEPTANCE_REQUIRED` conference changes whether a rejection drops it from the calendar.
- **`infoUrl`** — empties to `""`, and the title stops linking anywhere for every viewer including
  anonymous.

Both must be on the form and asserted by a round-trip test that changes *one* field and checks the
other six survive.

**No schema bump and no upcaster**: this is a new event type, not a change to an existing one.
It needs a **golden sample** in `GoldenEventDeserializationTest` in the same change, per the
standing rule.

### D5. `ChangeConferenceCommand` validates the venue/city pair

CLAUDE.md's `EnteredLocation` rule is wired to the four commands that write a building-plus-city
today, and says explicitly: *"Not wired to gatherings, conferences or private events, which have
the same venue/city exposure; two of their stored events would trip rule 1 today. Extending is a
decision, not a chore."*

**This plan takes that decision for conferences only**, because it is the first time a conference's
city becomes *typeable* — until now it was set once on `/plan-conference`. A conference's city is
compared by `Place`/`ScheduleGapProjector` exactly as a hotel's is, so "Frankfurt (Main) Hbf" in the
city box invents a gap between a city and itself. Rejecting in the **command**, never in the record
(a rule in `ConferencePlanned`'s compact constructor would apply retroactively on replay and stop a
restore dead — that is the whole reason the rule lives where it does).

Needs the three tiers the rule demands: a case in `EnteredLocationTest`, one on
`ChangeConferenceCommand`, and a `@WebMvcTest` asserting both the field error and the rendered
`<span class="error">`.

---

## How you get there — options per surface

Ted asked for options at each place a conference shows up. Every surface below is a place one does.

### 1. `/conferences` — the dashboard *(the primary route in)*

| | Option | For | Against |
|---|---|---|---|
| **A1 ★** | **Conference name links to the detail page; `infoUrl` moves to a small external-link icon beside it** | Matches every other list in the app — a row's name is how you open the row. Costs no column width, and the Actions budget is untouched. Puts the app's own page first and the third-party page second, which is the right precedence for an owner dashboard. | Changes what a familiar link does. The `conf-info-link` styling and its "Open the conference's own page" title move to the icon. |
| A2 | A narrow trailing **chevron/Details column** | Leaves the name link alone. | A new fixed column on a table whose width is already argued out to the pixel; and CLAUDE.md says an action must not move — adding a column shifts Actions. |
| A3 | Whole **row** clickable | Biggest target. | The row contains links (name → infoUrl, up to three actions); nested click targets are exactly what the year overview avoided by having *nothing* inside its link. |
| A4 | Add **Details** to the Actions cell | Consistent with the other moves. | **Rejected on a finding, not a preference:** the column is budgeted for three and the state machine already offers three, so this forces a dropdown — and CLAUDE.md says use one only *above* three choices. |

**Recommendation: A1.** It is the only option that costs no layout.

### 2. `/calendar` — owner and family

| | Option | Notes |
|---|---|---|
| **B1 ★** | **An edit pencil in `ownerActions`**, exactly as lodging, gathering, flight and train have — replacing the explicit `case EntryDetails.Conference _ -> List.of()` arm | Needs `editPath` on `EntryDetails.Conference` (owner record only — see the constraint above). The icon already never moves between rows, so this fills a slot that is reserved rather than adding one. |
| B2 | Conference **title** links to the detail page | Rejected: the title's `infoUrl` link is **public** and shared with the anonymous rendering path. Diverging the title by audience is the "derive a public entry from an owner entry" mistake the allow-list exists to prevent. |
| B3 | Add "Conference details" to the **day menu** | The day menu is *Add …* actions plus "Open itinerary" — it is about the day, not about an entry on it. Wrong menu. |

**Recommendation: B1**, and note the pencil is `isOwner`-gated, so **FAMILY gets nothing** — correct
per CLAUDE.md (a viewer who could never trigger it gets nothing, not a greyed control).

### 3. `/itinerary`

| | Option | Notes |
|---|---|---|
| **C1 ★** | **A pencil beside the title**, exactly as `renderGathering` does today (`editPencil("/planned-gatherings/…", "Edit gathering")`, `isOwner`-gated) | One-line change, an existing pattern, and the itinerary is *already* the only place the venue is visible — so it is where Ted is standing when he wants more. |

**Recommendation: C1.** Lowest-cost entry point in the app, and it makes the conference card match
the gathering card next to it.

### 4. `/schedule-problems`

| | Option | Notes |
|---|---|---|
| D1 | Link the conference name where the report names it ("— for {conferenceName}", "{name} ({city})") | Tempting, but the report's own fix links all carry `?problem=…&from=…` and land on **decision-support** surfaces. A detail page is not a fix. |
| **D2 ★** | **Leave it alone** | The report is about the problem, and its established vocabulary is *fix* links. Adding a non-fix link to a problem card muddies what a link there means. |

**Recommendation: D2** — and if Ted disagrees, it should go through `ProblemFix` so it carries its
problem with it, not as a bare `<a>`.

### 5. The iCal feed's CFP-deadline VEVENT

| | Option | Notes |
|---|---|---|
| E1 | Add a `URL:` property pointing at the detail page, so tapping the CFP alarm on the phone opens it | `ICalWriter` sets no `URL:` today. Genuinely useful — a CFP alarm without a link means "go and find it". |
| **E2 ★** | **Not in this plan** | The detail page is OWNER-only behind a form login, so on a phone the link lands on `/login`. Worth doing *after* someone checks the mobile login story; premature now. |

**Recommendation: E2**, recorded so the idea is not lost.

### 6. The year overview — deliberately not

Its whole vocabulary is three tints and one glyph, and day cells are display-only with no link and
no hover text. Adding a per-entry link is exactly the "show everything, smaller" failure that
CLAUDE.md's zoom-out rule was written against. **No.**

---

## Slices

Each ships on its own and leaves the tree green.

**Slice 1 — the venue on `/conferences`. SHIPPED 2026-09-04 (`b380f0b`).** Under the city, not
beside it and not under the name: the table only just fits at ~820px, so a sixth column would take
width from the fixed Actions column, and the name cell already carries the CFP/talk sub-line. City
stays first because it is what the page is scanned by. A blank venue renders no line at all. No
route, event, projector or schema change, as predicted.

**Slice 2 — the detail page. SHIPPED 2026-09-05.** `ConferenceDetailController`
(`GET /conferences/{id}`) + `ConferenceDetailRenderer` (j2html) + `ConferenceDetailView`, an
OWNER-only record built by `ConferenceProjector.detailById` — the dashboard row plus the one field
it may not carry, `AttendanceBasis`. Unknown or malformed id → `redirect:/conferences`. Five panels
(When / Where / Attendance / Call for papers / Talk) and an actions band. Slice 4 folded in, per the
settled entry-point section below.

Four things worth knowing that the plan above did not predict:

- **`ConferenceActions` was extracted**, because the detail page is the state machine's second
  caller and a second copy is two chances to disagree about which transitions are legal. It carries
  its own `CSS` constant, concatenated by both pages the way `DisclosureMenu.CSS` already is; the
  dashboard keeps `.conf-actions` (its own nowrap layout) and gives up `.conf-action`/`.conf-decline`.
- **The basis/stream precedence is the *opposite* of `ConferenceState.speaking()`'s, and that is
  deliberate.** Mutation-verifying caught it: reading the acceptance first meant a ticket bought
  *before* a talk was accepted rendered "A submitted talk was accepted, which is what committed you",
  which is false — he was already going. The recorded basis wins; the acceptance sentence is the
  fallback for the auto-commit, which writes no confirmation at all.
  `ConferenceDetailRendererTest.aTicketBoughtBeforeATalkWasAcceptedIsStillTheReasonHeIsGoing` pins it.
- **The nav gets this page's own path, not `/conferences`.** Marking the list active renders it as a
  non-link `<span>`, and the nav is how Ted gets back to it.
- **The `AuthorizationMatrixTest` row already existed** and passed while the route 404'd. It now
  guards a real page; its comment says so.

**Slice 3 — Change Conference.** `ConferenceChanged` + golden sample + `ChangeConferenceCommand`
(with D5's validation) + `ChangeConferenceController` (`GET`/`POST /conferences/{id}/change`,
Thymeleaf) + a **Change** link on the detail page. Every projector that folds `ConferencePlanned`
grows a `ConferenceChanged` arm — find them via `EventTypes` and the lifecycle-propagation
scenario pattern, not by grepping.

**Slice 3a — the dates alone. SHIPPED 2026-09-22.** Brought back because DevNexus 2027 moved from
April 5–7 back a week to March 29–31. Ted chose a field-specific **`ConferenceDatesChanged`** over
D4's full snapshot (H1, "as minimal as possible"), which removes D4's trap outright — `format` and
`infoUrl` are not on the event, so an edit cannot reset them — and, with no venue on the form,
Q2 and D5 stay dissolved. What shipped:

- `ConferenceDatesChanged(conferenceId, startDate, endDate)`, additive at schema version 1, with a
  golden sample.
- `ChangeConferenceDatesCommand` + context. **The zone is a decision fact, not a form field**: the
  service folds it off the conference's own `ConferencePlanned`, so a move can never put the
  conference, or a CFP deadline stamped in the same zone, in another one. Refuses a conference that
  is not live (the `OpenCfp` fold: cancelled or declined clears it) and an end before the start.
  **No future gate and no CFP cross-check**, both agreed with Ted: it records what the organizers
  did, and correcting a past conference is legitimate.
- `GET`/`POST /conferences/{id}/dates` (Thymeleaf, `change-conference-dates.html`), prefilled with
  the dates in force, returning to the detail page. **It needed its own `SecurityConfig` matcher** —
  `/conferences/*` matches one segment, so without `/conferences/*/dates` the form would have been
  public. Row added to `AuthorizationMatrixTest`.
- The detail page's **first pencil**, on the When heading, since the dates are the one editable
  thing there. Absent on a dropped conference (state machine beats the affordance rule).
- A `ConferenceDatesChanged` arm in the five read models that hold the days: `ConferenceProjector`
  (list and detail page), `ConferenceCalendarProjector`, `PublicCalendarProjector`,
  `ItineraryProjector`, `ScheduleGapProjector`. The iCal feed and the year overview read those, so
  they follow. Guarded by `ConferenceDatesPropagationTest`, which covers both orders: a move after
  a commitment keeps the commitment, and a commitment after a move keeps the move.
  `ConferenceLifecyclePropagationTest` lists the event as not part of the lifecycle, with that test
  named as its guard.

**Still deferred:** name, venue and `infoUrl`. When one of them comes up, the same H1 argument says
to add another narrow event rather than reviving the snapshot. **Planned 2026-11-26 in
`ChangeConferenceNameVenueLinkPlan.md`**, as three narrow events; nothing built yet.

~~**Slice 4 — the calendar pencil.**~~ **Folded into slice 2 and shipped without a pencil**: a
pencil means edit and there is nothing to edit, so the *title* carries it instead. What shipped is
`detailPath` on `EntryDetails.Conference` (never on `PublicConference`), an audience-aware
`CalendarViewBuilder.titleLink`, and all three tiers — `PublicCalendarProjectorTest`
(`theOwnerPathIntoTheAppNeverReachesAPublicEntry`), `CalendarRedactionSecurityTest`
(`anonymousUserNeverGetsTheOwnerPathIntoTheApp`), plus the family pair
(`familyGetsTheConferencesOwnPageAndNotTheOwnerDetailPath` / `tedGetsTheDetailPathOnTheSameEntry`).

## Tests worth naming in advance

- **`AuthorizationMatrixTest`** rows for both new routes. `/conferences/*` already gates them, which
  is precisely why the matrix row matters — nothing else would notice if that pattern changed.
- **A round-trip test on `ConferenceChanged`** that edits one field and asserts the other six
  survive, `format` and `infoUrl` named explicitly (D4).
- **A CFP panel test per row of D3's table** — four states, four different sentences, driven from
  real events through the real fold. The `CFP not recorded` vs `no CFP exists` pair is the one that
  will be got wrong.
- **`GoldenEventDeserializationTest`** case for `ConferenceChanged`, same change.
- **`ProjectorsDependOnEventsAloneTest`** already covers the new projector if one is added — it
  scans every `*Projector` in `application`, so keep the suffix.

## How you reach the detail page — settled 2026-09-04

**For the OWNER, the conference name links to the detail page. Everywhere: `/conferences`,
`/calendar`, `/itinerary`. For everyone else it goes to `infoUrl`, exactly as today.** The
conference's own page is then reached from the detail page, which carries it. Ted: *"most questions
I have about a conference are probably on the details page"* — the extra click is accepted.

This replaces options A1–A4 and B1–B3 above; **Q5 is dissolved and no new icon is needed.**
Consequences:

- **`/conferences`**: the name links internally, so it drops `target="_blank"`, and it becomes a
  link on **every** row rather than only those with an `infoUrl` — one vocabulary per row, which the
  never-move rule wants. It also answers **Q3**: a dropped conference still shows its name, so it is
  reachable, which is where "why did this drop out?" is answerable anyway.
- **A pencil means edit, and nothing else** (Ted, 2026-09-04 — now a rule in CLAUDE.md). Conferences
  therefore get **no pencil** until Change Conference exists, so **slice 4 folds into slice 2**.
- **`CalendarViewBuilder:369`'s comment must be rewritten** as part of slice 2. It currently asserts
  *"a link on the title always means 'go look at this elsewhere'"* — a rule Ted dropped as
  unjustified: **"best page" is a judgment call, so it is deliberately not a rule.** Say that it is
  not a rule, so nobody re-derives the old one from the code.
- **Hotels are explicitly out of scope** (Ted, 2026-09-04). A hotel's title goes to `mapsUrl` and
  hotels do have `/booked-hotels/{id}`, so the same reasoning would move it — but Ted wants to
  *"better understand how i use the app when heading to my hotel"* first. Do not apply this to
  lodging, flights or trains as a tidy-up.

**Two pieces of plumbing this needs, neither of which was in the original plan:**

- `EntryDetails.Conference` needs a `detailPath`. `EntryDetails.PublicConference` must **not** get
  one — that is the compiler-enforced half.
- `ConferenceItineraryEntry` carries no `conferenceId` at all (`name, venueName, venueAddress,
  dayNumber, totalDays, anchorDateTime, infoUrl`), so the itinerary cannot build the link today.
  Adding it touches the projector that builds the entry and its tests.

**FAMILY will hold a `detailPath` it never renders** — the carry-and-strip pattern CLAUDE.md names.
Accepted, because five records already do this (`Gathering`/`Flight`/`Train`/`Lodging.editPath`,
`GroundTransfer.cancelPath`) and family is not the threat model anonymous is. It needs both
redaction tiers **plus a family test** asserting family gets `infoUrl` and not the detail path.
Whether this should instead be solved with per-role projectors is
`PerRoleReadModelsExploration.md` — Ted wants that explored by **2026-09-08**.

**On D1, and this reframes it:** Ted, 2026-09-04 — *"was never happy about reusing edit pages as a
substitute for a real details page, but it's fine for now."* So the conference detail page is not a
divergence from the house pattern to be tidied away later; it is **the first instance of where the
pattern is going**. Read D1 as precedent, not exception.

## What the review changed — 2026-09-06

Slice 2 was reviewed before push. The one finding worth reading in full is that **`ConferenceActions`
had modelled the two axes as one** — an early return on `GOING` offering nothing but Decline — which
stranded every conference Ted had a ticket for *and* a talk out to. The whole machine, the couplings,
what each state offers, and what the domain refuses are now written down in
**`ConferenceStateMachine.md`**; the bug and the invariant that now guards it are the last section
there.

The other five were smaller and are fixed in the same change: the attendance `basis` was carried
through a decline and never rendered (Q3, above); the controller's `try` covered the projector call
as well as the id parse, so a data problem read as a missing conference; a dropped conference with no
CFP was asked to go and find one while the link was withheld; an open space with a leftover deadline
printed "None" over a row that is still firing iCal reminders — now said out loud on **both** the
detail page and the dashboard, and logged in `Cleanup_Tasks.md` because it is visible but not yet
fixable; and one `isEmpty()` where the house rule is `isBlank()`.

**One finding was rejected.** The review read the detail page's `Speaker` badge as disagreeing with
the calendar's `A Ted Talk`. It does not: it agrees with the **dashboard**, whose javadoc already
argues the split (a calendar entry owns a day column and can afford the playful wording; a chip in a
108px cell cannot). The detail page is the page you reach *from* the dashboard by clicking the name,
so matching that neighbour is the right call. Left as it is.

## D6. The page is laid out by volatility — settled 2026-09-06

The first version of the detail page gave When, Where, Attendance, Call for papers and Talk five
identical bordered panels in an `auto-fit` grid. Ted, on seeing it: *"the conference details layout
makes no sense to me, nothing stands out, all information is treated the same."*

He was right, and the reason is worth keeping. Border, radius, padding and heading style were spent
evenly across all five, so **a street address that has not changed since he typed it carried the same
weight as a talk status that changes every time the organizers write.** Emphasis spent evenly is
emphasis not spent. Four further faults fell out of the same diagnosis: the panels were ordered by
the shape of the record rather than the question; the answer was split four ways (a chip *and* a
panel for going-ness, a badge *and* a panel for speaking, the moves in a band far below both); no
semantic colour, despite the app already having one; and `auto-fit minmax(260px, 1fr)` reflowed
3 → 2 → 1 columns, so a panel sat somewhere different on the iPad than on the desktop.

Four directions were mocked up at 820px — the iPad's portrait width — in one real state. Ted chose
**the live column and the fact rail**:

- **The live column** holds the three things that can change while he is not looking — attendance,
  the talk, the CFP — each a row carrying its state, what that means, and **its own moves**.
- **The fact rail** holds when and where, set small behind a hairline, because it is reference
  rather than news. It still carries the exact clock times: this is the only surface that does.
- **Two fixed grid tracks**, not `auto-fit`, so a row is in the same place on every device.

The three rejected options are worth naming, because each is the right answer to a different
question. *Answer first* (one display-size sentence, moves under it, everything else a quiet
definition list) is the better page if you open this to check one thing and leave — it loses because
composing one sentence from two axes is real branching logic for every combination. *Status band +
two quiet panels* was the hour-long version of the same idea. *The conference's own story* — the
event log as a timeline, newest first — is the most interesting and needs data that is not there:
`ConferenceDetailView` carries no occurrence timestamps, because the projector folds events and keeps
only the result. That one is worth building as a **second** page rather than instead of this one;
history and status are different questions.

**Three decisions inside the choice:**

1. **Each move is filed by the command it posts, not by what it is about.** `/talk` moves belong to
   the talk, `/confirm` and `/decline` to attendance. So "Invitation Accepted" is an *attendance*
   move despite being talk-shaped — it writes `ConferenceAttendanceConfirmed`, and it stays beside
   the Decline that answers the same offer the other way. The talk track's sentence for an
   unanswered invitation therefore reads "An open offer, still unanswered" and deliberately does
   **not** say "say yes below": a spatial instruction is wrong the moment the grid stacks.
2. **No commitment chip in the header** (Ted). The attendance track says "Going" two lines below,
   and saying it twice is what made the header read as decoration. The speaking badge stays,
   because it is genuinely not restated: `speaking()` is derived and can be true while the talk
   track reads "Invited to speak" or even "Nothing submitted".
3. **Colour is the app's existing language, applied to one question**: is this track waiting on
   someone, or settled? Amber for a submitted talk (the organizers hold it), an unanswered
   invitation, an open CFP and an undecided attendance; green for a decided commitment and an
   answered talk; nothing at all where nothing is happening. A dropped conference wears no colour,
   because nothing about it is pending.
4. **A track's state line is the fact Ted acts on, and the reference value goes under it** (Ted,
   2026-09-06). The CFP shipped as `Open until Mon, Sep 14, 2026 at 5:00 PM` emphasised with
   `Closes in 8 days` muted beneath, and that is backwards: *"the 'closes in 8 days' is the primary
   piece of information, the full deadline date should be secondary."* The countdown is what he
   decides on; the timestamp is what he checks once he has. **Generalise it** — the same test
   applies to any track that has both an answer and the number the answer was computed from. Two
   consequences fell out: a closed CFP leads with `Closed` and demotes the timestamp too, which
   keeps every state line in the column a short scannable phrase beside "Going" and "Submitted";
   and a **dropped** conference's deadline leads with the date, because a countdown to a CFP he
   cannot use is not a fact about anything he could do with the time.
5. **The CFP deadline names its zone, and it is the only time on the page that does** (Ted,
   2026-09-06): `Open until Mon, Sep 14, 2026 at 5:00 PM (CEST)`. The conference's own start and end
   answer "when am I there", and the rail states their zone once underneath both; a deadline is a
   cutoff someone else set, and Ted is routinely not in its zone when he is deciding whether he
   still has time — "5:00 PM" alone is a question, and getting it wrong costs the submission. The
   pattern uses `zzz`, which resolves against the **instant**, so a January deadline reads CET and a
   September one CEST; `aDeadlineNamesTheZoneItActuallyFallsIn` asserts the pair, because a
   hard-coded string passes either half alone.

`ConferenceActions` grew a `movesByAxis` for this, and `links` is now composed from it, so the
dashboard's flat row and the detail page's three tracks cannot disagree about what is legal.

## Open questions

**Q1, Q2, Q3 and Q4 are answered or moot.** Q1 dissolved (no form, so `/conferences/{id}` is the
detail page); Q2 cannot arise; Q3 was settled 2026-09-06 (see below); Q4 was already out of scope.
**Q5 is dissolved too** — see "How you reach the detail page" above.

- **Q5 (new, 2026-09-04). What affordance opens the detail page from `/calendar` and `/itinerary`?**
  A pencil means "edit" and there is nothing to edit, so B1/C1 as written are wrong now. Options: an
  info/chevron icon in the same reserved slot; the entry title linking (but a conference title
  already links to its public `infoUrl` on both surfaces, and on the calendar that link is shared
  with the anonymous path, so diverging it by audience is the mistake redaction rule 1 forbids); or
  no calendar/itinerary entry point at all in slice 2, reaching the page only from `/conferences`.
  Whatever is chosen must obey the never-move rule and the new hover rule.
- ~~**Q1. One page or two?**~~ Dissolved by the deferral: there is no second page to separate from.
- **Q2. Does changing a conference's venue zone re-stamp a recorded CFP deadline?** `CfpOpened`
  derives its zone from `ConferencePlanned`'s dates. Three answers: leave it (the deadline silently
  means a different instant), block a zone-changing edit while a CFP is recorded, or emit a fresh
  `CfpOpened` with the same wall-clock time in the new zone. **Leaning the third**, since
  re-recording a CFP is already how a moved deadline is corrected — but it means an edit to one
  aggregate writes a second event, which deserves an explicit yes.
- ~~**Q3. Should `/conferences/{id}` be reachable for a *dropped* conference?**~~ **Yes — answered
  2026-09-06.** A declined conference keeps its detail page: `ConferenceProjector.detailById` finds
  it (only an organizer-cancelled one is gone from the map entirely), and the Attendance panel now
  says **why he was going**, in the past tense, from the `basis` `Tracked` deliberately keeps
  through a decline. That was the point of keeping it, and until the review it was carried and never
  rendered. Note what the panel deliberately does *not* say: "why did it drop out" for a
  rejection-dropped conference is the Talk panel's sentence, and saying it twice would be the page
  arguing with itself. Every action and every CFP link is withheld — the domain refuses each of
  those commands against a conference that is not live — and the CFP panel drops its *prompt* along
  with the link, since asking Ted to go and find a closing date is only a prompt if the page it
  points at would take the answer. The Change form still has to decide whether a dropped conference
  is editable; that stays with slice 3.
- **Q4. Does Change Conference need a Cancel/undo sibling?** `ConferenceCancelled` exists as an
  event but has no owner-facing action (`Future_Feature_Slices.md`). Out of scope here; noted so
  slice 3 does not grow one by accident.
