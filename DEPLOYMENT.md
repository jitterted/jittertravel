# JitterTravel — Deployment (Railway)

Status: **live on Railway** (first verified deploy 2026-07-26) at **<https://jittertravel.com>** —
a custom domain attached to the Railway service. A committed `Dockerfile` drives the build, and the
service's deploy settings are declared in `.railway/railway.ts` (Railway Infrastructure as Code,
since 2026-11-18; see [Deploy settings](#deploy-settings-railwayrailwayts)). See
[Open items](#open-items) for what's still unconfirmed.

> The site is public in the sense that anyone can reach it, but it's a private family app: the
> data-entry and admin pages sit behind form login and only the read-only views are visible without
> one (see [Access control](#access-control-secured-profiles)).

## How deploys happen

**Pushing to `main` deploys.** Railway watches the repo and builds every commit that lands on
`main` — there is no manual promote step and no separate staging environment. Consequences worth
keeping in mind:

- A merged PR is a production deploy the moment it hits `main`.
- Anything you don't want in production stays on a branch until it's ready.
- The health check (`/actuator/health`, `healthcheckTimeout` 120s, set by `.railway/railway.ts`) gates the
  rollout, and `restartPolicyType: ON_FAILURE` retries up to 3 times — a container that can't boot
  (e.g. missing `TED_PASSWORD`) fails the rollout rather than replacing a healthy instance.
- **Deploys go forward cleanly; they do not come back.** Rolling back to the previous build stops
  being safe the moment the new one writes something the old one cannot read — most often an event
  *kind* that didn't exist before, since `EventTypes.classFor` throws `Unknown event type` on a wire
  id it doesn't know. Note what that does **not** look like: the boot replay catches the failure and
  flips the app to **read-only with empty projections** rather than failing to start, so the health
  check passes, the rollout completes, and the only signal is the red read-only banner and a
  calendar with nothing on it. A `/admin/migrate-legacy-events` run has the same one-way shape — it
  rewrites stored `type` values to names only the newer build knows, and an alias teaches today's
  build yesterday's names, never the reverse. **So: if a deploy looks wrong, roll back before
  entering data of a new kind.** After that, the way back is restoring a backup, not redeploying.

### Before you push

Two gates run **automatically** on `git push`, from the tracked native hook `.githooks/pre-push`
(wired once per clone with `git config core.hooksPath .githooks`): both test tiers — `./mvnw test`
**and** `./mvnw test -Pjs-tests`, because the js tier is excluded from the default build and a green
default build alone has shipped a break before — and a docs-freshness check that a code change is
accompanied by a `docs/Backlog.md` or `docs/Cleanup_Tasks.md` update (escape hatch:
`DOCS_OK=1 git push`).

The third gate is **not** automatic, and for an event-sourced app it is the one that matters most:
replay production's own event log through the build you are about to deploy.

```
# 1. Download the JSON backup from the running instance: Admin → Backup (/admin/backup)
# 2. Replay every row of it through this build's read path:
./mvnw test -Preplay-preflight -Dpreflight.dump=/path/to/jittertravel-backup-production-….json
```

`BootReplayPreflightTest` restores that backup into a scratch Testcontainer database — whose
validate pass performs the exact `upcast → classFor → bind` that boot performs, zone resolution
included — then drives `loadAllEvents()` over the loaded rows. Anything that would abort the boot
replay fails here instead, with the offending row named by sequence and type.

- It wants the **app's JSON export**, not the `pg_dump` from `scripts/backup-db.sh` — that one is a
  binary archive this test cannot read.
- Docker must be running (Testcontainers). With no `-Dpreflight.dump` the test **skips silently**,
  so a green run proves nothing unless the report reads `Tests run: 1, ... Skipped: 0`.
- Worth running on any deploy that changes how a stored row is read — an event record, `EventTypes`,
  the upcaster, a zone resolver — and cheap enough to run on the rest.

**Why it isn't covered by the normal suite:** production's event log is the one dataset that suite
never sees, and boot replays all of it. A row that no longer binds either fails the boot outright or
drops the app into read-only mode with empty projections — the 2026-08-16 Morocco/Antwerp failure.
`/admin/zone-audit` is not a substitute: it is runtime-only, and it went stale.

The fourth gate is also **not** automatic, and nothing in the repo can check it, because it happens
outside the repo: **[`Pre-Push-Tasks.md`](Pre-Push-Tasks.md)**, the checklist of Railway-side setup
that unpushed commits are waiting on. A commit that needs a new environment variable, a dashboard
setting or a one-off admin run leaves an open box there; pushing with one still open deploys
a build whose environment does not exist yet. Read it before every push, and empty it as you go:
**a box is deleted once it is done**, with no "Done" section, because the history is in git.

## What this app is

- Spring Boot **4.0.7**, **Java 26**, packaged as an executable jar (`spring-boot-maven-plugin`).
- Persistence: **PostgreSQL** (Spring `JdbcClient` + Hikari). Schema is created automatically on
  startup (`spring.sql.init.mode=always` runs `src/main/resources/schema.sql`, which is
  idempotent — `CREATE TABLE IF NOT EXISTS` + `ALTER TABLE ... ADD COLUMN IF NOT EXISTS`).
- Event-sourced: rebuilds in-memory projections by replaying `event_log` on every boot.
- Health endpoint for platform health checks: **`/actuator/health`** (also `/actuator/metrics`).

## Secured by default (the important part)

Security has **one chain, always on**. `SecurityConfig` activates the secured form-login chain in
every profile, including local development. There is no permissive/no-auth variant:

| Profile | Auth | CSRF | Datasource | Intended use |
|---|---|---|---|---|
| **default** (no profile) | **form login** (`ted`, `family`) | enabled | `PGDATABASE`, `PGHOST`, `PGPASSWORD`, `PGPORT`, `PGUSER` | **production / Railway** |
| `prod-preview` | **form login** (like production) | enabled | localhost (with `SPRING_DATASOURCE_*` overrides), docker-compose | local dev / run the secured config locally |

`prod-preview` exercises the real production security path — but as an explicit, opt-in profile it
is **never** active on Railway when no profile is set. It supplies local stand-in DB settings and
dummy `TED_PASSWORD`/`FAMILY_PASSWORD` so the secured chain can start on your machine without the
real Railway variables.

> There is no way to run unauthenticated. Forgetting to set a profile yields the **secured**
> configuration (production); local development opts into `prod-preview`, which is the *same*
> secured chain with local stand-in credentials. You cannot accidentally deploy an open instance.

### Access control (secured profiles)
Data-entry and admin pages require login; read-only views stay public:

- **OWNER only:** `/admin/**`; `/actuator/**` except `/actuator/health`; the data-entry
  forms `/book-flight*`, `/book-hotel*`, `/book-train*`, `/plan-conference*`,
  `/plan-gathering*`, `/plan-private-event*`, `/plan-ground-transfer*` and `/clear-conflict*`,
  with their fetch endpoints `/api/parse-address` and `/api/sessionize-prefill` (a pasted
  Sessionize URL says Ted is thinking of submitting there, so who reads one stays owner-only);
  the lists `/booked-flights`, `/booked-trains`, `/booked-hotels`, `/conferences`,
  `/planned-gatherings` together with their per-item edit/action pages — including
  `/booked-hotels/*/cancel`, `/ground-transfers/*/cancel` and the conference actions
  `/conferences/*/confirm`, `/conferences/*/decline`, `/conferences/*/cfp` and
  `/conferences/*/talk` (the whole talk-submission pipeline); and `/schedule-problems`.
- **FAMILY or OWNER:** `/itinerary` and `/itinerary/**`.
- **Public:** home `/`, `/calendar`, `/login`, `/actuator/health`, the token-gated
  `/calendar/feed/**` (the URL token is the credential, checked in the controller), and
  static assets.

This list is a summary; `SecurityConfig` is the authority, and it ends in
`.anyRequest().permitAll()` — so a new `@GetMapping` is **public** until a matcher says
otherwise. A new route is added to `SecurityConfig` and to the `policy()` matrix in
`AuthorizationMatrixTest` in the same change (see CLAUDE.md, "Every new route is
deny-by-default too").

Visiting a protected page while logged out redirects to the login form; a **failed login
returns to the login page with an error** (`/login?error`). The home page hides the "Book & Plan"
and "Admin" nav groups until you log in, and intentionally exposes no "Log in" link.

### Running locally
```
# Local dev = the secured production config (form login, CSRF, redaction):
./mvnw spring-boot:run -Dspring-boot.run.profiles=prod-preview
#   log in with ted / preview  (or family / preview)
```
`prod-preview` uses the secured
form-login chain with dummy local passwords and starts Postgres via `compose.yml`
(spring-boot-docker-compose). A real `TED_PASSWORD`/`FAMILY_PASSWORD` env var overrides the
`prod-preview` defaults if you want to test specific credentials.

## Required environment variables (production)

### Database (from the Railway Postgres service)
These are **not** auto-injected. Railway scopes variables per service, so the database values
live on the Postgres service and the **app service must reference them** in its own variables.
Add these five (ascending order, exactly as Railway lists them) — the password is referenced,
never typed by hand:

```
PGDATABASE="${{Postgres.PGDATABASE}}"
PGHOST="${{Postgres.PGHOST}}"
PGPASSWORD="${{Postgres.PGPASSWORD}}"
PGPORT="${{Postgres.PGPORT}}"
PGUSER="${{Postgres.PGUSER}}"
```

(Railway may have created these references automatically when the DB was provisioned alongside
the service — check the app service's **Variables** tab first; add any that are missing.)

`PORT` is also required but is **injected by Railway automatically** (`server.port=${PORT:8080}`);
you do not set it.

> Do **not** set `SPRING_PROFILES_ACTIVE` in production — the default (unset) is already the
> secured profile with the real Railway DB references. `prod-preview` is for local use only.

### Application secrets (set by hand — private)

> **After adding or changing one, redeploy from the Railway dashboard and confirm it took.** On
> 2026-12-01 `JITTERTRAVEL_GMAIL_ACCOUNT` was set before a push, and the push's deploy came up
> without it; only a manual redeploy applied it (probably because Railway stages a variable edit
> until it is deployed from the dashboard; not verified).

| Variable | Required | Secret | Notes |
|---|---|---|---|
| `TED_PASSWORD` | ✅ | **yes** | Login password for the `ted` user. **App fails to start if unset.** |
| `FAMILY_PASSWORD` | ✅ | **yes** | Login password for the `family` user. **App fails to start if unset.** |
| `REMEMBER_ME_KEY` | ✅ | mildly | Identifies this app to the remember-me provider. **App fails to start if unset.** Generate once with `openssl rand -hex 32`; see [what it actually protects](#remember_me_key-stability-matters-more-than-secrecy). |
| `CALENDAR_FEED_TOKEN` | optional | **yes** | The **only** credential on the private iCal feed — treat it like a password. Unset ⇒ the feed is disabled and `/calendar/feed/**` 404s (safe, opt-in default). Rotating it means re-subscribing on every device. |
| `JITTERTRAVEL_BASE_URL` | optional | no | Base URL (e.g. `https://jittertravel.com`) used to build the subscribe/probe links on the OWNER-only admin page, **and the calendar link in family emails** (`<base>/calendar?day=<date>`; unset ⇒ those emails have no link). Pin it in production: deriving it from the request is unreliable behind Railway's proxy. Blank ⇒ falls back to the request's own scheme + host. |
| `AERODATABOX_API_KEY` | optional | **yes** | RapidAPI key for AeroDataBox flight lookups. If unset the app still starts but flight lookup is non-functional. |
| `JITTERTRAVEL_BREVO_API_KEY` | optional | **yes** | Brevo transactional-email key for family notifications. Unset ⇒ no mail is ever sent, and `/admin` says "Family email is not configured." Prefixed on purpose: a Brevo key is tied to one account and sending domain, so a plain `BREVO_API_KEY` exported for another app would otherwise be picked up locally. |
| `JITTERTRAVEL_GMAIL_ACCOUNT` | optional | no | The Gmail address forwarded hotel confirmations live in. A hotel booking's details page (`/booked-hotels/<id>/details`) builds its "Open in Gmail" links with it as `?authuser=<address>`, which picks the right mailbox whatever order a browser signed in to its accounts. Unset ⇒ those links are left out; the confirmation number and its Copy button stay. Kept out of the repo because the repo is public. |
| `JITTERTRAVEL_INBOUND_EMAIL_TOKEN` | optional | **yes** | The **only** credential on Brevo's inbound-email webhook, `/inbound/brevo/<token>` (Brevo documents no signing, so the URL is the secret). Unset ⇒ the webhook is off and every delivery 404s. What arrived is listed, OWNER-only, on `/hotel-emails`, to be linked to a stay or dismissed. Generate with `openssl rand -hex 32`; rotating it means updating the webhook URL in Brevo: the inbound webhook is **id 2704773** (created 2026-11-28 for `inbound.jittertravel.com`, whose MX records point at Brevo), so `DELETE https://api.brevo.com/v3/webhooks/2704773` and create it again with the new token. Mail to **any** address `@inbound.jittertravel.com` arrives, e.g. `hotel@inbound.jittertravel.com`. See `docs/BookingEmailReconciliationPlan.md`. |
| `FAMILY_NOTIFY_EMAIL` | optional | no | The single address a notification goes to (a family address or group alias). Unset ⇒ no mail. Point it at your own address first and use the test button on `/admin`. |
| `TED_REPLY_EMAIL` | optional | no | The reply-to on every notification, **and where the morning hotel email reminder is sent**. Unset ⇒ replies reach the unattended `notifications@jittertravel.com` mailbox and nobody, and no reminder can be sent. |
| `FAMILY_NOTIFY_ENABLED` | optional | no | The kill switch, default `false`. Unset or `false` ⇒ a booking sends nothing; the `/admin` test button works either way. Flip to `true` only after a test has reached the right inbox. |
| `HOTEL_EMAIL_REMINDER_ENABLED` | optional | no | The morning reminder's switch, default `false`. `true` ⇒ at 8:30 each morning in `jittertravel.today.fallback-zone`, the hotel emails from before today still waiting on `/hotel-emails` are emailed to `TED_REPLY_EMAIL` with the Brevo key above, once a day (`docs/BookingEmailReconciliationPlan.md`, O9). Off by default so a local run that loads the real key never mails Ted from a laptop's database. Settings shows the switch and the last outcome. |

> **All four family-email variables have empty or off defaults, so the app boots happily with the
> feature silently disabled** — the `CALENDAR_FEED_TOKEN` failure shape, not the `TED_PASSWORD`
> one. That is deliberate (a notifier that cannot send is not a reason to refuse a deploy), and it
> is the shape that hides a misconfiguration, which is why `/admin` states the verdict in words.
> The rollout order is in `Pre-Push-Tasks.md`.

> **To see what the deployed app is actually using without opening Railway, use `/admin/settings`**
> (OWNER-only; the "Settings" card on `/admin`, which turns amber when something is wrong now). It
> lists every variable in this table with its state in words: a value where it is not a secret, and
> for a key or token only "Set" and how it ends (the last four characters, so two keys can be told
> apart), never the whole thing; passwords show only "Set". It also holds the cookie-transport
> readout that used to sit at the bottom of `/admin`. A new variable belongs on that page too:
> add a row in `SettingsReporter` in the same change.

> **Secrets:** `PGPASSWORD`, `TED_PASSWORD`, `FAMILY_PASSWORD`, `CALENDAR_FEED_TOKEN`,
> `AERODATABOX_API_KEY`, `JITTERTRAVEL_BREVO_API_KEY` and `JITTERTRAVEL_INBOUND_EMAIL_TOKEN` are private. Set them as Railway service variables; never commit them.
> There is no `.env` file in the repo and none should be added. (The two login passwords and
> `REMEMBER_ME_KEY` double as a fail-fast guard — a production boot without them errors immediately
> rather than coming up misconfigured.)
>
> **One credential is committed on purpose: the Web Awesome Pro kit code**, written out in the two
> addresses in the head of `admin-eventlog.html`. A variable would hide nothing on the page, whose
> source shows the code to anyone who can load it, and that is only the owner. The repo is the real
> exposure: a Web Awesome kit cannot be limited to our domain, so anyone who copies the code from
> GitHub can load Pro components on Ted's subscription. That is a cost to his account and not a way
> into the app or its data, and it was weighed and accepted (Ted, 2026-11-05,
> `docs/archived/EventLogFilterPlan.md` D8). Do not move the code into a variable as a fix.
> The script the kit serves is a separate exposure, also accepted (Ted, 2026-11-14, same D8): it
> runs with the owner's session, so a compromised CDN could do anything Ted can on the admin pages.

#### `REMEMBER_ME_KEY`: stability matters more than secrecy

It is **not** a cookie-signing secret, whatever its name suggests. We use
`PersistentTokenBasedRememberMeServices`, whose cookie is a random series + token pair from
`SecureRandom`, stored in `persistent_logins`; the key never enters it. Spring passes the key only
to the `RememberMeAuthenticationToken` it mints, and `RememberMeAuthenticationProvider` compares
`key.hashCode()` — 32 bits — to decide the token came from a services instance it trusts. (The
hash-based variant *does* sign its cookie with the key; we deliberately do not use it, because it
signs with the **encoded** password and `TED_PASSWORD` is BCrypted with a fresh salt at every
startup.)

Two consequences:

- **It must be stable across restarts**, and that is the property doing the work. A key that changed
  per boot would defeat the whole feature — which is exactly what an *absent* one does, since Spring
  then mints a random key per boot. Hence no default on the `@Value`: fail to start rather than come
  up looking fine and signing Ted out on every deploy.
- **Changing it signs out every remembered device.** That is the one revocation control that needs
  no logged-in browser, so it is a feature, not just a hazard. Its low entropy in the provider check
  is not worth losing sleep over — but do generate a long random value anyway, since it costs
  nothing, and do not treat leaking it as equivalent to leaking `TED_PASSWORD`.

The `persistent_logins` table needs no manual migration: `schema.sql` creates it with
`CREATE TABLE IF NOT EXISTS` and `spring.sql.init.mode=always` runs that on every boot. It holds no
domain data, so it is absent from the backup and untouched by the Danger Zone truncate — wiping the
event log does not sign anyone out.

## Build & deploy: Dockerfile, not Nixpacks

The repo ships a **`Dockerfile`**, and `.railway/railway.ts` sets builder = `DOCKERFILE` and
health check = `/actuator/health` (see [Deploy settings](#deploy-settings-railwayrailwayts)). We
deploy via the Dockerfile **on purpose**:

- **This app targets Java 26.** Build-pack/auto-detect tools like **Railway's Nixpacks lag new
  runtime releases** — they often don't offer a brand-new JDK (or a specific point release) until
  well after it ships. Relying on Nixpacks for a bleeding-edge JDK means the build can silently
  fall back to an older JDK or fail outright on a platform upgrade.
- A pinned base image (`eclipse-temurin:26-jdk` to build, `eclipse-temurin:26-jre` to run) makes
  the runtime **explicit and reproducible**, decoupled from whatever the platform's builder
  currently supports. We control the JDK; the platform just runs the container.

To change the JDK, edit the two `FROM` lines in the `Dockerfile` (and `<java.version>` in
`pom.xml`) together.

Local build sanity check:
```
docker build -t jittertravel . && docker run --rm -p 8080:8080 \
  -e PGHOST=... -e PGPORT=... -e PGDATABASE=... -e PGUSER=... -e PGPASSWORD=... \
  -e TED_PASSWORD=... -e FAMILY_PASSWORD=... -e REMEMBER_ME_KEY=... jittertravel
```

## Deploy settings: `.railway/railway.ts`

The app service's builder, health check, restart policy, replicas/region, CPU/memory limits and
custom domain are declared in **`.railway/railway.ts`** (Railway Infrastructure as Code). It
replaced `railway.json` on 2026-11-18, ahead of Railway's 2026-12-01 cutoff for Config as Code
(`docs/archived/RailwayIacMigrationPlan.md`).

**A push does not apply it.** Railway never reads `.railway/` during a deploy; the settings live on
the service and are changed only by running the CLI. So editing `railway.ts` and pushing changes
nothing until someone applies it:

```
cd .railway && npm ci && cd ..      # the pinned `railway` SDK; plan/apply need it, deploys never do
railway config plan --verbose       # read-only; read every line, and any "destroy" is a stop
railway config apply                # writes the change to the live service, and redeploys
```

Three things that file deliberately does **not** do:

- **Own the variables.** `variables: { managed: false }`: variables stay owned by the dashboard, so
  the rule in [Before you push](#before-you-push) is unchanged (set a new one in the dashboard
  first). Switching to `managed: true` would let an apply delete any variable missing from the file.
- **Own Postgres or its volume.** The file is a named partial (`"jittertravel"`), and a partial
  never deletes what it does not declare. A plan that shows either being destroyed is a stop.
- **Get the restart policy from `railway config migrate`.** The CLI's migrate (5.74.0) silently drops
  `restartPolicyType`/`restartPolicyMaxRetries`; they were added to the file by hand. Regenerating
  the file loses them again.

## Open items

- [x] **`eclipse-temurin:26` tags exist** (jdk + jre) — confirmed by the 2026-07-26 deploy building
      successfully. Re-check when bumping the JDK; keep the two `FROM` lines and `pom.xml` in sync.
- [x] **DB privileges** — confirmed: the app boots, `schema.sql` runs, and the log shows
      `Loaded N events from persistent store`, so the Postgres user has `CREATE`/`ALTER`.
- [x] **Database SSL** — settled: production connects to Postgres over Railway's **private
      network**, so the URL `jdbc:postgresql://${PGHOST}:${PGPORT}/${PGDATABASE}` needs no
      `sslmode`. Only if you ever switch to the public proxy would you append `?sslmode=require`.
- [x] **AeroDataBox** — `AERODATABOX_API_KEY` is set in production; flight lookup is live.
- [x] **Backups** — Railway's built-in backups need a **Pro** subscription, which we're not buying,
      so backups are **manual**: run `scripts/backup-db.sh`. See [Backups](#backups) below. The one
      thing still on you is *remembering to run it* — there is no automatic schedule.

## Backups

Railway's automated Postgres backups are a **Pro**-plan feature and we don't subscribe, so backups
are manual and there is **no schedule** — nothing runs unless you run it.

### Taking a backup

```
railway link          # once per machine: pick the JitterTravel project
scripts/backup-db.sh  # → backups/jittertravel-YYYYMMDD-HHMMSSZ.dump
```

What the script does:

1. Reads `DATABASE_PUBLIC_URL` from the Postgres service via the Railway CLI. The private
   `*.railway.internal` host is unreachable from a laptop, so the dump goes over the public TCP
   proxy. (Service name override: `DB_SERVICE=...`; or set `DB_URL=...` yourself and Railway is
   skipped entirely, which also lets you dump a local database.)
2. Asks the live server its version and runs a **matching** `pg_dump` in Docker — nothing to install
   locally, and no "server version mismatch" failure when Railway upgrades Postgres.
3. Writes a compressed custom-format dump (`-Fc`, restorable whole or table-by-table).
4. **Verifies** the dump: `pg_restore --list` must succeed *and* contain data for `command_log` and
   `event_log`. A dump failing either check is deleted rather than left around looking like a
   backup.
5. Prunes to the most recent `KEEP` dumps (default 14): `KEEP=30 scripts/backup-db.sh`.

Prerequisites: Railway CLI (logged in + linked), Docker running, `jq`. `BACKUP_DIR` defaults to
`./backups`, which is **gitignored** — these dumps are real data, so keep them out of the repo and
copy them somewhere off this machine (the whole point of a backup is surviving the laptop).

Good moments to run it: before pushing a schema or event-shape change, before an `/admin/restore`,
and on whatever regular cadence you'll actually keep.

### Restoring

A restore overwrites live family data, so `scripts/restore-db.sh` makes the *safe* thing the default
and the destructive thing deliberate. It runs `pg_restore` in a version-matched Docker container over
the public proxy, exactly like the backup script — nothing to install locally.

```
# Inspect first (SAFE — real database untouched): restores into a throwaway scratch DB
# on the same server, prints command_log / event_log / max_seq counts, then drops it.
scripts/restore-db.sh backups/jittertravel-<stamp>.dump
#   --keep-scratch  keeps the scratch DB (jt_restore_check) so you can psql into it.

# Only once that looks right — restore OVER the real database (DESTROYS current prod data):
scripts/restore-db.sh backups/jittertravel-<stamp>.dump --to=prod
```

`--to=prod` is guarded: it prints the current prod row counts, refuses unless you type
`restore over production`, and **takes a fresh safety dump of the current prod DB first**
(via `backup-db.sh`) so even a bad restore leaves you a dump. It then runs
`pg_restore --clean --if-exists`.

After **any** restore over prod, redeploy (or restart) the app so it replays `event_log` into its
in-memory projections; watch for `Loaded N events from persistent store` and confirm `N` matches
expectations. (The script reminds you of this.)

Prefer a hands-on `pg_restore` instead? The manual equivalent: pull `DATABASE_PUBLIC_URL`
(`railway variables list --service Postgres --kv | grep DATABASE_PUBLIC_URL` — it contains the
password, so don't paste it anywhere shared), `pg_restore -d "<proxy-url-with-/scratch-db-name>"
--no-owner --no-privileges` into a fresh DB to inspect, then re-run over the real database adding
`--clean`.

### Second layer: the app's JSON export

`/admin/backup` downloads `jittertravel-backup.json` — every row of `command_log` **and**
`event_log` — and `/admin/restore` inserts them back **verbatim**. Unlike the old command-replay
export, events are restored byte-for-byte (same event ids, sequences and timestamps); commands are
kept as opaque history and never re-executed. Still **not** a substitute for `pg_dump`:

- After a restore (or a truncate), **restart the app** — the read models are rebuilt by the boot
  replay, not live.
- Its format is a versioned compatibility contract. New backups are written at **`version: 3`**
  (each event carries its own `schemaVersion` stamp). **The oldest backup that restores is from
  2026-08-19.** Anything older — every `version: 2` file, and the 2026-08-16/17 `version: 3` ones —
  holds rows from before time zones were stored, and the rungs that read those were retired on
  2026-10-08 (Ted); restoring one is refused on its first such row and writes nothing. The same goes
  for a `pg_dump` from before 2026-08-19: it restores, but the app's boot replay then fails on those
  rows and comes up read-only. The long-dead command-only `version: 1` export is not restorable
  either.
- Restore is validate-then-apply: `/admin/restore/validate` runs the checking pass on its own as a
  dry run, and a real restore writes nothing unless every event binds.

Use `pg_dump` as the real backup; use the JSON backup when you want a readable snapshot, to move
data into a scratch instance, or to feed the pre-deploy boot-replay preflight
([Before you push](#before-you-push)) — which is the same restore path, pointed at a throwaway
database.

## Quick start

1. Create a Railway project; add the **PostgreSQL** plugin.
2. Add this repo as a service, then apply `.railway/railway.ts` (see
   [Deploy settings](#deploy-settings-railwayrailwayts)), which sets the `Dockerfile` builder,
   the health check and the restart policy. A fresh service has none of them until it is applied.
3. Set variables: the five Postgres references (`PGDATABASE`, `PGHOST`, `PGPASSWORD`, `PGPORT`,
   `PGUSER` → `${{Postgres.*}}`), plus `TED_PASSWORD`, `FAMILY_PASSWORD` and `REMEMBER_ME_KEY`
   (all three required — the app will not start without them), and optionally
   `CALENDAR_FEED_TOKEN`, `JITTERTRAVEL_BASE_URL` and `AERODATABOX_API_KEY`.
   **Leave `SPRING_PROFILES_ACTIVE` unset.**
4. Check [`Pre-Push-Tasks.md`](Pre-Push-Tasks.md) has no open boxes, and delete any that are done.
5. Deploy; the health check (`/actuator/health`, from `.railway/railway.ts`) gates the rollout.
6. Watch logs for `Loaded N events from persistent store` (DB connect + replay succeeded) and
   confirm `/` redirects to the login form.
