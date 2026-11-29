# Plan: Home area — places that need no travel and no hotel

> **Status: `done` (slices 1–4, 2026-11-28)** — written 2026-11-27 (Ted). Every question was settled the
> same day: per place, hotel nights banded, label "Home area", fix chips up to three and a menu
> above, configured cities stay in config, `addedAt`/`removedAt` in the payload. The approved
> mockup is `mockups/HomeArea.html` (C2, D1). **Slice 1 built 2026-11-28**: the two events, the
> fold (`HomeCities.including`), and the hotel-night away rule (`ScheduleTimeline.inAHotelOvernight`),
> pinned by `HomeAreaPropagationTest`. **Slice 2 built 2026-11-28**: "Home area" on missing
> hotels (Q9 took it off travel gaps, the same day), the `/home-area/add` page
> (`AddToHomeAreaController`), and the calendar band rule of chips up to three (Q3). **Slice 3
> built 2026-11-28**: `/home-area` with Remove (`HomeAreaController`), linked from the Settings
> home-cities row. **Slice 4 built 2026-11-28**: a gap into home after a break is the trip home
> on the day the trip ended (`ScheduleTimeline.gapsLeaving`/`tripHome`). Checked against the
> 2026-11-26 production backup: no current gap changes; with Redwood Shores added, "Rust →
> Redwood Shores, Mar 4 → Mar 23" becomes "Rust → San Francisco, Mar 4". Its mirror, a gap
> leaving an added place, is named for home too (Q11). **Q12 built 2026-11-28**: a gap into an
> added place within a trip points at home too, and every gap's home end is titled "Home" on the
> problem displays (`ProblemBand.route`). Where Q9 changed it, `mockups/HomeAreaOptionA.html`
> overrides `mockups/HomeArea.html`.

## Context

JavaOne 2027 (event 102 in `jittertravel-backup-production-2026-11-26T193523Z.json`) is at the
Oracle Exec Center, city **"Redwood Shores"**, `locationForMatching` "Redwood Shores", within an easy drive of home. He will sleep at home and
drive. (This repo is public, so the doc says no more than that about where home is.) The schedule does not know that, so
`/schedule-problems` will demand a hotel and two journeys (see probe A below).

The only notion of home today is `jittertravel.home-cities=San Francisco,San Jose,Oakland`
(`application.properties:63`), read into `HomeCities`. A night there needs no bed, and any two home
cities are one place for travel. **Adding towns to that property does not scale** (Ted,
2026-11-27): the Bay Area has dozens of towns he would commute to (San Mateo, Burlingame, San
Carlos, Mountain View, Palo Alto, Sunnyvale, Emeryville, Atherton, Alameda, San Leandro…), plus
places like Redwood Shores that are not towns at all. And a config change needs a deploy.

### Rejected: a 90-minute drive radius

Ted asked whether the app could work this out from drive time. It could, but it shouldn't:

1. **Venues have no coordinates.** JavaOne's address is city, region and country, with an empty
   street and postcode. Every venue would need geocoding through an outside service.
2. **Drive time needs a routing service** (Google Distance Matrix, Mapbox or similar): a new
   dependency, an API key, a Railway variable, and an outside call on the path that builds the
   schedule.
3. **The answer depends on when you leave.** Bay Area drive times double at rush hour, so
   "90 minutes" would be a guess the app presents as fact.
4. **Ted already knows the answer** at the moment the problem appears. The app's job is to record
   it (see "A recording surface needs no decision-support information" in `CLAUDE.md`).

## The nearby-hotel case (probed 2026-11-27)

Ted's position on undo: *"if I decide I want to stay at a hotel nearby, then I just book it, no?"*
The probe checked that against the real `ScheduleGapProjector`. It was a throwaway test, deleted
after the run. The scenario:

- home cities as configured
- a flight landing at SFO on Mar 1 2027
- JavaOne in Redwood Shores, Mar 23–25 2027
- a flight out of SFO on Apr 1
- with and without a Redwood Shores hotel for Mar 22–26.

"Per-event" simulates the per-event fix by treating the conference's venue as home. "Per-place"
simulates it by adding Redwood Shores to the home cities.

| Case | Problems reported | Away band |
|---|---|---|
| A — today, no hotel | SF → Redwood Shores; **missing hotel Mar 23 – Apr 1** (9 nights, carried to the next flight); Redwood Shores → SF | Mar 23 – Apr 1 |
| B — today, hotel booked | SF → Redwood Shores; Redwood Shores → SF; missing hotel Mar 26 – Apr 1 | Mar 22 – Apr 1 |
| **E — per-event, no hotel** | none | none |
| **F — per-event, then hotel booked** | **SF → Redwood Shores *and* Redwood Shores → SF, both on Mar 22–23** | Mar 22–23 only |
| **C — per-place, no hotel** | none | none |
| **D — per-place, then hotel booked** | none | none |

**So "just book it" holds only for the per-place design.** Under per-event, booking the hotel
produces a hotel in a city that isn't home next to a venue that is. The walk reads that as driving
out to the hotel and back home for the conference, and reports both journeys. Fixing that would
need rules for when a booking overrides the per-event fact. Under per-place the hotel just covers
nights that never needed covering, and nothing is reported.

Case A also shows how loud the problem is today: one local conference fills nine nights of amber,
because the walk keeps Ted in Redwood Shores until the next flight.

## Design (recommended)

**The fact is about a place, not an event: "Redwood Shores is in my home area."** It is recorded
from the fix list the first time a place shows up in a problem, so the list grows one tap at a time
and only with places that actually appear in his schedule. That answers the scaling objection:
Ted never types a list, and no deploy is needed.

### D1 — Two events, recorded from the problem report

- `PlaceAddedToHomeArea(String place, Instant addedAt)`
- `PlaceRemovedFromHomeArea(String place, Instant removedAt)`

These are past-tense facts, not CRUD. **`addedAt` and `removedAt` are in the payload** (Ted,
2026-11-27). Nothing displays `addedAt` yet, but a date that is not recorded now can never be
recovered: when
something important happened is recorded in the event itself, because nothing may read the
envelope's insert time (R11, R13). It comes from the injected `Clock` at the controller. Standing
rule from the same day: every new event, or change to one, gets the question "does it need a
timestamp?". `place` is the `Place` value (an address's
`locationForMatching`, or a station's city), normalized through `Place` the way every compared
city is. That keeps event 92's trailing-space bug from coming back.

### D2 — The fix links

| Problem | New fix | Place it records |
|---|---|---|
| `MissingHotel` | **Home area** | `city` |

**Not offered on any `MissingTravel`** (Q9, 2026-11-28). The first version offered it on a gap
with exactly one home end, which is every gap into or out of home: Denver → San Francisco offered
to add Denver. A nearby event leaves Ted in the place overnight, so it raises a missing hotel beside
its gaps, and adding the place from the hotel row clears the gaps too. A gap between two away
places (Lone Tree → Centennial) never had it; its fix is the matching-location override.

**Why per-place needs no cause-linking and per-event does.** A `MissingTravel` knows its two
cities but not which entry raised them (`ProblemFix.java`, the comment on `SchedulingConflict`;
`ProblemCauseLinkingPlan.md`). A per-event fix has to name the event, so it would need that plan
built first, and that plan touches the timeline's core walk. A per-place fix needs only the city
the problem already carries.

The link goes to a small OWNER-only confirmation page (`/home-area/add?place=…`, with the
problem-context banner like every fix target). It does not POST from the report, because the
report never POSTs. **The page lists the problems the tap will clear**, in the report's own
wording, then "A hotel you book there still counts." (mockup C2, Ted 2026-11-27). The list is
`ScheduleGapProjector.problems(now)` narrowed to the ones that place would clear.

### D3 — Where it is read

`ScheduleGapProjector` folds the two events itself, so the rule that a read model is built from
events alone (R12) holds. Its home area is the configured cities plus the added places. That one
set feeds all four answers that care: `missingHotels`, `missingTravel` (through `sameLocation`),
`awayDays` and `homeByLastFactOfDay`.

**The configured property stays**, for two jobs no event replaces:

- `primaryCity()`, the name used when a gap must say "home" out loud
- `ItineraryChangeNews`'s airport equivalence: SFO, SJC and OAK are one origin in a family email.

Neither of those should see an added place. `ItineraryChangeNews` compares airports, and no airport
is in Redwood Shores.

### D4 — Undo is a list with Remove, and it is not red

A misclick on "Home area" would silently clear real problems, and booking a hotel does not
bring them back. That was never the intent, so there needs to be a way back. The way back is an
OWNER-only `/home-area` page that lists the configured cities (read-only, labelled as configured)
and the added places, each added place with a **Remove** button that posts at once, with no
confirmation step (mockup D1, Ted 2026-11-27). Removing records `PlaceRemovedFromHomeArea`, and
adding the place again from the next problem puts it back. Both
directions can be redone inside the app, so neither is red. Nothing stored is destroyed, so there
is no typed word either.

### D5 — Redaction

- The home-area list says roughly where Ted lives. **OWNER-only**, both the page and the fix
  target, added to `SecurityConfig` and the `AuthorizationMatrixTest` matrix in the same change.
- `PublicCalendarProjector` is untouched.
- The **away band is public**, and this removes stripes on days Ted is now known to be home. Fewer
  stripes say less, not more, so it is not a new disclosure. But it changes what strangers see on
  `/calendar`, so it is named here.

### Losses, named

- A place in the home area **never demands a hotel**, whatever the event. A 9pm keynote in
  Sunnyvale that Ted would rather sleep near is his call: he books it, and per probe D nothing
  complains.
- Home-area places are **one place for travel**, like the three airports are today. A daytime
  conference in Redwood Shores and an evening gathering in San Leandro raise no gap between them,
  which is right when he drives.

## Decisions taken (Ted, 2026-11-27)

- **Q1 — Per place.** Probe F settled it; per-event would also have needed cause-linking first.
- **Q2 — A booked stay in the home area is banded as away.** "Away means sleeping away from home",
  and a hotel bed is not home. So probe D's expected away band is **Mar 22–26** (the stay's nights,
  plus checkout day under the existing trailing-day rule), not none. This needs a new rule in
  `ScheduleTimeline.awayDays()`: a night covered by a stay is away even when the walk places it in
  the home area. **It applies to the configured cities too.** A hotel in San Francisco bands as
  away, where today it does not. That is consistent with the rule, and it is visible on the public
  `/calendar`, which is why it is written down.
- **Q3 — It is one more option, and the dropdown rule decides each surface on its own.** Up to
  three fixes are links, and a menu appears only above three or where space is genuinely
  constrained. (Corrected 2026-11-27: the first version of this entry let the problem calendar's
  current "two or more fixes is a menu" behaviour stand in for a decision. Ted: there is room for
  two.)
  - **Missing travel** keeps its three fixes (Q9 took "Home area" off it), so it is three links on
    the list, as before, and three chips on the calendar, where it used to be a menu.
  - **Missing hotel** has two fixes, so it shows **two links on both views**. On the list:
    `Book hotel →` · `Home area →`. On the calendar the band stops being one big link and carries
    **two chips**, each its own link. The chips **wrap** inside the band when they do not fit, and
    that happens on a one-night band (one day column, about 115px on the iPad in portrait): the
    band grows taller rather than turning into a menu. That changed
    `ProblemCalendarViewBuilder.renderBandSegment`, which until slice 2 turned any band with 2+
    fixes into a menu. The rule there is now chips up to three, and a menu above that
    (`ProblemFix.MENU_THRESHOLD`, shared with the list cards).
- **Q4 — Label "Home area"**, the same on both problems. It is shortened from "In my home area" (Ted:
  "of course it's 'my' home area, because I'm the one clicking links").
- **Q5 — The configured cities stay in config.** The home area is the configured cities plus the
  added places. `/home-area` lists the three as read-only "configured" rows, and only added places
  get Remove.
- **Mockup `mockups/HomeArea.html`: C2 and D1** — the confirmation page lists what it clears, and
  Remove is a button that posts at once, recording `removedAt`.

- **Q6 — `PlaceAddedToHomeArea` carries `addedAt` too**, asked under the standing timestamp rule. It
  is recorded but not displayed.

Asked at the start of slice 2 (Ted, 2026-11-28):

- **Q7 — The gap says which end is home.** *Superseded by Q9 the same day, and removed.*
  `MissingTravel` carried a `homeEnd` so `ProblemFix` could offer "Home area" on a gap. With no
  travel fix left to offer it, the field had no reader; the confirmation page's list asks the
  projector's own home area instead.
- **Q8 — The itinerary's "No hotel booked" row gets "Home area" too**, as a second link. It reads
  the same `ProblemFix` mapping as the two report views, and keeping one mapping is the point of
  `ProblemFix`.
- **Q9 — "Home area" on missing hotels only** (option A, mockup `mockups/HomeAreaOptionA.html`).
  Ted: Denver is most certainly not going to be home area, so offering it on Denver → San
  Francisco is noise. Gaps go back to three fixes, which on the calendar are chips rather than a
  menu. Given up: adding a place straight from a gap with no missing hotel beside it, such as a day
  event followed by a flight out the same evening. The Denver *hotel* row still offers it — Q9
  takes it off gaps, not hotels.
- **Q10 — A gap into home after a break leaves the trip as it was.** Found by the mockup
  `mockups/HomeAreaAfterAdd.html`, drawn from real events: with dev2next in Denver, no flight home,
  and JavaOne three weeks later, the report says "Denver → San Francisco, needed by Mar 4". Adding
  Redwood Shores turns that into "Denver → Redwood Shores", Mar 4 → Mar 23: three weeks of amber,
  and a Book flight link prefilled with a place that has no airport. The cause predates the home
  area — `ScheduleTimeline.gapsLeaving` splits a gap across a break only when *neither* end is
  home, so a gap straight into home keeps its whole window — and the home area makes it happen for
  every added place. Ted wants it fixed as its own slice (4).
- **Q11 — A gap leaving an added place is named for home** (Ted, 2026-11-28). Found replaying the
  2026-11-26 production backup with Redwood Shores added: JavaOne is followed six days later by a
  conference in Amsterdam, and the gap read "Redwood Shores → Amsterdam", needed by Mar 31, whose
  Book flight link prefills a town with no airport. It now reads "San Francisco → Amsterdam"
  (`ScheduleTimeline.gapLeaving`, `HomeCities.isAdded`). A configured city such as Oakland keeps
  its own name, being one of home's own and having an airport. `HomeCities` now keeps added places
  apart from configured ones, and `isEmpty()` means "nothing configured". Replayed: no change to
  today's report; with Redwood Shores added, that one gap is the only difference.
- **Q12 — A gap into an added place goes home, and every home end is titled "Home"** (Ted,
  2026-11-28, mockup `mockups/HomeGapTitles.html`). Two changes:
  - *Data:* a gap into an added place within a trip ("Denver → Redwood Shores" when JavaOne is
    two days after dev2next) now points at the primary home city, so Book flight prefills San
    Francisco. Its window is unchanged.
  - *Display:* a gap's home end reads "Home" on the list card and the calendar band
    (`ProblemBand.route`), and so in the fix-page banner and the add page's "This clears" list,
    which reuse that title. Configured cities included: "Potsdam → San Francisco" reads
    "Potsdam → Home", and a gap leaving Oakland reads "Home → …". The gap still carries the city
    for the booking links, and the calendar's grey context labels and the booking forms keep real
    city names.
  - `MissingTravel` carries `homeEnd` again (Q7's approach), set by the timeline, because the
    titles now read it.
  - *Guarded, found in the pre-push review:* with no home city configured, home has no name to
    point at, so an added place keeps its own ("Denver → Redwood Shores"). Without the guard the
    gap read "Denver → " with a blank city for Book flight to prefill.

## Slices

1. **Events and the fold.** `PlaceAddedToHomeArea` / `PlaceRemovedFromHomeArea`, their golden
   samples, the `ScheduleGapProjector` fold, and the Q2 away-band rule. Propagation tests for all
   three read models it reaches (missing travel, missing hotel, away band) on the JavaOne scenario,
   including probe D (hotel booked after, banded Mar 22–26) and the remove-then-problems-return case.
2. **Fix link and confirmation page.** `ProblemFix` rows per D2, `/home-area/add` with the
   problem-context fragment (`TEMPLATE_FOR_PATH`), OWNER-only.
3. **`/home-area` list with Remove**, plus a link from Settings.
4. **A gap into home after a break** (Q10). Across a break of `TRIP_BREAK_NIGHTS`, a gap whose
   arrival is in the home area (configured or added) is reported the way the split's first half is
   today: from the away end to home, named by `primaryCity()`, anchored at the moment the trip
   ended. The hop from home to the home-area place raises nothing, since both are home. Expected:
   the Denver gap reads "Denver → San Francisco, needed by Mar 4" whether or not Redwood Shores is
   home, and the same shape with a gathering in San Francisco itself loses its long band. Pinned
   first by a failing test on the scenario from `mockups/HomeAreaAfterAdd.html`. It touches the
   core walk, so `ScheduleProblemsAcceptanceTest` and the trip-break tests in
   `ScheduleGapProjectorTest` are the ones to watch. Once it lands,
   `ScheduleGapProjector.clearedByAddingToHomeArea`'s javadoc loses its known exception.

The mockup is `mockups/HomeArea.html`, and it is the spec for slices 2 and 3, except where Q9
took "Home area" off travel gaps: there `mockups/HomeAreaOptionA.html` is the spec.
