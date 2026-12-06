# Booking Email Reconciliation — every hotel email is accounted for

**Status: `partial` — requirement and first decisions 2026-11-23 (Ted); slice 0 (probe) live
2026-11-28; slice 1 built 2026-12-01, with IHG and Marriott confirmation handlers and the prompt
wording approved (O10). Slice 2 under way; slice 3, the morning reminder, built 2026-12-03.**

## The requirement

A second double-booked hotel, cancelled for a full refund only by luck. What happened:

1. Hotel **X** in city **A** was booked and **never entered** in JitterTravel.
2. Ted cancelled what he believed was X. It was actually a **similarly named hotel Y in city B**.
3. Believing A's nights were free (and with `/schedule-problems` showing a MissingHotel for them,
   because X was never recorded), he booked A again.

The real names make the confusion obvious: X was a **Holiday Inn – the niu** in **Mannheim**, two
days out, while Ted's stay there is the **NH Mannheim** (in the itinerary). Y, the one cancelled
(intentionally), was a **Holiday Inn – the niu** in **Potsdam**. Same brand, same booker. He caught X
only because the hotel sent a pre-arrival "Details about your upcoming stay" email, which not every
hotel or booker sends.

Nothing the app has today could have caught it. `DuplicateHotel` needs both stays recorded. A
warning on the book-hotel form needs the first stay recorded. "Search your email before booking"
is a habit, and it has failed twice. **The app's picture of what is booked depends on Ted typing
in every booking, and the gap is exactly the booking he forgot.**

The source of truth is the provider's email, so the app compares itself against that.

## Decisions (Ted, 2026-11-23)

### D1 — Reconcile, don't parse

The app never reads a booking out of an email. It recognizes that an email *is* a booking or
cancellation (sender and subject), and lists it until Ted accounts for it. Parsing hotel email means
one parser per provider (Booking.com, Expedia, every chain, every agency); the flight paste handles
United alone (`UnitedItineraryParser`), and there is no LLM in app code.

**One narrow exception: the hotel's address** (D6, 2026-11-24). Nothing else is read from the body.

### D2 — Emails arrive by forwarding, never by inbox access

A Gmail filter auto-forwards confirmation-looking mail to an address only JitterTravel receives.
The app holds **no credential to Ted's mailbox**, so a compromise of the Railway service exposes
booking emails and nothing else. The cost, accepted: a provider the filter does not match is not
seen until it is added to the filter.

### D3 — Hotel bookings **and** cancellations, from the first slice

Confirmations alone would have caught step 1 (X's confirmation sits unlinked). Cancellations are
what catch step 2: linking the cancellation email forces the question "which stay did this cancel?",
and the answer is the hotel in **B**, leaving A's booking visibly live.

### D4 — Each email gets one of three outcomes, chosen by Ted

- **Link** to a recorded stay (a confirmation to a booked stay, a cancellation to the stay it
  cancelled).
- **Record new** — no recorded stay matches, so open the book-hotel form (or, for a cancellation,
  the stay's cancel page) and link the result. This is how the forgotten booking gets entered.
- **Dismiss** — not relevant (a marketing email the filter caught, a booking for someone else).

Three outcomes means three links, no menu (the dropdown rule).

### D5 — The forward lands at Brevo inbound parsing (O1)

A subdomain Ted controls gets its MX record pointed at Brevo, the Gmail filter forwards to an
address on it, and Brevo POSTs each email to a JitterTravel webhook. Chosen over a polled dedicated
mailbox and Cloudflare Email Routing: same vendor already in use, no extra account, no code outside
the repo. **To verify before building:** that Ted's Brevo plan includes inbound parsing, its payload
shape (headers, especially the original `Message-ID`), and how it authenticates its webhook calls.

### D6 — Keep the headers plus the hotel's address; the body is not stored (O2, 2026-11-24)

Kept per email: sender, subject, received time, the original `Message-ID`, the booking/cancellation
kind, and **the hotel's address**. The body itself is read once on arrival and discarded.

**Why the address:** it is the thing that caused this incident. "Holiday Inn – the niu" names two
hotels Ted booked, in Potsdam and in Mannheim; headers alone would list both the same way.

**How it is found: a reader per known sender, and a visible "not found" for everyone else.** A small
address reader exists for each sender Ted actually uses (starting with the ones in O6), each tested
against a real email of that sender's. Any other sender's email is listed as **"Address not found —
open the email"** and never with a guess. A generic "find an address in the text" was rejected
because it is confidently wrong: every Booking.com email ends with Booking.com's own office address
in Amsterdam. This is a deliberate, limited break from D1. A reader that fails on a sender's changed
template falls back to "not found", never to a wrong address.

Open within D6: whether the found text then goes through `AddressParseService` (Nominatim) to get a
city to compare against stays, or is shown as found. Opening the email is still a Gmail link by
`Message-ID`, pending D5's verification.

### D7 — An unhandled email is a schedule problem, and Ted is emailed about it after a delay (O3, 2026-11-24)

Two channels, chosen together:

- **An amber problem on `/schedule-problems`** ("Hotel email not accounted for: Holiday Inn – the
  niu, Mannheim"), so it appears among the other problems and on the problem calendar. It is a new
  `ScheduleProblem` variant, so `ProblemKey` needs a key for it (the switch is exhaustive) and its
  fix links lead to D4's three outcomes.
- **An email to Ted** when an email is still unhandled after a delay, one message listing every
  unhandled email. Its exact wording needs Ted's approval before commit, and it needs a card on
  `/admin/email-preview`. To settle: the delay (24 hours was the example), and whether it repeats.

Rejected for now: a dashboard count and a `/book-hotel` banner.

### D8 — A cancellation email linked to a stay still booked in the app is a problem (O4, 2026-11-24)

An amber row on `/schedule-problems`, "Cancelled by email but still booked here: Holiday Inn – the
niu, Potsdam", with a fix link to that stay's cancel page. Linking **does not** record the
cancellation itself: one tap doing two things means a wrong link (Potsdam for Mannheim, the exact
confusion behind this plan) cancels the wrong stay in the app. Another `ScheduleProblem` variant,
with its own `ProblemKey` key.

### D9 — Existing bookings are backfilled by forwarding them by hand, once (O5, 2026-11-24)

Ted searches Gmail for confirmations of stays still in the future and forwards them to the same
address; they land on the same list and are handled like new ones. No upload page. **Forward the
cancellations too:** an old confirmation forwarded without its cancellation reads as a live booking
the app has not got.

### D10 — Pre-arrival emails are a third kind (2026-11-24)

"Details about your upcoming stay" and the like are listed and linked to a stay just as
confirmations are. **One that matches no booked stay is the most urgent problem the feature can
raise**: a hotel expects Ted within days and the app does not know it. That is how Mannheim was
found, by luck; this makes it a problem plus D7's email. Extends D3, which named bookings and
cancellations. Not every hotel sends one, so it is a last net, never the main one.

### D11 — A recognized sender's email is read in full (2026-11-24)

Ted, after D6: each sender's handler gathers **as much as the email carries** — hotel name and
address, check-in and check-out dates, confirmation number, and whatever else that sender's
template states, from confirmations, cancellations and pre-arrival emails alike. **This replaces
D1's "reconcile, don't parse" for recognized senders** and makes D6's address reader one field of a
fuller handler. Reconciliation stays the point: an email is still listed until it is accounted for
(D4), and an unrecognized one is still listed, with "not recognized" in place of the fields.

### D12 — An unrecognized email becomes a to-do with a ready-to-paste Claude prompt (2026-11-24)

Ted forwards a booking email from a sender no handler knows (or one whose handler no longer reads
it); the app lists it as usual **and** adds an owner-only to-do item holding a prompt Ted copies into
Claude Code to write the handler. The handler then ships as ordinary code with ordinary tests. This
is not an LLM in app code: the app only assembles text, and Ted runs the prompt himself.

### D13 — An unrecognized email's source is kept outside the event log, and deleted later (2026-11-24)

Amends D6 ("the body is discarded") for unrecognized emails only. The full source sits in its own
table, not in `event_log`, until a handler reads it or Ted dismisses the email; then it is deleted.
The event log records that the email arrived and what was done with it, never its text, so no
booking email lives on in the log or a backup. Accepted cost: the table is not in backups, so a
restore loses any pending sources, and Ted re-forwards those few. This is an input staging area, not
a read model, so R12/R13 do not apply to it; it must still be reachable only from OWNER surfaces and
the inbound webhook.

### D14 — The repo is public, so the prompt commits only a redacted sample, and Ted reviews it (2026-11-24)

`jitterted/jittertravel` is a **public** GitHub repo, and a raw hotel email holds Ted's name, the
reservation number, a PIN, a phone number, sometimes card digits, and a manage-booking link that
logs straight in. The D12 prompt therefore instructs Claude to write the handler's test against a
**redacted copy**: every one of those replaced with a fake of the same shape, the layout the
handler reads left intact, and the real email never written into the working tree. Ted checks the
sample in the diff before committing. The app does no redaction of its own. The prompt itself does
carry the real email to Claude, which is Ted's choice each time he pastes it.

### D15 — What a handler reads is suggested and prefilled; nothing is written without Ted's tap (2026-11-24)

The list proposes the stay an email matches (same dates and city, or the same confirmation number)
and Ted taps **Link** to accept it. **Record new** opens `/book-hotel` (or the stay's cancel page)
filled in from the email, and Ted submits it as usual. No auto-linking: a wrong automatic link is the
Potsdam/Mannheim mix-up made by the app, silently. Same arrangement as the flight paste.

What a handler read is recorded in the event log as fields of an event (shape is contract, R7), not
as email text. The confirmation number is a booking reference and so on the redaction list; none of
it reaches `PublicCalendarProjector`. To settle in design: the exact matching rule behind a
suggestion, and what the list shows when two stays match.

### D16 — Dismiss deletes an unrecognized email's source at once, with a plain button (2026-11-24)

**Not destructive, and not an exception to CLAUDE.md's rule** (Ted, 2026-11-24): deleting stored
data is destructive only when it deletes the **source of truth**. The stored text is a copy of an
email that is still in Ted's Gmail (D13), so deleting it needs no red and no typed word. The fact
that the email was received and dismissed stays in the event log either way.

**Dismiss and Match also forget the held delivery** (Ted, 2026-12-02): the in-memory copy behind
Download JSON (`RecentDeliveries`). Once an email is dealt with, nothing needs its template, and
holding Ted's name and reservation links longer buys nothing. Both happen in `HotelEmails`, beside
deleting the stored text, so every path that matches an email (Record as new, and later D8's) does
it too. Read again does not: a recognized email still waits.

### D17 — The senders (O6, Ted 2026-11-24)

Two booking sites, **Booking.com** and **Expedia.com**, and eight chains: **Motel One**, **IHG**,
**Marriott**, **Hilton**, **NH Hotels** (Minor Hotels), **Mövenpick**, **Premier Inn**, **Radisson**.
There are others Ted cannot recall, which are in his email archive and will surface through D9's
backfill.

What the list implies:

- **Up to three templates per sender** (confirmation, cancellation, pre-arrival), and possibly more
  than one language each (a German-language Motel One or NH email is a different template).
- **One stay can have emails from two senders.** A Booking.com booking at an IHG hotel brings
  Booking.com's confirmation *and* the hotel's own pre-arrival email. A stay links to any number of
  emails.
- **Chains send marketing from the same domains as bookings**, so the Gmail filter must match on
  the subject as well as the sender, or every newsletter becomes a D12 to-do. The real sender
  addresses and subject wording come from Ted's archive, not from guesses.

## Slices

**Handlers are not written up front** (agreed, Ted 2026-11-24). Slice 1 builds the pipeline with **no handlers at all**: every
email is unrecognized, so backfilling (D9) turns each sender's first email into a D12 to-do with its
prompt. The ten senders above, and the ones Ted cannot recall, then arrive one handler at a time
through the mechanism the feature exists to provide, each tested against a redacted real email
(D14). Writing them first would mean writing them from guesses about templates.

0. **Probe — built 2026-11-24, live 2026-11-28:** the first real delivery (a hotel confirmation
   forwarded by hand to `hotel@inbound.jittertravel.com`) arrived at 00:50:09 UTC on 2026-11-29;
   the questions below were answered on 2026-11-28 from the delivery at 05:50:38 UTC (a Motel One
   Berlin-Bellevue confirmation, forwarded by hand from Gmail), and the answers are under the list. Before anything is designed around Brevo, a real
   delivery shows what it sends. `POST /inbound/brevo/{token}` (`InboundEmailProbeController`)
   accepts anything with the right token and 404s otherwise; the last ten deliveries are kept **in
   memory only**, never logged, never in the database, forgotten on restart, and shown OWNER-only on
   `/admin/inbound-email-probe` (linked from Settings). Setup steps are in `Pre-Push-Tasks.md`.
   Brevo's docs (read 2026-11-24) describe the payload as `items[]` with `MessageId`, `From`, `To`,
   `Subject`, `SentAtDate`, `RawHtmlBody`, `RawTextBody`, `ExtractedMarkdownMessage`, `Headers`,
   `Attachments`; they state **no signing or authentication** for the call, no retry policy, no plan
   restriction and no size limit. **What to read off the first real delivery:**
   - Whether `MessageId` is the **original** sender's ID or one Gmail minted for the forward (D6's
     "Open in Gmail" link depends on it), and whether `Headers` carries the original anyway.
   - Whether `From` is the hotel or Ted (a Gmail filter forward should keep the original sender; a
     manual forward will not, which matters for D9's backfill).
   - Whether the bodies arrive intact enough to read an address from (D6, D11).
   - The shape of `Spam`/`SpamScore` and `Headers`, where the docs contradict themselves.
   - Whether Brevo retries on a non-2xx, by watching what a wrong token produces in Brevo's own logs.
   **Answers from the first delivery (2026-11-28):**
   - **`MessageId` is the forward's**, minted by Gmail (`…@mail.gmail.com`). The original's ID is
     still there: a hand forward sets `InReplyTo` and `Headers.References` to it (here an Amazon SES
     ID). So D6's link should be built from `References`, not `MessageId`. Whether a *filter*
     forward keeps it the same way is not known yet.
   - **`From` is Ted** on a hand forward. The hotel appears only in the body's "Forwarded message"
     block (`From: Motel One Berlin-Bellevue <…@motel-one.com>`), so D9's backfill must parse the
     sender from there. A filter forward is still untested.
   - **The bodies are intact.** `RawTextBody` holds the dates, check-in/out times, cancellation
     policy and the street address on its own lines. Gmail adds a Google Maps link after each
     address line, so a parser has to skip `<https://…>` lines. `ExtractedMarkdownMessage` is
     backslash-escaped and quoted with `>`, so it is the worse source.
   - **There is no `Spam` object, only `SpamScore`** (a number; 2.45 here). `Headers` is a flat
     map of one string per header: only one `Received` survived, so a header that repeats is
     collapsed to a single value.
   - **Fields the docs do not list:** `Uuid` (an array), `Recipients`, `InReplyTo`,
     `ExtractedMarkdownSignature`, and `EMLDownloadToken` (looks like a token for fetching the
     original `.eml` from Brevo).
   - **Retries on a non-2xx: still unknown.** That needs a wrong-token delivery and a look at
     Brevo's logs.
   **Answers from a Gmail *filter* forward (2026-11-30):** a refundable Motel One stay booked and
   cancelled for the test, filter `from:motel-one.com` forwarding to the address above.
   - **A filter forward keeps the original.** `From` is the hotel (`<hotel>@motel-one.com`, its
     own address for each hotel, sent through Amazon SES), and `MessageId` is the hotel's own SES ID.
     `InReplyTo` is empty and there is no `References`. So D6's link and D9's sender come straight
     from `MessageId` and `From` for a filtered email; only a **hand** forward needs `References`
     and the body's "Forwarded message" block. `Headers` carries `X-Forwarded-For` and
     `X-Forwarded-To` on a filter forward, which tells the two kinds apart.
   - **Subjects.** Confirmation: `Your Booking at <hotel> from <d Mon yyyy> - <d Mon yyyy>`.
     Cancellation: `Your booking has been cancelled`, which names neither the hotel nor the dates.
     The Gmail filter can be narrowed to `subject:("Your Booking at" OR "Your booking has been
     cancelled")` (O7, for Motel One).
   - **The booking number ties the two together.** The confirmation's body says `Confirmation
     Number: MO-…#1` and the cancellation's body says `the booking number MO-…#1 at <hotel> from
     <dates> has been cancelled`. Matching a cancellation to its booking (D10) can key on that, and
     on the hotel and dates in the same sentence as a fallback.
   - **The text body is Motel One's own HTML-to-text, not Gmail's.** Links come inline as
     `Label ( https://… )`, not Gmail's `<https://…>` lines. The confirmation runs several fields
     onto one line (`Confirmation Number: … Hotel: … Booker Name: …`; `Arrival Date: 27 Feb 2027
     Departure Date: …`), so a parser reads labels, not lines. Times are written as `From 15:00 day
     of arrival` / `Until 12:00 day of departure`, and the free cancellation as `until 6pm (LT) on
     day of arrival`. The address is three lines (name, street, postcode and city), with the phone
     number on the city's line.
   - No attachments on either. `SpamScore` 1.68 and 1.15.
   Each delivery on the probe page has a **Download JSON** link (2026-11-28), which saves the body
   exactly as sent as `brevo-delivery-<arrival>.json`, so a delivery is handed over as a file rather
   than copied off the page.
   The probe was removed with slice 1 (2026-12-01); `InboundEmailController` took over its URL
   and token, so nothing changed in Brevo. **Its Download JSON was folded into `/hotel-emails`**
   (Ted, 2026-12-01): each row offers the delivery as Brevo sent it while it is still held in
   memory (`RecentDeliveries`, the newest ten, never logged or stored, lost on restart), named
   `brevo-delivery-<arrival UTC>-<subject>.json` so a saved file needs no renaming. The link sits
   on the row's "received" line, not among Link / Record new / Dismiss, which would then be four.
1. Inbound webhook (D5), the source table (D13), the list with Link / Record new / Dismiss (D4,
   D16), and the D12 to-do with its prompt. The prompt's wording is approved by Ted first.
   **Amended 2026-12-01 (Ted):** slice 1 ships **with two handlers, IHG and Marriott booking
   confirmations**, written against redacted copies (D14) of real emails Ted forwarded by hand
   (both booked on ihg.com / marriott.com directly, so no booking-site template). The no-handlers
   rule existed to avoid writing from guessed templates; with real emails in hand, two working
   handlers shape the handler interface instead of the D12 prompt guessing it. Every other sender
   still arrives unrecognized and gets the to-do. **Record new is prefilled from what a handler
   read; there is no suggestion yet** — Link is Ted's own pick of a stay, so O8's matching rule is
   not needed for this slice and stays open for slice 4.
   **UI approved 2026-12-01** (`docs/mockups/BookingEmailList.html`, all recommended options): its
   own OWNER-only page `/hotel-emails` with a nav card showing the waiting count (D1); Link /
   Record new / Dismiss as three links, Dismiss opening a one-button page (D2); Link lists upcoming
   stays by check-in date with no grouping by the email's nights (D3); an unrecognized row's prompt
   is reached from its sub-line, on its own page with a Copy button (D4). **Record new puts the
   email's address, as one string, into the existing address-paste box** (`fragments/address-paste`)
   and Ted presses Parse (Ted, 2026-12-01). That answers O11 for this slice without a Nominatim
   call in any handler, and handles Marriott, whose address has no separator between street and
   city (`400 West Example Boulevard Westbrook, California 92001 USA`, a stand-in of the real
   shape) in either body.
   **Built 2026-12-01.** Events, each with a golden sample: `BookingEmailReceived` (original
   sender, subject and `Message-ID`, `receivedAt`), `HotelConfirmationRead` (what a handler read,
   wall-clock dates and times as the email wrote them, address as one string; a separate event so
   a handler written later can read an email that arrived unrecognized), `BookingEmailLinked`
   (`linkedAt`) and `BookingEmailDismissed` (`dismissedAt`). A second delivery of the same original
   `Message-ID` records nothing and is not a refusal. The staging table is `booking_email_source`
   (text and HTML bodies), emptied by the Danger Zone truncate with the event log; linking or
   dismissing deletes the row. Saving a stay from Record new links the email to it. Hand forwards
   read the sender from Gmail's "Forwarded message" block and the original id from `In-Reply-To`
   (else the last `References` id). Two departures from the mockup: the list does not say
   "forwarded by hand" (nothing records it), and the `/book-hotel` banner names the email by
   sender and hotel rather than by arrival time. Redacted samples are in
   `src/test/resources/booking-emails/`.
   **Added 2026-12-01 (Ted, mockup `docs/mockups/HotelBookingDetails.html`):** a read-only
   `/booked-hotels/{id}/details` page, reached from the hotel's name on `/booked-hotels` (the
   location now opens Google Maps instead). It shows what the linked emails read: the **total**
   (a new optional `HotelConfirmationRead.total`, additive at version 1, read by both handlers; also
   shown under the Cancel-by deadline on the list), **booked via** (the email's sender), and the
   confirmation number with a **Copy** button and an **Open in Gmail** link (`?authuser=` from
   `JITTERTRAVEL_GMAIL_ACCOUNT`, searching the original `Message-ID`). The emails' own "Manage"
   links were not stored: each carries a per-reservation token that would sit in the event log and
   every backup. No Gmail link opened the email on the iPad, so the iPad path is Copy, then the
   Gmail app's search; the link serves the Mac, where booking management mostly happens.
2. The two problems: an unhandled email (D7) and a cancellation for a stay still booked (D8).
   **Decided 2026-12-02 (Ted), before building:**
   - **"Link" is renamed "Match with stay"** everywhere ("link" was ambiguous): the button on
     `/hotel-emails`, the page title "Match with which stay?", its per-stay **Match** button, and
     "matched" in place of "linked" in the words. Code and events keep their names for now
     (`BookingEmailLinked` is stored, so renaming it is a migration and not worth one).
     **Built 2026-12-02.**
   - **D8 needs a cancellation handler first, built from a real email.** No handler reads a
     cancellation today, so one would arrive Not recognized. Ted is cancelling a Marriott stay;
     its cancellation email is the sample. A cancellation is its own event beside
     `HotelConfirmationRead` (name to settle when the email is seen), carrying the confirmation
     number.
     **Built 2026-12-02** as `MarriottCancellationHandler` and `HotelCancellationRead` (Ted chose
     the name and fields): email id, sender, hotel name, confirmation number, cancellation number,
     check-in and check-out dates. No address (matched by number, not place) and no timestamp
     (arrival is on `BookingEmailReceived`). Sample:
     `src/test/resources/booking-emails/marriott-cancellation-filter-forwarded.txt`. Two things the
     real email showed: **the subject's `#number` is the cancellation number**, so the match key is
     read from the body's `Confirmation Number:`; and it does equal the number the confirmation's
     subject carried. On `/hotel-emails` a cancellation row is chipped **Cancellation** and, until
     D8 is built, offers **Dismiss** alone (the other two slots held so Dismiss does not move): it
     cannot be matched by a pick or recorded as new, and the Match page and `/book-hotel?email=`
     refuse one.
   - **Read again.** A Not recognized email's stored text (D13) is re-read by today's handlers
     when Ted clicks **Read again** on its row (on the sub-line beside "Get the prompt", so the row
     keeps three actions). Recognized, it gains its reading; still not, nothing is recorded. Not
     automatic at boot: that would write to the log during startup for little gain.
     **Built 2026-12-02**, a small solid button posting to `/hotel-emails/{id}/read-again`
     (`ReadBookingEmailAgainCommand`). It records the same `HotelConfirmationRead` or
     `HotelCancellationRead` that arrival would have, deletes the stored text once recognized, and
     refuses an email already read, matched or dismissed. The email is rebuilt from the stored
     text plus the sender, subject and `Message-ID` on `BookingEmailReceived`, so a hand forward is
     found inside its forwarded block as on arrival. To make the list hold a form, `/hotel-emails`
     became a Thymeleaf page first (each row's actions decided in `HotelEmailRow`, plain-tested).
   - **D8's shape: the problem, with a one-click fix that cancels and matches together.** A
     cancellation is matched with its stay **by confirmation number**, never by Ted's pick, which
     removes the Potsdam/Mannheim risk. While that stay is still booked, `/schedule-problems` shows
     "Cancelled by email but still booked here" and the email's row on `/hotel-emails` offers the
     same **Cancel this matched stay** link (named 2026-12-02, Ted: the stay was matched by its
     number, unlike state 3's suggested stay, whose link is "Match and Cancel this stay"). It opens the stay's Cancel page with the reason filled in
     ("Cancelled by email from Marriott"); the red Cancel button there cancels the stay and matches
     the email with it in one submit. Never cancelled automatically: Cancel Hotel has no in-app
     undo, and D15 keeps every write behind Ted's click.
     **When that stay is already cancelled here** (Ted, 2026-12-02): the row offers **Match with
     cancelled stay** in the first slot, blue, matching at once with no page in between. The stay
     was found by its number, so there is no wrong stay to pick, and matching changes nothing in the
     schedule. Its details page then shows the cancellation number. Rejected: matching
     automatically on arrival (breaks D15, and needs a reactor writing to the log), and Dismiss
     only (the number never reaches the stay). Mockup: `docs/mockups/BookingEmailCancellations.html`.
     **When no stay carries the number** (Ted, 2026-12-02), which at first is the common case:
     every stay recorded by hand whose confirmation email was never matched with it. The row
     **suggests the stay with exactly the same nights** that has no confirmation number (D15's
     suggestion by dates), and Ted confirms. Booked, it offers **Match and Cancel this stay**,
     to the same Cancel page as above, which shows the email's hotel name beside the stay's so
     the guess is checked before the red button. Already cancelled, it offers **Match with
     cancelled stay**. A stay carrying a different number is never suggested. Two stays with the
     same nights: the row says so and the link opens the Match page with only those two. None:
     Dismiss only, the row saying no stay has these nights or this number. Rejected: asking Ted
     to forward and match the confirmation first (most work at the worst moment), and Dismiss
     only (a forgotten cancellation gets nothing pointing at it).
     **Watch the slot widths when building:** the first slot's labels are longer than "Match with
     stay", so Dismiss must be held in place by fixed slot widths, checked in a screenshot at
     820px.
     **The row's actions and the Cancel page built 2026-12-02** (the `/schedule-problems` half is
     not). One rule decides which stay a cancellation names, `CancellationMatch` (domain): the stay
     carrying its confirmation number, which a stay gets when a confirmation email carrying it is
     matched with it; else every stay with exactly its nights and no number; else none. It is
     folded once, in `CancellationStays`, for both the list (`HotelEmailsProjector.cancellationOffer`)
     and the decision (`HotelEmails.matchCancellation`, R1), so the list cannot offer a match the
     decision refuses. The match is `MatchCancellationEmailCommand`, recording the same
     `BookingEmailLinked` a confirmation's match does; unlike that one it accepts a cancelled stay
     and refuses any stay the rule does not name (`NotThisCancellationsStay`). The Cancel page,
     reached with `?email=`, is mockup `docs/mockups/CancelHotelFromEmail.html` option A (Ted,
     2026-12-02): the email's card above the stay. Its one submit **cancels first, then matches**,
     so a refused match leaves the stay cancelled and the email waiting, where its row then offers
     Match with cancelled stay. The first action slot is a fixed 11.5rem, checked at 820px.
     **Built differently from the decision, for Ted to confirm:** two stays with the same nights
     open a page of their own, "Which stay does this cancel?" (`/hotel-emails/{id}/choose`), not
     the Match page limited to them. The Match page matches a booked stay and nothing else, while
     here each stay needs its own action: a booked one is cancelled on its Cancel page (red), a
     cancelled one matched in one click. The page is laid out like the Match page. On the row
     (Ted, 2026-12-02, from the screenshot): "2 stays here have these nights" sits as text above
     the link, in the first action slot, and the link reads **Choose the matching stay**.
     **Ted kept the page (2026-12-02)**, with its words changed: "These stays match the nights in
     the cancellation email, but don't match any of their confirmation numbers", a cancelled stay
     reads "already marked as cancelled" ("here" confused), and its button **Match with this
     cancelled stay**.
     **The `/schedule-problems` problem is raised only for a stay found by its confirmation
     number** (Ted, 2026-12-02): a stay suggested by its nights is a guess, and a guess is not a
     problem.
     **Layout of every hotel-email card, same day (Ted, from the screenshots):** each confirmation
     and cancellation number on a line of its own, smaller and indented, since the page holds few
     emails and clarity is worth the height; a row's actions stacked one per line rather than side
     by side, where they spaced unevenly; and the Confirmation and Cancellation pills must look
     different: **green Confirmation, rose Cancellation** (option A of three, shown side by side).
     The rows lost "here" the same way the choose page did: "Still booked:", "Already marked as
     cancelled:", "2 stays have these nights", "No stay has these nights or this confirmation
     number", and the one-click button reads **Match with this cancelled stay** everywhere.
     **The `/schedule-problems` half built 2026-12-02** (mockup
     `docs/mockups/CancelledByEmailProblem.html`, Ted: option B and the band). A new
     `ScheduleProblem.CancelledByEmail`, folded in `ScheduleGapProjector` through its own
     `CancellationStays`, the same rule as the row. It is raised for a stay a cancellation names by
     number while the stay is still booked, unless the email was dismissed (that decides it is about no
     stay). On the list it is an amber card above the columns, under **Cancelled by Email**: "Fairfield
     Westbrook — cancelled by email, still booked", its nights, "Marriott cancellation email received
     Dec 1 · Confirmation …", and one fix, **Cancel this matched stay**, to the Cancel page with
     `?email=`, which is the row's own link. On the calendar it is a band over the stay's nights in
     the hotel lane, "Cancelled by email — …", "Still booked · Marriott email Dec 1". Reached from the
     problem, the Cancel page's Back link and its success go back to Schedule Problems; a refused
     match still lands on Hotel Emails, the only page that can say so. The received day is shown in
     the stay's check-in zone, since a problem has no viewer; near midnight it can differ by a day
     from the Hotel Emails row, which uses the viewer's. Two more changes came with it: the list's
     List/Calendar toggle got room below it (Ted: the first heading read as its caption), and a
     one-fix calendar band now wraps its chip below the words, as a band of two or three chips
     already did. A long chip had squeezed the title to a letter per line.
   - **The D7 problem, decided 2026-12-02 (Ted)**, mockup `docs/mockups/UnhandledEmailProblem.html`:
     a waiting email is a problem **right away**, not after a delay (the delay belongs to the
     reminder email, O9); one the app could read is **also drawn as a band** on the problem calendar
     over the nights it names, in the hotel lane, as D8's is (a Not recognized email has no dates
     and is in the list only); and it is **dropped once its checkout has passed**, as every problem
     is, while staying on Hotel Emails (a Not recognized email has no checkout, so it stays a
     problem until dealt with). **D8 wins**: a waiting cancellation that raises the D8 problem raises
     no D7 problem too, so an email shows once. **Its fixes are the row's own actions**, one each,
     in the row's words (Match with stay, Record as new, Dismiss; for a cancellation, its first
     slot), each page showing the problem banner and returning to Schedule Problems once done; the
     one-click "Match with this cancelled stay" has no page, so its fix opens Hotel Emails at that
     row. **No "here"** in the words: "stay already marked as cancelled", never "already cancelled
     here". **The card's title, in Ted's words**: under the heading **Hotel Emails Waiting to be
     Handled**, "Fairfield Westbrook — confirmation from Marriott", "Motel One Altstadt —
     cancellation from Motel One", and for an email no handler read, "“Your reservation has been
     cancelled” — not recognized from IHG". The nights, the received day and, for a cancellation,
     the state of the stay it names go on the line beneath.
     **Built 2026-12-02.** The received day is told in the configured home zone
     (`jittertravel.today.fallback-zone`), as a problem has no viewer. One addition the mockup did
     not show: when an email with no dates is waiting, the problem calendar says so above the grid
     ("1 hotel email waiting to be handled has no dates, so it is only on the List view", linking
     there), so the calendar never reads "No problems found" while the list holds one. Hotel
     Emails rows now carry an `id`, which is what the one-click fix opens at.
3. The reminder email to Ted (D7), its wording approved first. When and how often settled as O9.
   **Built 2026-12-03.**
   - **The wording, approved 2026-12-03 (Ted).** Sent to `TED_REPLY_EMAIL`. Shown with two emails
     waiting (stand-in names):

     ```
     Subject: (JitterTravel) 2 hotel emails waiting to be handled

     2 hotel emails that arrived yesterday or earlier are still waiting to be handled at: https://<base-url>/hotel-emails


     Nov 30: “Your reservation has been cancelled” — not recognized from IHG

     Dec 1: Fairfield Westbrook — cancellation from Marriott (for Wed, Dec 9 – Fri, Dec 11)


     (Note: this reminder gets sent every morning at 8:30 as long as there is a hotel email received before today that needs to be handled.)
     ```

     - **One email:** the subject reads "1 hotel email waiting to be handled", and the first line
       "1 hotel email that arrived yesterday or earlier is still waiting to be handled at: …".
     - **Each email is one line, a blank line between them, oldest first:** the received day in
       the home zone, a colon, then its title in the Schedule Problems card's own words (curly
       quotes included), then its nights in brackets — "(for Wed, Dec 9 – Fri, Dec 11)" — when it
       has dates. An email with none, a Not recognized one, has no brackets.
     - **A cancellation's stay state is left out** (Ted): the nights only. Hotel Emails, one click
       away, shows it.
     - **No greeting, no separate link line, no sign-off** (Ted: "the rest is fluff for me").
     - **Without `JITTERTRAVEL_BASE_URL`** (a local run or a test; production always has it) the
       first line ends "…still waiting to be handled at Hotel Emails in JitterTravel." instead of
       the link, the same `th:if` arrangement the family templates use. Not a startup failure.
     - Not sent on a morning when nothing qualifies (O9).
     - Brevo now carries hotel names in an outbound email for the first time: not a concern for
       an email to Ted (Ted, 2026-12-03).
   - **Built 2026-12-03**, as O9 describes, in these pieces:
     - `UnhandledBookingEmailReminderDecider` (application, pure) decides on each tick: due at or after 8:30
       in the home zone, today's `UnhandledBookingEmailReminderSent` not in the history, and at least one
       email from before today waiting. `RemindOfHotelEmails` is its shell (2026-12-04): it reads
       the history and `HotelEmailsProjector` (a synchronous read model), sends, and maps a
       failure with `Outcome.after`. The command id is
       `UUID.nameUUIDFromBytes("hotel-email-reminder:<day>[:<attempt>]")`.
     - `UnhandledBookingEmailReminderActuator` (infrastructure) keeps the day's retry state in memory and the
       last outcome for Settings, and counts `hotel.email.reminder.sent/.retried/.parked/.unconfirmed`.
       It is a `TickReceiver`, called every 5 minutes from the app being ready by
       `EventSourcingConfig.registerTicks`, which reads the clock and hands it `now` (2026-12-04;
       the app's first timer, and no `@EnableScheduling`).
     - `BrevoEmailClient` now says how a send failed, for family email too: `EmailNotSent` with
       `worthRetrying()` (5xx, 429, a connection that never opened) or not (other 4xx), and
       `ExternalActionOutcomeUnknown` when the request went out and no answer came back.
       `CommandExecutor` records the last as `SEND_UNCONFIRMED`. **Timeouts were added for every
       outgoing HTTP call** (`spring.http.clients.connect-timeout=10s`, `read-timeout=30s`):
       there were none, so a Brevo or AeroDataBox call that never answered held its thread for ever.
     - `PostgresPersister.saveCommand` throws `DuplicateCommandException` for a duplicate id.
     - `SEND_UNCONFIRMED` is listed on `/admin/pending-commands` and under the command log's
       **Failed** filter (which keeps its name), badged "Unconfirmed: send".
     - The titles moved to `HotelEmailWords` (application), which the Schedule Problems card, its
       band and the email all read, so the two cannot drift.
     - **A switch, `HOTEL_EMAIL_REMINDER_ENABLED`, default off**, not in the decisions above: a local
       run from the IDE loads the real Brevo key from DevTools (CLAUDE.md), and without a switch it
       would mail Ted from the laptop's database every morning it was running. Settings has a
       "Hotel email reminder" card: the switch, and the last outcome since the app started.
     - `/admin/email-preview` has a card for it, "Reminder to you", with no send button: the
       buttons there send family's emails to Ted.
4. Per sender, as the to-dos arrive: a handler (D11), with suggestion and prefill (D15) arriving
   with the first one.

## Open questions
- **O2 — settled as D6.** Everything stored names a hotel and its address, so every surface is
  OWNER-only and none of it reaches `PublicCalendarProjector`.
- **O3 — settled as D7.**
- **O4 — settled as D8.**
- **O5 — settled as D9.**
- **O6 — settled as D17.**
- **O7 — The Gmail filter's exact senders and subject words**, taken from Ted's archive.
- **O8 — The matching rule behind a suggestion** (D15), and what the list shows when two stays match.
- **O9 — settled 2026-12-03 (Ted).** The reminder is sent **at 8:30 am in the home zone**
  (`jittertravel.today.fallback-zone`), once a day, not after a per-email delay: a reminder lands at
  the start of a day, when the desktop is where it gets handled, and never at 9:40 pm on a phone.
  It lists every email **received before today** in that zone and still waiting — "yesterday or
  earlier", a rule the message can state and Ted can check against Hotel Emails without
  arithmetic. It **repeats every morning** while anything qualifies and stops the first morning
  nothing does: an email that goes quiet after one mention is the Mannheim failure this plan
  exists to prevent. Nothing in the app ran on a timer before this, so slice 3 brings the first
  scheduled job, and it must remember that today's reminder went out, so a restart or redeploy
  after 8:30 does not send a second one. **A missed 8:30 is caught up the same day** (Ted,
  2026-12-03): if the app comes up past 8:30 and today's reminder has not gone out, it goes out
  then; once midnight passes, a missed day is skipped, never sent late.
  **The mechanics, agreed 2026-12-03 (Ted).** A tick **every 5 minutes**, the first at startup,
  reads `Instant.now(clock)` and asks one plain function whether the reminder is due: at or after
  8:30 in the home zone, and today's not yet sent. Catch-up and the midnight skip fall out of that
  rule with no second code path, and a fixed `Clock` pins every case. Not a cron trigger, which
  fires off the server's clock where no test can reach it. The send goes through
  `CommandExecutor.executeExternalAction`, and a new event records it once Brevo accepts.
  **At most once a day, never a duplicate:** the command id is a name-based UUID of the day
  (`hotel-email-reminder:2026-12-03`), so the write-ahead `command_log` row is the claim. During a
  deploy two instances run side by side, each with an in-memory event list loaded before the
  other's send, so the check must be in the database, and the primary key is it. An outbox was
  considered and rejected: it is at-least-once, which is what produces duplicates. Accepted in
  return: a crash between the row and Brevo's acceptance loses that morning's reminder, which the
  next morning's and Schedule Problems cover.
  **When Brevo does not accept it (Ted, 2026-12-03)**, three cases, not two:
  - **Refused for good** — a 4xx other than 429, or no API key configured: **park for the day**.
  - **Definitely not delivered** — a 5xx, a 429, or a connection that never opened: **retry**, up
    to three attempts in all, 5 then 15 minutes apart, each under its own id derived from the day
    and the attempt number (`…:2026-12-03:2`). The attempt count is held in memory by the
    Actuator; failures stay `FAILED_SEND` rows in `command_log`, never events.
  - **Unknown** — a read timeout or a reset after the request went out, when Brevo may have
    accepted it: **park for the day without appending the sent event**. The event log never
    claims an email went out that Brevo did not confirm, and the Actuator stops retrying, because a
    retry is the duplicate at-most-once rules out. `RestClient` reports a refused connection and a
    read timeout alike as `ResourceAccessException`; the cause tells them apart.
  - **A `command_log` collision stops the day**, because the row may be another instance mid-send,
    so a restart ends that day's retries and a fixed API key takes effect the next morning. **A
    collision must be told apart from a database outage**, which leaves the id unused and is retried
    on the next tick: `PostgresPersister.saveCommand` wraps every failure in one
    `RuntimeException("Failed to save command to WAL")`, so it throws a typed duplicate-command
    exception for SQLState 23505 instead, keeping Spring's `DuplicateKeyException` out of
    `application`.
  - **An unknown outcome gets its own status, `SEND_UNCONFIRMED`** (Ted, 2026-12-03), not
    `FAILED_SEND`: the row is the only record of what happened, and "failed" is wrong in exactly
    the case someone would look it up. Set by `CommandExecutor.executeExternalAction`, so family
    emails gain it too. It does not start with `FAILED`, so everything that prefix-matches has to
    learn it: the widened `/admin/pending-commands` list (`FamilyEmailNotificationsPlan.md` §4.3a),
    `TimelineCommand.failed()` and `statusLabel()`.
  - **Where a parked or unconfirmed reminder is seen** (Ted, 2026-12-03): **on Settings**, beside
    the Brevo key it already shows, from an in-memory "last outcome" the Actuator keeps, plus
    Micrometer counters (`hotel.email.reminder.sent`, `.retried`, `.parked`, `.unconfirmed`) after
    the family-email convention. **Not on Schedule Problems**, which is for the schedule: the
    reminder's delivery is the app reporting on itself. Its real home is the nav status bar,
    `docs/NavStatusBarPlan.md`, which reads the same "last outcome" once it exists. Until then a
    broken key is quiet but harmless: the waiting emails stay on Schedule Problems.
  - Rejected: a failure event in `event_log` (an infrastructure failure is not a domain fact), and
    a "morning window" for retries (it would reverse the catch-up decision above; the retry cap
    already ends retries within the hour).
- **O10 — settled 2026-12-01 (Ted).** The D12 prompt's wording is in `web/HandlerPrompt`, pinned
  word for word by `HandlerPromptTest`.
- **O11 — Whether the found address goes through `AddressParseService`** to get a comparable city
  (from D6).

## Constraints already known

- **The inbound endpoint is not an OWNER session.** It is called by a webhook (or polled), so it
  needs its own secret, a `SecurityConfig` matcher and an `AuthorizationMatrixTest` row, and it must
  never render anything back.
- **Webhooks retry.** Receiving the same `Message-ID` twice records it once; the duplicate check
  folds from the event stream (R1), through `CommandExecutor`.
- **Events name what happened**, e.g. `BookingEmailReceived`, `BookingEmailLinked`,
  `BookingEmailDismissed` (names to settle in design). Each needs a golden sample.
- **New secret ⇒ `DEPLOYMENT.md` and `Pre-Push-Tasks.md`**, plus the Gmail filter itself, which is
  setup outside the repo.
- **Restore never re-runs the receipt** (restore writes rows verbatim), so nothing here is a
  side-effect hazard, but any future "email Ted about it" reactor must follow the family-email
  rules.
