# Travel Map — Plan

**Status: tabled 2026-11-23 (Ted).** Before picking it up again, work through "Google APIs: to
research before building" below.

Designed 2026-11-18 (Ted), nothing built. Decisions D1–D18 are settled. D12–D18 came
from Ted's review of the mockup's proposals the same day. **The revised mockup (version 2) still
needs Ted's approval as a whole before anything is built.**

**This repo is public.** Every example here uses invented hotel, gathering and event names, and
the tests and fixtures for this plan must do the same. Cities and dates are public by decision.

## Why (Ted, 2026-11-18)

Two purposes, and the second is the sharper one:

1. **See trips on a map.** One trip, several, or any date range, past or future.
2. **Catch a gathering hotel that is too far from the venue.** When booking a hotel for a
   gathering, Ted often picks one that is too far or awkward to reach, because he doesn't always
   know where the venue is. The walking time from each gathering's hotel to its venue is shown, and
   anything **over 15 minutes on foot** is highlighted.

A third use is coming later and only shapes the seams here (see "Later: the tour feature"): given a
list of possible gatherings and their cities, which could reasonably be reached as part of a tour,
using train timings from Deutsche Bahn data.

## Mockup

<https://claude.ai/artifact/AKXAmCLq69Vdfh5WmtZrnC>. Its source is `travel-map-mockup.html` in that
session's scratchpad
(`/private/tmp/claude-501/-Users-tedyoung-IdeaProjects-github-jitterted-jittertravel/440919e5-1fdf-4265-89c3-7355fa4f5815/scratchpad/`).
Six states: on a trip today, home today, two trips with one walk over the limit, a date range
cutting through a trip, an address Google can't place plus a walk Google can't route, and no key
configured. Once approved, **build from the mockup itself**, not from the prose here.

## Decisions (Ted, 2026-11-18)

**D1 — A trip is a run of the away band's days.** `ScheduleGapProjector.awayDays()` already decides
which days the calendar stripes turquoise. A trip is a maximal run of consecutive days in that set.
Nothing else defines a trip, so the map and the calendar cannot disagree about one. This is the
first code that reads a trip's *boundaries*. `ScheduleTimeline.awayDays()`'s javadoc says
"deliberately a set of days and not a list of trips: nothing reads a trip's boundaries", which
stops being true and has to be rewritten in the same change.

**D2 — What's drawn.** Every hotel at its **street address**, every conference, gathering and
private-event **venue**, and flights, trains and ground transfers as lines between their ends.
Exact positions, not city level.

**D3 — Choosing what to show.** Any set of whole trips (tick boxes, with the shared FUTURE/ALL
toggle), **or** a date range. Past trips matter as much as future plans.

**D4 — A date range draws only what is inside it**, even when that cuts a trip in half. It does not
widen to whole trips.

**D5 — Default.** On a trip today: that trip, ticked and drawn. Home today: an empty map until a
trip or range is picked.

**D6 — Colour shows the kind, not the trip.** Hotels, venues, private events, flights, trains and
transfers each have one colour whichever trip they belong to. Accepted consequence: two trips
through the same city overlap with nothing to tell them apart but a tapped pin's dates.

**D7 — Tapping a pin shows its name and dates.** No link, no other detail. On the iPad a tap is the
only way to read a pin. Pins have no hover state (the hover rule).

**D8 — Google Maps, on the fly, in the browser.** The Maps JavaScript API draws the map, geocodes
each address and computes each walking route when the page is viewed. **No coordinate is stored.**
This fits Google's terms, which (as read on 2026-11-18, check again at build time) tie geocoding
results to display on a Google map and limit keeping coordinates to 30 days. The cost, accepted:
hotel street addresses go to Google on every view of the page.

**D9 — Walking time.** Google's walking route, not straight-line distance. A river and a bridge
800 m away make a straight-line figure lie. **Fixed threshold of 15 minutes.** Every pair shows its
time, and only times over 15 turn amber.

**D10 — The walking check covers gatherings only.** Not conferences, not private events.

**D11 — OWNER only, reached from the index nav card only.** The page is full of street addresses,
so FAMILY and anonymous viewers get nothing: no card, no greyed control, a 403 on the URL. No link
from the calendar, the away band or the gathering page for now.

## Decisions from the mockup review (Ted, 2026-11-18)

These were proposals P1–P7 in the first version of the mockup. Ted settled each one the same day.

**D12 — Trips or dates, never both.** Each has its own button, and the URL holds one or the
other: `?trip=2026-12-03&trip=2027-01-14` or `?from=2026-12-05&to=2026-12-31`. If both are present,
the page draws neither and says why. Two inputs that silently combine are hard to read back.

**D13 — A trip is named by its dates and its gatherings and conferences**, every one of them in
date order: "3–9 Dec 2026 · Coding Retreat", "… · Conf A, Conf B". **Private events never name a
trip.** A trip with no gathering or conference falls back to the cities it visits, in order and
without home. Its id in the URL is its first away day. A bookmarked id that no longer starts a trip
(a booking moved) draws nothing and says the trip was not found.

**D14 — The current trip wears a "current" chip** in the list.

**D15 — A date range keeps a hotel if any day of the stay is inside it, check-out day
included.** A stay from 3 to 5 Dec is drawn for a range starting 5 Dec. The map shows everywhere Ted
was at any point in the range. Legs and venues are kept when their own day is inside the range, in
their own zone.

**D16 — A gathering pairs with every hotel Ted sleeps in during it.** A hotel change
mid-gathering gives two rows. A gathering with no hotel (a local one) gets no row.

**D17 — Every hotel booking is drawn, and one that can still be cancelled is marked
"cancelable"**, in the walking list and in its pin's label. "Cancelable" means a `cancelBy` that
is recorded and has not passed at `now`, which is the rule `BookedHotelView.cancelDeadlinePassed`
already applies. It is **not** `BookingIntent`. Ted, 2026-11-18: *the idea of "tentative" is
probably going to go away; fully refundable cancelation is the more important attribute.* So the
projector reads `cancelBy` from `HotelBooked` and `HotelChanged` and does not read `bookingIntent`.

**D18 — The walking list sits under the map**, so the times can be read without tapping, and the
map also draws each walking route labelled with its time.

## Failure states (all in the mockup)

None of these may be silent, because a missing pin or row looks like a check that passed.

- **An address Google can't place:** listed above the map in amber, by name, kind and dates, with
  the exact address string that was tried.
- **No walking route between a hotel and its venue:** the row stays, with an amber
  "No walking route" chip.
- **No key configured:** the page works, the trip picker works, and a plain notice names the
  missing variable. Not a failed boot (see Deployment).

## What the zoom leaves out, on purpose

Per "Zooming out is lossy on purpose", the losses chosen:

- **No clock times anywhere.** A pin carries dates only.
- **No flight numbers, train service ids, transfer modes or booking details.** The map is about
  where, and those are about how.
- **No links from a pin** (D7).
- **Cancelled and dropped things are not drawn.** The map shows the plan as it stands.
- **No trip-colouring** (D6).

## Design

### Read model: a `TravelMapProjector`, built from events (R12)

None of the existing views carries everything the map needs. `BookedHotelView` has no street, for
one. So instead of widening several views (values carried and then stripped), one new projector
reads exactly the events the map uses and builds exactly what it draws:

- `HotelBooked` / `HotelChanged` / `HotelBookingCancelled`: name, address, check-in, check-out,
  `cancelBy` (D17; never `bookingIntent`)
- `GatheringPlanned` / `GatheringChanged`: title, venue name, address, start, end
- `ConferencePlanned` and its lifecycle, as the existing conference fold decides what is live: name,
  venue, address, start, end
- `PrivateEventPlanned` / `PrivateEventCancelled`: title, venue name, address, start, end
- `FlightBooked` / `FlightChanged` / `FlightCancelled`: the two airport codes and the two days
- `TrainBooked` / `TrainChanged` / `TrainCancelled`: the two station names and cities, the days
- `GroundTransferPlanned` / `GroundTransferCancelled`: the two ends' addresses, the day

Check the conference fold against `DuplicatedEventHandlingPlan.md` before writing it. That plan
counts the copies of the conference lifecycle fold, and this would be one more.

Trips come from `ScheduleGapProjector.awayDays()`. The two are **composed a layer up, in a
`TravelMap` aggregator** (R12), never by one projector reading the other.

**What leaves the server is an address string to geocode, not coordinates.** Each place is sent
as a query Google can geocode: `street, postalCode city, country` for an `Address`, the station
name plus city for a train, and "`<code>` airport" for a flight end. The geocoding happens in the
browser.

### The page

- **Route:** `GET /travel-map`, OWNER only. Added to `SecurityConfig` **and** the `policy()` matrix
  in `AuthorizationMatrixTest` in the same change (redaction rule 3). An index nav card, shown to
  the owner only.
- **Controller:** reads `?trip=` (repeatable) or `?from=&to=`, plus `?filter=` via
  `TimeView.fromParam`. Takes `now` from the injected `Clock` and today's date in the viewer's zone
  the same way the calendar does (`ViewerTodayZone`).
- **Renderer:** j2html, read-only, per the project split. It renders the picker, the legend, the
  failure notices and a JSON block with the places, the legs and the gathering–hotel pairs, then
  the script.
  - **Watch `TimeFilterToggleConventionTest`:** it discovers every static `render(List, TimeView)`
    in `web` and requires a `ListToolbar` create link. A map has nothing to create, so the renderer
    must not take that signature. Otherwise the convention would demand a "Book another …" link that
    makes no sense here.
- **Script:** loads the Maps JavaScript API with the key, geocodes each place, fits the map to them,
  draws the lines and pins, then asks for a walking route for each gathering–hotel pair and fills in
  the list. The 15-minute threshold lives in the script, as one named constant. That is a domain
  rule in JavaScript, and it's accepted, because the walking time only exists in the browser (D8).
  Geocoding a whole trip is one call per place. Cache within the page view so a hotel used twice is
  looked up once.
- **API names to confirm at build time:** `google.maps.Geocoder` for places, and the Routes library
  (`Route.computeRoutes`, walking) for the walks. Google moved new projects off the legacy
  Directions service in 2025. I haven't checked which form a new key gets today.

### Testing

- **`TravelMapProjectorTest`:** each event shapes the place list; a cancellation removes; changed
  addresses replace. Invented names only.
- **Trip runs:** a plain unit test turning a `Set<LocalDate>` into runs: one day, a gap of one day,
  adjacent runs, an empty set. With a fixture of more than one run, because a fixture of one proves
  nothing about *which* one.
- **The aggregator:** trip selection, trip naming (D13: several events, private events ignored,
  the city fallback), and D15's range rule with its boundaries (a stay whose check-out day is the
  range's first day is in, one checking out the day before is out).
- **Cancelable (D17):** `cancelBy` absent, in the future and passed, with `now` fixed from a
  `Clock.fixed(...)`.
- **Renderer test:** whole elements, including the JSON block the script receives. That is the
  contract the script is written against.
- **`js` tier:** the script against a **fake** `google.maps` object (a simplified working
  implementation: a fixed address-to-point table and fixed walking minutes), so the amber
  threshold at 15/16 minutes, the "could not place" list and the "No walking route" row are proved
  without the network. No Playwright test reaches Google.
- **Security:** `AuthorizationMatrixTest` rows for OWNER, FAMILY and anonymous.
- **By hand, on the real app, on the iPad:** pins landing where they should. Nothing automated can
  check that.

## Deployment

A Google Cloud project with billing, the **Maps JavaScript API** enabled (plus geocoding and routes
as the build confirms), and one **browser key**, restricted:

- by HTTP referrer to the production domain, `localhost:8080`, and the LAN address used for iPad
  testing
- by API to just the ones the page uses

The key goes in `GOOGLE_MAPS_BROWSER_KEY`. It is visible in the page source, which is normal for a
browser key, and the restrictions are what protect it. **Empty default: the app boots and the page
shows "Map not configured".** A missing map is a feature switched off, not a broken app, so the
fail-fast rule for required variables does not apply.

In the change that introduces it: a `DEPLOYMENT.md` table row **and** a `Pre-Push-Tasks.md` box
(create the key, set the restrictions, set the variable on the Railway service, before the push).
Not before. This plan doc does not create the need.

**Cost:** Google publishes a free monthly allowance per SKU. One trip view is about a dozen
geocodes, one map load and a couple of routes, which should be far under it. Check the current
numbers before enabling billing; they are not recorded here because they change.

## Google APIs: to research before building

Written 2026-11-23 from what I knew rather than from current Google docs. Each item is a question
whose answer can change the design.

1. **Which walking-route API a new project gets.** Google moved new projects off the legacy
   Directions API and `DirectionsService` in 2025, toward the Routes API (`Route.computeRoutes` in
   the Maps JS Routes library). Confirm that the replacement works from the browser with a
   referrer-restricted key, returns walking duration, and returns the route's path so it can be
   drawn (D18).
2. **Geocoding from the browser.** Confirm `google.maps.Geocoder` in the Maps JS API is still offered
   to new projects, and whether Google now steers toward Places API (New) text search or Address
   Validation instead. A hotel *name* plus address may match better through Places than through a
   bare geocode.
3. **The terms, read for this exact use.** That geocoded coordinates may only be shown on a Google
   map, how long a lat/lng may be cached (30 days was my understanding), and whether keeping them
   in memory for one page view raises any question. This is what D8 rests on.
4. **Pricing and the free allowance.** Since March 2025 Google gives a free monthly cap per SKU
   rather than a $200 credit. Find the caps for Dynamic Maps, Geocoding and the walking route SKU,
   and set a **budget alert and per-API quota caps** in Google Cloud, so a bug that loops on
   geocoding costs nothing.
5. **Key restrictions.** Confirm that one browser key can be limited both by HTTP referrer
   (production domain, `localhost:8080`, the LAN address for the iPad) and by API. Check whether a
   bare LAN IP is an accepted referrer pattern, or whether iPad testing needs another way.
6. **Rate limits from one browser.** A trip of about 12 places means about 12 geocodes and a few
   route requests on one page load. Check for per-second limits that would need the requests
   spaced out.
7. **Map ID and markers.** Advanced Markers (custom pin colours per kind, D6) need a Map ID created
   in the Cloud console. Confirm whether that costs anything and whether the legacy `Marker` is
   still allowed for new projects.

## Later: the tour feature (not part of this plan)

Ted, 2026-11-18: *given a list of potential gatherings with their cities, which ones would be
reasonable to reach as part of a "tour".* A separate feature, using train timings from Deutsche
Bahn data, that would use this map.

What that means for this plan, and nothing more (no abstraction before a second user):

- Its places are **candidates**, not bookings, so they won't come from `TravelMapProjector`. Keep
  the JSON block the script reads as plain **places and legs**, each carrying its own kind, so a
  second source can fill the same shape. Don't build that second source or a generic interface now.
- Its legs are **train connections with durations** that come from DB, not from Google. Drawing
  them is the same line as a booked train. Fetching them is a server-side job with its own key and
  rate limits, and the DB data's terms need reading before any of it is designed.

## Open questions

None, apart from approving mockup version 2 as a whole.
