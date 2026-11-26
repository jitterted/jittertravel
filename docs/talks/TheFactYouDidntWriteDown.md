# The Fact You Didn't Write Down

*Talk notes, from a JitterTravel production bug found 2026-11-16. Audience: event-sourcing
practitioners.*

> **About the data.** Every event below is from the production backup of 2026-11-15, except the
> ending (270 and 271), which is from the backup of 2026-11-26. The two backups agree on every
> event up to 269. Sequence numbers, names, streets, timestamps and typed text are as stored. Ids are cut to their first
> eight characters. Event payload times are UTC; where the prose gives a clock time, it is Berlin
> local time (UTC+1 in November).

## TL;DR

On November 20 I spend the day at Sanssouci in Potsdam: an audioguide of the palace at 12:10, then
the Grand Tour of the Neues Palais at 14:40. At 16:00 I go on to my hotel in Berlin. When I planned
that transfer, the form offered my hotel bookings in a dropdown, and I picked **Motel One
Berlin-Potsdamer Platz**. The app copied the hotel's name and street into the transfer and saved
them. It did not save *which booking* I had picked.

The next day I switched to a different Motel One, **Berlin-Bellevue**. I canceled Potsdamer Platz,
typed "Booked Berlin-Bellvue" into the reason box (typo and all), and booked Bellevue 40 seconds
later. My itinerary kept sending me to Potsdamer Platz, a hotel I no longer had. Nothing warned me.
The transfer held only a name and an address, so nothing in the app could tell that the canceled
booking was the one the transfer was going to. The schedule check compares cities, and both hotels
are in Berlin, so it found nothing to report. Both are Motel Ones, too, so the stale entry looked
almost right. The only clue was the second half of a hotel name, and I happened to notice it while
reading my own itinerary.

The fix going forward is one field: save the booking id next to the copied address. That field
can't be added to the transfers already in the log. For those, the app has to work the link out by
matching names and streets against old booking events. And the app missed a second fact. It has no
way to say "Bellevue *replaces* Potsdamer Platz", so I wrote it as a sentence in the reason box.
That's the talk: what to store when a command looks something up, how to recover a link you never
stored, and which kind of processor is safe to do the recovering.

## The story

On Nov 19 I sleep in Potsdam. On Nov 20 I'm at Sanssouci until 16:00, then take a ground transfer
to my Berlin hotel, arriving at 17:00. The plan didn't start that way. Until Nov 14 the day was a
morning regional train from the Potsdam hotel straight to Berlin. When I added the palace, I
replaced that train by hand: cancel the old transfer, plan a new one.

Bellevue wasn't a new hotel either. I'd had it booked for later that week (Nov 22–26) until the
evening of Nov 14, when I cut the Berlin stay short with the reason "leaving Berlin early to
Darmstadt".

| seq | when (UTC)       | event                    | what happened                                                                                   |
|-----|------------------|--------------------------|-------------------------------------------------------------------------------------------------|
| 226 | Nov 9, 09:57:33  | `HotelBooked`            | Motel One Berlin-Potsdamer Platz, 12 Leipziger Platz, Nov 20–22                                 |
| 231 | Nov 9, 14:07:31  | `GroundTransferPlanned`  | Holiday Inn - the niu (Potsdam) → Motel One Berlin-Potsdamer Platz, Nov 20 11:00–11:55, mode "Regional Train" |
| 240 | Nov 14, 18:25:52 | `PrivateEventPlanned`    | "Audioguide (12:10pm) and Grand Tour (2:40 PM)", Sanssouci, Nov 20 12:10–16:00                  |
| 241 | Nov 14, 18:26:08 | `GroundTransferCancelled`| The morning train (231), 16 s later                                                             |
| 242 | Nov 14, 18:27:13 | `GroundTransferPlanned`  | Sanssouci → **Motel One Berlin-Potsdamer Platz**, Nov 20 16:00–17:00, no mode                   |
| 243 | Nov 14, 18:27:44 | `HotelChanged`           | Potsdamer Platz check-in moved to 18:00, 31 s after planning the transfer                       |
| 244 | Nov 14, 18:34:21 | `HotelBookingCancelled`  | Motel One Berlin-Bellevue, Nov 22–26. Reason: *"leaving Berlin early to Darmstadt"*             |
| 245 | Nov 14, 18:34:34 | `HotelChanged`           | Potsdamer Platz extended to Nov 23, 13 s later                                                  |
| 251 | Nov 15, 14:16:04 | `HotelBookingCancelled`  | Potsdamer Platz canceled. Reason: *"Booked Berlin-Bellvue"*                                     |
| 252 | Nov 15, 14:16:44 | `HotelBooked`            | Motel One Berlin-Bellevue, 21 Paulstraße, Nov 20–23, check-in 15:00 — **40 seconds later**      |
| 270 | Nov 18, 10:20:17 | `GroundTransferCancelled`| The stale transfer (242), two days after I spotted it                                           |
| 271 | Nov 18, 10:23:27 | `GroundTransferPlanned`  | Hotel am Luisenplatz → Motel One Berlin-Bellevue, Nov 20 17:00–18:00, mode *"92/605/695 to Potsdam Hbf -> S7 towards Ahrensfelde to Bellevue"* — 3 min 10 s later |

After 252, the itinerary for Nov 20 showed the 16:00 transfer from Schloss Sanssouci to Motel One
Berlin-Potsdamer Platz. A hotel I no longer had, one Motel One away from the right answer.

When I fixed it on Nov 18, I didn't point the transfer at Bellevue. I canceled it and planned a
different one: it now starts at Hotel am Luisenplatz instead of the palace, leaves an hour later,
and names the lines it takes to Potsdam Hbf and the S-Bahn on to Bellevue. Only the destination is the change an app could
have worked out.

## The events

The transfer, as stored. Note what the destination carries: a name and an address. No booking id.

```json
{
  "sequence": 242,
  "type": "GroundTransferPlanned",
  "payload": {
    "groundTransferId": { "id": "b951dc59-…" },
    "originName": "Schloss Sanssouci Audioguide and Neues Palais Führung Grand Tour",
    "origin": { "street": "5 Allee nach Sanssouci", "city": "Potsdam", "region": "Brandenburg",
                "postalCode": "14471", "country": "DE", "locationForMatching": "Potsdam" },
    "originAirportCode": "",
    "destinationName": "Motel One Berlin-Potsdamer Platz",
    "destination": { "street": "12 Leipziger Platz", "city": "Berlin", "region": "",
                     "postalCode": "10117", "country": "DE", "locationForMatching": "Berlin" },
    "destinationAirportCode": "",
    "departsAt": { "utc": "2026-11-20T15:00:00Z", "zone": "Europe/Berlin" },
    "arrivesAt": { "utc": "2026-11-20T16:00:00Z", "zone": "Europe/Berlin" },
    "mode": ""
  }
}
```

Potsdamer Platz as it last stood, the cancellation, and Bellevue:

```json
{ "sequence": 245, "type": "HotelChanged",
  "payload": { "hotelBookingId": { "id": "57b82858-…" },
               "hotelName": "Motel One Berlin-Potsdamer Platz",
               "address": { "street": "12 Leipziger Platz", "city": "Berlin", "postalCode": "10117",
                            "country": "DE", "locationForMatching": "Berlin" },
               "checkIn":  { "utc": "2026-11-20T17:00:00Z", "zone": "Europe/Berlin" },
               "checkOut": { "utc": "2026-11-23T10:00:00Z", "zone": "Europe/Berlin" },
               "cancelBy": { "utc": "2026-11-20T07:00:00Z", "zone": "Europe/Berlin" },
               "bookingIntent": "TENTATIVE" } }

{ "sequence": 251, "type": "HotelBookingCancelled",
  "payload": { "hotelBookingId": { "id": "57b82858-…" },
               "reason": "Booked Berlin-Bellvue" } }

{ "sequence": 252, "type": "HotelBooked",
  "payload": { "hotelBookingId": { "id": "ace43c54-…" },
               "hotelName": "Motel One Berlin-Bellevue",
               "address": { "street": "21 Paulstraße", "city": "Berlin", "postalCode": "10557",
                            "country": "DE", "locationForMatching": "Berlin" },
               "checkIn":  { "utc": "2026-11-20T14:00:00Z", "zone": "Europe/Berlin" },
               "checkOut": { "utc": "2026-11-23T10:00:00Z", "zone": "Europe/Berlin" },
               "cancelBy": { "utc": "2026-11-20T08:00:00Z", "zone": "Europe/Berlin" },
               "bookingIntent": "TENTATIVE" } }
```

## How the id got lost

The plan-transfer form offers hotels as `hotel:<bookingId>`. The command handler resolves that
token, copies the booking's name and address into the event, and moves on. The id was in hand and
was never written.

That was a deliberate design decision, and half of it was right:

> The address is **snapshotted into the event**, never referenced live: changing the hotel later
> must not silently rewrite a past transfer. — `GroundTransferPlan.md`

The snapshot answers **"what did I plan?"** Only a reference answers **"is it still true?"** The
design needed both and stored one. The same plan doc lists "any link between a transfer and the
hotel it serves" as deferred, which is the moment the fact was lost: not in code, in a decision
that a read model would never need it.

## Why nothing noticed

- **The itinerary** renders the snapshot. It is accurate about the past and wrong about the present.
- **The schedule-problems report** compares *cities*. The transfer lands in Berlin, and Motel One
  Berlin-Bellevue is in Berlin, so there is no gap to report.
- **The cancel-hotel page** could not say "1 transfer goes to this hotel", because no read model
  knows that.

The only signal was me reading my own itinerary and noticing "Potsdamer Platz" where I expected
"Bellevue".

## Two missing facts

1. **Transfer → booking.** Which booking an endpoint was resolved from.
2. **Booking → booking.** That Bellevue *replaced* Potsdamer Platz. The UI has Book and Cancel;
   there is no Replace. So a replace was recorded as two unrelated events, in either order.

The second one was not truly lost. Here is every cancellation reason in the log, as I typed it:

- `"Booked Mövenpick Hamburg"`
- `"Rebooked for one day later"`
- `"leaving Berlin early to Darmstadt"`
- `"Booked different hotel"`
- `"Booked Berlin-Bellvue"`
- `"Booked closer hotel Bed & Breakfast am Luisenplatz"`
- `"Replaced with better hotel"`

Five of seven cancellations say the hotel was replaced, and three name the replacement, in prose.
**A free-text field is where the unmodelled facts in your domain go.** Read yours.

## Recovering it: all the data is there

Even without the id, the log is enough to trace the transfer forward:

1. **Transfer → booking.** Transfer 242's destination
   `("Motel One Berlin-Potsdamer Platz", "12 Leipziger Platz")` equals booking `57b82858`'s
   `(name, street)` in one of its snapshots (`HotelBooked` 226 or any `HotelChanged`). Match on
   any version, not just the latest: the booking could have been edited after the transfer was
   planned. This one was, twice: 243 moved its check-in and 245 extended it.
2. **Booking → canceled.** `HotelBookingCancelled` 251 names `57b82858`.
3. **Canceled → replacement.** A booking that is still live, in the same city
   (`locationForMatching`, case-insensitive), with a check-in on the same **local** date in the
   hotel's zone. That finds exactly one: `ace43c54`, Motel One Berlin-Bellevue.

Four details the production data forced:

- **Either order.** In Hamburg and Berlin I canceled first, then booked (39 s and 40 s apart). In
  Potsdam I booked Bed & Breakfast am Luisenplatz first and canceled Holiday Inn - the niu 20 s
  later. A rule that assumes "cancel, then the next booking" misses that one.
- **Chains.** Potsdam went Holiday Inn - the niu → Bed & Breakfast am Luisenplatz → Hotel am
  Luisenplatz in 22 minutes (18:06 to 18:28 UTC on Nov 15). Requiring the successor to be *still
  live* collapses the chain to where I actually sleep, which is the right answer for "where does
  this transfer go now". It is the wrong answer for "what replaced what".
- **Local date, not UTC date.** Check-ins are stored as instants with a zone. A late check-in can
  be a different UTC date from its local one.
- **Same hotel, several bookings.** I booked Motel One Berlin-Bellevue three times, with the same
  name and street each time: Nov 21–26 (224), Nov 22–26 (229) and Nov 20–23 (252). The first two
  are canceled. A transfer to Bellevue matches all three, so a rule that takes the first match can
  land on a canceled booking and report a transfer that is fine. A transfer is stale only when
  *every* booking it matches is canceled. That costs something the other way: a live booking at
  the same hotel in a different week would hide a stale transfer. Matching on the stay's dates as
  well as the name and street would close that gap.

## Three processors, compared

All three start from the same trace. They differ in what they *do* with it, and that decides the
risk.

### 1. A read model that reports

A projector folds bookings, cancellations and transfers, runs the trace, and emits a problem:

> **Transfer goes to a canceled hotel.** Schloss Sanssouci → Motel One Berlin-Potsdamer Platz,
> Nov 20 16:00. Motel One Berlin-Bellevue is booked in Berlin that night. *[Cancel transfer]*
> *[Plan a new one]*

- **Writes nothing.** A wrong inference is a wrong *suggestion*, and the human decides.
- **Rebuilt on every replay.** Improve the rule tomorrow and it applies to every event already in
  the log. No migration.
- **Built from events alone.** It never consults another read model, so it cannot inherit a bug
  from one.
- **Weakness:** the inference runs forever. The heuristic is the permanent source of the fact.

A sketch, not shipped code. It is written against JitterTravel's real event types, and it checks
only the destination end; the origin is the same with the origin fields.

```java
class TransfersToCanceledHotelsProjector implements EventStreamConsumer {

    record HotelVersion(String name, String street, Place place, LocalDate checkInDate) {}
    record StaleTransfer(GroundTransferPlanned transfer, List<HotelBookingId> gone,
                         Optional<HotelBookingId> probablyReplacedBy) {}

    private final Map<HotelBookingId, List<HotelVersion>> versions = new HashMap<>();
    private final Set<HotelBookingId> canceled = new HashSet<>();
    private final Map<GroundTransferId, GroundTransferPlanned> transfers = new HashMap<>();

    @Override
    public void handle(Stream<StoredEvent> events) {
        events.forEach(stored -> {
            switch (stored.payload()) {
                case HotelBooked e -> remember(e.hotelBookingId(), e.hotelName(), e.address(), e.checkIn());
                case HotelChanged e -> remember(e.hotelBookingId(), e.hotelName(), e.address(), e.checkIn());
                case HotelBookingCancelled e -> canceled.add(e.hotelBookingId());
                case GroundTransferPlanned e -> transfers.put(e.groundTransferId(), e);
                case GroundTransferCancelled e -> transfers.remove(e.groundTransferId());
                default -> {}
            }
        });
    }

    // The same hotel can be booked more than once (Bellevue was booked three times), so a
    // transfer is stale only when every booking it matches is canceled.
    List<StaleTransfer> staleTransfers() {
        return transfers.values().stream()
                .flatMap(transfer -> {
                    List<HotelBookingId> matches = bookingsAtDestination(transfer);
                    boolean stale = !matches.isEmpty() && canceled.containsAll(matches);
                    return stale
                            ? Stream.of(new StaleTransfer(transfer, matches, replacementFor(matches)))
                            : Stream.empty();
                })
                .toList();
    }

    // Any version matches: the booking may have been edited after the transfer was planned.
    private List<HotelBookingId> bookingsAtDestination(GroundTransferPlanned transfer) {
        return versions.entrySet().stream()
                .filter(entry -> entry.getValue().stream().anyMatch(version ->
                        version.name().equals(transfer.destinationName())
                        && version.street().equals(transfer.destination().street())))
                .map(Map.Entry::getKey)
                .toList();
    }

    // Still live, same city, check-in on the same local date as one of the canceled bookings.
    // Either order works, because this runs after the fold; a chain of replacements ends at the
    // live one. Exactly one, or none: with two candidates it says nothing rather than guess.
    private Optional<HotelBookingId> replacementFor(List<HotelBookingId> gone) {
        List<HotelBookingId> candidates = gone.stream()
                .map(this::latest)
                .flatMap(was -> versions.keySet().stream()
                        .filter(id -> !canceled.contains(id))
                        .filter(id -> latest(id).place().matches(was.place())
                                      && latest(id).checkInDate().equals(was.checkInDate())))
                .distinct()
                .toList();
        return candidates.size() == 1 ? Optional.of(candidates.getFirst()) : Optional.empty();
    }

    private void remember(HotelBookingId id, String name, Address address, ZonedTimestamp checkIn) {
        versions.computeIfAbsent(id, _ -> new ArrayList<>()).add(new HotelVersion(
                name, address.street(), Place.of(address), checkIn.localDateTime().toLocalDate()));
    }

    private HotelVersion latest(HotelBookingId id) {
        return versions.get(id).getLast();
    }
}
```

What the slide should point at: **there is no command, no write and no `CommandExecutor`.** It
reads five event types and answers a question. Delete it and the log is exactly as it was.

### 2. A "Translator" that publishes `HotelReplaced`

On the second half of a cancel/book pair, emit `HotelReplaced(from: Potsdamer Platz, to:
Bellevue)` so every downstream consumer gets the fact as an event.

**It isn't a Translator.** A Translator is stateless: one event in, a different event out. This
rule needs a fold of every live booking, in either order, across time. Something stateful that
writes is an **Actuator**: it issues a command (`RecordHotelReplacement`), and the decider accepts
or refuses it. Getting the name right is the point. It forces the questions a "translator" hides:

- **The inferred fact becomes permanent.** If the rule is wrong, the fix is a compensating event,
  and every consumer has already acted on the first one.
- **Replay must not re-fire it.** An Actuator records what it has done (JitterTravel's family email
  sender records `FamilyNotified` for exactly this), or it acts again on every boot.
- **The person never said it.** It's a guess, stored as if it were a recorded fact. "Replaced with
  better hotel" was the human saying it, and it's the only version of this fact I would trust.

### 3. An Actuator that fixes the transfer

On a detected replacement, issue a command to re-point the transfer at Bellevue.

- **There is no command to issue.** `GroundTransferChanged` does not exist. Changing a transfer is
  cancel-then-plan, by hand. I did it twice in this story: when I added the palace, I canceled the
  morning train from Holiday Inn - the niu (241) and planned the 16:00 transfer (242) 65 seconds
  later; and when I fixed the bug, I canceled 242 (270) and planned 271 three minutes later.
- **It makes the user's decision for them.** Here is what an automatic re-point would have
  produced, next to what I actually planned:

  |      | 242 re-pointed                     | 271, what I planned                                                  |
  |------|------------------------------------|----------------------------------------------------------------------|
  | from | Schloss Sanssouci                  | Hotel am Luisenplatz                                                 |
  | to   | Motel One Berlin-Bellevue          | Motel One Berlin-Bellevue                                            |
  | time | 16:00–17:00                        | 17:00–18:00                                                          |
  | mode | *(empty)*                          | "92/605/695 to Potsdam Hbf -> S7 towards Ahrensfelde to Bellevue"    |

  The re-point gets one row of four right. A different hotel is a different street (12 Leipziger
  Platz, 10117, against 21 Paulstraße, 10557), so it can mean a different ride, and here it meant a
  different plan for the afternoon. The Mannheim case below is worse: a stay replaced by two
  hotels in two cities. No automatic re-point can be right there.
- **It's the one most likely to fix the problem silently and wrongly.** A wrong fix also removes
  the evidence that anything was wrong.

### The comparison

|                               | Report (read model) | Record (`HotelReplaced`) | Fix (re-point transfer) |
|-------------------------------|---------------------|--------------------------|-------------------------|
| Writes to the log             | no                  | yes, an inferred fact    | yes, a decision          |
| A wrong inference costs       | a wrong suggestion  | a compensating event     | a wrong trip             |
| Rule improvements apply to    | all history         | future events only       | future events only       |
| Safe on replay by default     | yes                 | no                       | no                       |
| Who decides                   | the human           | the heuristic            | the heuristic            |

**What I'd ship:** the report now, because it is safe and covers the existing log. Then fix the
source. Store the booking id on each transfer endpoint going forward. And give the UI a real
**Replace** action, so the *human* records `HotelReplaced` and nobody has to infer it.

## Validating the rule against production

Before trusting "same city, same check-in date", I ran it over every hotel cancellation in the log.

| seq | canceled                                         | reason as typed                                       | rule finds                    | what really happened                                                                                  |
|-----|--------------------------------------------------|-------------------------------------------------------|-------------------------------|-------------------------------------------------------------------------------------------------------|
| 201 | Prize by Radisson, Hamburg St. Pauli, Nov 8      | "Booked Mövenpick Hamburg"                            | Mövenpick Hamburg ✓           | Replace, cancel then book (39 s)                                                                      |
| 228 | Motel One Berlin-Bellevue, Nov 21                | "Rebooked for one day later"                          | nothing                       | Same hotel rebooked from Nov 22, 53 s later: a new date                                               |
| 244 | Motel One Berlin-Bellevue, Nov 22                | "leaving Berlin early to Darmstadt"                   | nothing                       | Trip shortened; Motel One Berlin-Potsdamer Platz extended a night, 13 s later                         |
| 250 | Motel One Mannheim, Nov 23–25                    | "Booked different hotel"                              | nothing                       | **Split:** NH Mannheim Nov 25–26 (booked 47 s before), Premier Inn - Darmstadt City Centre Nov 23–25 (booked the next day) |
| 251 | Motel One Berlin-Potsdamer Platz, Nov 20         | "Booked Berlin-Bellvue"                               | Motel One Berlin-Bellevue ✓   | **The bug in this doc.** Cancel then book (40 s)                                                      |
| 267 | Holiday Inn - the niu, Potsdam, Nov 19           | "Booked closer hotel Bed & Breakfast am Luisenplatz"  | Hotel am Luisenplatz ✓        | Book then cancel (20 s); the B&B was itself replaced 20 minutes later                                 |
| 268 | Bed & Breakfast am Luisenplatz, Potsdam, Nov 19  | "Replaced with better hotel"                          | Hotel am Luisenplatz ✓        | Replace, cancel then book (65 s)                                                                      |

- **No false positives:** every match is where I actually slept.
- **Three misses, and all three are correct misses.** None of them is a one-for-one replacement.
  - **244:** the replacement was a `HotelChanged` on a *different* booking (extending Motel One
    Berlin-Potsdamer Platz to Nov 23).
  - **250:** one stay became two hotels in two cities.
  - **228:** a different night at the same hotel.

  "Replace" is not one relationship. It is at least four: substitute, reschedule, absorb into
  another stay, split.
- **The order varies:** of the four matches, cancel-then-book three times, book-then-cancel once.
- **Seven cancellations is a small sample.** It's enough to show the rule doesn't misfire. It isn't
  enough to say it never will.

## Takeaways

- **When a command resolves a reference into values, store the identity as well as the values.**
  Snapshot for history, id for "is it still true". It costs one field.
- **"Must not change later" is a rule about projections, not about what you store.** A read model
  can freeze a value and still follow a link.
- **You can rebuild any projection; you can't backfill a fact.** Every event written before the fix
  will be missing the id forever. Inference is the only way back, and it's only as good as the
  rule.
- **If users pair two events to mean one thing, the model is missing an event.** Cancel + book =
  replace. Look at your free-text fields for the evidence.
- **Name the processor honestly.** If it needs state and it writes, it's an Actuator, and it owes
  you idempotency, replay safety and a story for being wrong.
- **Prefer the processor that writes nothing** until the human has a way to say the fact
  themselves.
