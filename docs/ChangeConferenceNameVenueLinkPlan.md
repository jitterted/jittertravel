# Change a conference's name, venue and link — Plan

*Status: planned 2026-11-26 (Ted), mockup approved the same day, nothing built. This is the rest of slice 3 in
`ConferenceDetailAndChangePlan.md`. Slice 3a (the dates) shipped 2026-09-22 as
`ConferenceDatesChanged`. This plan follows that one's H1 argument: one narrow event per fact,
never the full-snapshot `ConferenceChanged` that plan's D4 described.*

**It builds after `GroundTransferEndpointReferencesPlan.md`** (Ted, 2026-11-26). See D6.

## Why now

The concrete trigger is `infoUrl`. Every conference planned before 2026-08-22 has `infoUrl = ""`,
so its title links nowhere for every viewer, the anonymous calendar included, and nothing in the
app can give it a link. A renamed conference and a moved venue are the same kind of gap: name,
venue and link are fixed when the conference is planned.

## Decisions (Ted, 2026-11-26)

| #  | Decision |
|----|----------|
| D1 | **Three events, one fact each:** `ConferenceRenamed`, `ConferenceInfoUrlChanged`, `ConferenceVenueChanged`. A change form can never reset `format` or the dates, because none of these events carries them. |
| D2 | **A pencil per panel on the detail page**, the same pattern as the dates. A pencil beside the `h1` opens **Name + link** (`/conferences/{id}/name`). A pencil on the **Where** heading opens **Venue** (`/conferences/{id}/venue`). The dates pencil on **When** is unchanged. |
| D3 | **A form records only what changed.** The command compares each field with the conference's current value and emits an event only for a field that differs. Changing only the link records one `ConferenceInfoUrlChanged`, and a submit that changes nothing records nothing. |
| D4 | **The venue may change everything except the zone.** Venue name, street, city, state, country and postal code are all editable. The zone picked at plan time stays, so a recorded CFP deadline keeps meaning what it meant (`ConferenceDatesChanged` holds to the same rule). A venue that resolves to **another** zone is refused: *"In another time zone — cancel and re-plan"* (terse, because it renders under an input). |
| D5 | **The link may be cleared.** A blank link records `ConferenceInfoUrlChanged` with `""`, and the title stops being a link for every viewer. That is the empty sentinel `ConferencePlanned` already uses. |
| D6 | **A venue change makes a transfer to the old venue stale.** This is a third staleness reason, *its place moved*, added to `GroundTransferEndpointReferencesPlan.md` D2 for conferences **and** gatherings (gatherings already have the gap through `GatheringChanged`). It is built there, because that plan owns staleness. This plan builds after it, so the problem appears on `/schedule-problems` as soon as a venue change ships. |
| D8 | **A missing website is said where the website would be** (mockup Q1, option B; D7 is under Model). The detail page's Elsewhere block always renders: with a link, "Conference website" as today; without one, "No website recorded" and an **"Add website"** text link to the Name + link form. A text link, not a second pencil, so a pencil still means one thing. The page is OWNER-only, so the line discloses nothing. |

## Model

```java
/** The conference goes by another name now: the organizers renamed it, or the plan had a typo. */
public record ConferenceRenamed(ConferenceId conferenceId, String name) implements Event {}

/** The conference's own public page is now {@code infoUrl}; {@code ""} means it has none. */
public record ConferenceInfoUrlChanged(ConferenceId conferenceId, String infoUrl) implements Event {
    public ConferenceInfoUrlChanged { if (infoUrl == null) infoUrl = ""; }
}

/** The conference is held at another venue, or the venue was entered wrong. Never another zone. */
public record ConferenceVenueChanged(ConferenceId conferenceId,
                                     String venueName, Address venueAddress) implements Event {}
```

All three are additive new types at `INITIAL_SCHEMA_VERSION`: no upcaster, no migration, and
**backup stays v3**. Each gets a **golden sample** in `GoldenEventDeserializationTest` in the same
change, and an alias-free entry in `EventTypes`.

`Address` already normalizes its own strings in its compact constructor, so the venue needs nothing
of its own for trimming.

### Two commands

| Command | Emits | Refused in the constructor (data entry, never recorded) | Refused in `execute` (state, recorded `FAILED_DOMAIN`) |
|---|---|---|---|
| `ChangeConferenceNameAndLinkCommand(conferenceId, name, infoUrl)` | 0–2: `ConferenceRenamed`, `ConferenceInfoUrlChanged` | blank name | not live (never planned, cancelled, declined) |
| `ChangeConferenceVenueCommand(conferenceId, venueName, venueAddress)` | 0–1: `ConferenceVenueChanged` | `EnteredLocation` rules on venue name + city (D7) | not live; **resolves to another zone** (D4) |

**The zone check, precisely.** The context carries the conference's zone, folded from the stream
(the zone of its `startDate`, exactly what `ChangeConferenceDates` reads). The command resolves the
new address with the curated `LocationZoneResolver`, which is domain data:

- resolves to the **same** zone: accepted;
- resolves to **another** zone: refused (D4);
- **does not resolve** (a country the table does not know, where the zone was picked by hand at
  plan time): accepted. Nothing contradicts the zone that was picked, and refusing would leave such
  a conference with a venue that could never be corrected.

A multi-zone country with a state is exactly what the resolver handles: Atlanta, GA → New York
zone; a move to Denver, CO is refused.

### D7. The venue takes `EnteredLocation`, as the original plan's D5 decided

This is the first time a conference's city can be typed after planning, and a conference's city is
compared by `Place` in `ScheduleGapProjector` just like a hotel's. So `ChangeConferenceVenueCommand`
checks it in its compact constructor, with every problem reported at once (`EnteredLocation.problems`),
under the input that fixes it, following the four form rules in CLAUDE.md. Rejecting in the
**command**, never in `ConferenceVenueChanged` or `ConferencePlanned`, so no stored event can stop
a replay.

**Accepted consequence:** a conference planned with a bad city (the plan form is not wired to
`EnteredLocation`) is refused on its first venue edit until the city is fixed. That is the moment
Ted can fix it, which is the rule's own argument. `PlanConferenceCommand` stays unwired, because
extending it is a separate decision; noted, not taken.

### Decision context: the current values, not the planned ones

D3 needs the conference **as it stands**: a second rename has to compare against the first rename,
not the plan. `LiveConferencePlan` returns the original `ConferencePlanned` and deliberately ignores
`ConferenceDatesChanged`. Leave it alone; it answers existence and zone, which none of these events
change. Add one fold, `CurrentConferenceDetails`, returning `Optional<ConferenceDetails(name,
infoUrl, venueName, venueAddress, zone)>`, which applies the three new events over the live plan.
Both new services read it, and `ConferenceStanding` should use it too rather than growing a third
hand-rebuilt `ConferencePlanned` (it rebuilds one today for the dates).

**To verify before building:** that `CommandExecutor.execute` handles a command whose `execute`
returns an empty stream (D3's no-op submit) as a success with no events, rather than an error. If
it does not, the service short-circuits before calling it, and that choice gets written down.

## Read models — every one that holds a name, venue or link

Find them through `EventTypes` and the lifecycle-propagation pattern, not by grep. Today's list, from
the readers of `ConferencePlanned` and the arms `ConferenceDatesChanged` needed:

| Read model | Name | Venue | Link | Note |
|---|---|---|---|---|
| `ConferenceProjector` (list + detail page) | ✓ | ✓ | ✓ | |
| `ConferenceCalendarProjector` | ✓ | ✓ | ✓ | owner/family calendar |
| `PublicCalendarProjector` | ✓ | ✓ | ✓ | **security code**, see Redaction |
| `ItineraryProjector` | ✓ | ✓ | ✓ | |
| `ScheduleGapProjector` / `ScheduleTimeline` | ✓ | ✓ (city, country) | | a venue in another city can create or clear a problem |
| `ConferenceStanding` (family email wording) | ✓ | ✓ | ✓ | later emails use current values |
| `TransferEndpointProjector` | ✓ | ✓ | | the transfer form's picker offers the current venue |
| `PlacesUsedProjector`, `LocationAuditProjector` | | ✓ | | record the new address too; keep the old one (it was used) |
| `TalkTracking` | check | | | holds a `ConferencePlanned` snapshot |

**Guard:** `ConferenceDetailsPropagationTest`, in the shape of `ConferenceDatesPropagationTest`: one
case per surface per event, plus both orders (a change after a commitment keeps the commitment, and
a commitment after a change keeps the change), and a change that does not bring a cancelled or
declined conference back. `ConferenceLifecyclePropagationTest` lists the three as non-lifecycle,
naming this test as their guard.

## Family email

**None of the three sends anything.** The scope rule is that family hear about a new trip or that a
trip they were told about is off, and a rename or a new venue is neither: the same reasoning that
made `FlightChanged` silent. `FamilyNotificationTriggerCompletenessTest` lists all three as silent,
beside `ConferenceDatesChanged`. An email sent later (a confirmation after a rename) reads the
current name and venue, because `ConferenceStanding` folds them.

## Redaction

Name, venue, city with US state code, and `infoUrl` are all **public by decision** for a conference,
and all already reach the anonymous `/calendar`. So this adds **no new public field** and no new slot
on `EntryDetails.PublicConference`. What it adds is three arms in `PublicCalendarProjector`, and
each one names the event field it publishes and nothing else:

- `ConferenceRenamed` → the entry's title;
- `ConferenceVenueChanged` → the venue/city line, built by the same code that builds it from
  `ConferencePlanned` (the US state code rule included, and never the street);
- `ConferenceInfoUrlChanged` → `PublicConference.infoUrl`.

**The leak to watch for is the venue arm**, because it carries a street address the public entry
never shows. Both tiers: `PublicCalendarProjectorTest` asserting the new street is not in what the
projector emits after a venue change, and a `CalendarRedactionSecurityTest` case driving real events
through the real projector and asserting the anonymous body `doesNotContain` the street. Plus one
positive case each that the new name, city and link do appear, because a projector that missed the
arm would pass every absence test.

## Web

| Route | Template | Prefill | On success |
|---|---|---|---|
| `GET`/`POST /conferences/{id}/name` | `change-conference-name.html` | current name and link | detail page |
| `GET`/`POST /conferences/{id}/venue` | `change-conference-venue.html`, using `fragments/place-picker.html` | current venue; zone shown read-only | detail page |

- **Both need their own `SecurityConfig` matchers.** `/conferences/*` matches one segment, so the
  dates form needed `/conferences/*/dates`, and these need `/conferences/*/name` and
  `/conferences/*/venue`. Rows in `AuthorizationMatrixTest`, same change.
- **No pencils on a dropped conference**, as with the dates (the state machine beats the affordance
  rule). `ConferenceDetailRenderer`'s javadoc, *"One pencil, on the When block, and nowhere else"*,
  is rewritten: it says the title would promise the name and venue, and it now may.
- **Form errors** follow CLAUDE.md's four rules and the three test tiers: the command's own unit
  test for each rule; `ChangeConferenceVenueControllerTest.eachRefusalLandsOnTheInputThatFixesIt`
  (parameterized, a stub service), with the zone refusal landing on the input that changed the zone:
  **State** in a multi-zone country, **Country** otherwise (mockup M3); and a `@WebMvcTest` per input that can carry an error. No `required`
  on either form; add both to `NoBrowserRequiredOnServerValidatedFormsTest`.
- **Read-only mode** is refused by `CommandExecutor` as everywhere else.
- **The Venue form warns about transfers to this venue** (Ted, 2026-11-26), with the amber
  consequence line the cancel pages use: "1 ground transfer goes to this venue… If the venue
  changes, Schedule Problems will list it until you change or cancel it." It reads
  `TransfersByEndpointProjector` from the references plan and does not block the save. The spec is
  `StaleGroundTransfer.html` M6, which adds this line to M3 of this plan's mockup.

**The mockup is the spec:** `docs/mockups/ChangeConferenceDetails.html`, **approved 2026-11-26**
(Ted, all parts, Q1 option B). Both forms, the two new pencils, the declined state with none, the
zone refusal, the `EnteredLocation` errors and the Elsewhere block are drawn there; deviate only
after asking.

## Slices

Each ships on its own and leaves the tree green.

1. **Name + link.** `ConferenceRenamed`, `ConferenceInfoUrlChanged`, golden samples,
   `CurrentConferenceDetails`, the command and service, the form, the title pencil, the always-on
   Elsewhere block with "Add website" (D8), every read-model
   arm for name and link, the propagation and redaction tests. This alone fixes the pre-2026-08-22
   links.
2. **Venue.** `ConferenceVenueChanged`, its command with `EnteredLocation` and the zone check, the
   form, the Where pencil, every venue arm including the schedule and transfer endpoints. Needs D6
   to have shipped in the references plan: that plan builds `PlaceMoved` with its gathering half,
   and this slice adds the conference arm feeding it, with a case asserting a transfer to the old
   venue is reported stale.

## What is deliberately not here

- **The zone never changes.** A conference that moves country is cancelled and re-planned. That
  keeps the CFP re-stamping question (`ConferenceDetailAndChangePlan.md` Q2) closed.
- **`format` stays fixed at plan time.** It changes how a rejection affects the calendar, which
  makes it a state-machine question, not a correction. Filed separately if wanted.
- **`PlanConferenceCommand` is not wired to `EnteredLocation`** (D7).
