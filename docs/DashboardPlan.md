# Travel Dashboard Plan

**Status: designing (2026-11-26).** Decisions D1–D16 are settled (Ted); nothing built. Mockup:
`docs/mockups/TravelDashboard.html` (round 4, layout C). Round 1 was rejected because its big
numbers outranked the sub-category names and the types were not grouped clearly; round 2 offered
three layouts and Ted picked C. Round 4 approved 2026-11-26; build design below, nothing built.

I want to see for a range of time (usually over a year, e.g., for 2026):

* Number of conferences attended
* Number of open-space conferences I attended
* Number of conferences where I gave a talk
* Number of gatherings I attended
* Number of gatherings where I spoke
* Number of cities I visited
* Number of countries I visited

## Naming

**TravelDashboard** (Ted, 2026-11-26). `ConferenceDashboard` already exists for the grouped
`/conferences` page. Always say "travel dashboard" in full so the two are never confused.

## Decisions (Ted, 2026-11-26)

- **D1 — Done and coming up are counted separately.** Each count reads like "11 · +2 coming up".
  "Coming up" means committed but not yet ended, judged against the injected `now`. A conference
  that is only being watched (the "Maybe" chip) or has been dropped never counts. A past year
  shows nothing coming up, and a future year shows only what is coming up.
- **D2 — A city is visited when I stayed or attended there.** That means a hotel night, a
  conference venue or a gathering venue. Flight and train arrivals do **not** count, because
  layovers are entered as separate flights and would add every transit airport. Home cities
  (`HomeCities`) are excluded. Countries are the countries of those same cities.
- **D3 — Every number opens the list it counted**, so a miscount is visible (for example
  "Frankfurt (Main)" and "Frankfurt" counted as two cities).
- **D4 — Pick a year with ‹ 2025 | 2026 | 2027 › links. An item counts in the year it starts**,
  in its venue's zone. A conference running Dec 30 to Jan 2 counts in the earlier year.
- **D5 — A private event makes its city visited**, alongside hotel nights, conference venues and
  gathering venues. This page is OWNER-only, so it may read the private event's city. It must
  never be built from `PublicCalendarProjector`.
- **D6 — Named TravelDashboard** (see Naming).
- **D7 — Linked from the home page as a nav card** in `index.html`.
- **D8 — Layout C, with a coloured left edge per type** rather than a tinted background (too much
  colour). One labelled box per count, name and number the same size. Rounds 1 (big-number
  tiles) and 2 (three layouts) are superseded.
- **D10 — Wording:** "Up through 26 Nov" (not "Counted up to today"); the talk count is
  "Gave a Ted Talk" for **both** conferences and gatherings (not "With a talk" / "Where I spoke").
- **D11 — A talk list names each talk's title**, for conferences and gatherings. A conference
  with two talks lists both and still counts once.
  - **Gatherings have it already:** a gathering where Ted speaks is titled with the talk (Ted,
    2026-11-26), so `GatheringPlanned.title` (as changed by `GatheringChanged`) *is* the talk
    title. The gatherings list shows Date · Talk · Venue · City.
  - **Conferences do not, and the dashboard ships without them** (Ted, 2026-11-26). Talk
    titles will come with a fuller CFP-tracking process that records the actual talks submitted;
    the conference list gains a Talk column then. Conference talk titles are on CLAUDE.md's
    private list (submission pipeline): `PublicCalendarProjector` must never read the new field.
- **D9 — "+n coming up" appears only when n > 0.** A city or country counts as coming up only
  if it is new for the year, so Countries usually shows none.

### From the real-data check (Ted, 2026-11-26)

A throwaway script computed the page from the 2026-11-26 production backup (kept out of the repo:
it lists hotel names and private events). What it turned up, and what was decided:

- **D12 — The home country does not count as a country visited; cities in it do.** New York and
  Denver count as cities, the US does not count as a country. `HomeCities` holds names only, so
  the home country needs stating: a `jittertravel.home-country=US` beside `home-cities` in
  `application.properties` (a default in the file, so no Railway variable and no pre-push box).
- **D13 — "If I was there, it counted", however small** (Soltau, North Gower, Lone Tree). Suburbs
  count separately from the city beside them.
- **D14 — Anything not cancelled counts, tentative hotels included.** Private events count toward
  cities and countries (D5), and only there.
- **D15 — Every gathering counts, for now.** Ted wants personal gatherings excluded, but a
  gathering carries no professional/personal marker, so "Rush Fiftysomething" (a concert) counts
  as an attended gathering. Telling them apart is a follow-up (below), not part of this plan.
- **D16 — The dashboard ships before the format fix.** It goes live with Open-space reading 0
  for 2026 until the conferences below are re-marked.

**Data the check found wrong — the page is only as right as these:**

- **Conference format cannot be changed in the app.** SoCraTes UK 2026, SoCraTes Germany,
  Play4Agile and CRN are open-space (Ted) but stored as `CALL_FOR_PAPERS` — the default legacy
  payloads were upcast to. So 2026 shows **0 open-space**. Fixing it needs a new event; note
  `Cleanup_Tasks.md`'s item that a conference re-marked open-space keeps any recorded CFP
  deadline.
- **SoCraTes UK 2026 was never confirmed as attended**, so it is not counted at all. Recording
  Ticket Bought on it is a data-entry fix, not a code change.

## Follow-ups (not part of this plan)

- **Change a conference's format**, so the four conferences above can be re-marked open-space
  (D16). This is the long-pending "SoCraTes/PLoP re-marking" from
  `archived/ConferenceSubmissionTrackingPlan.md`, which also re-marks PLoP as
  `ACCEPTANCE_REQUIRED` (PLoP Conference 2026 is still `CALL_FOR_PAPERS`; PLoP 2027 is already
  right). Searched 2026-11-26: no other doc or code tracks it.
- **Tell personal gatherings from professional ones**, so the travel dashboard can leave a
  concert out (D15). Nothing decided: a field on the gathering, or re-entering personal ones as
  private events, were the two options raised.
- **Conference talk titles**, with fuller CFP tracking (D11).

## Definitions, from existing rules

- **Conference attended:** commitment is `GOING` (`AttendanceCommitment`).
- **Open-space:** `ConferenceFormat.OPEN_SPACE`, as a subset of attended.
- **Talk at a conference:** `ConferenceState.speaking()`, which already requires commitment.
- **Gathering attended:** every `GatheringPlanned`. There is no gathering-cancelled event, so
  nothing removes one.
- **Spoke at a gathering:** `GatheringPlanned.speaking` (as changed by `GatheringChanged`).

- **"Coming up"** (D1): the item has not ended at `now`. One rule for every count, so a
  conference in progress today is still coming up.
- **City visited** (D2, D5, D13, D14): a `GOING` conference's venue, a gathering's location, a
  hotel stay's address, or a private event's location, not cancelled, starting in the year. The
  city is identified by its trimmed, case-insensitive `city` plus `country` (the
  "normalize what is compared" rule), and shown with `CityLabel`. A city in `HomeCities` is
  left out. A city is **coming up** only if *none* of its visits that year has ended (D9).
- **Country visited** (D12): the countries of the visited cities, minus the home country. Coming
  up only if none of its cities is done. Shown with `CityLabel.countryName`.
- **Year** (D4): the start's local date in the item's own zone (a conference's `startDate`, a
  hotel's `checkIn`, a gathering's or private event's `startsAt`).

## Build design (2026-11-26, approved mockup round 4)

### Read model: `TravelDashboardProjector`, built from events alone (R12)

One projector in `application`, registered through `ProjectorBootstrapper` in
`EventSourcingConfig` like every other. It does **not** compose existing read models: none of them
holds all four kinds with the fields needed, and `ProjectorsDependOnEventsAloneTest` forbids
reading one. It shares `ConferenceState` with the three conference projectors, because those are
rules, not a read model, and reusing them is what keeps "attended" and "Gave a Ted Talk" agreeing
with `/conferences` and the calendar.

**What it folds, and what each event does:**

| Event | Effect |
|---|---|
| `ConferencePlanned` | tracks name, dates, venue address, `ConferenceState.planned(format)` |
| `ConferenceDatesChanged` | replaces the dates (which can move it between years) |
| `ConferenceAttendanceConfirmed`, `ConferenceAttendanceDeclined`, `TalkSubmitted`, `TalkAccepted`, `TalkRejected`, `TalkWithdrawn`, `InvitedToSpeak` | move the `ConferenceState`, exactly as `ConferenceCalendarProjector` does |
| `ConferenceCancelled` | removes it |
| `GatheringPlanned`, `GatheringChanged` | tracks title, venue name, location, times, `speaking` (Changed replaces all of it) |
| `HotelBooked`, `HotelChanged` | tracks hotel name, address, check-in/out |
| `HotelBookingCancelled` | removes it |
| `PrivateEventPlanned` | tracks title, location, times |
| `PrivateEventCancelled` | removes it |

`PrivateEventMatchingLocationChanged` is deliberately ignored: it changes what the schedule
*compares*, not where Ted was. Flights, trains and ground transfers are not folded at all (D2).

**The query is per request, because "coming up" depends on `now`:**
`TravelDashboardView year(Year year, Instant now)`. The projector holds facts; the year is
assembled on each call, so a conference crosses from coming up to done with no event and no write
(the `ConferenceDashboard` precedent). Its constructor takes `HomeCities` and the home country,
the way `ScheduleGapProjector` takes `HomeCities`.

**The view, pre-formatted for the renderer** (the house split; no formatting on domain types):

- `TravelDashboardView(Year year, Optional<LocalDate> upThrough, Tally<ConferenceRow> attended,
  Tally<ConferenceRow> openSpace, Tally<ConferenceRow> conferenceTalks,
  Tally<GatheringRow> gatherings, Tally<GatheringRow> gatheringTalks, Tally<CityRow> cities,
  Tally<CountryRow> countries)`. `upThrough` is present only for the current year.
- `Tally<T>(List<T> done, List<T> comingUp)`, rows in start order. The renderer derives the two
  counts from the list sizes, so a number cannot disagree with the list it opens (D3).
- `ConferenceRow(dates, name, city)`, `GatheringRow(date, title, venue, city)`,
  `CityRow(city, firstVisit, countedFrom)`, `CountryRow(country, firstVisit, cities)`, each with a
  `comingUp` flag for the chip. `countedFrom` names the hotel, conference, gathering or private
  event, and is why the page is OWNER-only.

### Configuration

`jittertravel.home-country=US` in `application.properties`, next to `jittertravel.home-cities`.
It is a default in the file, like home cities, so there is **no Railway variable and no
`Pre-Push-Tasks.md` box**. Add a row to `SettingsReporter` beside "Home cities". Blank means "no
home country", and then every country counts.

### The page

- **Route:** `GET /travel-dashboard?year=2026&show=cities`. `TravelDashboardController` does I/O
  only: it parses `year` (missing or unparseable means the current year, from the injected
  `Clock` in the same zone `/calendar` uses for "today"), parses `show`, captures `now`, and hands
  both to the renderer.
- **`show`** is a `TravelDashboardList` enum (`ATTENDED`, `OPEN_SPACE`, `CONFERENCE_TALKS`,
  `GATHERINGS`, `GATHERING_TALKS`, `CITIES`, `COUNTRIES`) with a `fromParam` that maps anything
  else to "nothing open". The list renders inside its own type's block, and its box gets the
  selected border. **Server-rendered, no script**: each box is a link that keeps `year`, and
  Close drops `show`. So there is no `js`-tier test.
- **Renderer:** `TravelDashboardRenderer`, j2html (read-only view), `Page.viewNav`, built from the
  round-4 mockup itself, not from this prose. Its CSS uses the `site.css` tokens plus three edge
  colours for the types, and is inlined through `Page.head` (comments stripped). Rules from
  CLAUDE.md that apply here:
  - a box with 0 and nothing coming up is plain text, not a link (nothing to open);
  - `+n coming up` only when n > 0 (D9);
  - underlines on the box names are permanent (never hover-only);
  - no horizontal page scroll at 820px; only a list table may scroll inside its own container.
- **Nav card** in `index.html`, OWNER-only like the other owner cards, Font Awesome Pro fill icon
  (chart).
- **Security:** `/travel-dashboard` is OWNER in `SecurityConfig` **and** in the `policy()` matrix
  of `AuthorizationMatrixTest`, in the same change (redaction rule 3). Anonymous and family get
  nothing, not a greyed card. `PublicCalendarProjector` is not touched.

### What this view leaves out, named on purpose

Flights, trains and ground transfers (no box; never a "visit"). "Maybe" and dropped
conferences (not even as coming up). Home cities, and the home country as a country. Nights
away, days away, distance flown. A second talk at one conference (counts once). Conference talk
titles, until CFP tracking records them (D11).

### Tests

- **`TravelDashboardProjectorTest`** (plain unit, events in, view out), with boundaries:
  - conferences: going counts; watching, declined, cancelled and rejection-dropped
    (`ACCEPTANCE_REQUIRED`) do not; open-space is a subset; "Gave a Ted Talk" follows
    `ConferenceState.speaking()` (accepted; invited and confirmed on a speaking basis; ticket
    bought after an invitation is *not* a talk);
  - year by local start: a venue-local 31 Dec 23:00 that is 1 Jan in UTC counts in December's
    year; `ConferenceDatesChanged` moves it across years;
  - coming up at the edge: ended one second before `now` is done, ends at `now` is done, ends one
    second after is coming up;
  - cities: `"Hamburg "` and `"hamburg"` are one city; a home city is left out; a cancelled hotel
    or private event does not count, a tentative hotel does; `HotelChanged` moves the city; a city
    visited in March and again in December is done, not coming up;
  - countries: home-country cities count as cities while the country does not; a blank home
    country counts every country.
  - Fixtures use invented names (the repo is public).
- **Lifecycle propagation:** add a `TravelDashboardProjector` case to
  `HotelCancellationPropagationTest`, `PrivateEventCancellationPropagationTest` and
  `CalendarRemovalPropagationTest` (conference cancelled).
- **`TravelDashboardRendererTest`** (plain unit, whole-element assertions): a 0-and-nothing box
  is a `<span>` not an `<a>`; no "coming up" text when n = 0; "Up through" only for the current
  year; the opened list sits in its own block with the selected box; year links keep `show`
  out and box links keep `year` in.
- **`TravelDashboardListTest`** for `fromParam`.
- **`AuthorizationMatrixTest`** row: OWNER 200, FAMILY and anonymous refused.
- **Controller:** one `@WebMvcTest` (`@Tag("spring")`, imports `WebTodayTestConfig`) for the
  year default and a bad `year`. That needs the Spring context only for the mapping.
- Mutation-verify the definitions in the projector; default PIT before commit, `-Ppit-spring`
  narrowed to the controller before push.

### Slices

Each one ships the page a block larger, with its lists, so every number is checkable from the day
it appears (D3).

1. **Conferences block:** projector (conference events only), view, renderer, controller, year
   links, `show`, security, nav card. The page ships with one block.
2. **Gatherings block:** gathering events, two boxes and their lists.
3. **Places block:** hotel and private-event events, `HomeCities`, `home-country`, the
   `SettingsReporter` row, cities and countries with "counted from".

After slice 3, check the real page's lists against the year as Ted remembers it (D3). The
throwaway script from the design check was deliberately not kept (Ted, 2026-11-26): it restated
the rules the projector owns, so a disagreement could not say which side was wrong.
