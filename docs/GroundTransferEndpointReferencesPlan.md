# Ground Transfer Endpoint References — Plan

*Status: planned 2026-11-17 (Ted). Built 2026-11-27: slices 1–2 (`fce2ad3`), the day rule of D2a
(`2469bb6`), slice 3 (`4e246b2`) and slice 4 (the "Outdated Ground Transfers" section, first on the
page by Ted's choice, and the problem-calendar band). Slice 5 built 2026-11-27: `GroundTransferChanged`
and Change Ground Transfer at `/ground-transfers/{id}/change` (D2g, mockup
`mockups/ChangeGroundTransfer.html`), Change transfer ahead of Cancel transfer on the card, and the
pencil then bin on the itinerary and calendar. Slices 1–5 pushed 2026-11-28 (through `8f68f86`,
which also made `EndpointSource` a sealed type with typed ids, R14). Slice 5b (Still fine) built
2026-11-28 as two taps rather than one (D2h). Slice 6, the itinerary strip, built 2026-11-30
(`74a2a20`); slice 7, the cancel-page line, built the same day (`0f3ef9e`, D2i); slice 8, the
redaction tests, also that day. **Every slice is built.** Left in `docs/` rather than archived
because two plans build on it: `CityOnlyTransferEndpointPlan.md` (next, same form and resolver) and
`ChangeConferenceNameVenueLinkPlan.md` (the conference half of "place moved", and the M2 line on
Conference Venue). Mockup: `docs/mockups/StaleGroundTransfer.html`
(all five parts approved 2026-11-17; it is the spec for every word on these surfaces). Talk write-up of the bug:
`docs/talks/TheFactYouDidntWriteDown.md`.*

**Builds before `CityOnlyTransferEndpointPlan.md`** (Ted, 2026-11-18). That plan, designed
2026-11-09, adds a `City only` destination to the same form and changes the same resolver, command
and event readers; neither plan knew of the other until 2026-11-18. This one ships first. Four
points of contact, each decided in that plan's "After the endpoint references plan" section: a
city-only end's source is `EndpointSource.NONE` (so the resolver test's seven token kinds become
eight); the extracted date rule stays a **per-end** day check, with the two-ends-too-far-apart rule
a separate method only the commands call, because that plan splits them into two refusals; the
Change form (M5) offers the `City only` group too; and the Nov 20 transfer in the Pre-Push box is
the trip that raised that plan.

## The bug

A ground transfer keeps pointing at something that no longer exists. On Nov 20 the transfer from
the palace tour still drives to the first Berlin hotel (seq 242), which was canceled the next day
(seq 251) and replaced by another Berlin hotel (seq 252). Nothing in the app says so. (Hotel names
here are the stand-ins from the talk notes: Motel One Berlin-Alexanderplatz, replaced by Leonardo
Hotel Berlin Mitte. Real names of past stays may be used too — Ted, 2026-11-28: a past stay, or one
he approves, can be named in the repo; an upcoming one cannot.)

- `/itinerary` renders the transfer's snapshot, which still names the canceled hotel.
- `/schedule-problems` compares cities. Berlin is Berlin, so there is no gap.
- Cancel Hotel cannot warn, because no read model knows which transfers go to that hotel.

**Cause.** The plan form submits a token naming the thing an end was picked from
(`hotel:<bookingId>`, `airport:DEN:<flightId>`, `train:<tripId>:arrival`, …).
`GroundTransferEndpointResolver` copies that thing's name and address into
`GroundTransferPlanned` and **drops the id**. The snapshot was deliberate (*"changing the hotel later
must not silently rewrite a past transfer"*) and stays. Dropping the reference was the mistake: the
snapshot answers "what did I plan", only the reference answers "is it still true".

**Not hotels only.** Seven kinds of thing can be an end, and every one except a bare airport can be
canceled or moved after the transfer is planned.

## Decisions (Ted, 2026-11-17)

| #  | Decision |
|----|----------|
| D1 | **All referenced kinds**, not hotels only: hotel, flight leg, train end, gathering, conference, private event. |
| D2 | **Stale means:** the end is **gone**, or it has **moved off its day**, or (for a flight or train leg) it has **moved off its time**. The time check exists because a moved leg can change what kind of transfer Ted takes. **Added 2026-11-26 (Ted): or, for a gathering or a conference, its place moved** — see "Place moved" under the staleness table. |
| D2a | **A hotel or event end is held to its own days exactly, with no margin** (Ted, 2026-11-27). Checked against the 2026-11-26 backup before deciding: three live transfers ride to a conference venue the day before it starts or the day after it ends (seq 86, 93, 177), and in each a hotel booking at the same address covers the day. *"There's a difference between the Conference and the Hotel that the conference is at. The ground transfer must match exactly."* So the end of such a ride is the hotel, and **the plan form now refuses** a hotel or event end whose days do not include the ride's day (before, one end covering the day was enough), under that end's select: "Conference is Aug 27–30". Leaving the refused options out of the lists is filed in `Cleanup_Tasks.md`. |
| D2b | **A time moved more than 2 hours is reported** (Ted, 2026-11-27), for flights and trains *and* for gatherings, conferences and private events. *"I would probably take a different transfer."* Measured from the endpoint's time **as planned**: a leg's arrival (ride from it) or departure (ride to it), an event's end (ride from it) or start (ride to it). Exactly 2 hours is still valid. A move to the wrong side of the ride (lands after it leaves, leaves before it gets there) is reported however small. Hotels stay day-only. **The time as planned is written on the ride's event**, additive like the sources (`originTimeAsPlanned`, `destinationTimeAsPlanned`): it is the fact Ted planned around, and deriving it from log order would leave it only inside a projector. A ride recorded without it is never checked for a move. |
| D2c | **One problem per endpoint, the most serious reason first:** gone, then days or time moved, then place moved (Ted, 2026-11-27). A wrong day makes the ride itself wrong, and the Change form shows the new venue anyway. |
| D2d | **"Still fine" is a one-tap fix** (Ted, 2026-11-27), beside Change transfer and Cancel transfer: Ted says the longer wait is fine and the report goes away. It records an event of its own that makes the endpoint's current time the new time as planned. **Its own event, never a `GroundTransferChanged` that changes nothing** (Ted, 2026-11-27): accepting a moved endpoint is a different intention from editing the ride, and a no-op change would put the wrong fact in the log for anyone tracing why the report went away. Offered **only** for a time moved more than 2 hours that the ride still fits **on the same calendar day** (the endpoint's own zone): for an endpoint gone, on the wrong side of the ride, off its days or at a new place it would be false, and **a move onto another day is withheld** (Ted, 2026-11-27: *try to prevent mistakes for choices that are no longer reasonable*; a ride waiting a day for a flight almost certainly is one). The edge was accepted with it: a flight planned for 12:30 AM that moves to 10:00 PM the evening before is another day, so no Still fine. Change transfer stays as the deliberate way to keep such a ride. The rule is `EndpointSource.moveOf` → `EndpointMove.canBeKeptAsItIs()`, in the domain because the Still fine POST must refuse what the page would not offer. Wording and placement wait on mockup M7. |
| D2e | **Names** (Ted, 2026-11-27): the section is **"Outdated Ground Transfers"**, replacing M1's approved "Stale Ground Transfers". In code the problem is `OutdatedTransferEndpoint`, with reasons `EndpointGone`, `EndpointDaysMoved`, `EndpointTimeMoved` and `EndpointPlaceMoved`. "Stale" and "off its day" are retired from this plan's vocabulary. On the problem calendar the band's title is the card's sentence and its detail line the route. |
| D2f | **Mockup M7 approved** (Ted, 2026-11-27). A time moved more than two hours reads **"{thing} now arrives 3:00 PM instead of 6:00 PM"** ("leaves", "starts", "ends" by end; a move onto another day names both days: "now arrives Thu, Nov 19, 6:00 PM instead of Fri, Nov 20"). **✓ Still fine** (a plain ✓, the app's existing "this is OK" mark, over the ✅ emoji) is a solid button placed last, after Change transfer and Cancel transfer, on the Schedule Problems card **and on the owner's itinerary strip**; family sees no control. After the tap the page comes back where it was with a green line in the card's slot: "Kept BER → Leonardo Hotel Berlin Mitte, Fri, Nov 20, 7:30 PM, with Flight LH 1234 arriving 3:00 PM." On the problem calendar the band's fixes sit behind its Fix ▾ chip, Still fine last. |
| D2g | **Mockup `ChangeGroundTransfer.html` approved** (Ted, 2026-11-27), settling what M5 left open. **A:** the transfer card gets a pencil, then the bin, as flights, trains and hotels have. On the Schedule Problems card, Change transfer comes before Cancel transfer. **B:** the Change form's banner adds a second line, "Currently: *route · day, times*". The calendar band stays sentence + route (D2e), so this is the one banner whose second line is not the band's detail. **C:** the line under each end is approved as drawn, in every case. A gone end starts empty with "Was X, which was canceled." (or "rebooked", "no longer on the schedule"). A moved end stays selected with "Now checks out Sun, Nov 22." A moved venue reads "Was Mitte Hall. Save to go to the new venue." An end with nothing wrong reads "Unchanged." A ride planned before references has both ends empty, each with "Was Palace tour. Pick it again so a later change to it is noticed." **D:** picking a new end keeps the current times when they still fit it and moves only a time the new end makes impossible. That is **not** what the plan form's script does: on the mockup's example it would turn a 4:00–5:00 PM ride into 2:15–3:00 PM, before the tour ends. **E:** saving follows the plan form's rules, with each error under its own input and no count banner. |
| D2h | **Still fine is two taps, not one** (Ted, 2026-11-28), revising D2f's "solid button on the card". The card and the band are j2html, and POST forms live in Thymeleaf so no renderer handles the CSRF token; Ted kept that rule over the one tap. So **✓ Still fine is a fix link** like the other two, last, to `/ground-transfers/{id}/still-fine?end=origin\|destination` (OWNER-only), a Thymeleaf page headed "Keep this ride as it is?" with the ride, the move and the solid **✓ Still fine** button. The POST records **`TransferEndpointMoveAccepted`** (the ride's id, the end, and the end's moment as it now stands; no timestamp of its own, Ted 2026-11-28) and goes back where the link was clicked, with the green "Kept …" line as a flash. The line sits under the List/Calendar toggle on both views rather than in the card's old slot: the card is gone by then, and the page before it already named the ride. A later plan or change re-reads both ends' times as planned, which spends the Still fine. The command decides from `ScheduleGapProjector` (synchronous, so R1 allows it) rather than refolding every leg and event. |
| D2i | **The M2 title says which way the rides go** (Ted, 2026-11-30). M2 drew only "1 ground transfer goes to this hotel", and rides also leave a hotel, or meet a flight at either end. A place (hotel, conference, private event, a gathering's venue) is **"goes to"**, **"leaves from"**, or **"go to or from"** when the list holds both; a flight or train is **"meets"**, since a ride goes to the airport, not to the flight. The nouns: "this hotel", "this flight", "these flights" (Cancel Flight Itinerary), "this train", "this event", "this conference", "this venue" (Change Gathering). The closing sentence goes plural with the count ("They stay planned. Schedule Problems will list them until you change or cancel them."). A ride that has already arrived is not listed, because Schedule Problems no longer lists it either. |
| D2j | **Every page that can make a ride's end outdated shows the M2 line** (Ted, 2026-11-30), widening D4 beyond the cancel pages. The list is the events `ScheduleGapProjector` checks an end against: Change Hotel (`HotelChanged`), Change Flight (`FlightChanged`), Change Train (`TrainChanged`), Change Flight Itinerary (a rebooking's `FlightCancelled`), Change Conference Dates (`ConferenceDatesChanged`), and Record Talk, only where acceptance is required, the conference is still on the schedule, and Rejected or Withdrawn is a legal move (either drops the conference: Ted ruled the same day that a withdrawal drops an `ACCEPTANCE_REQUIRED` conference just as a rejection does, since a withdrawn talk is no accepted talk, in `ConferenceState.withdrawn()`). A change may not outdate anything, so its closing names the condition: "If the new dates no longer match", "If the new times no longer match" (Ted's wording, over "no longer fit it"), "If the rebooking replaces the flight it meets", "If the talk was rejected or withdrawn", then "Schedule Problems will list it until you change or cancel it." Not included: Change Private Event, whose city change moves no end. |
| D3 | **No backfill.** Old transfers have no reference and are never reported. After the rollout, Ted cancels and re-plans every upcoming transfer by hand (a `Pre-Push-Tasks.md` box). As of the 2026-11-15 backup that is seq 242 (Nov 20) and seq 255 (Nov 25). A confirmed backfill was considered: a new event, a command, an admin page and a one-off task, to link four ends. Rejected as not worth it. |
| D4 | **Three surfaces:** a new problem on `/schedule-problems` (M1), a consequence line on the cancel pages (M2), and a strip on the transfer's card on `/itinerary` (M3). |
| D5 | **The plan form refuses a time its leg contradicts** (M4). "Otherwise I might accidentally put in the wrong time for the transfer and that's what I see in my calendar." Strict: no margin. |
| D6 | **The fix is Change or Cancel** (M1, fix A). "Change transfer" opens a new **Change Ground Transfer** form (M5) and records `GroundTransferChanged` on the same transfer. Rejected: "replace in one step" (cancel + plan under a new id, the unlinked-replace problem again) and two separate links (the problem stays until the second step is remembered). This builds the Change flow `Cleanup_Tasks.md` deferred. |
| D7 | **The cancel pages read a new small projector**, `TransfersByEndpointProjector`, not `ScheduleGapProjector` (M2). The controllers get one narrow method instead of a dozen-method class they never use. The cost, a second fold of the ground-transfer events, is accepted and guarded by the propagation tests. |
| D8 | **Itinerary marker A** (M3): a white strip inside the card, outlined in the problem amber. Chosen over a strike-through with a chip, and over an amber card (nearly the same colour as the transfer card's own yellow). |
| D9 | **M1's card leads with the change**, with the itinerary's taxi icon and GROUND TRANSFER label on its own line under it, then the route and the time. |

## Model

### The reference — an additive field on `GroundTransferPlanned`

```java
public record GroundTransferPlanned(
        GroundTransferId groundTransferId,
        String originAirportCode, String originName, Address origin,
        String destinationAirportCode, String destinationName, Address destination,
        ZonedTimestamp departsAt, ZonedTimestamp arrivesAt,
        String mode,
        EndpointSource originSource,        // new
        EndpointSource destinationSource    // new
) implements Event { … }

/** What an end was picked from. NONE for a bare airport, and for every transfer planned before this field. */
public sealed interface EndpointSource {
    record None() implements EndpointSource {}
    record Hotel(HotelBookingId hotelBookingId) implements EndpointSource {}
    record FlightArrival(FlightId flightId) implements EndpointSource {}
    record FlightDeparture(FlightId flightId) implements EndpointSource {}
    record TrainArrival(TrainTripId trainTripId) implements EndpointSource {}
    record TrainDeparture(TrainTripId trainTripId) implements EndpointSource {}
    record Gathering(GatheringId gatheringId) implements EndpointSource {}
    record Conference(ConferenceId conferenceId) implements EndpointSource {}
    record PrivateEvent(PrivateEventId privateEventId) implements EndpointSource {}
    EndpointSource NONE = new None();
    Kind kind();   // the id-free name, derived from the variant
}
```

- **Sealed, with typed ids (R14, Ted, 2026-11-28).** Slices 1–5 were built with
  `record EndpointSource(Kind kind, String id)`, and it was converted before the first push, so no
  stored event ever held the pair as a Java shape anyone relied on. The stored JSON is unchanged:
  `TypedReferenceJson` (infrastructure) writes each variant as `{"kind": "HOTEL", "id": "<uuid>"}`.

- **Additive, the `mode` precedent:** no schema bump, no upcaster, no migration. A stored payload
  without the field binds `null`, and the compact constructor turns that into `NONE`. Backup files
  stay compatible both ways.
- **Not the raw token.** A token in a stored payload would make its format a contract forever (R7).
  The kind is an enum and the id is the id.
- **The leg's end is stored, not implied.** An origin is always an arrival and a destination always
  a departure today, but a stored contract should say what it means, not rely on which side of the
  form it came from.
- **`EndpointSource` is domain** (a fact about the transfer, `java.*` only). The application enum
  `TransferEnd` is the form's row key and stays where it is.
- **The resolver stops discarding the id.** `TransferEndpoint` gains the source, and the command and
  event carry it through. The airport token's flight id becomes load-bearing. This partly reverses
  D3 of `archived/GroundTransferPlan.md` ("a transfer is between places, not between flights"), on
  purpose: the place is still what is matched, and the flight is what can move or disappear.
- **Golden sample.** `GoldenEventDeserializationTest` gets a `GroundTransferPlanned` with sources,
  and keeps the existing one without them. That pair pins both the new shape and the `NONE` default.

### `GroundTransferChanged` — the change event (D6)

A full snapshot, mirroring `HotelChanged`/`TrainChanged`: every field `GroundTransferPlanned` has,
sources included, under the same `GroundTransferId`. It is a new event type, so it gets its own
golden sample. Every projector that handles `GroundTransferPlanned` gets a `put` branch for it:
`ItineraryProjector`, `ScheduleGapProjector`, `PublicCalendarProjector`, the calendar projector,
`TransferEndpointProjector` if it reads transfers, and the new `TransfersByEndpointProjector`. A
lifecycle-propagation test in the style of `HotelCancellationPropagationTest` changes a transfer
and asserts every read model follows, so a projector that misses the branch fails by name.

**Watch the full-snapshot trap:** the change form must round-trip `mode` and both sources, or an
edit silently clears them (the trap `HotelChanged`'s javadoc records for `cancelBy`).

### Staleness — a new `ScheduleProblem`, built in `ScheduleGapProjector`

`ScheduleGapProjector` already folds `GroundTransferPlanned`/`Cancelled` and every lifecycle event
involved (hotels, flights, trains, gatherings, conferences through `ConferenceState`, private
events). So the new problem is built there from events alone (R12), with no second projector.

```java
record StaleGroundTransfer(
        GroundTransferId groundTransferId,
        String route,                    // "Palace tour → Motel One Berlin-Alexanderplatz", the snapshot
        ZonedTimestamp departsAt, ZonedTimestamp arrivesAt,
        TransferSide side,               // ORIGIN or DESTINATION
        Staleness why                    // Gone | OffItsDay | OffItsTime(leg moment now)
) implements ScheduleProblem
```

A transfer with both ends stale produces two problems, one per side, so each one names one fix.

**When an end is stale (D2):**

| Kind | Gone | Off its day | Off its time |
|------|------|-------------|--------------|
| Hotel | `HotelBookingCancelled` | the stay's check-in…check-out no longer covers the transfer's day | — |
| Flight arrival / departure | `FlightCancelled` (any cause, including `REBOOKED`) | — (the time check covers it) | **from** an arrival: the transfer leaves before the leg lands. **To** a departure: the transfer arrives after the leg leaves. |
| Train arrival / departure | `TrainCancelled` | — (the time check covers it) | same as flights |
| Gathering | — (there is no cancel event) | its start…end no longer covers the day | — |
| Conference | `ConferenceCancelled`, declined, or dropped by a rejection | its dates no longer cover the day | — |
| Private event | `PrivateEventCancelled` | its start…end no longer covers the day | — |
| Bare airport / `NONE` | never | never | never |

**Place moved (added 2026-11-26, Ted).** A gathering's venue can already change through
`GatheringChanged`, and a conference's will through `ConferenceVenueChanged`
(`ChangeConferenceNameVenueLinkPlan.md`, which builds after this plan). Either way the transfer
still drives to the building its snapshot names. So a gathering or conference end is also stale
when its current venue name, street or city differs from the transfer's snapshot of it (a postal
code or region added later is not a move, and nor is a rename of the gathering or conference). This
needs a fourth `Staleness` value (`PlaceMoved`). **Mockup M6, approved 2026-11-26 (Ted)**, is the
spec for its two sentences, for the Change form keeping the moved end selected, and for the M2
consequence line on the forms where a venue changes: Change Gathering is built here, and Conference
Venue in that plan, both reading `TransfersByEndpointProjector`. The event
for the conference half does not exist when this plan builds, so this plan builds `PlaceMoved` and
its gathering half. The conference venue slice in that plan then adds one `ScheduleGapProjector` arm
feeding the same check, plus its own propagation case.

**One rule per check, shared with the form.** "Off its day" is exactly the rule
`PlanGroundTransferCommand` applies at plan time (`requireDateToFitTheEndpoints`), and "off its
time" is exactly the new rule in D5. Both become domain methods that the commands *and* the stale
check call, so "stale" always means "the form would refuse this transfer if it were entered
today", with no exception to explain. Neither may be copied.

**Plumbing the exhaustive switches.** A new `ScheduleProblem` variant must be answered in each of
these: `ScheduleProblem` permits, `ScheduleGapProjector`'s date switch, `ProblemKey.of`,
`ProblemFix.fixesFor`, `ProblemBand.from` (the problem calendar gets a band on the transfer's day),
`ScheduleProblemsRenderer.Sections`, and `GroundTransferPreselection`/`GroundTransferEndpointChoices`
if they switch over problems. The compiler lists them, which is why they are switches.

- `relevantUntil()` is the transfer's `arrivesAt`: a stale transfer stops mattering once it would
  have happened.
- `ProblemKey`: the transfer id plus the side. No content beyond that, because the kind of
  staleness can change while the problem stays the same one.

### `TransfersByEndpointProjector` — for the cancel pages (D7)

Folds `GroundTransferPlanned`, `GroundTransferChanged` and `GroundTransferCancelled` only, indexed
by `EndpointSource`. One public method:

```java
List<ReferencingTransfer> transfersReferencing(EndpointSource source)  // route + departsAt, for the line
```

It knows nothing about whether the thing is still live. It answers "which transfers point here",
which is all a page about to cancel that thing needs.

## The rule the form gains (D5, M4)

Both rules are data entry: they need only the form's values plus the leg's moment, which the
resolver already supplies as the end's window. So they go in the compact constructors of
`PlanGroundTransferCommand` and the new change command, and are never recorded as a refused command
(the "validate before the WAL" split).

| Leg | Refused when | Message, under | 
|-----|--------------|----------------|
| From a flight or train **arrival** | departure time is before the leg arrives | "Leaves before Train arrives" / "Leaves before Flight arrives", under **Departure time** |
| To a flight or train **departure** | arrival time is after the leg departs | "Arrives after Train departs" / "Arrives after Flight departs", under **Arrival time** |
| From or to a **hotel or event** (D2a) | the ride's day is not one of its days (check-in through check-out; start through end) | "Hotel is Nov 20–23", "Conference is Aug 27–30", "Gathering is Oct 3", under **From** or **To** |

Built 2026-11-27: the time rules are slice 2, the day row is `EndpointSource.excludesDay`, which the
stale check in slice 3 calls with the end's current days. Every problem at both ends is reported in
one response (`TransferDoesNotFitItsEnds`), and the per-end check runs before "Date must be within a
day of both places", so a ride outside a hotel's or event's days is reported under that end rather
than under Date.

- **Strict.** Leaving exactly as the leg lands, or arriving exactly as it leaves, is allowed.
- **The message names the kind, not the leg** (Ted, 2026-11-17): a train's description can be long,
  and the message must stay one line under a third-width field. The kind is **capitalized**, as Ted
  wrote it, so it reads as the label of the thing picked.
- **Exactly the same rule as "off its time"** above, from the same method.
- Hotels and events are held to their days, not their times (D2a).

## Surfaces

### M1. `/schedule-problems` — a "Stale Ground Transfers" section (approved)

One card per stale end, in the problem amber Missing Travel uses. The card reads, top to bottom:

1. **Title: what changed**, in the M3 sentence ("Motel One Berlin-Alexanderplatz was canceled").
2. The itinerary's **taxi icon and GROUND TRANSFER label**.
3. The route, then the transfer's own day and times.
4. Fixes, as links: **Change transfer →** (M5) and **Cancel transfer →**.

Both fix targets stay OWNER-only and show the problem banner, so
`ProblemContextFragmentConventionTest.TEMPLATE_FOR_PATH` gains the change form's path.

### M2. Cancel pages — the consequence line (approved)

Cancel Hotel, Cancel Flight, Cancel Flight Itinerary, Cancel Train, Cancel Private Event and Decline
Conference each say, above the reason field, which transfers go to or from the thing being canceled:
"1 ground transfer goes to this hotel", one line per transfer, then "It stays planned. Schedule
Problems will list it until you change or cancel it." Nothing is added where there are none. It does not block or change the action. It's amber, not red,
because the transfer can be fixed afterwards.

This is the rule for recording pages working as intended: Ted has already canceled with the
provider, and a recording page shows **consequences**.

### M3. `/itinerary` — the strip on the transfer's card (approved)

The sentences for every case are in the mockup and are the spec; M1's card title reuses them, so
the two pages can't disagree.

- **Family sees it too** (`/itinerary` is FAMILY + OWNER), so the sentence never says "you". Only the
  owner gets the **Change transfer →** link (M5), and family sees no greyed control in its place.
- **Composed in the controller, not the projector.** `ItineraryProjector` folds its own events, and
  per R12 it does not read `ScheduleGapProjector`. `ItineraryController` asks both and hands the
  renderer the stale transfer ids with their reason, the same composition the calendar uses for its
  away band.

### M4. Plan Ground Transfer — refusing a contradicted time (approved)

See "The rule the form gains" above.

### M5. Change Ground Transfer (approved)

The plan form with the transfer's values filled in, at `/ground-transfers/{id}/change`.

- Reached from a fix link, it carries the problem banner, whose second line reads **"Currently:**
  *route · day, times*" (Ted: the page title already says it's a ground transfer).
- An end that is **gone** is left empty ("Choose a place…"), with "Was *name*, which was canceled."
  under it. An end that **moved** stays selected, with "Now checks out Sun, Nov 22" (or the like)
  under it.
- Picking a new end keeps the current times when they still fit it, and moves only a time the new
  end would make impossible. This is **not** the plan form's script, which refills the times on
  every pick (D2g).
- Every end has a line under it, in every case, as `mockups/ChangeGroundTransfer.html` C draws
  them (D2g).
- The button is **Save changes**, matching Change Hotel and Change Train.
- New route: OWNER-only in `SecurityConfig` and a row in `AuthorizationMatrixTest`, in the same
  change.

**Settled (D2g A):** the transfer card on `/itinerary` and the calendar gets a pencil, then the
bin, like every other kind. Until now the bin sat in the pencil's slot, because there was no edit
page.

## Redaction

The new fields must never reach the anonymous calendar. A booking id is an internal handle, and
publishing it would tie a public transfer to a private hotel. `PublicCalendarProjector` does not
read them today, which is the allow-list doing its job. **Add the absence tests anyway**
(`PublicCalendarProjectorTest`, and a `CalendarRedactionSecurityTest` case driven by a real
transfer with a hotel source), because "it does not read the field" is exactly the claim a later
refactor breaks without noticing. `PublicCalendarProjector` gains a `GroundTransferChanged` branch,
which must read exactly what its `Planned` branch reads.

## Pre-Push-Tasks box (D3)

> **After the rollout:** open `/itinerary` and change (or cancel and re-plan) every ground transfer
> still to come, so each gets its endpoint references. As of the 2026-11-15 backup that is Nov 20
> (palace → Berlin, which also fixes the hotel) and Nov 25 (Darmstadt → Mannheim). If this is
> skipped, nothing breaks: those transfers simply never report as stale.

Note that a Change on an old transfer *does* add the references, since the form resolves both ends
again, so "change" is enough once M5 has shipped.

**Removed before the push, 2026-11-28 (Ted):** both rides it named were past by then and no other
transfer was still to come, so there was nothing left to re-pick. A transfer planned from now on
records its ends when they are picked.

## Tests

- `EndpointSource` and both events: golden samples with and without sources (`null` → `NONE`).
- Resolver: each of the seven token kinds yields the right source. A bare `airport:DEN` yields
  `NONE`.
- Both commands: the source reaches the event; the D5 rule's boundaries (exactly at the leg's time
  is allowed, a minute the wrong side is refused), in each direction.
- Controllers, per the three-tier standard: each refusal lands on its input (parameterized unit
  test), and a `@WebMvcTest` per input shows the rendered `<span class="error">`.
- `ScheduleGapProjectorTest`: one case per cell of the staleness table, plus:
  - a reference-less transfer is never reported;
  - a canceled transfer is never reported;
  - a changed transfer whose new end is live clears the problem;
  - both ends stale gives two problems.
- The extracted date rule: its existing cases move with it, and the command keeps a case proving it
  calls it.
- `TransfersByEndpointProjector`: plan, change (the old source no longer lists it), cancel.
- Change propagation: every read model follows a `GroundTransferChanged`.
- Renderers: the M1 section, card and both fix links; the M3 strip (owner sees the link, family sees
  the sentence and **no** link). Whole-element assertions.
- Cancel pages: one `@WebMvcTest` per page showing the line, and its absence when nothing
  references the thing.
- Change form: `@WebMvcTest` for the filled-in render, the emptied gone end with its "Was …" line,
  and the banner's "Currently:" line.
- Redaction: the absence tests above.

## Losses, named

What this deliberately does **not** do:

- **Old transfers** are never reported (D3) until they are changed or re-planned.
- **A changed name or address** is not reported. The snapshot shows the old one until the transfer
  is changed.
- **Hotel times** are only checked by day. A check-in moved from 15:00 to 22:00 on the same day is
  not reported. (Event times are checked since D2b.)
- **"Probably replaced by…"**, the guess from the talk doc, is not attempted. Ted picks the new end.
- **No automatic fix of any kind.** The app reports; Ted decides.

## Build order

1. `EndpointSource` + the event field + golden samples.
2. Resolver, command and handler carry the source. D5's rule on the plan form (M4).
3. The time as planned on `GroundTransferPlanned` (D2b); the day, wrong-side and moved-2-hours rules
   as domain methods shared with the commands; detection in `ScheduleGapProjector`, tested, but not
   yet joined into `problems()` (built 2026-11-27, so each commit is honest: joining it means
   answering every switch, which is slice 4).
4. **Mockup M7 first** (the moved-more-than-2-hours sentences, and "Still fine", D2d). Then
   `OutdatedTransferEndpoint` joins `problems()` and every switch; M1: the `/schedule-problems`
   section and the problem-calendar band, with **Cancel transfer** only.
5. `GroundTransferChanged` + the Change form (M5) + its route; add **Change transfer** to M1. Its
   payload carries the time as planned as well (D2b), re-read when the form resolves both ends.
5b. **Still fine** (D2d, D2h): its event, command and OWNER-only route (`SecurityConfig` and
   `AuthorizationMatrixTest` in the same change), the fix on M1, golden sample and propagation case.
   Built 2026-11-28.
6. M3: the itinerary strip, with Still fine after Change transfer (M7), as a link to the same page
   (D2h). Built 2026-11-30. The strip offers **Change transfer and Still fine only**, as M3 draws it:
   the card's own bin is the cancel. Its ends are the ones `problems(now)` reports, so a ride that
   has already happened has no strip, as on Schedule Problems. The Still fine POST flashes the ride's
   id beside the "Kept …" line, and the itinerary draws the line on that ride's card (M7, 4a); the
   report ignores the id.
7. `TransfersByEndpointProjector` + the cancel-page line (M2). Built 2026-11-30, with the title
   wording of D2i. One method, `transfersReferencing(Set<EndpointSource>, now)`, because a flight's
   page asks about both its ends and an itinerary's about every leg's. The line is
   `fragments/transfers-left-behind.html`, styled in `site.css`, on all six cancel pages and on Change
   Gathering (M6), where a `@ModelAttribute` keeps it on a rejected submit too.
8. Redaction tests, `Pre-Push-Tasks.md` box, `Backlog.md` status, and the `Cleanup_Tasks.md`
   "Change a ground transfer" item moved to Done. Built 2026-11-30. The box had already gone (see
   "Pre-Push-Tasks box" above) and the cleanup item was moved with slice 5, so this slice is the
   redaction tests: a **planned** ride with a flight and a hotel source and a time as planned, then a
   Still fine, in `PublicCalendarProjectorTest` and through the real chain in
   `CalendarRedactionSecurityTest` (the changed-ride pair came with slice 5). The time as planned is
   the one the plan did not name: it is a flight's clock time, which a stranger never gets.
   Mutation-verified: publishing the origin's time as planned and source in the route fails both,
   and nothing else.

Slices 1–4 are useful alone: from the first deploy, every newly planned transfer is watched and
reported.

## Open questions

None. Every surface is approved in the mockup (Ted, 2026-11-17). The pencil-and-bin placement on
the transfer card is settled when slice 5 is built (see M5).
