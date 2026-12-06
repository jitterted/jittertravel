# Rental Car Booking — Plan

**Status:** planned 2026-12-06 (Ted). **Slice 0 is built and committed (`6414f3d`); nothing else
is.** Decisions D1–D3 are settled; the open questions are O1–O3 at the end.

**The page with the diagrams is `mockups/RentalCarBookingPlan.html`** — the trip before and after,
the walk point by point, and the types with what kind of thing each is. Read it first; this file
is the same plan in words.

**This repo is public.** The case below uses the trip's own cities and days, which are public by
decision. Every clock time is invented, and no hotel, event or company is named. Tests and fixtures
for these slices must do the same.

## The case (Ted, 2026-12-06)

A short trip: fly in to San Diego on December 9, a hotel in Carlsbad for both nights, a full-day
event in San Marcos on the 10th, fly out of San Diego on the 11th. `/schedule-problems` wanted
three ground transfers, and every one of them would have said the same thing: driving the rental
car. The October trip around Ottawa was the same shape, with five hand-entered transfers whose mode
was the rental car.

**One rental, picked up at the arrival airport and returned at the departure airport, should clear
every hop that is driven.**

## Slice 0 — a booked bed is where he sleeps (built)

Found while planning, and wrong with or without a car. After the San Marcos event nothing put Ted
back in Carlsbad, so the walk held him in San Marcos overnight and reported **"No hotel: San
Marcos"** for a night the Carlsbad stay covers. What is missing is the ride back.

`ScheduleTimeline.orderedPoints` now adds one point per night of a stay after its first
(`Point.sleepsAt`): he must be at the hotel by the end of that day. The ordinary gap rule does the
rest.

| Before | After |
|---|---|
| No travel: Carlsbad → San Marcos | No travel: Carlsbad → San Marcos |
| No hotel: San Marcos, Dec 10 | No travel: San Marcos → Carlsbad |
| No travel: San Marcos → San Diego | No travel: Carlsbad → San Diego |

Three choices made while building it, for Ted to overrule:

- **By when:** 23:59 on that day, in the stay's zone.
- **Two stays in different cities covering the same night:** no point is added that night. It is
  already a duplicate hotel, and guessing a bed would report a ride to one and, the night after, a
  ride to the other.
- **A night in transit:** no point is added.

One new effect: leave a city a night before a stay there ends, and the report asks for travel back
to that hotel until the stay is shortened.

**Validated against production before committing** (the rule in CLAUDE.md): the backup of
2026-12-06, all 305 events, past trips included, run through `ScheduleGapProjector` with and
without the change. The December trip's two problems are the only difference.

Known and left: a multi-day conference in one town with the hotel in the next reports the ride
there on the first day and the ride back that night, and no commute for the days after, because an
occupancy has only a start and an end.

## The rental car

### Three rules in `ScheduleTimeline.walk()`

1. **A booked bed is where he sleeps.** Slice 0, above.
2. **Holding a car, a change of city needs no booked leg.** Between pickup and return, where the
   walk would add a `MissingTravel` it records a **derived drive** and moves him. That includes the
   ride back to the hotel from rule 1.
3. **Pickup and return are places he must be.** They enter the walk as `REQUIRE` points, like a
   leg's departure. A flight rebooked into another airport then raises an ordinary travel gap at
   the pickup, with no machinery of its own.

**Nothing is stored for a drive.** Problems are recomputed from events on every batch, and the
drives are computed in the same pass.

The December trip under the three rules, with pickup shortly after landing and return shortly
before departure:

| Day | Point in the walk | With the rental |
|---|---|---|
| Dec 9 | Flight lands, San Diego | Moves him to San Diego |
| Dec 9 | Pickup, must be in San Diego | Already there. Car held from here. |
| Dec 9 evening | Check-in, must be in Carlsbad | Drive San Diego → Carlsbad |
| Dec 10 morning | Event starts, must be in San Marcos | Drive Carlsbad → San Marcos |
| Dec 10 night | Must be at the Carlsbad hotel | Drive San Marcos → Carlsbad |
| Dec 11 | Return, must be in San Diego | Drive Carlsbad → San Diego. Car ends here. |
| Dec 11 | Flight departs, must be in San Diego | Already there |

### Types

| Type | Kind | Notes |
|---|---|---|
| `BookRentalCarController` | UI | `web`, OWNER only, Thymeleaf form at `/book-rental-car` |
| `RentalCarBooking` | application service | turns the form into a command; never holds `EventStore` |
| `BookRentalCarCommand` | command | data-entry checks in its compact constructor |
| `RentalCarBooked` | event | `domain`, keyed by a typed `RentalCarId` (R14) |
| `RentalCarBookingCancelled` | event | |
| `ScheduleTimeline.RentalCar` | projector state | what `ScheduleGapProjector` remembers about one rental: pickup and return, city and time. Beside `Stay` and `Movement`, and like them seen by nothing outside the projector. **Not a read model.** |
| `DerivedDrive` | read model | one row of a list the projector serves — from city, to city, when — read by the itinerary a layer up, as `awayDays()` is (R12) |

```
RentalCarBooked(
    RentalCarId rentalCarId,
    String company,                       // free text, private
    String pickUpAirportCode, Address pickUp, ZonedTimestamp pickUpAt,
    String returnAirportCode, Address returnTo, ZonedTimestamp returnAt,
    String confirmationNumber)            // free text, private
```

Each end is stored as `GroundTransferPlanned` stores an end: an airport code beside an `Address`.
The first form offers only the airports of booked flights, which is the case Ted described.
Storing an address too means a rental office in town later needs a form option and no new event
shape (R7).

## Decisions (Ted, 2026-12-06)

**D1 — No limit on what counts as drivable, and every derived drive is shown.** The app has no
distances. An event entered in the wrong city during a rental would be called a drive and raise no
problem, so the drive itself is listed on the itinerary, where "Drive: Carlsbad → Seattle" is
visible the moment it is wrong. A same-country limit was rejected: it would not have caught that
case, and a rental in Germany can reasonably cross a border.

**D2 — An anonymous visitor sees nothing of a rental.** `PublicCalendarProjector` reads no rental
event, and a derived drive never reaches the anonymous calendar. That is less than a hand-entered
transfer shows today, which publishes its route.

**D3 — Slice 0 is built first, on its own.**

## Slices

**Slice 1 — book it, and the problems go.** The event, `RentalCarId`, command, service and form;
the form picks the arriving and the departing flight and prefills airport and time. Walk rules 2
and 3, tested against the December and the Ottawa trip shapes. The command refuses in its
constructor what the form alone can show wrong (return before pickup, an unknown airport), so a
refusal is never recorded. Golden sample; the route in `SecurityConfig` and
`AuthorizationMatrixTest`; `LocatedEventsReachScheduleProblemsTest`;
`FamilyNotificationTriggerCompletenessTest` (no email); both tiers of redaction test asserting the
rental is absent (D2).

**Slice 2 — cancel it.** With slice 1 or right behind it: a wrong rental hides real problems, the
reason Cancel Train was built first. Red button, no typed word — it appends an event, and there is
no in-app undo.

**Slice 3 — see it.** Pickup, return and each derived drive on the itinerary; a list page with the
shared future/all toggle; the rental in the problem calendar's context band. **Mockups first.**
If the rental becomes an `EntryKind`, the calendar's day menu gains "Add rental car" and
`CalendarDayMenuTest` forces it.

**Slice 4 — change it, and notice a moved flight.** A change form. Each end remembers the flight
it was picked from (`EndpointSource`), as a transfer's ends do, so a flight that moves by hours is
reported against the rental. Rule 3 already catches a changed airport.

## Considered and not done

- **The booking writes a ground transfer for each gap.** Gaps change every time a hotel or an
  event is added later, and stored transfers would not follow.
- **A one-click "driving" fix per problem.** Still one action per hop, on every trip with a car.
- **A feature switch.** Cancel is the off switch.

## Open questions

- **O1 — Where the rental shows on `/calendar`.** Itinerary and list page are settled for slice 3;
  the calendar waits for a mockup. A rental sits inside a trip already drawn, and a band for it
  competes with the hotel band.
- **O2 — Does `RentalCarBooked` need its own "when it was booked" time?** Nothing shows one yet.
- **O3 — "Book rental car" as a fix on a missing-travel problem.** It would be the fourth, which
  turns three links into a menu (`ProblemFix.MENU_THRESHOLD`). The alternative is to reach the form
  from the day menu and the nav only.

## Nothing to do outside the repo

No environment variable, no setting, no post-deploy task.
