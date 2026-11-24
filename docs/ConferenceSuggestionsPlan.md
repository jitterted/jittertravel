# Conference Suggestions from developers.events — Plan

Status: **draft, nothing built** (2026-11-24). Decisions below marked *(Ted)* were agreed in the
planning session. Open questions are at the end.

## Goal

A daily fetch of the [developers.events](https://developers.events/) agenda (built from
[scraly/developers-conferences-agenda](https://github.com/scraly/developers-conferences-agenda))
fills an OWNER-only **suggestions list**. Nothing is ever planned automatically. From each row Ted
either **dismisses** it or **plans** it, landing on `/plan-conference` already filled in, and then
on Open CFP already filled in. Each row shows **potential conflicts** with what is already on the
calendar.

## The source, as measured on 2026-11-24

- `https://developers.events/all-events.json`: 3.8 MB, 6,871 conferences, **623 in the future**.
  `all-cfps.json`: 4,124 CFPs, 207 still open. The events file carries each CFP inline
  (`cfp.link`, `cfp.until`, `cfp.untilDate`), so **one file is enough**.
- Per entry: `name`, `date` (one or two epoch-ms values, midnight UTC, i.e. **date-only, no
  zone**), `hyperlink`, `city` (US entries carry the state: `"Austin, TX"`), `country` (free-text
  English names: `"USA"`, `"UK"`, `"Online"`), `tags` (`{key, value}`: `topic`, `tech`,
  `language`), `misc` (raw HTML), `status`.
- **No stable id.** Name, dates and URL can all change upstream.
- **No venue name.** Ted types that one.
- Content license is **CC BY-NC 4.0**: personal use is fine, and the page credits
  developers.events with a link.
- **Untrusted input.** `misc` is HTML and is never read. Every string is rendered escaped. A URL
  is kept only if it is `http`/`https`, otherwise it is stored as `""`.

## Decisions

### D1. Daily scheduled fetch, recorded as delta events *(Ted)*

The first `@Scheduled` job in the app. An infrastructure `DevelopersEventsFeed` (plain
`java.net.http.HttpClient` plus the Jackson the app already has, **no new dependency**) fetches
and parses the feed. The application service `ConferenceListingSync` passes the parsed listings
and `now` to a command through `CommandExecutor.execute`.

- **R1:** "is this listing new or changed?" is an automated decision. The command decides from a
  fold of `eventsForDecision()` (a sync source, R3), never from the suggestions projector.
- **Only future listings** are recorded. Past ones are skipped on the first run and never revisited.
- **Replay and restore never fetch.** The job is a timer, not a subscriber, so nothing that
  replays events can trigger it. Read-only mode makes `CommandExecutor` throw, and the job logs it
  and records nothing.
- **A failed fetch records nothing.** It is logged. The page's "last checked" line comes from the
  last `ConferenceListingsChecked` event, so a run of failures shows up as a stale date.
- The fetch URL sends no personal data. It is a plain GET with a generic User-Agent.

### D2. Events

All new, so each one gets a golden sample in `GoldenEventDeserializationTest` in the same change.
Dates are `LocalDate`, because the source has no zone and inventing one at ingest would be a guess
stored as a fact. The zone is resolved later, at prefill time, when Ted can see and correct it.

| Event | Payload | When |
|---|---|---|
| `ConferenceListingDiscovered` | `listingKey, name, startDate, endDate, city, country, infoUrl, cfpUrl, cfpClosesOn (nullable), tags, discoveredAt` | key not seen before |
| `ConferenceListingDatesChanged` | `listingKey, startDate, endDate` | dates differ |
| `ConferenceListingCfpChanged` | `listingKey, cfpUrl, cfpClosesOn` | CFP link or deadline differ |
| `ConferenceListingDetailsChanged` | `listingKey, name, city, country, infoUrl, tags` | any of those differ |
| `ConferenceListingDelisted` | `listingKey, delistedAt` | a future listing vanished from the feed |
| `ConferenceListingsChecked` | `checkedAt, listingCount` | every successful run, even with no changes |
| `ConferenceSuggestionDismissed` | `listingKey, dismissedAt` | Ted dismisses a row |
| `ConferenceSuggestionPlanned` | `listingKey, conferenceId` | appended in the **same command** as `ConferencePlanned`, when the plan form came from a suggestion |

Fine-grained changes per H1. `ConferencePlanned`'s shape is **not** touched (R7). The link from
suggestion to conference is its own event.

**Listing key:** the `hyperlink` normalized (lower-case host, `www.` and trailing `/` dropped,
scheme dropped) plus the start year, e.g. `craft-conf.com|2027`. The year matters because many
conferences reuse one URL every year. Accepted cost: a conference that changes its URL comes back
once as a new suggestion.

### D3. Filtering is done at read time, against settings that are events *(Ted)*

Per H8, the projector maintains **every** recorded listing. The filter narrows it at read time,
so changing a setting brings back listings recorded long ago with no refetch.

A row is shown when **all** of these hold:

1. **Open CFP:** `cfpClosesOn` is today or later, in the zone the region filter resolves for the
   listing. *(Ted)*
2. **Region:** the listing's region is one Ted has selected. **Online is a region you can pick**,
   selected by default. *(Ted)*
3. **Tags:** *(Ted)*
   - it carries an **include** tag → shown, whatever else it carries (`[python, java]` is shown);
   - otherwise it carries an **exclude** tag → hidden (`[python, typescript]` is hidden);
   - otherwise → shown (`[cloud, ai]` and untagged conferences are shown).
   Matching is on the tag `value`, case-insensitive, whatever the `key`.
4. **Not dismissed, not planned, not delisted.**

Settings events, edited on the suggestions page *(Ted)*:
`ConferenceInterestTagIncluded(tag)`, `ConferenceInterestTagExcluded(tag)`,
`ConferenceInterestTagCleared(tag)` (one tag has one polarity at a time, so moving `python`
from include to exclude is one event), `ConferenceRegionSelected(region)`,
`ConferenceRegionDeselected(region)`.

Regions need a curated `country → region` table in `domain` (allowed by "a curated in-memory table
is data, not I/O"). The same table maps the source's English country names to the ISO codes the
place picker uses (`USA` → `US`, `UK` → `GB`). A name it does not know leaves the region as
"Unknown". That region is always shown, so a missing table entry is visible rather than silently
filtered out.

### D4. Conflicts: overlap ± 1 travel day *(Ted)*

A row's conflict window is `startDate − 1` through `endDate + 1`. Any owner calendar entry
(conference, gathering, private event, flight, train, hotel, ground transfer) with a local day in
that window is a potential conflict. It renders as a **warning-amber** marker naming the entry
and its date (problem colouring beats taxonomy). A clash on the conference's own days and a clash
on a travel day are distinguished in words ("same days" / "day before"), not by colour.

**R12:** the suggestions projector never reads the calendar. The two are composed a layer up, in
a `ConferenceSuggestionsAggregator` (or the controller) reading `CalendarAggregator` (the owner
model) alongside the suggestions read model.

### D5. Plan with prefill → then Open CFP with prefill *(Ted)*

The **Plan** link goes to `/plan-conference?listing=<key>`. The controller looks the key up in the
suggestions read model (fine for a *prefill*: Ted reviews it, nothing is decided) and fills name,
start/end date, city, country (as a code), `infoUrl`, and format `CALL_FOR_PAPERS`. Venue name is
left blank. The zone comes from the existing resolvers via the place picker, so Ted sees it.

The submit carries `listing` as a hidden field. `PlanConferenceCommand` then also emits
`ConferenceSuggestionPlanned`. After a successful plan from a suggestion that has a CFP, the
redirect goes to Open CFP for the new conference with `closesOn` and `submissionUrl` prefilled.
Two submits, no new combined command.

`/plan-conference` is a **decision-support** surface when it comes from a suggestion, so a small
banner ("From developers.events: <name>, <city>") is in keeping with the rules. It is not a
recording surface.

### D6. Surface and security

- Route: `/conference-suggestions` (GET) plus POSTs for dismiss and the settings. **OWNER-only**,
  added to `SecurityConfig` **and** `AuthorizationMatrixTest.policy()` in the same change.
- No public or family surface reads any of this, and `PublicCalendarProjector` does not change. A
  suggestion is not something Ted has planned. Listing events are deliberately not folded there,
  and its omission rule keeps them out.
- Dismiss is **not destructive** (an appended event, recoverable with an "undo dismiss" or a
  "show dismissed" toggle), so it gets no typed word and no red.
- Row actions: **Plan** · **Dismiss**, two links that never move. No dropdown.
- A nav card on `index.html`, OWNER-only.

## Losses, named (zoomed-out rule)

The list deliberately does **not** show: `misc`, `status`, `closedCaptions`, `scholarship`,
`sponsoringBadge`, CFP talk durations, and the full tag list (only the tags that matched a filter
are shown, plus a count of the rest). Each one either answers no "do I want to go?" question or
lives on the conference's own site, one click away.

## Slices

1. **Feed parsing** (infrastructure, unit-tested against a trimmed copy of the real JSON) plus the
   listing key and URL sanitizing.
2. **Record listings:** command, delta decision, the six listing events, golden samples. No UI yet.
3. **Scheduler** wiring plus `ConferenceListingsChecked`.
4. **Suggestions page**, read only: projector, open-CFP filter, conflicts. **Mockups first.**
5. **Dismiss.**
6. **Filter settings:** regions plus include/exclude tags, with their events and UI.
7. **Plan with prefill → Open CFP with prefill**, plus `ConferenceSuggestionPlanned`.

## Open questions

1. **Which regions?** Proposal: Europe, North America, Latin America, Asia, Oceania, Africa,
   Middle East, Online. Default selection?
2. **Initial tag settings:** start with include `java` and exclude `python`, `typescript`, or
   start empty?
3. **What time of day** the job runs (and in which zone), and whether a "Check now" button is
   wanted too (handy for testing on the iPad).
4. **Delisted rows:** silently drop from the list (proposal), or show "no longer listed" if it had
   already been seen?
5. **Already planned by hand:** a conference Ted planned before this feature (or without the
   link) will still appear as a suggestion. Hide it when an existing conference has the same
   normalized `infoUrl` and an overlapping date (proposal), or leave it for Ted to dismiss?
