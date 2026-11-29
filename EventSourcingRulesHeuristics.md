# Event Sourcing — Rules & Heuristics

A living list of rules ("never violate") and heuristics ("prefer, here's why")
we follow in this codebase. New ones are appended as we discover them.

---

## Terminology

**Processor** is the general word for an automation component that consumes
events and is not a projection. There are two kinds, and the names are not
interchangeable (Ted, 2026-10-05):

- **Translator** — stateless. Takes an incoming event and emits a *different*,
  usually externally published, event (a Collaboration or Integration event).
  Requires no state.
- **Actuator** — may hold or derive state, and **acts by issuing a Command** when
  an event moves it into a particular state of its state machine. Crossing a
  threshold counts as a simple state machine.

The point of the distinction is that the class name tells a reader whether the
thing holds state and whether it emits events or issues commands. The one in the
tree is `FamilyNotificationActuator`: it folds the last `FamilyNotified` and the
conference's standing, and issues `NotifyFamily` — an Actuator, renamed from
`…Translator` on 2026-10-05 when the distinction was drawn. Prose in
`docs/FamilyEmailNotificationsPlan.md` written before that still says
"Translator" and carries a note to read it as the actuator. **When to reach for
one at all is H9**: a state machine alone is not the reason.

---

## Rules (do not violate)

### R1. Never make an automated decision from an asynchronous projection — until reads carry LSN-seen and appends are conditional.

A projection is unsafe to decide from only when it can **lag** the log: a stale
read gives an obsolete decision. Today every projector is registered with
`EventStore.subscribe` and updated inside `append`, before `append` returns, on a
single instance. Such a **synchronous** projection is as current as a fold of
`eventsForDecision()`, and may supply a decision context. An **asynchronous** one
can lag: anything registered with `subscribeAsync`, anything fed through a
transport, or anything on another instance. Never decide from one.

**"Synchronous" assumes one instance.** A second replica makes every projection
asynchronous with respect to the other replica's appends, so the exemption ends
the day a second replica runs, unless the condition below already holds.

**The restriction lifts when both of these exist:**

1. every result a read model returns carries the **last sequence number it had
   seen** (LSN-seen), and
2. appends are **conditional** on it (the `afterPosition` of
   `docs/CommandConsistencyEventStore.md` §2–3). An append decided on facts older
   than the log is refused, the context is rebuilt and the command retried.

Staleness is then a retry cost, not a correctness bug, and any projection may
feed a decision. At that point LSN-seen goes on **every** read model.

**What neither a synchronous projection nor a stream fold protects against:** two
concurrent commands. `CommandExecutor.execute` decides and then appends without a
lock across both. The conditional append closes that too.

*Ted, 2026-10-10, relaxing the earlier "never use a projection (read model) to
make an automated decision". Which source to prefer, where R1 allows several, is
in R3.*

### R2. Events are immutable, in the domain, and implement `Event`.

Events live in `dev.ted.jittertravel.domain` as Java `record`s that
implement the `Event` marker interface. Once written, an event is never edited
or deleted — corrections happen by emitting a new compensating event.
Note that these are not *Domain Events* in the sense of Domain-Driven Design,
but are private to this Bounded Context and are not to be accessed from,
nor published to, any external module or process.

### Corollary of R2

**R2a. An event is named for the fact that happened, in the past tense — never
for the storage operation.** `CfpOpened`, not `CfpWindowRecorded`; `InvitedToSpeak`,
not `SpeakingInvitationReceived`; `TalkSubmitted` / `TalkAccepted` / `TalkRejected` /
`TalkWithdrawn`. Reject names built on *Recorded*, *Created*, *Updated*, *Set*,
*Window* and their kin: they describe a table mutation, which leaks storage
mechanics into the domain and reads wrong when replayed as history (Ted,
2026-08-18). The existing full-snapshot `*Changed` events are the CRUD-shaped
exception H1 explains and does not endorse.

### R3. Commands are pure domain functions.

Command classes live in `dev.ted.jittertravel.domain` and expose an
`execute(...)` method that returns `Stream<? extends Event>` (or throws a
domain exception). They take only value inputs (DTO, current time, any folded
state needed for decisions). They have no infrastructure dependencies.

**A rich decision context is the direction of travel, not a cost** (Ted,
2026-09-06, when `BookTrainContext` grew to carry every live leg so an overlap
could be judged: *"that's a GOOD thing: it's a pattern that will become more
common as UI tasks become more complex"*). A decision that depends on what else
is on the schedule can only be made honestly by a context that carries what else
is on the schedule. Fold *live* state (apply the cancellations); where two
commands want the same facts build one shared value rather than two
near-identical folds; keep it in `domain`.

**Where the facts come from** (Ted, 2026-10-10; rewritten 2026-10-18):

- **A synchronous read model that this slice built, or one built on purpose to be
  general** — the `Active*` read models in `docs/ActiveReadModelsPlan.md`. A read
  model that already exists is the cheapest answer there is: it has been computed.
- **A fold of the event stream where no such read model exists.** When a second slice
  wants the same fold, that is the signal to build the general read model, not to
  copy the fold (`LiveConferencePlan` collapsed five copies; fourteen more are in
  that plan).
- **An asynchronous read model** — only once R1 allows it (LSN-seen and conditional
  appends).

**The concern is coupling, never cost.** A read model another slice built for its own
page is off limits for a decision: a change made for that page silently changes what
the command decides, and across slices the only coupling is through events. Within a
slice it is natural — `ChangeTrain` reading the change-train form's details projector
was never a violation. R1 says whether a read model is *safe* to decide from; this
says whether it is the *right* one.

Until 2026-10-18 this section ranked a stream fold *above* an existing synchronous
read model as "cheaper". It is not — any retrieval from the log has a cost (Ted) — and
the ranking was withdrawn; it had produced a cleanup item telling four correct
services to stop reading their own slice's read model.

### R4. Application services orchestrate the write path in a fixed order.

1. Reject if the event store is in read-only mode.
2. Persist the command to the write-ahead log (idempotency boundary).
3. Fold any state the command needs from the authoritative event stream.
4. Run the pure domain command to compute new events.
5. Append events to the `EventStore`.

### R5. Read-only fallback on persistence failure.

If the durable event store cannot be loaded at startup, or cannot accept an
append at runtime, the application enters a read-only mode and rejects new
commands. Failures are surfaced, never silently swallowed.

### R6. The event log is append-only; stored events may never be modified or deleted.

`UPDATE` and `DELETE` against the event store are prohibited. An event, once
appended, is permanent. Corrections to domain state happen by appending new
compensating or superseding events — never by mutating or removing existing
rows.

This rules out SQL-level rewrites as a migration strategy for field renames
(see R7). The permitted migration paths are deserialization-time transforms
(`@JsonAlias`, custom `JsonDeserializer`, or upcaster chains) and adding new
optional fields.

---

### R7. Do not change an existing event's structure without a migration plan.

Once an event type has been persisted, its shape is contract. Removing,
renaming, or retyping a field — or changing the meaning of an existing
field — requires a deliberate migration: at minimum the deserializer must
keep reading old rows correctly, and any consumer (projection, fold) that
read the field must continue producing the right state on replay.

**What is safe without migration:** adding a new optional/nullable field
that no existing fold or projection consumed. Old persisted rows
deserialize with the new field set to its default (e.g., `null`), and no
existing replay path observes a difference.

**What requires a migration:** removing a field, renaming a field,
changing a field's type, narrowing a previously-nullable field,
re-interpreting an existing field's meaning, or splitting one event type
into several. Migration may take the form of in-place upcasting at
deserialization, a one-off conversion that rewrites stored rows, or
introducing a new event type and leaving the old one in place.

### Enforcement of R7

We pair the rule with mechanical checks. Adopted now (cheapest), with
heavier options recorded for later.

**Adopted: golden-payload deserialization tests.** For every persisted
event type we keep one canonical JSON sample as an inline text block in
`GoldenEventDeserializationTest` — **added in the same change that introduces
the event** (standing practice, Ted 2026-08-13; `EventTypesTest` enforces
registration but nothing enforces the sample, so this is a discipline rule) (samples are well under the 30-line
threshold for a separate file; there is no `event-samples/` resource
directory). Legacy-shape samples live in the same test and are routed
through `EventPayloadUpcaster` before binding, since the removed keys
would otherwise trip the strict mapper. That mapper is a
`JsonMapper` configured with `FAIL_ON_UNKNOWN_PROPERTIES = true`
(stricter than production, which ignores unknown properties) so that:

- *Adding* an optional nullable field still passes (old JSON has no such
  field; deserialization populates `null`).
- *Removing* a field fails (the old JSON still carries it, and unknown
  properties are now errors).
- *Renaming* a field fails for the same reason.
- *Changing* a field's type generally fails at parse time.

This is a CI-time gate, not a runtime gate. It catches structural
regressions; it does not catch semantic re-interpretation of an existing
field (you can change what a field *means* without changing its name or
type — that always requires human judgment).

**Deferred options, to reconsider as the system grows:**

- *Reflection snapshot test.* Reflect over every `Event` record and emit
  a stable signature (component name + type + nullability); compare
  against a committed `event-schema.txt`. Catches pure renames and
  type-narrowing more sharply than the golden-payload test, at the cost
  of more cross-cutting test machinery.

- *PR template checklist.* A line in `PULL_REQUEST_TEMPLATE.md`: *"If
  this PR changes an existing event record, the migration plan is in the
  description."* Cheap to add alongside any mechanical check.

**No longer deferred — the versioned upcaster chain is built** (was listed
here as `@EventSchema(version = N)` + upcaster chain). Both halves shipped:

- *Stable name:* `infrastructure/EventTypes.java`, a logical-name registry
  with an append-only alias log, decouples the `event_log.type`
  discriminator from Java class identity. (`TaggedEventStoreQueryingDesign.md`
  proposed an `@EventName` annotation for this; the registry does the same
  job, so that proposal is obsolete — do not add a second discriminator
  mechanism.)
- *Version:* a per-row `event_log.schema_version` column (a column, not a
  payload key — see `docs/archived/LegacyEventEagerMigrationPlan.md`), with the current
  version per type hanging off `EventTypes.register(...)`, and
  `EventPayloadUpcaster` climbing one `EventUpcaster` rung per version step
  on every read path. This is the **runtime** guarantee this entry wanted.
  Mechanism doc: `docs/EventPayloadUpcasterDesign.md`.

### Corollaries of R7 (learned the hard way, 2026-06 → 2026-08)

Three rules the migrations of that period paid for. Full retrospective:
`docs/MigrationLessonsLearned.md`.

**R7a. An upcaster rung is a pure function of (payload, constants).** No
external lookup, no injected resolver, no I/O. The datetime rungs violate
this — they re-derive a zone from `LocationZoneResolver` on every read — and
the bill came due three ways: one unknown city (Casablanca) killed boot
replay; one data-entry error (Antwerp filed under country "Brussels") became
a resolver hack that cannot be removed, because fixing the hotel appends a
new event and never rewrites the bad original; and the resolver's coverage
became a permanent replay dependency. If a transform needs a lookup, do the
lookup **once**, eagerly, and bake the result into the row
(`/admin/migrate-legacy-events`). Judge a new rung by whether deleting its
collaborators would change any decoded value.

**R7b. A golden sample is a fossil: add, never edit.** A shape change adds a
new sample of the shape being **retired**, alongside the current one. Hotels
and trains rewrote their samples in place, so the repo carried zero coverage
of any legacy shape until the gathering slice needed it. A legacy sample
binds through `EventPayloadUpcaster`; a current sample binds directly.

**R7c. Renaming an event's logical name spends the rollback.** Renaming the
Java class is free (R7 / `EventTypes`). Renaming the *logical* name costs an
`alias` for every wire id the type was ever stored under, and moves every
`EventUpcaster.canHandle` for that type in the same commit or those rows
silently stop climbing. Rewriting `event_log.type` afterwards is a **one-way
door**: an alias teaches today's build yesterday's names and never the
reverse, so an older build then fails its boot replay and lands read-only
with empty read models. Take a backup immediately before that rewrite and
keep it — that file restores into either build, and it is the entire safety
story. See `docs/archived/EventTypeColumnNormalizationPlan.md`.

---

### R8. A projector that derives a field must derive it from the events — it may not ignore relevant data the events carry.

A projection's only job is to reproduce state from the events. If a projector
puts a field on its view, that field's value must come from the folded events.
Hardcoding a literal for a field the matched event actually carries — or dropping
a field the event provides — is prohibited: the view then reports a constant
instead of the recorded truth, and nothing breaks at compile time.

Concretely: `HotelBooked`/`HotelChanged` carry a `bookingIntent`
(`TENTATIVE`/`FINAL`), but `BookedHotelsProjector` had been building its view row
with a hardcoded `BookingIntent.TENTATIVE`, so `/booked-hotels` showed "Tentative"
even for a stay that was booked or later changed to `FINAL`. The fix threads
`e.bookingIntent()` from the event through the fold into the view.

This is the field-level twin of the event-exhaustiveness hazard (a projector can
silently miss an *event* it should handle): a projector can just as silently
ignore a *field* on an event it does handle. The failure mode is invisible
because the literal is a valid value of the right type.

**Enforcement.** Guard each derived field with a fold scenario test that
records the *non-default* value (book/change an entity to `FINAL`, not just the
default) and asserts the view reflects it. When you add a field to an existing
event, walk every projector that folds that event and thread the new field
through rather than defaulting it.

### Corollary of R8

**R8a. A read model behind an edit form must fold every event that changes what
the form prefills.** R8 is the field-level rule — a projector must not ignore a
field on an event it handles. This is its event-level twin, and it is sharper on
an edit form than anywhere else, because an edit form *writes back what it was
given*. A read-only view that misses an event shows a stale value; an edit form
that misses one **offers** the stale value and then **persists** it, so the next
submit silently reverts a change the log already recorded. A page that reports
the past wrongly is a bug; a page that rewrites it is a worse one.

It follows from R12 (a read model is built from events alone) plus H2 (one
projector per web view): a new edit form gets a *new* projector, and nothing
compiler-forces that projector to handle an event some *other* projector already
handles. The hazard is exactly the event-exhaustiveness one R8 names in passing
above, met at the place where it does the most damage.

**The rule is "fold the events", not "avoid snapshot events".** A full-snapshot
`*Changed` written from correctly-folded current state carries every earlier
correction forward and reverts nothing — the snapshot is not the problem, an
under-folded read model is. (H1 still prefers the smaller delta, for its own
reasons.)

**Enforcement.** A propagation test per edit form, in the shape of
`PrivateEventCancellationPropagationTest`: record the narrower event, then assert
the edit form's read model offers the *corrected* value rather than the originally
entered one. Nothing else fails when the branch is missing.

Concretely, and why this is written down (2026-09-18): shipping
`PrivateEventMatchingLocationChanged` means `ChangePrivateEventPlan.md` slice 2's
`PrivateEventEditView` has to fold it. If it does not, editing a dinner's end time
writes back the address the event was *planned* with, and a `MissingTravel` row
reappears on `/schedule-problems` weeks later, pointing nowhere near the edit that
caused it.

**R8b. A projector folds only the events that bear on its view, and omission is
guarded by a propagation test — never by sealing `Event`.** (Ted, 2026-10-06.) R8
and R8a say a projector must not *miss* what matters; this says it must not *fold
what does not*. An arm for an event that cannot change what the projector reports
is dead code: PIT reports it as a surviving mutant, because no test can tell the
arm from its absence — and that is the whole of what the mutant means, not a
reason to annotate the arm and keep it. Worse, a speculative arm written "in case
the rule changes" *hides* the rule change: the projector keeps compiling and keeps
passing while its behaviour quietly shifts.

The guard against a rule change is the entity's **propagation test**, which runs
one scenario per lifecycle event through every read model that folds the entity
and asserts each one's outcome. When a shared fold (`ConferenceState`) changes
its rules, that test fails *by name* for the projector that now needs an arm, and
the fix is the arm. That is why each entity has one
(`*CancellationPropagationTest`, `ConferenceLifecyclePropagationTest`,
`ConferenceDatesPropagationTest`), and why **a new reader of an entity's events
is added to that entity's propagation test in the same change.** The projector
list in those tests is hand-kept; G1 in `docs/DuplicatedEventHandlingPlan.md` is
the open item to make it self-enumerating.

Concretely: `TransferEndpointProjector` (2026-10-06) offers a conference's venue
while the conference is on the schedule and stops when it drops. Only
`ConferenceAttendanceDeclined` and `TalkRejected` can drop one, so it folds those
two and nothing else; the first draft folded all nine and PIT flagged the other
seven. `ScheduleGapProjector`, the same kind of drop-only observer, still folds
all nine on the argument that "a partial fold would answer a later question
wrongly" — which is the speculative argument this rule rejects; that
contradiction is recorded in the duplicated-handling plan and left for option B
to settle.

**Sealing `Event` was rejected (2026-06-08) and stays rejected.** Compiler
exhaustiveness forces a branch to be *written*, not *decided*: the reflexive
`-> {}` satisfies the compiler without a thought, so the forcing function decays
into ritual. It also makes every projector list every event (N×M arms, worse with
each event), removes the forward tolerance replay wants, and couples every
projector's compilation to the whole event set. Sealed sub-families
(`sealed interface ConferenceEvent`) are not the escape hatch they look like and
are not to be proposed as one. The compiler can verify a branch exists; only a
scenario through the real read models can verify that a projector *should care*.

---

### R9. A projector computes its read model while handling events; reads return that maintained state.

A projection's read model is built up in the event-handling path and served
as-is. A read method returns the state maintained during `handle(...)` — it must
**never re-derive that state from the event-shaped fold on each call**. Anything
derived purely from the events is computed *as the events are handled* (once per
handled batch — a single pass at startup replay, once per append at runtime) and
stored; the read method just hands it back.

The one thing a read method may apply is an input that is **not an event**: the
current time, or the viewer's identity. So `views(TimeView, now)` is compliant —
it applies `now` (a runtime input, not an event) to rows already folded in
`handle(...)`. `ScheduleGapProjector.problems()` originally *violated* this: it
re-ran the entire gap / conflict / missing-hotel detection over its folded maps
on every call. It now recomputes once at the end of `handle(...)` into a cached
list and returns that.

**Why:** it is what "projection / read model" means — the write path maintains
the model, the read path serves it. Re-deriving on read blurs that line, silently
moves real work onto every request, and (for anything O(n²) like conflict
detection) turns a cheap read into a scaling hazard. Consistent with R1
(projections serve views, not the write path) and H5 (one code path at replay and
append).

**Enforcement.** A scenario test that handles one batch, reads, handles a
*resolving* event, then reads again: the second read must reflect the change —
proving the model refreshed on the later batch rather than being computed once or
lazily on read. (`ScheduleGapProjectorTest.readModelRefreshesAfterEachHandledBatchNotJustTheFirst`.)

---

### R10. Every field a read model displays must come from an event.

A projection reproduces state from events and from nothing else. If a view puts a
value on the screen, that value's source must be a field on an event the projector
folded. A displayed value with **no event behind it** is data arriving from
somewhere the model does not record — most often the event-store envelope, an
ambient read, or a literal.

**This is the mirror of R8, and the two are the same defect from opposite sides:**

| | Direction | Failure mode |
|---|---|---|
| **R8** | event → view | the event carries the field; the projector ignores it or hardcodes a literal |
| **R10** | view → event | the view displays a field **no event provides** |

Both are invisible at compile time and produce a plausible-looking value of the
right type, which is why they need a rule rather than a review.

Concretely: `BookedFlightsProjector` built its inline change history —
`"Booked on 2026-08-14 3:12PM"` — from `storedEvent.timestamp()`, the event-store
envelope. Nothing on `FlightBooked` or `FlightChanged` carried that time, so the
history reported infrastructure metadata as a domain fact. Found 2026-08-27 while
extracting the Book Flight event-model chapter; fix owned by
`docs/EventOccurrenceTimestampsPlan.md`, and the specific case is R11 below.

**The modelling twin — where an *event's* fields come from.** Doing this check the
other way (every field on an event traces to a declared source: a command
parameter, the trigger event of an automation, an inbound external event, a
consumed read model, a value **captured** at the boundary, or a value **derived**
from a curated table) is a design-time exercise rather than a separate rule,
because in this codebase its two hard cases are already covered: values captured
at the boundary by the injected-`Clock` rule and "external inputs from the
boundary" in `CLAUDE.md`, and values derived from a curated table by the
`domain`-purity rule. Naming the source is still worth doing when drawing a
chapter — see `~/.claude/event-model-diagram-layout.md` for the notation — but the
enforceable half is R10.

**Enforcement.** Guard each displayed field with a fold scenario test that records
a *distinctive* value through real events and asserts the view shows it. The
question to ask of any view field is "which event field is this?" — if the answer
is "the envelope", "the clock", or "a constant", it is an R10 violation.

---

### R11. A time a user reads is an event field, never the store's envelope.

The event-store envelope's `recorded_at` is **metadata**: it exists so rows can be
ordered, and nothing else. Any time that reaches a **view** is a domain fact and
must be a field on the event payload, named for its purpose in the domain
(`bookedOn`, `changedOn`, `cancelledOn` — the `*On` form every such field in the
tree uses, Ted 2026-11-15), captured by the producer at the
boundary from the injected `Clock`. Never defaulted to a `now()` at write time
deep in infrastructure.

Two reasons, and the second is the one that bites:

1. **Testability.** A payload field captured at the boundary can be pinned with a
   `Clock.fixed(...)`. An envelope stamp is set inside `PostgresPersister`, where
   no test can reach it — the same argument as the ambient-clock rule.
2. **The label lies.** JitterTravel records things that already happened outside
   the app, so the moment of *recording* is not the moment the thing *happened*.
   Rendering an envelope stamp as `"Booked on …"` claims a booking time and shows
   a data-entry time. If the value is a recording time, the word must be
   "Recorded on". A separate user-supplied occurrence time is a different field
   and a product decision, not a rename.

Vocabulary and the full argument: Verraes, [*Multi-temporal
Events*](https://verraes.net/2022/03/multi-temporal-events/) — `recorded_at` is
metadata; occurrence time is a payload property named after its purpose, filled by
the producer.

**`BackupService` is not this.** Event-oriented backup writes every `event_log`
row verbatim, envelope included, and restores it verbatim. Reading the envelope
there is the whole point and stays.

**Enforcement (to build with the fix, see
`docs/EventOccurrenceTimestampsPlan.md`).** An ArchUnit rule in the style of
`NoAmbientClockReadsTest` and `DomainIsPureTest`: no access to
`StoredEvent.timestamp()` anywhere in `application` or `web`, with `BackupService`
exempt. "Access" covers a method reference (`StoredEvent::timestamp`) as well as a
call. Cheap, mechanical, and it fails on arrival rather than after someone
remembers to look.

---

### R12. A read model is built from events alone — never from another read model.

A projector folds events, plus the read-time criteria its caller supplies (R9,
H8). It may not hold, be constructed with, or name **another projector** — not a
field, not a constructor parameter, not a method parameter, not a static call.

**Composing read models is a different operation, and it is allowed — encouraged,
even.** It belongs one layer up, where the fan-in is visible:
`CalendarAggregator` combines the five calendar projectors into the owner's
calendar, and `CalendarController` hands `ScheduleGapProjector.awayDays()` to the
renderer alongside those entries rather than routing it into a projection. Both
are read models being *composed*; neither is a read model *depending on* one.

**When two read models need the same derived value, share the rule, not the
projection.** `BookedHotelsProjector` puts the schedule's `Place` on its view
"derived by the same rule `ScheduleGapProjector` uses, not alongside it" — the
derivation lives in the domain (`Place.of`), so both projectors reach the same
answer without either knowing the other exists. That is the fix whenever this
rule seems to be in the way.

**Not this rule: a Processor — Translator or Actuator (see Terminology) —
consuming a read model.** R10's modelling twin lists "a consumed read model" as a
legitimate source for an event's fields. That is Read Model → Processor → Command
(an Actuator) or → published Event (a Translator), a different edge from Read
Model → Read Model: the consumer is an automation component, not a projection. R1
governs it — fold from the authoritative stream to *decide* — and R12 does not
reach it.

**Why:** a projector that reads another inherits its staleness and, worse, its
half-folded state mid-batch — and it silently makes the subscriber order in
`EventSourcingConfig` load-bearing. That is an ordering dependency nothing
declares and no test would catch, because at replay both projectors are handed
the same list in whatever order the wiring happens to pick (H5). It also undoes
H2: two projectors sharing a shape can no longer evolve independently.

**Enforcement.** `ProjectorsDependOnEventsAloneTest` — a plain source scan (kept
as one deliberately when the other guards moved to ArchUnit on 2026-09-25: a local
variable's declared type leaves no trace in bytecode), over every `*Projector` in `application` with
comments and string literals blanked out, failing on any mention of another
`*Projector` or `*Aggregator`. Comments may name one (`BookedHotelsProjector`
does, deliberately); code may not.

---

### R13. A stored payload is opaque — nothing outside the event store queries into it.

An event's payload is to the event store what a private field is to a class: the
store owns its shape and may change it at any time — an upcaster rung rewrites it
on read, `LegacyEventMigration` rewrites it in place, a rename moves a key (R7).
Code outside the store reads an event only as a deserialized, upcast `Event`,
never as stored JSON. That means no SQL reaching into `event_log.payload` (`->`,
`->>`, `@>`, `#>`, `jsonb_path_*`), no view or report over it, and no ad-hoc
query run against a database or a restored backup to answer a question (Ted,
2026-11-15).

**To ask a question the read models do not answer, build a read model.** A
projector that folds the events it needs and, when the question has to be queried
ad hoc rather than rendered, persists its result to its own table or tables. Those
tables are the queryable surface: the projector owns their shape, it is rebuilt
from events like any other read model (R9, H5), and it sees only upcast events,
so it cannot be broken by a payload rewrite it never sees.

**Why:** a query against stored JSON is a second reader of the payload format
that no rung, migration, or golden sample knows about. It reads legacy and current
shapes side by side, it breaks silently when a field moves, and the R7 migration
discipline cannot protect it because nothing in the build sees it. It is also how
a question ends up answered from the envelope instead of the payload (R11): the
envelope `timestamp` is right there in the same row.

**What this is not.** The store's own infrastructure reading and writing the
payload — `PostgresPersister`, `EventPayloadUpcaster` and its rungs,
`LegacyEventMigration`, `BackupService` writing rows verbatim — is the owner
touching its own field. A column the *envelope* owns is not the payload either: the
`tags` column proposed in `docs/CommandConsistencyEventStore.md` surfaces identity
into a column the store maintains on purpose, which is the right way to make it
queryable.

**Enforcement.** None yet. Production code queries no payload today (checked
2026-11-15: no JSONB operator against `payload` in `src/main`). A source scan for
those operators applied to `payload` outside `infrastructure` would be the
mechanical guard; it is cheap, but no violation has ever existed for it to catch.

---

### R14. An id stored in an event is typed, and a reference to one of several kinds of thing is a sealed type.

Every id an event holds is the typed `*Id` record of what it names
(`HotelBookingId`, `FlightId`, …), never a bare `String` or `UUID`. A reference
that can point at more than one kind of thing is a **sealed interface with one
record per kind**, each holding that kind's typed id: `EndpointSource.Hotel(HotelBookingId)`,
`EndpointSource.FlightArrival(FlightId)`, `NotifiedSubject.Conference(ConferenceId)`.
Never a `(Kind kind, String id)` or `(Kind kind, UUID id)` pair (Ted, 2026-11-28).

**Why:** a pair lets a flight's id be stored under `HOTEL`, and nothing can stop
it: the kind and the id are checked against each other by no one. Every reader then
parses the string back and guesses (`ScheduleGapProjector` wrapped a
`UUID.fromString` in a try/catch for every end it checked). A sealed
type makes the wrong pairing fail to compile, and makes each `switch` over the
reference exhaustive by variant, so a new kind is a decision every reader is asked
for. It also says what a leg's end means: `FlightArrival` and `FlightDeparture` of
one flight are different ends, and the type says so.

**The stored JSON does not change shape for it.** The domain carries no Jackson
annotations (`DomainIsPureTest`), so the mapping lives in infrastructure:
`TypedReferenceJson` writes each variant as a `{"kind": "HOTEL", "id": "<uuid>"}`
pair and reads it back, one exhaustive switch each way, registered in
`EventJsonMapperFactory`. That pair is the stored contract (R7): a new variant is a
new kind name, renaming one is a migration. **A new sealed reference goes there
too**, with every variant in `TypedReferenceWireFormatTest`, which pins both
directions.

An id-free `Kind` enum beside the sealed type is fine when something has to name
the kind without pointing at the thing, such as a refusal under a form ("Hotel is Aug
27–30") or the stored discriminator. It is derived from the variant (`kind()`),
never stored beside it.

**History.** `NotifiedSubject` shipped as a `(Kind, UUID)` pair on 2026-10-05,
its Javadoc rejecting a sealed type because Jackson would need annotations in
`domain`. `EndpointSource` followed as `(Kind, String)` in slice 1 of
`docs/GroundTransferEndpointReferencesPlan.md`. Both were converted the day this rule
was written, and neither stored shape changed: `NotifiedSubject`'s production rows
read back as before, and `EndpointSource` had not been pushed.

**What this is not.** A carrier's identifier is not one of our ids: a train's
`serviceId` ("ICE 597") or a flight number is printed on a ticket and names nothing
in this app, so it stays a `String`. Neither is `OneOffTaskCompleted.taskId`, a
hand-written registry key that must outlive the code declaring it.

**Enforcement.** `EventIdsAreTypedTest` walks every record component reachable from
an `Event` (nested records, sealed variants, collection elements) and fails on one
named `id` or `…Id` whose type is `String` or `UUID`, outside a typed id record and
the short exemption list above. It is tested against fixtures that break the rule
in each of those positions. **It finds ids by name**, so an id under another name
passes it: apply the English rule in review, and treat the test as the floor.

---

## Heuristics (prefer, with reason)

### H1. Prefer the smallest delta events over full-snapshot deltas when feasible.

While a "FlightChanged" carrying the complete new field set lets every consumer
overwrite the row keyed by the flight's ID, it unnecessarily increases the cost
of storage and applying of events (fold). It also makes it more difficult to see
the actual change that the event represents.

While the current implementation of JitterTravel has used large events,
which are very CRUD-like, this is due to the edit screens being generic,
allowing any kind of change (e.g., FlightChanged instead of FlightDepartureTimeChanged)
and not because it represents a best-practice for Event-Sourcing.

Therefore, more events that are more fine-grained are preferred over larger
CRUD-like events.

### H2. One projector per web view.

Don't share a projector across views. Each projector shapes / pre-formats data
for exactly one view, so the web layer stays presentation-only, and projectors
can evolve independently.

### H3. DTOs in `web`, view records in `application`.

Request DTOs (e.g., `BookFlightRequest`) live in `dev.ted.jittertravel.web`.
Read-model / view records (`BookedFlightView`, `CalendarEntry`) live in
`dev.ted.jittertravel.application`. View records carry pre-formatted strings
ready for the template — no formatting logic in templates or controllers.

### H4. Use the entity id as the command id — of the command that created it.

The entity id (e.g., `flightId`, `conferenceId`) is also the command id
recorded in the WAL. This gives natural idempotency on re-submission and ties
the command back to the entity it acts on.

**Revised 2026-10-22.** "Re-submission" means the *same* command sent twice —
a double tap. A *corrected* resubmit after a refusal is a different command,
and wearing the refused attempt's id it collides on `command_log`'s primary
key with the `FAILED_DOMAIN` row the refusal left (the 500 on the iPhone,
`docs/archived/ValidateBeforeTheWalPlan.md`). So: **a refused attempt retires its
id.** The re-rendered form carries a fresh one, the refusal's row stays as the
record of the refusal, and the entity is created under the id of the command
that succeeded. What never reaches the log at all is a data-entry mistake,
refused in the command's compact constructor before the write-ahead row —
see R4 and the plan.

### H5. One code path runs at startup replay and at runtime append.

The same `subscribe(projector); projector.handle(eventStore.findAll())`
sequence in `EventSourcingConfig` builds projector state at boot, and the
same `notifySynchronousSubscribers(...)` path runs on every append. Replay
is just a special case of "events happened".

### H6. Integration tests share the Spring context, but **not** event state — each one starts from an empty store.

**Revised 2026-09-12. This heuristic used to say the opposite**, and the old
wording is kept here because acting on it now would reintroduce the bug it
described: *"Only the DB is truncated between tests; the in-process `EventStore`
is reused. Write integration-test assertions to be **specific** … rather than
relying on global counts."*

That was an accurate description of a defect, offered as advice. `EventStore`
fills its in-memory list once at boot and only ever appends, so no `@Sql`
truncation reached it and every integration test sharing a context inherited its
siblings' events — and, the container being reused, previous runs'. It matters
beyond tests, because `CommandExecutor.eventsForDecision()` folds every
write-path decision from that same list.

**What is true now:** `AbstractTestcontainerIntegrationTest` has a `@BeforeEach`
that calls `EventStore.reload()` — re-reading the durable log and re-pointing
`nextSequence` at its last row — and then **asserts the store is empty**. The
assertion is the guard, not the reload: delete the reload and methods fail by
name.

**So write the assertion you actually mean.** Steering around shared state —
filtering by a unique flight number to dodge a sibling's rows, or staggering
fixtures so they stop colliding — is now the thing to avoid: it hides a report
instead of acting on it, and CLAUDE.md's "Every test is isolated" section says
why that is a *production* concern first. Specificity is still good when it is
what the test means; it is no longer a workaround you owe.

Both orders are shuffled (`runOrder=random` for classes,
`MethodOrderer$Random` for methods), and both seeds are printed, so an ordering
failure is reproducible rather than flake.

**Still open:** nothing calls `reload()` outside the constructor, so
`/admin/database` truncate and restore leave the production list wrong, and
nothing returns the *projectors* to a known state in either tests or production.
See `docs/Cleanup_Tasks.md`, "Test isolation: the test half is enforced, the
production half is not".

### H7. There are no aggregates in this application

All "concepts" are Entities with IDs, e.g., `flightId`, `trainId`, `conferenceId`, but are not further grouped into larger sets such as Aggregates.
In event-sourcing as we prefer to dynamically combine events into pieces of state specifically needed to execute domain logic inside command's `execute` method.
All queries are done without entities, making the rigid grouping that Aggregates provide unnecessary.

### H8. Projecting a read model and filtering one are different operations — keep them apart.

Two things a projector does that are easy to conflate (this is the working
distinction behind R9):

- **Projecting** *builds* the read model from events. It runs in `handle(...)`,
  once per handled batch, and depends only on the events. What it maintains is the
  **whole** model — every booked hotel, every schedule problem.
- **Filtering / selecting** *narrows* that maintained model at read time, using
  **select criteria supplied by the caller**. Most often the criterion is the
  current time (`views(TimeView, now)`), but not always: it can be the viewer's
  identity, a requested date (`ItineraryProjector.entriesForDate(date)`), or a
  standing predicate over the view records' own fields
  (`ConferenceProjector.migratableViews()` = the single-day conferences).
  A filter reads the already-projected records; it never re-derives them from events.

The test for which one you are looking at: **does the read method run the domain
logic that *produces* the records, or does it just *choose among* records already
produced?** Choosing among them — by time, viewer, date, or a predicate on their
fields — is a legitimate query on the read model. Re-running the production logic
on read is the R9 violation `ScheduleGapProjector.problems()` committed: the gap /
conflict / missing-hotel detection is *projection* work (it belongs in `handle`),
not a filter.

Practical consequence, and why the two never blur in the code: a filter's select
criteria are **not events**, so per R4/R9 they enter at the boundary and are passed
in on read (`now`, viewer, date) — never folded from the stream. If a "filter"
needs no such caller-supplied criterion and instead recomputes from the
event-shaped state, it is projection wearing a filter's clothes — move it into
`handle`.

---

### H9. A state machine is not a reason for an Actuator: write down what a person decided, derive what the app infers.

Something that moves through states as events arrive (a ground transfer's
endpoint going valid → outdated → valid again) can be folded by a **projector**
or driven by an **Actuator** that issues a command and records the transition as
an event. Both hold the same state and track the same events — an Actuator does
not see more than a projector folding the same types by id. What differs is
whether the *inferred* transition is written to the log. Decided with Ted,
2026-11-27, for outdated ground transfers
(`docs/GroundTransferEndpointReferencesPlan.md`): detection stays in
`ScheduleGapProjector`.

**Split the transitions by who makes them:**

- **A person's answer is an event.** "Change transfer" records
  `GroundTransferChanged`; "the longer wait is fine" is a fact Ted states and gets
  an event of its own. Nothing else can know these.
- **An inference is a projection.** "This endpoint no longer fits the ride" is
  recomputed from the events on every boot.

**Why not write the inference:**

- **It becomes permanent.** Change the rule (the exact-day rule and the 2-hour
  rule both moved within one session) and every event already written stays as it
  was; fixing one takes a compensating event. A projector applies the new rule to
  all history on the next replay.
- **It must un-infer too.** A flight moved three hours and then back, or a hotel
  changed back to its dates, needs a second automated "valid again" event, with the
  same permanence.
- **It owes idempotency and replay safety**, a record of what it has already
  written (`FamilyNotified` exists for exactly this), and it runs off the append
  thread, so it must decide from a fold of the log and never from a read model
  (R1), and for a moment after the triggering append nothing has caught up.

**When an Actuator *is* the right shape:** when the state has to make something
**happen** — send an email or a push, call out to another system — or when a
command must follow automatically. Even then it sits downstream: it reads the same
derived state and issues the action (`NotifyFamily`), and the derivation stays
where it can be rebuilt. `FamilyNotificationActuator` is that case.

The talk notes argue the same from the other direction
(`docs/talks/TheFactYouDidntWriteDown.md`, "Three processors, compared"): prefer
the processor that writes nothing until the human has a way to say the fact
themselves.
