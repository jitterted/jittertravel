# Family Email Notifications — Plan

> **Terminology, 2026-10-05 (Ted).** A *Translator* is a stateless Processor that turns an incoming
> event into a different, usually externally published, event; an *Actuator* may have or derive state
> and issues a **Command** when an event puts it into a particular state. What this plan built is an
> **Actuator**, and the class is now `FamilyNotificationActuator` (it was `…Translator`). The prose
> below, written before the rename, still says "Translator" and "the translator" for it — read those
> as the actuator.

**Status, refreshed 2026-10-06:** slices 0, 1, 1a and 2 are **built**, and the code is on
`origin/main` (checked against git, not recalled); slice 2 and the conference send button on
`/admin/email-preview` have their JS tier and `-Ppit-spring` runs clean. `Pre-Push-Tasks.md` is
**empty** as of this date, so no rollout step is recorded as waiting; whether the kill switch is on
is Ted's to read off `/admin/settings`, and this plan does not say. The paragraph below is the status as
it stood on 2026-09-18 and is kept as the record — its "buildable as written" is no longer the
state of things; "Slice 1 as built" and "Slice 2 as built" are.

**Status (as of 2026-09-18):** `partial` — designed 2026-09-09 (Ted), **revised 2026-09-10 after a review against the
code**, **every open question answered by Ted the same day** in a second review pass, and the last
one — `FlightChanged` — **closed as decided rather than deferred on 2026-09-15** (§1, §9). **Slice 0
ships 2026-09-18**; slices 1, 1a and 2 are buildable as written and **no longer blocked** — the Brevo
account and its DNS records are ready (Ted, 2026-09-18), so §10's prerequisites are met and slice 1
can start as soon as slice 0 lands. The first revision changed three things
materially — the conference trigger set (§4.5), the idempotency key (§4.4), and what
`/admin/pending-commands` actually shows (§4.3). The second pass answered Q1–Q5 (§9), found one
unreachable row in §4.4's table, a second half to failure mode #2, and two gaps that became decisions:
an **admin probe** (§4.6) and the **multi-leg subject line** (§5). Everything the review checked and
found sound is marked *(verified 2026-09-10)* where it matters.

Push an email to family when Ted books a flight or commits to a conference, so they learn it from a
message rather than by remembering to open `/itinerary`. Built as a **Translator** (Processor): an
asynchronous subscriber watches the event log, and translates a relevant event into a **command**
that records the notification as a new event.

FAMILY is a **single entity** — one email address, no per-person identity, no preferences. That is
deliberate and matches `SecurityConfig`, which has exactly two in-memory accounts (`ted`, `family`)
and no notion of a person.

---

## 1. Decisions settled 2026-09-09 (Ted)

| Decision | Choice |
|---|---|
| Channel | **Email via Brevo**, plain `POST https://api.brevo.com/v3/smtp/email`, no SDK |
| Pattern | **Actuator/Processor** (written as "Translator" before 2026-10-05) — async subscriber → command → event |
| Send order | **Send, then record the event.** The `NotifyFamily` command is write-ahead-logged PENDING, the POST *is* the command's work, `FamilyNotified` is appended on 2xx (§4.3) |
| Boot semantics | **At-most-once. Never send at boot, ever.** No backlog send, no cutoff property |
| Trigger config | **One place in code**, plus a runtime kill switch env var |
| Triggers | **`FlightBooked`**, and for conferences **every event that moves the attendance commitment** — `ConferenceAttendanceConfirmed`, `ConferenceAttendanceDeclined`, `ConferenceCancelled`, **`TalkAccepted`, `TalkRejected`**. Revised 2026-09-10: the original three miss the auto-commit and auto-drop paths entirely (§4.5) |
| Notify decision | **The notified *fact* changed**, not "has this entity ever been notified" — revised 2026-09-10, because the original key made the exit email unreachable (§4.4) |
| Content bound | **Anything an OWNER surface shows may go to family** (§5) |
| Body | **`textContent` only**, no HTML part (§9.2) |
| Sender | **`notifications@jittertravel.com`**, with **`replyTo` Ted** so a reply reaches him (§9.3) |

### Decisions settled 2026-09-10 (Ted), closing the review's questions

| Decision | Choice |
|---|---|
| Speaking axis changes while still attending (Q1) | **Silent.** The trip is the news; a stale "his talk was accepted" clause is accepted. Covers `TalkWithdrawn` after a speaking mail *and* `TalkAccepted` after a ticket-bought mail (§4.5, §9) |
| Decline / cancellation `reason` (Q2) | **Never reaches family.** The email says what happened, not why (§5) |
| Failed rows on `/admin/pending-commands` (Q3) | **Widen the list only.** The admin-home badge and the boot warning stay on `PENDING` (§4.3a) |
| Rejection wording (Q4) | **Say it plainly** — *"His talk was rejected, so he is not going."* Within the OWNER bound (§5) |
| `NotifiedFact` on the event (Q5) | **Stored**, not recomputed (§4.4) |
| Multi-leg trips | **One email per leg, route in the subject** — `Ted booked a flight: SFO → FRA`. No digest (§5) |
| Verifying the rollout | **An OWNER-only admin probe** sends a fixed message through the real client, writing no row and no event (§4.6) |

### Decisions settled 2026-10-04 (Ted), after the itinerary feature shipped

`archived/FlightItineraryPlan.md` changed two premises this plan was written on: one command can now
append several `FlightBooked` events (a pasted itinerary), and a schedule change can append more.

| Decision | Choice |
|---|---|
| A pasted itinerary | **One email per paste**, not one per leg. The door §5 names ("`EventReactor.react` takes the whole batch of one append, so a multi-leg append makes the digest fall out for free") is now open: the translator sees `FlightItineraryBooked` and its `FlightBooked` legs in one batch, and sends one message for the lot |
| Subject | **The airport chain**: `Ted booked a trip: SFO → ORD → YOW → ORD → SFO`. Codes, not city names, as for a single flight. The body lists each leg |
| Confirmation code | **Not in the email.** Family cannot use it, and it is the one value here that could be misused from a shared mailbox |
| A schedule change | **Never emails.** A `FlightBooked` in the same batch as a `FlightItineraryChanged` (an added leg, or one the airline dropped and restored) is not a new trip, so it is suppressed; a changed or cancelled leg is already silent (§1, scope rule) |
| A hand-entered flight | **Unchanged**: still one email per `FlightBooked`, route in the subject |

**Consequence for suppression:** a `FlightBooked` that is part of an itinerary batch never gets its
own email, in either direction — it is folded into the itinerary's one message (booking) or silenced
(change). Only a `FlightBooked` with no itinerary event in its batch notifies on its own.

### The scope rule, stated 2026-09-15 (Ted)

**Family want to know two things and no others: that there is a *new trip*, and that a trip they
were told about is *no longer happening*.** Everything in §4.5's trigger set already follows from
it, and it is the sentence to test a future trigger against.

> *"Family only wants to know about new trips, usually those are anchored by flights booked, or
> conferences confirmed (paper accepted or ticket bought)… however, they want to know about
> 'Declined' or 'Cancelled', because they think I'm going unless they receive that."* (Ted,
> 2026-09-15)

Three things fall out, and each closes something this plan had left open or ajar:

| Question | Answer, 2026-09-15 |
|---|---|
| Does `FlightChanged` notify? | **No, and it is now *decided* rather than deferred.** A changed flight is not a new trip and is not a cancelled one. The §9 bullet that left it "for a later slice with its eyes open" is retired — there is no design work owed (§9) |
| Does `TalkRejected` stay a trigger? | **Yes, unchanged.** The rule that implements *"family never got a confirmation I was going"* is the **positive-first rule** in §4.4, not the trigger list. See below |
| One email per flight leg? | **Yes, unchanged** — *"each flight leg booked is a new trip, even if it's a stopover, so that's fine."* The digest was reconsidered and there is no easy way to build one (§5) |

**Why `TalkRejected` is not removed, written down because the conclusion does not follow from the
rule and the next reader will re-derive it.** Ted's reasoning for dropping it — family never heard
he was going, so a rejection is not news — is exactly right, and the plan **already behaves that
way**: §4.4's positive-first rule sends an exit only where a `CONFERENCE_GOING` was sent first, so on
the ordinary CFP path (WATCHING → rejected, never mentioned) the rejection is silent with the trigger
in place. Removing the trigger buys nothing there and **loses the case Ted does want**: `TalkAccepted`
auto-commits to GOING and sends *"his talk was accepted"*, and a later `TalkRejected` on an
`ACCEPTANCE_REQUIRED` conference drops it from every calendar. Family were told he is going; without
the trigger they would never be told he is not. That is the reachable accept → reject → ticket-confirm
sequence §4.4's table names, and Q4's wording (*"His talk was rejected, so he is not going."*) exists
for it and renders nowhere else. **The decision lives in the rule, not in the list.**

---

## 2. Why the Translator, and what it buys

The naive shape — a subscriber that sends email — is the hazard `EventOrientedBackupRestorePlan.md`
already reverted a working feature to avoid: *"the day someone subscribes a consumer with side
effects — the motivating example is an **email sender** — a rebuild would re-fire those side
effects."*

The Translator dissolves it, because **the send stops being invisible**. Every email leaves a
`FamilyNotified` event in the log, so:

- "did family get told about this flight?" is answerable from `/admin/eventlog`, not from a
  provider dashboard;
- the notification decision is folded from the event stream (R1) rather than from a projection;
- the record rides along in every backup, so it survives a wipe-and-restore like everything else;
- switching later from at-most-once to at-least-once is a change to *when we consult the fold*,
  not a re-architecture.

### What the domain rules force

`DomainCommand.execute(context)` returns `Stream<? extends Event>` and lives in `domain`, which
`DomainIsPureTest` whitelists to `java.*` and `dev.ted.jittertravel.domain.*` only. **The Brevo POST
therefore cannot live inside the command** — which is the right outcome, not an obstacle. It puts
the HTTP call in an infrastructure client and leaves the command doing what every other command
here does: fold a decision, emit a fact.

---

## 3. Replay and restore safety — the load-bearing section

Three mechanisms, and **the first one is the whole fix**:

1. **A reactor cannot be replayed into, and the compiler enforces it.** `register()` does
   `subscribe(p); p.handle(eventStore.findAll())` — every consumer wired that way sees the entire
   history at boot, and Railway boots on every push to `main`. But `ProjectorBootstrapper.register`
   is `<P extends EventStreamConsumer>`, and `EventReactor` (§4.1) is a **separate interface**, so
   a reactor will not compile as an argument to it. `EventStore` has no replay path for reactors at
   all: they are reachable only from `append`. The sending code is therefore unreachable from a
   boot replay by **type**, not by a wiring convention someone could tidy away.

2. **Restore already cannot reach it, and this was verified rather than assumed.**
   `BackupService.restoreJson` pass two calls `persister.restoreCommandsAndEvents(...)` — straight
   to the persister, *not* through `eventStore.append()`. Its javadoc says so: *"projectors only see
   the restored rows on the next boot."* So Ted's wipe-then-import workflow notifies nobody, and
   combined with (1) the next boot notifies nobody either.

3. **The fold is the idempotency guard.** Before sending, the service folds the event stream for the
   **most recent `FamilyNotified` naming the same subject** and compares the fact it recorded with
   the fact that would be sent now. Same fact ⇒ nothing to say ⇒ return, write nothing. This is
   what `ConfirmConferenceAttendance.contextFor` already does for existence, and it is the only
   guard needed at this volume (~20 emails a year against a few hundred events).

   **It was a bare existence check until 2026-09-10, and that was a bug, not a simplification.**
   "Has this subject ever been notified?" makes the *second* notification about a subject
   unreachable — so a conference confirmed and then declined would send the "going" mail and
   silently swallow the "no longer going" mail, which is precisely the failure §9.1 exists to
   prevent. The reasoning is in §4.4; the shape of the fold is in §4.5.

### Deploy dark

Ship with `jittertravel.family-notify.enabled=false` (env `FAMILY_NOTIFY_ENABLED` — see §4.5 for why
the name matters). The kill switch is not only for incidents.

**Verify with the probe, not with real bookings** (decided 2026-09-10, Ted). An earlier draft of this
section needed three genuine `FlightBooked` events in production — one dark, one to Ted, one to
family — because there was no other way to make the app send anything. That is a real booking as a
test fixture, three times, on a feature Ted uses about twenty times a year. §4.6's probe replaces
it: `POST /admin/family-notify/probe` sends a fixed message through the real `BrevoEmailClient` to
whatever `FAMILY_NOTIFY_EMAIL` currently names, and reports the address it sent to. The rollout is
then:

1. Deploy dark. Point `FAMILY_NOTIFY_EMAIL` at **Ted's own address**. Probe; read the mail; check it
   did not land in spam (§10's SPF/DKIM box is what this step tests).
2. Repoint `FAMILY_NOTIFY_EMAIL` at the family address. Probe again — family get one mail that says
   in its own body that it is a test — and confirm from the reply that it arrived where intended.
3. Flip `FAMILY_NOTIFY_ENABLED`. The next real booking is the first real notification, and every
   link in the chain before the booking itself has already been exercised.

A mistyped recipient sends OWNER-bounded content — travel detail, `AttendanceBasis`, a conference's
speaking history — to a stranger, and the only symptom is a reply that never comes. §5 sets a wide
content bound; step 1 is what makes the wide bound safe, and the probe is what makes step 1 cheap
enough to actually do.

---

## 4. Components

```
EventStore.append(...)                     [existing, synchronous, holds transactionLock]
  ├─> notifySynchronousSubscribers(...)    [existing] projectors, unchanged
  └─> dispatchToReactors(...)              [NEW] executor.execute(...) per reactor, then RETURN
        └─> FamilyNotificationActuator   [infrastructure] EventReactor — on the worker thread
              · filter to trigger types
              └─> NotifyFamily             [application]
                    0. enabled? configured? → return, write nothing
                    1. fold eventsForDecision() → the fact to tell family now (§4.5),
                       and the fact last told → unchanged? → return, write nothing
                    2. FamilyNotificationMessages.messageFor(fact) → subject + body
                    3. commandExecutor.executeExternalAction(id, NotifyFamilyCommand, action)
                         a. saveCommand(...)              → command_log PENDING
                         b. action: BrevoEmailClient.send(...)   ← the only I/O
                         c. 2xx    → appends FamilyNotified      → SUCCEEDED
                            throws → markCommandFailed("FAILED_SEND")
```

### 4.1 Async delivery belongs to `EventStore`, not to the processor

**Decided 2026-09-09 (Ted), reversing an earlier draft of this plan.** That draft gave the
translator its own queue and its own worker thread. Ted's objection, and it is correct: *"I don't
like the precedent this sets for making any async processor be sync+async"* — the second processor
would hand-roll its own queue, capacity policy, thread and shutdown, giving two chances to get
back-pressure and shutdown wrong and two different answers to what happens when it backs up.

One premise in the objection does not survive, and it decides the shape of the fix: **there is no
async handoff without a synchronous enqueue.** `executor.execute(task)` performs a synchronous
`offer` onto the executor's own queue, on the calling thread, inside `append`. Moving the queue
behind a method name does not remove that work — a push design of any shape does a bounded piece of
synchronous work to hand the event across a thread boundary. So the question is not whether to
enqueue; it is **who owns the one queue**. The answer is the store, so it is written once.

(The design that genuinely removes the handoff is a **pull** processor polling the log from a
cursor. It is better on failure semantics — crash-safe by construction, and `FamilyNotified` is
already its cursor — but it needs `@EnableScheduling`, which this codebase has none of, and its
first run finds all of production history, which reopens the at-most-once decision in §1. Recorded
here so the next person does not have to rediscover it.)

#### What changes in `EventStore`

```java
public interface EventReactor {                       // NEW — deliberately NOT EventStreamConsumer
    void react(List<StoredEvent> events);             // List, NOT Stream — see below
}

public void subscribeAsync(EventReactor reactor) { ... }
```

**`List`, not `Stream`, and the difference is a real bug avoided** (2026-09-10). A reactor's batch is
handed across a thread boundary and consumed *later*, on the worker. A `Stream` is
single-consumption, so the obvious implementation — build `storedEvents.stream()` at dispatch and
capture it in the task — gives the second reactor an already-consumed stream, and gives the first
one a stream created on a thread that has since released `transactionLock`. `List<StoredEvent>` is
already what `append` has in hand (`storedEvents` is a `toList()`), it is immutable, and it removes
the trap rather than documenting it. `EventStreamConsumer` keeps its `Stream` signature: it is
consumed synchronously, in the same stack frame, which is the case a stream suits.

**One structural caveat on the type guard.** `EventStreamConsumer.handle(Stream<StoredEvent>)` and
`EventReactor.react(List<StoredEvent>)` are separate interfaces, not a hierarchy, so nothing stops a
class implementing **both** and being registered both ways — bootstrapped *and* subscribed async.
That is not reachable by accident (it takes two deliberate registrations), and the differing
parameter types make it visible in the class declaration, but the guard is "a reactor cannot be
replayed into", not "a class cannot be both".

`append` keeps `notifySynchronousSubscribers(...)` exactly as it is, then hands the same batch to
each reactor via an **injected `Executor`**. Cost measured rather than asserted: `new EventStore(`
had **4 call sites** when this was written on 2026-09-10 and **6** when slice 0 was built on
2026-09-18 (1 production, 5 test — `EventStoreTest` grew two reload cases on 2026-09-12), so the
extra constructor parameter was a trivial change either way. Slice 0's own tests then take it to
11; the number that measured the cost is the one before the change.

**Four things make this the right place for it:**

1. **A reactor is a different type from a projector, and that is load-bearing.** This is the
   `reset()` precedent from `EventOrientedBackupRestorePlan.md` applied directly: putting a
   capability on the shared consumer interface bakes in a hazard invisible at the call site. If
   async delivery were available to any `EventStreamConsumer`, someone eventually subscribes a
   *projector* asynchronously and `/calendar` starts rendering stale after a POST. A separate
   interface separates the two populations by type instead of by comment.

2. **It turns §3's replay guard into a compile error.** `ProjectorBootstrapper.register` is
   `<P extends EventStreamConsumer>`, and an `EventReactor` is not one — so a reactor **cannot** be
   bootstrapped, and there is no `handle(findAll())` path that could reach it. `EventStore` never
   replays into reactors at all. The earlier draft relied on remembering to wire one consumer
   differently from every other, with a comment begging a future reader not to tidy it up. This
   removes the thing that had to be remembered.

3. **The `Executor` is injected, so tests are deterministic.** Pass `Runnable::run` and delivery is
   same-thread and ordered; production passes the real one. Async-ness becomes a wiring decision
   rather than something baked into each processor — which also keeps this feature out of the
   test-isolation problem instead of adding to it. (That problem's **test half shipped 2026-09-12**:
   `EventStore.reload()` plus a reset-and-assert `@BeforeEach` in
   `AbstractTestcontainerIntegrationTest`, with the run order shuffled. What is still open is the
   production half — an `/admin/database` truncate or restore — and the projectors, which no reset
   reaches in either place. Same conclusion for this plan either way: a reactor whose delivery is
   same-thread and ordered in tests adds nothing to it.)

   **`Runnable::run` is only safe where the reactor under test does not itself append**, and that
   restriction is not optional: it is byte-for-byte the `CallerRunsPolicy` interleaving banned two
   sections below — the reactor runs on the append thread, inside `append`, holding
   `transactionLock`, and its own `append` re-enters the critical section. It is fine for
   `EventStoreTest` (a recording reactor) and for `FamilyNotificationActuatorTest` (`NotifyFamily`
   is a test double). It must **not** be wired into an integration test that has a real
   `EventStore` behind a real `NotifyFamily`. Say so in the javadoc of `subscribeAsync`, next to the
   `Executor` parameter, because the two paragraphs that explain it are far apart.

4. **Back-pressure, error handling and shutdown are written once.** A bounded queue
   (`ThreadPoolExecutor`, capacity 100, single thread, `AbortPolicy`); on rejection catch
   `RejectedExecutionException`, log, increment `eventstore.reactor.rejected`, drop. Reactor
   exceptions are caught and counted the way subscriber exceptions already are, because after
   `append` returns nobody is listening. One thread means events reach every reactor in log order.

   **Shutdown must be declared `shutdownNow`, and the default is wrong** (corrected 2026-09-10). An
   earlier draft said "anything still queued at shutdown is lost, which is consistent with
   at-most-once". It is not what happens: Spring infers `shutdown()` as the destroy method of an
   `ExecutorService` bean, and `shutdown()` **drains** the queue — already-submitted tasks run. So
   queued Brevo POSTs would fire while the datasource is closing, and the `FamilyNotified` append
   behind each one would then fail: sent-but-unrecorded, which is the worst of the two outcomes and
   the one §4.3 built the command row to make visible. Declare
   `@Bean(destroyMethod = "shutdownNow")` so the drop is the real behaviour and the sentence above
   is true. Pin it with a test that a queued task is not run after shutdown.

#### Reentrancy: a reactor's own append re-enters dispatch

Worth knowing before writing the code, because it is not obvious and it decides one policy choice.
A reactor appends events (that is the entire Translator pattern), so `FamilyNotified` goes through
`EventStore.append` and is dispatched **back to every reactor**, including the one that caused it.
Three consequences:

- **No loop**, because `FamilyNotified` is not a trigger. The `FamilyNotificationTriggerCompleteness`
  test is what keeps it that way: it forces an explicit not-notified decision for the event, so
  making a notification notifiable becomes a thing someone has to write down rather than a thing
  that quietly recurses.
- **No deadlock.** The worker thread's `append` waits on `transactionLock` if a booking is in
  flight, and it holds nothing while waiting.
- **`CallerRunsPolicy` is banned, and this is the stronger reason.** The earlier one — it runs the
  Brevo POST on the append thread — is true but secondary. The real hazard is that the append thread
  is *inside* `append`, holding `transactionLock`; `synchronized` is reentrant, so a reactor running
  there would append events **inside another append's critical section**, interleaving sequence
  assignment with the batch that is still being written. That is silent corruption, not a slow
  request. `AbortPolicy` and drop.

#### Why not virtual threads instead of a pool

Asked 2026-09-10, and worth writing down because the obvious modern answer to "bounded queue,
single thread, rejection policy" is "Java 26 has virtual threads, delete all of that". It is the
wrong answer **here**, for a reason that is about correctness rather than performance.

**Start with the fact:** virtual threads are not enabled in this app. `spring.threads.virtual.enabled`
appears nowhere in `application.properties` or `application-prod-preview.properties`, and it is
opt-in. Nor would setting it reach this bean: that property swaps Tomcat's request threads and
Spring-managed task executors, not a `ThreadPoolExecutor` constructed by hand in
`EventSourcingConfig`.

**A pool does two jobs, and virtual threads only retire one of them.** Job one is reusing an
expensive OS thread — virtual threads genuinely kill that, and nothing here depends on it. Job two
is **bounding how much work runs at once**, which is what the capacity-100 queue and `AbortPolicy`
are. `Executors.newVirtualThreadPerTaskExecutor()` has no queue and no ceiling: every submitted task
starts immediately, and it has no rejection policy because nothing is ever rejected. §6.1's "a
rejected task is dropped and counted" would become "every trigger POSTs to Brevo at once". That is a
different failure mode, not the absence of one.

**The blocker, though, is that one thread is load-bearing for correctness.** Two things in this
design read "single-threaded reactor executor" as a premise:

- **The fact-changed fold sits outside the command** (§4.5, and the `NotifyFamily` section below).
  It is safe there *only* because there is no concurrent second trigger for one subject. Under
  thread-per-task, two triggers for the same flight both fold, both conclude family has not been
  told, and both send.
- **Events reach every reactor in log order**, which is the last sentence of point 4 above.
  Concurrent dispatch loses it.

Neither is a performance property that can be traded for cheaper blocking. And cheaper blocking is
all that is on offer: the worker blocks on one Brevo POST at a time, on one thread, in a
single-user app. The virtual-thread win scales with thousands of concurrent blocking tasks.

**Two things that would change, neither of them a reason to switch.** A virtual-thread-per-task
executor never runs a task on the caller, so the `CallerRunsPolicy` hazard above evaporates — but
`Runnable::run` in tests is exactly as dangerous as it is today, because that is caller-runs by
construction. And `transactionLock` is a `synchronized` block, which on JDK 21–23 pinned a virtual
thread's carrier while it waited; JEP 491 removed that in JDK 24, so on Java 26 it is a non-issue
either way.

**Conclusion: bounded queue, single thread, `AbortPolicy`, `shutdownNow`.** Turning virtual threads
on app-wide is a separate question about the web tier and would leave this bean untouched.

#### Read-only mode on the worker thread

`refuseWhenReadOnly` is the **first** line of `executeExternalAction`, before `saveCommand` and
before the action — so in read-only mode the outcome is **no email, no command row, and no trace at
all**. That is a genuinely silent drop, and it is the one hole left in §6.1's promise that a lost
notification is visible somewhere. Catch `ReadOnlyModeException` on the worker thread, log it, and
increment `family.notification.suppressed.readonly`; never let it escape and kill the thread. The
counter is the whole record of the loss.

**Corrected 2026-09-10.** An earlier draft described the read-only case as *"email accepted by
Brevo, then the record fails"* and pointed at failure mode #2. That sequence is not reachable this
way: read-only refuses before the send, so nothing is sent. Failure mode #2 is reached only by a
crash or a database failure between the 2xx and the append — the `appendOrMarkFailed` path, not
this one.

#### `FamilyNotificationActuator` (infrastructure)

What is left of it is genuinely small: an `EventReactor` that filters the batch to trigger types and
calls `NotifyFamily`. No queue, no thread, no lifecycle. It runs on the worker thread, so it may
block on Brevo freely.

`Clock` is injected (`NoAmbientClockReadsTest`), and the translator captures `Instant.now(clock)`
and `UUID.randomUUID()` and passes them inward. **The translator is the boundary for this write
path** — there is no HTTP request behind it — so the external-inputs rule is satisfied here rather
than violated. Say so in the javadoc; it reads like a violation otherwise.

> **Scope note.** This adds a general async-delivery seam for one consumer, which brushes against
> "no abstraction before the second user". It is not that rule's case: both designs build exactly
> one queue and one thread, and the only question is whether the second processor reuses it or
> copies it. Given equal cost, the reusable location wins. What is *not* built here is anything the
> single consumer does not need — no retry, no dead-letter, no per-reactor tuning.

### 4.2 `BrevoEmailClient` (infrastructure)

Copy `AeroDataBoxClient`'s shape. One difference: its blank-key `return` becomes a
`boolean configured()` the **service** consults *before* opening a command (§4.3), so an
unconfigured notifier writes no `command_log` row rather than an immediately-failed one.
**`configured()` means key *and* recipient** (2026-09-10): §4.5's table says a blank
`FAMILY_NOTIFY_EMAIL` is a no-op too, and the client is the one place that holds both values, so
it answers for both. A blank `TED_REPLY_EMAIL` is not part of `configured()` — the mail still goes —
but the client must **omit the `replyTo` object entirely** rather than send `{"email":""}`, which
Brevo rejects as a malformed address and would turn a missing optional into a `FAILED_SEND`.

```
POST https://api.brevo.com/v3/smtp/email
api-key: <JITTERTRAVEL_BREVO_API_KEY>
content-type: application/json

{"sender":  {"name":"JitterTravel","email":"notifications@jittertravel.com"},
 "replyTo": {"email":"<TED_REPLY_EMAIL>"},
 "to":      [{"email":"<FAMILY_NOTIFY_EMAIL>"}],
 "subject": "...",
 "textContent": "..."}
```

**`textContent` only, no `htmlContent`** (§9.2): the body is four to six lines, plain text renders
identically everywhere, Apple Mail auto-links a bare URL so the conference `infoUrl` still opens
with a tap, and there is no email-CSS discipline to take on for content that wants no layout.

**`replyTo` is Ted** (§9.3). The `From` reads as the app, but the likely reply is *"what time do you
land?"* and it should reach him. A `no-reply@` was rejected: the audience is family, not customers.

2xx ⇒ accepted, and the action returns the `FamilyNotified` event. Anything else ⇒ **throw**, which
is what `executeExternalAction` turns into a `FAILED_SEND` command row (§4.3). No retry. The
translator catches at the top of its task, logs, and increments `family.notification.failed`
(Micrometer is already wired) — nothing may escape into the worker and kill the thread.

### 4.3 The command is `NotifyFamily`, and it does the work

**Decided 2026-09-09 (Ted), reversing an earlier draft.** That draft had the service send the email
and *then* execute a `RecordFamilyNotifiedCommand`. Ted: *"that's just a cheat to generate the event
without the triggering command."* Correct, twice over:

- **The command log is a log of intents.** Nobody ever asked to *record a notification*; the
  processor asked to **notify family**. `RecordFamilyNotified` was a fabricated intent invented to
  reach an append.
- **It threw away the failure record, which is the worse half.** With the send outside the command,
  a failed send writes **nothing to `command_log`** — no trace that a notification was attempted.
  But `CommandExecutor` already has exactly this: `saveCommand` writes the row PENDING *before* the
  work, and `markCommandFailed` stamps `FAILED_DOMAIN`/`FAILED_PERSIST` when it doesn't complete.
  There is a `/admin/pending-commands` page, a `pendingCount` on the admin home, and a
  `PendingCommandStartupCheck` that warns at boot. The draft routed around all of it.

Even on its own terms the extra command was redundant: `CommandExecutor.appendEvents(commandId,
commandRecord, events)` already appends events under a command record with no `DomainCommand` at all
(`GatheringPlanning.clearConflict` is the precedent). A no-op `DomainCommand` was never needed.

#### The one hard constraint

**A `DomainCommand` cannot do the work.** `DomainCommand.execute(context)` lives in `domain`, which
`DomainIsPureTest` whitelists to `java.*` and `dev.ted.jittertravel.domain.*` — there is no import
under which it could reach `RestClient`. So "the command does the work" cannot mean a `DomainCommand`
here, and that is a rule worth keeping rather than bending.

#### `CommandExecutor.executeExternalAction`

The honest way to keep the intent in the write-ahead log is a third method beside `execute` and
`appendEvents` — same order as `execute`, with the pure decision swapped for an action allowed to do
I/O, which is why the action type lives outside `domain`:

```java
@FunctionalInterface
public interface ExternalAction {                 // NOT in `domain` — it may do I/O
    Stream<? extends Event> perform();            // throws to fail the command
}

public void executeExternalAction(UUID commandId, Object commandRecord, ExternalAction action) {
    refuseWhenReadOnly(commandRecord);
    persister.saveCommand(commandId, commandRecord);          // write-ahead: PENDING
    List<? extends Event> events;
    try {
        events = action.perform().toList();                   // the Brevo POST
    } catch (RuntimeException failed) {
        persister.markCommandFailed(commandId, "FAILED_SEND", failed.getMessage());
        throw failed;
    }
    appendOrMarkFailed(commandId, events);                    // → SUCCEEDED
}
```

This generalises to any future processor calling an outside system, which is the point of building
the pattern once. `BrevoEmailClient.send` therefore **throws** on a non-2xx rather than returning a
result object — the exception is what fails the command.

> **This does not reopen the "send, then record" decision in §1.** What is written before the send is
> a **command row**, which is the write-ahead every command in this app already gets. No *event* is
> appended before the send, so this is not the outbox that was rejected: an outbox would put a
> `FamilyNotificationRequested` **event** in the log, visible to projectors, in every backup, forever.

#### The caveat this creates, and it changes a documented invariant

`PendingCommandStartupCheck`'s javadoc says: *"Because event appending is atomic, a PENDING command
means no events were durably written — **there is nothing to repair**."* That reasoning holds only
while every command is pure. A PENDING `NotifyFamily` means **the email may well have been sent** —
the crash could have been after Brevo accepted it. So:

- **the invariant is stated in three places, not one**, and all three must be amended in the same
  change (checked 2026-09-10):
  - `PendingCommandStartupCheck`'s javadoc, quoted above;
  - its boot log message — *"they did not complete and no events were written"*;
  - `admin-pending-commands.html:114` — *"These commands were persisted but never completed (no
    events were written)"*. This is the one a human actually reads while deciding, so it is the one
    that matters most and the one an "amend the javadoc" task would miss.
- a human resolving `/admin/pending-commands` needs to know that abandoning a `NotifyFamily` row is
  not the same as abandoning a `BookFlight` row;
- and the upside: failure mode #1 in §6 stops being *silent* — **once §4.3a below is built.**

#### 4.3a `/admin/pending-commands` does not show a `FAILED_SEND` row today

**Found 2026-09-10, and it invalidates the payoff this whole section is justified by.**
`PostgresPersister.findPendingCommands()` and `countPendingCommands()` both filter
`WHERE status = 'PENDING'` — nothing else. `PendingCommandStartupCheck` calls the second. So a
`FAILED_SEND` row lands **only** under `/admin/commandlog?status=FAILED`, which nothing counts and
nothing warns about, and which nobody visits unless they already suspect something.

Building `executeExternalAction` to reach a surface it does not in fact reach is the whole cost with
none of the benefit, so **slice 1a widens the surface** rather than correcting the claim downwards.
**Decided 2026-09-10 (Ted): widen the list only** — Q3 option (b):

- `findPendingCommands()` takes `status = 'PENDING' OR status LIKE 'FAILED%'`.
  **`countPendingCommands()` is unchanged**, so the `pendingCount` badge on the admin home and
  `PendingCommandStartupCheck`'s boot warning stay on `PENDING` exactly. Widening the count would
  have resurfaced every past `FAILED_DOMAIN` row — a bad form submission from a year ago — as a boot
  warning demanding attention, on every boot, until each was abandoned by hand. Listing them is
  findable; counting them is noise.
- **The abandon action stays PENDING-only.** `PostgresPersister`'s abandon `UPDATE` is guarded by
  `WHERE ... AND status = 'PENDING'` (line 83, checked 2026-09-10), so a failed row on the widened
  list renders **no** Abandon/Keep buttons: it is already resolved, and the page says so. That is
  the affordance rule about state — the action is absent because it is meaningless for that row, not
  greyed. Option (a) would have needed that guard relaxed too, which is one more reason it lost.
- `TimelineCommand.statusLabel()` gains a `FAILED_SEND` arm. Its `switch` ends in `default -> status`
  so an unmapped value renders as the raw enum string rather than failing — visible, ugly, and
  exactly the kind of thing that ships green. `failed()` already returns true for it, since it
  prefix-matches `FAILED`.
- the page's own wording (`admin-pending-commands.html`) has to say what it now lists: pending
  commands that need a decision, **and** failed ones, for the record.

**Until slice 1a ships, treat §6.1's "the loss leaves a trace" as aspirational.** It is true of the
row in `command_log`; it is not yet true of any surface that volunteers it.

#### `NotifyFamily` (application)

Takes `CommandExecutor`, `BrevoEmailClient` and a **plain `boolean enabled`** — never `EventStore`
(`ApplicationServicesUseCommandExecutorTest`). Two things happen **before** the command exists, and
both deliberately write nothing:

1. **The kill switch and the blank-API-key check.** A disabled or unconfigured notifier must not
   litter `command_log` with rows for mail it never intended to send — and this is what keeps the
   §6 promise that integration tests neither send nor pollute.
2. **The fact-changed fold** (§4.5). A trigger that would tell family something they have already
   been told is a no-op, not a failure; writing a `FAILED_DOMAIN` row for "nothing to say" would
   pollute the pending/failed surfaces this design now relies on for signal. Safe outside the
   command because the reactor executor is single-threaded, so there is no concurrent second trigger
   for one subject.

**The kill switch is constructor-injected as a `boolean`, never read with `@Value`** (2026-09-10).
`src/main/java/dev/ted/jittertravel/application` has **zero** `org.springframework` imports across
136 files — that line is currently held perfectly, and a `@Value` on `NotifyFamily` would be the
first break in it. `EventSourcingConfig` reads the property and passes the value in, the way it
already passes `Clock` and the persister. `BrevoEmailClient.configured()` needs no such treatment:
it is an infrastructure `@Component` and already holds its own `@Value` fields, exactly like
`AeroDataBoxClient`.

`NotifyFamilyCommand(NotifiedSubject subject, NotifiedFact fact, Instant requestedAt)` is the record
persisted to `command_log` — the intent, no recipient and no prose (§4.4, which says why `fact` is
on the command as well as the event; an earlier draft of this paragraph left it off). It lives next to the boundary that
mints it, the processor; compare `ClearDifferentCityConflict`, which lives in `web` because its
boundary is a web request.

### 4.4 The new event

```java
public record FamilyNotified(
        NotifiedSubject subject,   // sealed: FlightNotification | ConferenceNotification
        NotifiedFact fact,         // enum — what family were told (added 2026-09-10)
        Instant notifiedAt
) implements Event { }

public enum NotifiedFact {
    FLIGHT_BOOKED,
    CONFERENCE_GOING,
    CONFERENCE_NOT_GOING
}
```

**Three fields, all pure — no `summary`, decided 2026-09-09 (Ted).** A draft carried the subject line
as sent, on the argument that re-wording emails later must not change what a past event says went
out. Ted: *"the subject should be recoverable as-sent because the event is recorded, and a
later-changed booking is irrelevant as we know the exact booking as of when this event was
generated — that is one of the main advantages of event sourcing in the first place."* That is
right, and the cost the draft claimed was a naive-rendering cost rather than an inherent one: folding
the log **to this event's own sequence** reproduces the booking exactly as it stood when the mail
went out. Storing the rendered string was buying something the log already gives.

Consequence to know rather than rediscover: `/admin/eventlog` renders payloads, so a `FamilyNotified`
row shows a typed id and an enum, and no prose. `fact` makes that row roughly readable —
`CONFERENCE_NOT_GOING` beside a conference id says what went out — which is a side benefit of the
change below rather than its reason. The presentation-out-of-domain rule is satisfied outright:
`NotifiedFact` is a domain value, not a display string, and the sentence family actually read is
still built in `FamilyNotificationMessages` and still not stored.

**Keyed on the entity, not on the triggering event's id.** Two reasons, and the second is a
behaviour improvement rather than a matter of taste:

1. `StoredEvent.eventId` is an **envelope** field. R11's reasoning — a payload must not depend on
   the store's envelope — applies to an id exactly as it does to a timestamp.
2. `ConferenceAttendanceConfirmed` can legitimately occur **twice** for one conference: its service
   javadoc says re-confirming with a different `basis` is a correction, and the last one wins. Keyed
   on `ConferenceId`, the correction sends no second email — correct, since the family-visible
   content is identical. Keyed on the event id it would send a duplicate saying the same thing.

**But the entity alone is not the whole key — `fact` is the other half (added 2026-09-10).** The
event was originally two fields and the guard was *"is there a `FamilyNotified` for this subject?"*.
That is wrong in a way slice 2 ships broken: a conference is confirmed (email sent, event written),
then declined — and the fold finds the confirmation's event, decides family have already been told
about this conference, and **sends nothing**. The exit email, which §9.1 refuses to let slip to a
later slice precisely so family never hold a stale "he is going", is unreachable from the first day
it exists.

So the question the fold asks is *"has what family believe changed?"*: take the **latest**
`FamilyNotified` for this subject, compare its `fact` with the fact the trigger produces now, and
send only on a difference. Every case falls out of that one rule —

| Sequence | Behaviour | Right? |
|---|---|---|
| confirm | `CONFERENCE_GOING`, nothing prior ⇒ send | ✅ |
| confirm, re-confirm with corrected `basis` | fact unchanged ⇒ silent | ✅ the 2026-09-09 decision, preserved |
| confirm, decline | `GOING` → `NOT_GOING` ⇒ send | ✅ the case that was broken |
| accept, reject, confirm with a ticket (`ACCEPTANCE_REQUIRED`) | three sends | ✅ each is news — see the note below on which re-entry is reachable |
| decline a conference family were never told about | see the rule below ⇒ silent | ✅ |
| book flight (only ever one `FlightBooked` per `FlightId`) | one send, ever | ✅ |

**The three-send row read "confirm, decline, confirm again" until 2026-09-10, and that sequence is
unreachable.** Both `ConfirmConferenceAttendance.contextFor` and `TalkTracking.contextFor` fold a
`ConferenceAttendanceDeclined` as *the conference no longer exists*, and every command refuses on
existence first — so after a decline nothing can move the commitment again, and the fold's
"re-confirm" branch would only ever be exercised by a test hand-building events the write path
cannot produce. A **rejection** is different: `RejectTalkCommand` accepts an `ACCEPTED` talk, and
neither confirm fold clears existence on `TalkRejected`, so on an `ACCEPTANCE_REQUIRED` conference
the reachable re-entry is accept (GOING) → reject (NOT_GOING) → confirm on a bought ticket (GOING).
The row and its §8 test name that sequence. The rule itself is unchanged; only the example was
wrong, and it was wrong in the direction of testing a path production cannot take.

**The one rule that does not fall out of "did it change", and it is load-bearing: an exit is sent
only where a `CONFERENCE_GOING` was sent first.** With no prior notification the "change" from
nothing to `CONFERENCE_NOT_GOING` is real, and mailing it would tell family Ted is not going to a
conference they never knew he was considering — which is the submission pipeline leaking through the
back door, and against a wider audience than §5's bound was argued for. So: no prior
`FamilyNotified` for the subject ⇒ send only a **positive** fact. Write it as its own named
predicate, not as a condition inside the comparison, because it is a different rule with a different
reason.

**This rule is load-bearing in a second way, confirmed 2026-09-15 (Ted).** It is what implements
*"family never got a confirmation I was going, so a rejection is not news"* — so the trigger list
does **not** need pruning to get that behaviour, and pruning it would lose the accept-then-reject
case where family *were* told. If anyone proposes dropping `TalkRejected` (or any other exit) from
§4.5's set, the answer is in §1's scope-rule block: the decision lives here, in the predicate.

**Why store `fact` rather than recompute it.** The alternative that needs no new field is to fold
the log **to the sequence of the last `FamilyNotified`** and recompute what was true then — which is
exactly the argument §9.5 used to drop `summary`, and it is a good argument there. It is weaker
here: `summary` was a *rendered string* the log could reproduce, whereas `fact` is the decision the
notifier made, and a decision that is recomputed can silently change when the folding rules change —
a later edit to `ConferenceState` would retroactively alter what the log says family were told.
`fact` is also what makes the comparison a one-line read instead of a sequence-aware fold that
nothing in the codebase does today. Recorded rather than assumed: this is the one place the plan
stores a derived value. **Confirmed 2026-09-10 (Ted, Q5): stored.** The distinction that decided it
is the one above — `summary` was a rendering the log can reproduce, `fact` is a decision the log
must remember.

`NotifiedSubject` is a **sealed** interface over `FlightId` and `ConferenceId` wrappers, following
the `ScheduledLegId` / `TravelLeg` precedent from `CancelTrainAndOverlappingLegsPlan.md`. Adding a
trigger then means adding a variant, which is a decision the compiler asks for.

**The recipient address is deliberately NOT a field.** It is configuration, and every event is
written verbatim into every backup JSON file — putting a family member's address there makes each
backup a small contact database for no benefit.

The same reasoning applies to `NotifyFamilyCommand` (§4.3), which is kept to
`(NotifiedSubject subject, NotifiedFact fact, Instant requestedAt)`. It is not a domain `Event`, so
the presentation rule does not reach it — but a `FAILED_SEND` row is identifiable by subject, fact
and timestamp without storing prose, so there is nothing for a rendered-string field to buy. `fact`
earns its place on the command for a different reason than on the event: it is what makes a failed
row say *which* notification was lost, which is the whole point of §4.3a.

Registration checklist for the new event (each has a test that fails until done):

- one `register("FamilyNotified", FamilyNotified.class)` line in `EventTypes` — `EventTypesTest`
- a case in `GoldenEventDeserializationTest`
- `INITIAL_SCHEMA_VERSION`; no upcaster, no migration, **backup format stays v3** (additive new
  type, the `TrainCancelled` precedent)

### 4.5 Trigger configuration

**One place in code, because a trigger and its email body are the same list.** You cannot enable
`HotelBooked` without writing what the hotel email says, so a property file can only ever be looser
than the code, never more useful.

`FamilyNotificationMessages.messageFor(...)` is a `switch` over `NotifiedFact` (compiler-exhaustive,
because it is an enum) returning a `FamilyMessage`. **The `switch` over the triggering event is a
separate thing and is *not* compiler-exhaustive** — `Event` is deliberately not sealed (CLAUDE.md:
guard exhaustiveness with scenario tests, not by sealing `Event`), so that one ends in a
`default -> Optional.empty()` and the forcing function is a test, not the compiler. An earlier draft
called it "an exhaustive switch", which invites exactly the sealing the repo has decided against.

The forcing function is `FamilyNotificationTriggerCompletenessTest`, in the style of
`CalendarDayMenuTest`: it iterates **every type registered in `EventTypes`** and requires each to
appear in either the notified set or an explicit not-notified list with a reason. A new event class
then cannot be added without someone writing down whether family hears about it.

**`FamilyNotificationMessages` lives in `infrastructure`**, beside the translator and the client, and
`NotifyFamily` (application) calls it — the same application→infrastructure direction
`CommandExecutor` already takes to reach `EventStore`. Decided rather than left to an import: an
email body is presentation, and CLAUDE.md keeps formatting out of `domain` and prefers it in a
presentation-layer collaborator. `infrastructure` is where this app's non-web presentation already
lives (the iCal feed), and it keeps `application` free of display strings. The alternative — build
the message in the translator and pass a `FamilyMessage` into `NotifyFamily` — is cleaner on paper
and was rejected because the conference message needs the event-stream fold, which arrives through
`CommandExecutor.eventsForDecision()` and belongs to the service, not the reactor.

#### The conference trigger set is the commitment's transitions, not three hand-picked events

**Revised 2026-09-10, and this is the second material change from the 2026-09-09 design.** The
original list — `ConferenceAttendanceConfirmed`, `ConferenceAttendanceDeclined`,
`ConferenceCancelled` — misses both of the paths the code actually takes most often:

- **`TalkAccepted` is an auto-commit.** `ConferenceState.accepted()` says so in its own javadoc:
  *"An acceptance makes Ted GOING on its own, **with no confirmation event anywhere** — submitting
  the talk was already the opt-in."* On `/conferences` the `Accepted` link emits `TalkAccepted`, not
  a confirmation. So on the CFP path — the ordinary way Ted gets into a conference — the original
  trigger list fires **nothing**, and §5's flagship example (*"Ted is going to SoCraTes 2026 / His
  talk was accepted."*) is the case that would almost never have been sent.
- **`TalkRejected` is an auto-drop** where `format == ACCEPTANCE_REQUIRED`:
  `ConferenceState.rejected()` moves the commitment to `NOT_GOING`, the conference leaves both
  calendars, and no decline or cancellation event is ever written. So §9.1's guarantee — no released
  version can tell family he is going and never that he is not — does not hold for that format.

So the trigger set is defined by its effect, not by a list: **every event that can move
`AttendanceCommitment`.** Today that is `ConferenceAttendanceConfirmed`,
`ConferenceAttendanceDeclined`, `ConferenceCancelled`, `TalkAccepted`, `TalkRejected`. On any of
them, `NotifyFamily` folds that conference's own events and asks what family should now believe:

```
fold the conference's events →
    ConferencePlanned            → name, dates, venue, infoUrl   (the message's content)
    ConferenceState           → commitment, speakingStatus, speaking()
    ConferenceCancelled          → gone

gone or commitment == NOT_GOING  → CONFERENCE_NOT_GOING
commitment == GOING              → CONFERENCE_GOING
commitment == WATCHING           → nothing to say, ever
```

**`ConferenceCancelled` is folded separately from `ConferenceState`, and this is a real shape of
the code rather than an oversight** (checked 2026-09-10): `ConferenceCalendarProjector` handles it
with `entries.remove(conferenceId)`, a hard removal, while every other conference event is a
`ConferenceState` transition. The notifier's fold has to carry the same two-part state.

**`TalkSubmitted`, `TalkWithdrawn` and `InvitedToSpeak` are not triggers**, because they move only
the speaking axis and leave the commitment where it was — which under the fact-comparison rule
(§4.4) would produce no email even if they were. Two consequences, both **accepted 2026-09-10 (Ted,
Q1)**: a `TalkWithdrawn` on a conference Ted still attends leaves family holding *"His talk was
accepted"* after it stopped being true, and — the mirror the first review missed — a `TalkAccepted`
on a conference he had already confirmed on a bought ticket is *also* silent, because the commitment
was GOING before and is GOING after. The trip is the news and the talk is detail; the alternative
was splitting `CONFERENCE_GOING` into speaking and not-speaking facts to correct one clause in
either direction, and it was not worth doubling the vocabulary. **`FamilyNotificationMessagesTest`
does not need a case for these**, but `NotifyFamilyTest` pins both as *silent*, so a future change
that makes them send is a decision rather than a drift.

Runtime configuration is only:

| Property (`application.properties`) | Env var | Default | Purpose |
|---|---|---|---|
| `jittertravel.family-notify.api-key` | `JITTERTRAVEL_BREVO_API_KEY` *(was `BREVO_API_KEY` until 2026-10-05; renamed because another app's plain `BREVO_API_KEY` was picked up locally)* | *(blank)* | secret; blank ⇒ no-op with a warning |
| `jittertravel.family-notify.recipient` | `FAMILY_NOTIFY_EMAIL` | *(blank)* | the single recipient; blank ⇒ no-op |
| `jittertravel.family-notify.reply-to` | `TED_REPLY_EMAIL` | *(blank)* | `replyTo`; blank ⇒ replies land in the unattended sender mailbox |
| `jittertravel.family-notify.enabled` | `FAMILY_NOTIFY_ENABLED` | `false` | kill switch, no deploy needed |

**Both columns are required, and the property line is what makes the env var work** (2026-09-10).
This repo's idiom is an explicit placeholder in `application.properties` —
`jittertravel.aerodatabox.api-key=${AERODATABOX_API_KEY:}` at line 44 — which binds the two by
writing the binding down. Do not rely on relaxed binding to connect them: an earlier draft paired
`jittertravel.family-notify.enabled` with `JITTERTRAVEL_FAMILY_NOTIFY_ENABLED`, and those two do
**not** bind to each other (relaxed binding strips the hyphen, so that env var names
`jittertravel.family.notify.enabled`). The feature would have shipped permanently dark with nothing
to show for it. Four lines in `application.properties`, in the same commit as the four variables.

### 4.6 The probe: `POST /admin/family-notify/probe`

**Decided 2026-09-10 (Ted).** Without it there is no way to make the app send an email except a real
booking, so every step of §3's rollout was a genuine `FlightBooked` in production used as a test
fixture. The standing rule is *for device or external behaviour, ship an in-app probe on the real
code path* — the cookie-transport probe already on `/admin` is the precedent and the neighbour.

What it is:

- **OWNER-only**, a matcher in `SecurityConfig` and a row in `AuthorizationMatrixTest`'s `policy()`
  in the same change — a new route is public until it is listed, and this one sends mail.
- A **form on `/admin`** beside the cookie probe (Thymeleaf, POST, CSRF), landing back on `/admin`
  with a flash saying **which address it sent to** and the Brevo response. The address is the whole
  point: a probe that says "sent" without saying *where* cannot catch the typo §3 exists to catch.
  Errors render on the page it was submitted from, per the standing rule.
- It calls **`BrevoEmailClient.send` directly** with a fixed subject and body that say, in the body,
  that this is a test from JitterTravel and can be ignored. It goes through **no command and writes
  no event**: the rejected alternative ran `NotifyFamily` end to end and left a `FamilyNotified`
  with a probe subject in the log — and in every backup — forever, for a message that was never
  about travel.
- It **ignores the kill switch** and requires only `configured()`. The switch governs whether
  bookings notify; the probe's job is to verify the path *before* the switch is flipped, which it
  cannot do if the switch also gates it. So the probe is what makes "deploy dark, verify, flip" a
  sequence rather than a contradiction.
- The Danger Zone rule does not apply: nothing stored is destroyed. It is an ordinary red-free
  button, and the one word it needs is on its face — *"Send a test email to &lt;address&gt;"* — so the
  recipient is visible **before** the click, not only in the flash after.

What it is not: a retry for a failed notification, a way to re-send a `FamilyNotified`, or a
template preview. Each of those would be a feature; this is a wire check.

Tests: a `@WebMvcTest` on the controller asserting the client is called with the configured
recipient, that the flash names it, and that a `send` that throws renders the error rather than a
500; the `AuthorizationMatrixTest` row (anonymous 401/redirect, FAMILY 403, OWNER 200 — the matrix
says the exact shape); and `HoverIsNeverTheAffordanceTest` stays green, since the form adds CSS.

---

## 5. Content, and the redaction bound

**The bound is: anything an OWNER surface shows may go to family** (Ted, 2026-09-09). FAMILY and
OWNER are one audience for the purposes of this email. A draft used `/itinerary` as the bound, which
would have excluded `AttendanceBasis` automatically; Ted chose the wider rule instead, so the basis
is **in** (§9.4).

**The cost of that choice, recorded because it was chosen with it stated.** This is a *deny-list*
shape — every field on a triggering event is includable by default until someone decides it should
not be — and it is the shape CLAUDE.md says `PublicCalendarProjector` deliberately moved **away**
from. Two things keep it honest here, and both should be treated as load-bearing:

- **The messages are still an allow-list in practice**, because `FamilyNotificationMessages` names
  every field it renders. Nothing is derived from a general "entry" object, so a field it never
  names cannot appear by accident. **Do not** refactor these messages to render from a shared view
  record — that is precisely the move that turns a written-out list back into a deny-list.
- **Anonymous redaction is untouched and still wins.** This bound governs one authenticated
  recipient. Nothing here reaches `PublicCalendarProjector`, `EntryDetails.Publishable` has no slot
  for any of it, and no calendar entry carries it.

### Flight — entirely self-contained

Every field the email needs is on `FlightBooked` itself (`airline`, `flightNumber`,
`departureAirport`, `departureDateTime`, `arrivalAirport`, `arrivalDateTime`), and
`FlightItineraryEntry` carries exactly the same set. **No fold needed.**

```
Subject: Ted booked a flight: SFO → LHR

UA 195
San Francisco (SFO) → London (LHR)
Departs  Mon 12 Oct 2026, 3:20 PM (SFO)
Arrives  Tue 13 Oct 2026, 9:45 AM (LHR)
```

City names come from `StaticAirportCityResolver` (already a bean with four injection sites). Times
come from `ZonedTimestamp.atEntryZone()` — a payload field, never the envelope (R11) — and **the
zone is labelled**. An unlabelled local time in an email is the `project_flight_history_timestamps`
bug in a place with no page around it to give context.

**The subject names the route, not the destination city — decided 2026-09-10 (Ted), because of
layovers.** `BookFlightCommand` emits exactly one `FlightBooked`, and a connection is entered as
separate flights (see `project_layovers_as_separate_flights`), so SFO → FRA → HAM is **two emails
minutes apart**. The first draft's subject, *"Ted booked a flight to Frankfurt"*, would have named
the layover as if it were the trip. With the route in the subject the two mails read as two legs of
one journey, which is what they are, and it costs nothing. **One email per leg is accepted**: a
digest that holds flight mails for a window needs a timer and state on the worker, and it reopens
the at-most-once decision at shutdown — a different design for a cosmetic gain. The subject uses
the airport codes rather than the city names because the codes are what the body's route line
repeats, and because a subject that says *"San Francisco → Frankfurt"* for a leg bound for Hamburg
is the same wrong emphasis in longer words.

**Re-opened and re-confirmed 2026-09-15 (Ted): *"each flight leg booked is a new trip, even if it's
a stopover, so that's fine, unless there's an _easy_ way to combine them into a single email."*
There is not, and the reason is structural rather than a matter of effort.** Each leg is its own
`FlightBooked`, under its own command, in its own `append` — so the reactor receives them as
*separate dispatches* with nothing linking them. Combining needs one of two things and both are
features rather than tweaks:

- **A debounce window**, which needs a timer this codebase does not have (`@EnableScheduling`
  appears nowhere — the same absence that ruled out the pull/cursor processor in §4.1), and a window
  reopens the at-most-once and shutdown decisions §3 is built on.
- **A "trip" concept**, which the domain does not have: flights are independent, and nothing today
  says two of them are one journey.

**The one door that would make it easy, noted for whoever next touches the booking form rather than
for this plan.** `EventReactor.react` takes the whole batch of one append (§4.1), and one command
can append several events — so a **multi-leg book-flight form** would put every leg in a single
append and the digest falls out for free, with no timer and no new state. That is a change to the
flight entry path, not to the notifier. Until it exists, one email per leg stands.

### Conference — needs a fold

No conference trigger carries what the email needs. `ConferenceAttendanceConfirmed` carries only
`conferenceId`, `basis`, `confirmedOn`; `TalkAccepted` carries less. **None carries the conference's
name, venue or dates**, so the message cannot be built from the triggering event alone; the service
folds the stream for the matching `ConferencePlanned` (`name`, `startDate`, `endDate`, `venueName`,
`venueAddress`, `infoUrl`) — the same fold `ConfirmConferenceAttendance` already performs for
existence, and R1-compatible because it reads the stream and not a projector. It folds
`ConferenceState` in the same pass (§4.5), so the commitment and the speaking line come from one
traversal.

```
Subject: Ted is going to SoCraTes 2026

SoCraTes 2026
Seminarzentrum Rückersbach, Johannesberg, DE
Mon 24 Aug – Thu 27 Aug 2026
His talk was accepted.
https://socrates-conference.de
```

**`AttendanceBasis` is included** (Ted, 2026-09-09). Family are four people who already know his
working life, and CLAUDE.md's rule about the basis is written against **anonymous** viewers — it is
"submission status wearing a different hat" to a stranger, and ordinary news to a sibling. One line
per value, mapped explicitly in `FamilyNotificationMessages` rather than by printing the enum.

**The speaking line has two sources, and only one is an `AttendanceBasis`** (2026-09-10). On the
auto-commit path there is no `ConferenceAttendanceConfirmed` and therefore **no basis at all** — the
line has to come from `ConferenceState.speakingStatus()`/`speaking()` instead. So the mapping is
over the folded progress, not over the basis enum: an `ACCEPTED` speaking status gives *"His talk
was accepted."*, a confirmation with `SPEAKING_INVITED` gives the invited wording,
`TICKET_PURCHASED` with no speaking gives no line at all. `AttendanceBasis` remains *includable*
under §5's bound and is what distinguishes an invitation taken up from a ticket bought; it is simply
not the only input. `FamilyNotificationMessagesTest` covers both entry paths, since one of them was
missing from the design entirely until the review.

### Conference exits — the same fold, the other direction

`ConferenceAttendanceDeclined`, `ConferenceCancelled` and `TalkRejected` ship **in slice 2 alongside
the commitment triggers** (§9.1), so there is never a released state in which family can be told he
is going but not that he is not. All fold to the same `ConferencePlanned` for the name, and all
produce `CONFERENCE_NOT_GOING` — sent only where a `CONFERENCE_GOING` went out first (§4.4).

```
Subject: Ted is no longer going to SoCraTes 2026

SoCraTes 2026
Mon 24 Aug – Thu 27 Aug 2026
```

Three notes. The exits are **different facts** — Ted withdrew, the organizers cancelled the event,
the talk was rejected — and CLAUDE.md keeps the first two distinct for good reason, so they get
distinct wording rather than one shared "not going" template. A decline *does* carry a `reason`
(free text, may be blank) and `ConferenceCancelled` carries one too; **neither reaches family —
decided 2026-09-10 (Ted, Q2).** It is text Ted typed for himself in an admin form, the one field in
these emails not written with an audience in mind, and *"venue flooded"* is a sentence he can send
himself. The email says what happened and not why, and `FamilyNotificationMessagesTest` asserts the
reason's text is absent.

**The rejection is said plainly — decided 2026-09-10 (Ted, Q4).** `NotifiedFact` records
`CONFERENCE_NOT_GOING` for all three exits, so the *decision* is uniform, but the sentence is chosen
from the triggering event, and for a `TalkRejected` it reads:

```
Subject: Ted is no longer going to SoCraTes 2026

SoCraTes 2026
Mon 24 Aug – Thu 27 Aug 2026
His talk was rejected, so he is not going.
```

That is a submission outcome, which CLAUDE.md guards more carefully than anything else about a
conference — **against anonymous viewers**. §5's bound is "anything an OWNER surface shows", the
dashboard shows the rejection, and the audience is four people who know his working life. The
neutral wording was the safe default and was rejected because it says less than family would be told
in conversation. Note what this does *not* change: the exit is still sent only where a
`CONFERENCE_GOING` went out first (§4.4), so a rejection on a conference family never heard about
stays silent — the plain sentence is only ever a correction to something they were already told.

---

## 6. Failure modes, accepted knowingly

Named here rather than discovered later, per the standing "name the losses out loud" rule.

1. **A dropped email is dropped forever — but no longer silently.** At-most-once: a Brevo outage, a
   crash, a rejected task, or a shutdown with work queued means that notification never goes out and
   nothing retries it. Chosen deliberately over a boot-time backlog send, whose failure mode —
   emailing the entire flight history on one bad deploy — is far worse and much harder to undo.
   **Since §4.3 the loss leaves a row in `command_log`** — `FAILED_SEND`, or PENDING on a crash.
   Whether any *surface* volunteers that row depends on §4.3a, which is unbuilt (slice 1a, decided):
   today `/admin/pending-commands`, the admin home's `pendingCount` and
   `PendingCommandStartupCheck` all filter `status = 'PENDING'` exactly, so a `FAILED_SEND` shows up
   only under `/admin/commandlog?status=FAILED`. **Do not describe this failure mode as "visible"
   until §4.3a ships.** Two holes stay open regardless, which is why each gets its own counter: a
   **rejected task** never reaches a command row at all, and a send suppressed by **read-only mode**
   is refused before the row is written (§4.1).
2. **A crash between the 2xx and the append** leaves an email sent and the command PENDING. For a
   flight this is invisible downstream (there is only ever one `FlightBooked` per `FlightId`); for a
   conference the lost `FamilyNotified` means the fact-comparison in §4.4 has no record of what
   family were told, so the **next** commitment change re-sends from a stale baseline — a
   re-confirmation would send a second, identical "going" email. **The other half, found
   2026-09-10:** the same lost record makes the positive-first rule in §4.4 misfire in the opposite
   direction. A "going" mail sent but unrecorded, then a decline — the fold sees no prior
   `FamilyNotified`, treats the exit as news about a conference family never heard of, and stays
   **silent**. Family hold a stale "going" with nothing to correct it, which is the one outcome
   §9.1 was written to prevent. Same root cause, two symptoms; the PENDING `NotifyFamily` row is the
   only trace of either, which is why a human resolving one needs to know what it means. Note it
   inverts the meaning of a PENDING row — see the caveat in §4.3.
3. **Family is told about commitments and never about changes.** `FlightChanged` sends nothing (no
   `FlightCancelled` event existed until 2026-09-29, and it is not in the trigger set either — see
   `archived/FlightItineraryPlan.md`), and neither does a `TalkWithdrawn` that
   leaves Ted attending but no longer speaking. **This was the biggest gap in the feature as
   specified on 2026-09-09 and it is now half-closed**: the conference exits are in the trigger set
   (§4.5) and the fact-comparison (§4.4) makes them reachable, so "Ted is going to SoCraTes" with no
   follow-up when he drops out is fixed. What remains is *changes to a fact already sent* rather
   than *exits from it* — Q1 and the `FlightChanged` item in §9.
4. **Ordering is not guaranteed against the page.** The email is sent from a worker thread after the
   HTTP response has returned, so family can in principle receive it before Ted's browser finishes
   loading the confirmation page. Harmless here, but true.
5. **A backfill through the real write path is a real booking to the reactor** (added 2026-09-10).
   §3 closes the *replay* doors — boot and restore — but a one-off task or a hand-driven backfill
   that emits a trigger event through `CommandExecutor` goes through `EventStore.append` like any
   other command, and the reactor cannot tell a backfilled `TalkAccepted` from a fresh one. The
   2026-08-21 conference backfill was exactly that: real events through the real forms, in
   production. **Run any backfill with `FAMILY_NOTIFY_ENABLED=false`**, and say so in the task's plan
   doc, the way `docs/BookingProvenancePlan.md` plans its own backfill. (That particular one emits
   `*Changed` events, which are not triggers — but the next conference backfill will not be so
   lucky.) `OneOffTaskCompleted` itself is on the not-notified list and is harmless.

### Two things that are NOT hazards, checked so nobody re-checks them

- **The existing integration tests cannot send mail, and cannot pollute the event log.** They share
  one real `EventStore` bean with the reactors attached (H6 — the *instance* is shared; since
  2026-09-12 its *event state* is not, which changes nothing here), so every test that books a
  flight will reach the translator. Two
  independent gates stop it there, both at their defaults: `jittertravel.family-notify.enabled` is
  `false`, and `JITTERTRAVEL_BREVO_API_KEY` is blank — the `AeroDataBoxClient` idiom. Either alone means no
  request **and** no `FamilyNotified` appended, since the event records a successful send. Nothing
  to opt out of and no test fixture to remember.
  *One thing to expect rather than debug (2026-09-10): the integration tests get the **real**
  executor bean, so worker threads do start and each trigger event does reach `NotifyFamily` — it
  returns at step 0 having written nothing. Harmless, but it means a stack trace from that thread in
  a test log is this feature, and `Runnable::run` is not the fix (§4.1(3)).*
- **Multi-instance adds no new hazard.** Each replica has its own in-memory `EventStore` and only
  dispatches its own appends, so a booking made on one instance produces exactly one email and the
  other never sees it. That is the *existing* staleness limitation from
  `CommandConsistencyEventStore.md`, not a new one this feature introduces — and notably it fails
  toward one email rather than two.

---

## 7. Slices

**Slice 0 — the async seam, no feature. SHIPS 2026-09-18.** `EventReactor` (taking
`List<StoredEvent>`); `EventStore.subscribeAsync` + the injected `Executor` + reactor dispatch, error
counting and rejection handling; the `ExecutorService` bean in `EventSourcingConfig` with
`destroyMethod = "shutdownNow"`; the `EventStoreTest` cases and a new `EventReactorExecutorTest`.
Green with no reactor registered and no behaviour change, so the seam is reviewable on its own
rather than inside a feature diff. **Nothing in `src/main` calls `subscribeAsync` yet** — that is the
point of the slice, and it is what slice 1 arrives to use.

**Two things the mutation verification found, both worth carrying into the later slices**, because
both are the *"a fixture of one proves nothing about which one"* shape that `EventStoreTest`'s reload
case already records:

- **A test named for one thread asserted on the thread's *name*, and passed against a two-thread
  pool** — every thread the factory makes is called `event-reactor`, so the name could not tell two
  apart. It asserts on thread **identity** now. The reactor executor's single thread is a
  correctness premise for §4.4's fold, so a test that cannot see a second thread is worse than none.
- **The behavioural `shutdownNow` test calls `shutdownNow()` itself**, so deleting
  `destroyMethod = "shutdownNow"` from the bean leaves it green — and deleting it does not fall back
  to "no shutdown" but to Spring's inferred `shutdown()`, which **drains** the queue. A second test
  reads the annotation reflectively. Until it existed, the rule lived only in a javadoc, and a rule
  stated in a javadoc is not a rule the code has to keep.

**Slice 1 — flights, end to end.** `ExternalAction` + `CommandExecutor.executeExternalAction`; the
**three** amendments to the PENDING invariant (§4.3 — javadoc, boot log, the page's own wording);
`FamilyNotified` + `NotifiedSubject` + `NotifiedFact` + `NotifyFamilyCommand` + `EventTypes` +
golden sample; `BrevoEmailClient`; `NotifyFamily` with the fact-comparison fold;
`FamilyNotificationActuator`; `FamilyNotificationMessages` with the flight arm only (route in the
subject, §5); **the probe** (§4.6 — route, matcher, matrix row, `/admin` form); wiring in
`EventSourcingConfig` (including the kill switch passed in as a `boolean`); the completeness test;
the four properties **and** the four env vars; the `DEPLOYMENT.md` rows. Deploy dark, probe to Ted,
repoint, probe to family, flip (§3).

#### Slice 1 as built (2026-10-05), and where it differs from the design above

Built with slice 1a, shipping dark. Everything in the list above exists except where noted.
- **Code.** `ExternalAction` and `CommandExecutor.executeExternalAction`; `FamilyNotified`,
  `NotifiedSubject`, `NotifiedFact`, `NotifyFamilyCommand` (registered, golden-sampled);
  `BrevoEmailClient`; `NotifyFamily`; `FamilyNotificationActuator`; `FamilyNotificationMessages`;
  the probe on `/admin`; four properties in `application.properties`; wiring in `EventSourcingConfig`;
  `Pre-Push-Tasks.md` boxes and `DEPLOYMENT.md` rows.
- **`NotifiedSubject` is a record `(Kind kind, UUID id)`, not the sealed interface §4.4 draws.** A
  sealed type stored in an event needs Jackson type annotations to be read back, and `domain` may not
  depend on Jackson (`DomainIsPureTest`). The `Kind` enum keeps what the sealing was for: a `switch`
  over it is exhaustive, so a new kind is still a decision the compiler asks for. The subject is the
  kind **and** the id together, which a test pins (a flight and an itinerary may not share an id, but
  nothing should rely on that).
  **Superseded 2026-11-28 (R14):** it is now the sealed interface after all, one record per kind
  (`Flight(FlightId)`, `FlightItinerary(FlightItineraryId)`, `Conference(ConferenceId)`). The
  Jackson objection is answered in infrastructure: `TypedReferenceJson` writes each variant as the
  same `{"kind", "id"}` pair as before, so the stored `FamilyNotified` rows read back unchanged and
  `domain` still carries no annotations.
- **A second subject kind and fact, from the 2026-10-04 decisions:** `FLIGHT_ITINERARY` and
  `ITINERARY_BOOKED`. The translator reads the **batch**: a `FlightItineraryBooked` is one
  notification carrying its legs (in departure order); a `FlightBooked` in the same batch as an
  itinerary event is never told on its own, in either direction (folded into the trip's one message,
  or silenced for a schedule change); any other `FlightBooked` is a single flight. Because the
  suppression is by batch, a flight booked separately is unaffected.
- **`NotifyFamily.notifyFamily(commandId, subject, fact, legs, now)`** takes the id and time from
  the translator (captured at the boundary) and the booked legs the batch already holds, so slice 1
  needs **no fold of the booking**, only the fold of the last `FamilyNotified` for the subject. It
  returns an `Outcome` (`SENT`, `NOT_ENABLED`, `NOT_CONFIGURED`, `ALREADY_TOLD`) instead of counting,
  because `application` imports no metrics; the translator catches, counts
  `family.notification.failed`, and logs, so one failed notification never stops the next.
  `ReadOnlyModeException` simply propagates to that catch.
- **Email wording moved out of code on 2026-10-05, at Ted's request ("awkward to read and modify"):**
  every message is now a plain text file in `src/main/resources/email/` (a `Subject:` line, a blank
  line, the body, `[[${value}]]` placeholders), rendered by `EmailTemplates` with Thymeleaf's
  plain-text mode, so what family read is a file to open and edit. `FamilyNotificationMessages`
  below only picks the file and prepares the values. The output was verified identical to the
  string-building it replaced by the existing exact-wording tests. **Ted approves any wording change
  before it is committed.**
- **`FamilyNotificationMessages.messageFor(fact, legs)`** — an exhaustive `switch` over the fact. The
  trip subject chains the airports (`SFO → ORD → YOW → ORD → SFO`) and breaks the chain with a comma
  where a leg does not start where the last ended. No airline, confirmation code or passenger in
  either message (a test pins their absence). The meridiem is written by hand because current JDKs
  put a narrow no-break space before `PM` in the US pattern.
- **`FamilyNotificationTriggerCompletenessTest` is a written-down decision list**, not a computed
  one: every `Event` class in `domain` must be in `TELLS_FAMILY` or in `SILENT` with a reason. Adding
  an event class fails it until someone decides. It pins the decision, not the behaviour; the
  translator test owns the behaviour.
- **Superseded 2026-10-05 (Ted): the checklist and its left column are deleted** once family email was
  live. The test email is now a button in the "Last test email" row of `/admin/settings`, in the four
  states of https://claude.ai/artifact/KZDEqfXHxftbMiWwEnofYF (not tested, sent, failed, not
  configured); a success redirects back to Settings and a failure re-renders it, so the reason is on a
  page that shows it. `SetupChecklist` and `FamilyEmailSetup` are gone; `FamilyTestMemory` and the
  `/admin/family-notify/probe` endpoint stay. What follows is the record of the first design.
- **The test control was a setup checklist in a left column of `/admin`, built from an approved
  mockup (2026-10-05), not the one-line button §4.6 first described.** Ted's feedback on the first
  version: it did not look like a button (it borrowed `--accent-color` from `site.css`, which
  `admin-home.html` does not load, so it was white text on nothing), its text was centred, and the
  result was too quiet to notice. Now: a three-step checklist (key and recipient set, test email
  sent, switch on) whose steps tick themselves, the test inside the second row, which turns green
  or amber and flashes once after the click; the last result is remembered **in memory until
  restart** (`FamilyTestMemory`, a bean so tests get a fresh one), shown in the viewer's zone from
  the `viewerZone` cookie. **Once the switch is on the test step counts as done**, because a restart
  forgets the test and a finished checklist must not slip backwards. When all three are done the
  column says "Tell Claude this is set up and tested, and this checklist can be deleted"; deleting
  is removing the `SetupChecklist` from the model. It is the "derivable checks" step of
  `PostDeployTaskBannerPlan.md` in miniature: that registry's tasks are ticked by hand, this one's
  tick themselves. Mockups: https://claude.ai/artifact/4gm4UKvfJKDDfFBaKnFifY (the three result
  treatments; B was chosen) and https://claude.ai/artifact/Xu3i63jGMKTdCbWKVqedxA (placement X).
  Verified by screenshots of the rendered page in headless Chrome. **Its first click sent a
  logged-in user to `/login?expired`, and the cause was not the probe at all:** a successful login
  clears the CSRF cookie, Spring writes it again only when a page reads the token (its first form),
  and a page larger than the response buffer starts sending before that, so the form carried a token
  whose cookie never existed. `/admin` and the home page were the first large pages after login; every
  other form worked because a small page had already minted the cookie. Fixed at the root with
  `CsrfCookieFilter` (reads the token at the start of every request), not with a Thymeleaf flag; see
  its javadoc, `CsrfCookieFilterTest` and `FamilyNotifyProbeCsrfTest`.
- **A fourth place says "no events were written":** `timeline-commands.html` titles an abandoned
  command that way. It stays true (an abandoned notification wrote no event), so it was left alone;
  the three the plan named were amended.
- **Decided 2026-10-05 (Ted): only a whole itinerary's cancellation emails.** Cancel Flight and
  Cancel Itinerary shipped after this plan was written, and by the scope rule a trip family were told
  about that is now off is news. A single `FlightCancelled` stays **silent** — one dropped leg is
  often a rebooking, not a trip that is off. A `FlightItineraryCancelled` **will** tell family, under
  the same positive-first rule as the conference exits (§4.4): only where an `ITINERARY_BOOKED` was
  sent for that itinerary, so a trip family never heard about stays silent. **Built 2026-10-05 as
  its own slice, before conferences:** `NotifiedFact.ITINERARY_CANCELLED`, a message arm, and
  `FlightItineraryCancelled` moved from `SILENT` to `TELLS_FAMILY`. The translator reads the
  `FlightItineraryCancelled` in the batch together with the `FlightCancelled` events appended with
  it, and `NotifyFamily.notifyOfCancelledItinerary` folds the stream for the rest: the last
  `FamilyNotified` for the itinerary must be `ITINERARY_BOOKED` (never told ⇒ `NEVER_TOLD`, silent;
  already told it is cancelled ⇒ `ALREADY_TOLD`), and the legs are described as they last stood
  (a hand edit applies), only the ones this cancellation cancelled. The email says what happened and
  not why (no reason, no code, no airline):
  `Ted cancelled a trip: SFO → ORD → YOW → ORD → SFO`, then "Ted cancelled this trip, so he is no
  longer making these flights." and each leg as "Was due to depart / arrive". A single
  `FlightCancelled` stays silent.
- **Not built:** slice 2 (conferences); an end-to-end test through a real store and a real client
  (the kill switch defaults off, so no integration test sends or pollutes — `NotifyFamilyTest` and the
  translator test cover the two halves).

**Slice 1a — §4.3a, the failure surface.** *(Built with slice 1, 2026-10-05.)* Widening `findPendingCommands` only (the count and the
boot warning stay on `PENDING` — Q3, answered), the `FAILED_SEND` arm on
`TimelineCommand.statusLabel()`, no Abandon/Keep buttons on a failed row, the page wording. Separate
because it changes an existing admin surface for *every* command, not just this feature. Ship it
with slice 1; if it slips, correct §6.1's wording in slice 1's commit rather than leaving the claim
standing.

**Slice 2 — conferences, every commitment transition together.** Adds the `ConferencePlanned` +
`ConferenceState` + cancelled fold, the second `NotifiedSubject` variant, and **five** trigger
arms: `ConferenceAttendanceConfirmed`, `ConferenceAttendanceDeclined`, `ConferenceCancelled`,
`TalkAccepted`, `TalkRejected`. Sequenced second because it is the one that needs the fold, and
slice 1 proves the pipe without it. **The five do not split further** (§9.1): shipping the
commitments alone would put a released version in production that can tell family he is going and
never that he is not — and shipping the original three alone would ship a version that mostly never
tells them he is going at all (§4.5).

#### Slice 2 as built (2026-10-05), and where it differs from the design above

Built, uncommitted at the time of writing, and **not yet pushed**. Wording approved by Ted as
written on 2026-10-05; it is in `conference-going.txt` and `conference-not-going.txt`.

- **The fold is `application/ConferenceStanding`**, a package-private record built by an explicit
  loop over the stream: the `ConferencePlanned` (with a later `ConferenceDatesChanged` applied),
  `ConferenceState` for commitment and speaking, `ConferenceCancelled` folded separately, the last
  `AttendanceBasis`, and **how it ended**. The ending is recorded on the move that *drops* the
  conference, so a rejection recorded after he had already declined does not change the sentence.
  Reads the stream, never a projector (R1). `NotifyFamily.notifyOfConference(commandId, conference,
  now)` is the one entry point; the five triggers are interchangeable, because the fold decides.
- **Rules, each with a case in `NotifyFamilyConferenceTest`:** fact comparison against the last
  `FamilyNotified` for the subject; positive-first as its own private predicate
  (`familyWereToldHeWasGoing`); `WATCHING` or an unknown conference is `NOTHING_TO_SAY`, a new
  `Outcome`; an exit never told first is `NEVER_TOLD`. The sequence accept → reject → ticket is three
  sends and confirm → re-confirm is one, in `ACCEPTANCE_REQUIRED` format (in `CALL_FOR_PAPERS` a
  rejection after acceptance leaves him going, so it is silent). All mutation-verified.
- **The email's content is `application/ConferenceNews`**, an allow-list record: name, venue, city,
  country, dates, `infoUrl` and a three-valued speaking line. **No reason and no `AttendanceBasis`
  field exists on it**, so neither can reach an email; the basis is read in the fold only to tell
  "invited" from "accepted" for a conference recorded before the talk events existed. The exit
  sentence (`ConferenceNews.Exit`) comes from the fold, not from the triggering event.
- **`NotifiedFact`** gained `CONFERENCE_GOING` and `CONFERENCE_NOT_GOING`; **`NotifiedSubject.Kind`**
  gained `CONFERENCE` with a `conference(ConferenceId)` factory. Additive: no schema bump, backup
  stays v3. `GoldenEventDeserializationTest` has the case.
- **`FamilyNotificationMessages`** got `conferenceGoing` and `conferenceNotGoing` rather than new arms
  in `messageFor`, whose parameter is flights; its two new arms throw, so the exhaustive switch still
  forces a decision. The calendar link is in the going email only (the start day), since an exit's
  conference has left the calendar.
- **The translator** asks once per conference per batch for the five events, and the completeness
  test lists them under `TELLS_FAMILY`.
- **Preview page, built to Ted's chosen Option A** (mockup https://claude.ai/artifact/HSWE6X49TxLtN26B7hKspZ,
  2026-10-05): two groups, "Flight emails" and "Conference emails", each with its own send panel above its
  own cards, its own button (`/admin/email-preview/send` and `/send-conferences`) and its own remembered
  result (`EmailPreviewMemory` is keyed by `EmailGroup`), so sending conferences leaves the flight result
  alone. The four conference cards are going, declined, cancelled and talk rejected, in the order the
  button sends them. The new path has a row in `AuthorizationMatrixTest`. **Known and accepted:** the three
  exit previews share one subject, so they look alike in an inbox until opened.
- **Both remaining gates run (2026-10-06):** the JS tier is green (78 tests), and `-Ppit-spring` over
  `NotifyFamily`, `ConferenceStanding`, `ConferenceNews` and `EmailPreview*` killed 127 of 128
  mutants. The survivor is `EmailPreviewController`'s `baseUrl == null ? "" : ...` null guard: the
  `@Value` default is `""`, so Spring never injects null and the branch is unreachable from a
  slice. Left as is. Default PIT over the slice-2 classes had killed every mutant, and the full
  `./mvnw test` was green.

---

## 8. Tests required

- `EventStoreTest` (extended) — `append` delivers the batch to a registered `EventReactor`;
  **replaying history into projectors delivers nothing to a reactor** (the replay guard, now mostly
  held by the type system but worth pinning anyway); a reactor that throws does not break the
  append or stop the other reactors; a rejected task is counted and dropped rather than thrown;
  **two reactors each receive the full batch** (the `List`-not-`Stream` case from §4.1 — with a
  `Stream` the second gets an `IllegalStateException`, so this is the test that would have caught
  it); **a task still queued when the executor is shut down does not run** (the `shutdownNow`
  decision, which is otherwise invisible until production).
- `FamilyNotificationActuatorTest` — with `Runnable::run` as the executor, a trigger event reaches
  `NotifyFamily` and a non-trigger event does not. No queue or thread to test: they moved.
  `NotifyFamily` is a test double here, which is what makes `Runnable::run` legitimate — see §4.1(3)
  for the case where it is not.
- `CommandExecutorTest` (extended) — `executeExternalAction` writes the command PENDING **before**
  running the action (assert ordering, not just the end state — it is the whole reason the method
  exists); a throwing action leaves a `FAILED_SEND` row and appends no events; a successful one
  appends and flips SUCCEEDED; read-only mode refuses before any row is written.
- `NotifyFamilyTest` — an unconfigured or disabled notifier writes **no command row at all**; the
  fact-comparison fold writes no command row when the fact is unchanged; a non-2xx leaves a failed
  command and no event; the `FamilyNotified` event is appended only after a successful send; a
  `ReadOnlyModeException` is caught, counted and not rethrown into the worker.
- **`NotifyFamilyTest`, the fact-comparison cases — one per row of §4.4's table**, because the table
  is the specification and every row is a bug that shipped in an earlier draft or nearly did:
  confirm ⇒ send; re-confirm with a corrected `basis` ⇒ silent; **confirm then decline ⇒ send** (the
  case the entity-only key made unreachable); accept, reject, ticket-confirm on an
  `ACCEPTANCE_REQUIRED` conference ⇒ three sends (**not** confirm-decline-confirm, which the write
  path refuses — §4.4); **decline a conference with no prior `FamilyNotified` ⇒ silent** (the
  positive-first rule, which is a different rule from the comparison and needs its own test);
  `TalkAccepted` with no confirmation anywhere ⇒ send `CONFERENCE_GOING` (the auto-commit path,
  absent from the design until 2026-09-10); `TalkRejected` on an `ACCEPTANCE_REQUIRED` conference
  already notified ⇒ send `CONFERENCE_NOT_GOING`; the same on a `CALL_FOR_PAPERS` conference ⇒
  silent, because the commitment does not move; **`TalkWithdrawn` after a speaking "going" mail ⇒
  silent, and `TalkAccepted` after a ticket-bought "going" mail ⇒ silent** (Q1 — both pinned so a
  change is a decision).
- `FamilyNotifyProbeControllerTest` (`@WebMvcTest`) — §4.6: the client is called with the configured
  recipient; the flash names that recipient; a throwing `send` renders the error on `/admin` rather
  than a 500; the kill switch being `false` does **not** stop the probe. Plus the
  `AuthorizationMatrixTest` row.
- `BrevoEmailClientTest` — `MockRestServiceServer`; assert the `api-key` header and the exact JSON
  body; blank key ⇒ no request at all.
- `FamilyNotificationMessagesTest` — the exact body for each arm, asserted as whole lines rather
  than bare words (the precise-assertions rule); the speaking line is produced on **both** entry
  paths (a confirmation carrying a basis, and an auto-commit carrying none — §5); every
  `AttendanceBasis` value maps to its own sentence; a decline, an organizer cancellation and a
  rejection produce **different** text, and the rejection's says *"His talk was rejected, so he is
  not going."* (Q4); the flight subject is the route (`SFO → LHR`), asserted as the whole subject
  line; the flight body labels both zones. **Also `doesNotContain` for what is deliberately left
  out** — a decline says what happened and not why, and no message contains a `reason` field's text
  (Q2, settled) — because absence is the half that stops being pinned when the message is reworded.
- `FamilyNotificationTriggerCompletenessTest` — every `EventTypes`-registered class has an explicit
  notify / do-not-notify decision.
- `GoldenEventDeserializationTest` case; `EventTypesTest` completeness.
- Existing rule tests that must stay green: `DomainIsPureTest`, `NoAmbientClockReadsTest`,
  `ApplicationServicesUseCommandExecutorTest`, `NoFullyQualifiedClassReferencesTest`.
- Mutation-verify each new test (standing practice). The replay guard's mutation is no longer
  "re-wire it through `ProjectorBootstrapper`" — that will not compile, which is the improvement.
  Mutate instead by making `EventStore` deliver `findAll()` to reactors at construction; the
  `EventStoreTest` case above must go red.

---

## 9. Questions resolved, and what remains open

**All five closed 2026-09-09 (Ted), plus one they created.**

1. **Conference exits notify, and ship in slice 2 — not a later slice.**
   `ConferenceAttendanceDeclined` and `ConferenceCancelled` go out with the confirmation, so no
   released version can tell family he is going and never that he is not. → §5, §7.
   *The 2026-09-10 review found this decision was not implementable as designed — twice. The
   entity-only idempotency key made the exit unreachable (§4.4), and `TalkRejected` drops a
   conference with no exit event at all (§4.5). Both are now fixed; the decision itself stands and
   is what caught them.*
2. **`textContent` only**, no HTML part. → §4.2.
3. **`notifications@jittertravel.com`, with `replyTo` Ted.** The `From` reads as the app; the reply
   reaches him. `no-reply@` rejected — the audience is family, not customers. → §4.2, §10.
4. **`AttendanceBasis` is included.** CLAUDE.md's rule about it is written against anonymous
   viewers; family already know his working life. → §5.
5. **`summary` is dropped** from `FamilyNotified`; the remaining fields are pure (two on
   2026-09-09; three since `fact` was added the next day). The subject as sent is recoverable by
   folding the log to that event's own sequence. → §4.4.
6. **New, created by (4): the content bound is now "anything an OWNER surface shows."** `/itinerary`
   no longer bounds it. The deny-list risk that creates, and the two things holding it honest, are
   in §5 — the important one being **do not refactor the messages to render from a shared view
   record**.

### Opened by the 2026-09-10 review — all answered by Ted the same day

Kept with their options so the reasoning survives; the answer and where it landed are in bold at the
end of each. **Nothing here blocks a slice any more.**

**Q1 — does family hear when Ted stops speaking but still attends?** `TalkWithdrawn` leaves the
commitment where it was, so under the fact-comparison rule it sends nothing. But the "going" email
family received said *"His talk was accepted."*, and after a withdrawal that sentence is false while
the trip is still on. The second review added the mirror: `TalkAccepted` after a ticket-bought
"going" mail is silent too, though it is news. Three ways out: (a) leave it — the trip is the news,
the talk is detail, and family will hear about it in conversation; (b) split `CONFERENCE_GOING` into
speaking and not-speaking facts, making `TalkWithdrawn` and `TalkAccepted` triggers and the speaking
status part of what is compared; (c) drop the speaking line from the email entirely, so nothing can
go stale. **Answered: (a), silent.** → §4.5, and both cases pinned as silent in `NotifyFamilyTest`.

**Q2 — does the `reason` on a decline or an organizer cancellation reach family?** Both
`ConferenceAttendanceDeclined` and `ConferenceCancelled` carry free text (may be blank). §5's bound
permits it, and *"the organizers cancelled — venue flooded"* is exactly the sentence a person would
send. Against: it is free text Ted wrote for himself in an admin form, so it is the one field in
these emails not written with an audience in mind. **Answered: not included.** → §5.

**Q3 — should `/admin/pending-commands` list failed commands, or only pending ones?** §4.3a. The
narrow fix is to widen `findPendingCommands` to `status = 'PENDING' OR status LIKE 'FAILED%'` and
rename the page's heading accordingly. The consequence is not local: `countPendingCommands` feeds
the `pendingCount` badge on the admin home and `PendingCommandStartupCheck`'s boot warning, so
widening it makes **every** past `FAILED_DOMAIN` row — a bad form submission from a year ago —
resurface as something demanding attention. Options: (a) widen both, and relax the abandon action's
`status = 'PENDING'` guard so the list can be emptied; (b) widen only the *list*, leave the count
and the boot warning on PENDING; (c) leave it alone and give `FamilyNotified` failures their own
line on the admin home instead. **Answered: (b).** → §4.3a, slice 1a.

**Q4 — what does the email say when a rejection drops a conference?** `TalkRejected` on an
`ACCEPTANCE_REQUIRED` conference removes it from every calendar. Family were told he is going, so
they must be told he is not — but the natural sentence, *"his talk was rejected"*, is a submission
outcome, which CLAUDE.md guards more carefully than anything else about a conference. §5's bound
(anything an OWNER surface shows) permits it and the audience is four people who know his working
life, so this is not a redaction violation — it is a question about what Ted wants said. Options:
(a) say it plainly; (b) use the neutral *"Ted is no longer going to X"* used for the other two exits,
which says the true and useful thing without the outcome; (c) do not send at all for this path.
**Answered: (a), say it plainly** — the reviewer's read was (b), and Ted overruled it: within the
bound, and less than family would be told in conversation is the wrong amount. → §5.

**Q5 — store `NotifiedFact` on the event, or recompute it by folding to that event's sequence?**
§4.4 folds in the stored field. The alternative is purer and is the same argument that dropped
`summary` on 2026-09-09: fold the log to the sequence of the last `FamilyNotified` and recompute
what was true then, storing nothing derived. It costs a sequence-aware fold that nothing in the
codebase does today, and it makes the "what did we tell family" answer change if the folding rules
ever change. **Answered: stored.** → §4.4.

### Opened by the second 2026-09-10 pass — answered in the same sitting

**Q6 — one email per leg?** A multi-leg trip is one `FlightBooked` per leg, so two or three mails
minutes apart, the first of them titled for the layover city. Options: one per leg with the route
in the subject; one per leg as drafted; a digest window. **Answered: one per leg, route in the
subject.** → §5.

**Q7 — a probe, or verify with real bookings?** The rollout needed three genuine bookings. Options:
an OWNER-only admin probe through the real client writing nothing; a probe through the full command
path leaving a `FamilyNotified` in the log; no probe. **Answered: the probe, writing nothing.**
→ §4.6, §3.

**Q8 — CLAUDE.md's restore section says pass two applies events "via `CommandExecutor`".** The code
and §3(2) say pass two goes straight to `persister.restoreCommandsAndEvents`. That sentence is the
one that makes restore safe from the reactor, so a stale version of it is the kind of thing a future
reader would act on. **Answered: fix CLAUDE.md now**, in the same commit as this revision.

### Closed 2026-09-15 (Ted) — nothing is open

- **`FlightChanged` notifies nobody, and that is now a decision rather than a deferral.** This bullet
  read *"left for a later slice with its eyes open… a flight moved by six hours is exactly the kind of
  thing family would want, and today they get silence"* until 2026-09-15, when the scope rule in §1
  retired it: **a changed flight is neither a new trip nor a cancelled one**, so it is outside what
  family are being told. There is no later slice and no design work owed.

  The mechanics that made it look like unfinished business are still true and are worth keeping, in
  case the scope rule is ever revisited: `FlightCancelled` exists since 2026-09-29 (Cancel Flight),
  but is outside the trigger set,
  `FlightChanged` is a full snapshot, and §4.4's fact-comparison does not help — a changed flight is
  the same fact (`FLIGHT_BOOKED`) with different content, so it would need either a content
  comparison or a second fact. That is what it *would* cost, not what it owes.

  Note the asymmetry this leaves, recorded so it is not reported as a bug: a booked flight that is
  later moved leaves family holding the original times. It is the same accepted trade as Q1's stale
  *"his talk was accepted"* clause, and for the same reason — **the trip is the news, the detail is
  not** — and `/itinerary` is where family read the current truth.
- ~~**`/admin/eventlog` shows a `FamilyNotified` as a typed id with no prose**~~ — largely closed by
  `NotifiedFact` (§4.4): the row now reads as a subject plus what was said about it. The exact
  sentence is still not recoverable without folding to that sequence, which remains unbuilt and
  unneeded.

---

## 10. Pre-Push tasks (belong in `Pre-Push-Tasks.md` with the commit)

> **The two account/DNS prerequisites are done (Ted, 2026-09-18)** — they were the stated blocker on
> slices 1, 1a and 2, and they are not one any more. The boxes stay ticked rather than deleted,
> because a box that has been met is the record that it was; the remaining unticked ones are all
> per-service variables, which is the half no build can see (CLAUDE.md, "A change needing manual
> setup outside the repo"). **Slice 0 needs none of them** — it registers no reactor and reads no
> variable.

- [x] Brevo account created; `notifications@jittertravel.com` added as a sending identity.
      **Done 2026-09-18.**
- [x] **SPF and DKIM DNS records** published for `jittertravel.com` and verified in Brevo.
      *Skipped ⇒ mail is accepted by the API and lands in spam, which looks exactly like the feature
      not working.* **Done 2026-09-18.**
- [ ] `JITTERTRAVEL_BREVO_API_KEY` (renamed from `BREVO_API_KEY`) set on the **app** Railway service (secret; variables are scoped per service).
- [ ] `FAMILY_NOTIFY_EMAIL` set on the app service — **Ted's own address for the first rollout**.
      Run the probe (§4.6) from `/admin`, read the mail, check it is not in spam. *Skipped ⇒ the
      first email family ever get is also the first anyone has seen, and a typo sends travel detail
      to a stranger.* **After the rollout.**
- [ ] `FAMILY_NOTIFY_EMAIL` repointed at the family address or group alias; probe again, and confirm
      with them that the test mail arrived. **After the step above.**
- [ ] `TED_REPLY_EMAIL` set on the app service — where a family reply lands (§9.3). *Skipped ⇒
      replies go to the unattended `notifications@` mailbox and are never seen.* **Before the family
      probe**, so the reply to the test mail is itself the check.
- [ ] `FAMILY_NOTIFY_ENABLED` left `false` for the first rollout; flipped to `true` only after both
      probes above have been received. No real booking is needed to verify anything before the flip.
      *Skipped ⇒ the first booking after the rollout emails family from an unverified sender.*
      **After the rollout.** (Named `FAMILY_NOTIFY_ENABLED`, not
      `JITTERTRAVEL_FAMILY_NOTIFY_ENABLED` — see §4.5 for why the longer name does not bind.)

### And in `DEPLOYMENT.md`, in the same commit

**Not optional and not a duplicate of the list above.** CLAUDE.md: *"a new variable goes in both,
and they say different things"* — a `Pre-Push-Tasks.md` box stops being true the moment it is
ticked, while `DEPLOYMENT.md`'s table is the standing description of a configured instance. Skipping
the second is exactly how `REMEMBER_ME_KEY`, `CALENDAR_FEED_TOKEN` and `JITTERTRAVEL_BASE_URL` were
all missing from that table on 2026-09-09.

- [ ] Four rows in the variables table (currently at `DEPLOYMENT.md:168`), each saying what happens
      when it is **absent**: `JITTERTRAVEL_BREVO_API_KEY` (optional, secret — unset ⇒ no mail, warning logged);
      `FAMILY_NOTIFY_EMAIL` (optional — unset ⇒ no mail); `TED_REPLY_EMAIL` (optional — unset ⇒
      replies reach nobody); `FAMILY_NOTIFY_ENABLED` (optional, default `false` — unset ⇒ feature
      off).
- [ ] `JITTERTRAVEL_BREVO_API_KEY` added to the **secrets** note below that table (`DEPLOYMENT.md:177`), beside
      `AERODATABOX_API_KEY`.
- [ ] Note that all four have **empty defaults**, so the app boots happily with the feature silently
      off — the `CALENDAR_FEED_TOKEN` failure shape, not the `TED_PASSWORD` one. That is the right
      choice here (a notifier that cannot send is not a reason to refuse a deploy), but it is the
      shape that hides a misconfiguration, which is why §3's verify-then-flip step exists.
