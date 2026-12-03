CREATE TABLE IF NOT EXISTS command_log (
    command_id UUID PRIMARY KEY,
    timestamp TIMESTAMP WITH TIME ZONE NOT NULL,
    type TEXT NOT NULL,
    payload JSONB NOT NULL,
    event_ids UUID[],
    status TEXT NOT NULL DEFAULT 'SUCCEEDED',
    error TEXT
);

-- Idempotent upgrades for existing databases (schema.sql runs on every startup).
-- DEFAULT 'SUCCEEDED' only backfills legacy rows, all of which succeeded; new
-- inserts set status explicitly to 'PENDING'.
ALTER TABLE command_log ADD COLUMN IF NOT EXISTS status TEXT NOT NULL DEFAULT 'SUCCEEDED';
ALTER TABLE command_log ADD COLUMN IF NOT EXISTS error TEXT;

CREATE TABLE IF NOT EXISTS event_log (
    sequence BIGINT PRIMARY KEY,
    event_id UUID NOT NULL,
    command_id UUID REFERENCES command_log(command_id),
    timestamp TIMESTAMP WITH TIME ZONE NOT NULL,
    type TEXT NOT NULL,
    payload JSONB NOT NULL
);

-- Per-row event-schema version stamp (see docs/LegacyEventEagerMigrationPlan.md). NULL means
-- "unstamped" — a row written before this column existed, whose payload may be legacy- or
-- current-shape; the eager migration stamps every such row with its type's current version. New
-- appends stamp it explicitly, so only pre-migration rows are ever NULL. Deliberately no DEFAULT:
-- legacy event_log rows are a *mix* of versions per type, so no single backfill value is correct.
ALTER TABLE event_log ADD COLUMN IF NOT EXISTS schema_version INTEGER;

-- Remembered logins, one row per device (Spring Security's PersistentTokenBasedRememberMeServices).
-- Column names and types are Spring's, verbatim from JdbcTokenRepositoryImpl.CREATE_TABLE_SQL: its
-- queries bind a java.util.Date, so this is the one table here that deliberately does NOT use
-- TIMESTAMP WITH TIME ZONE like event_log and command_log. Created here rather than via
-- setCreateTableOnStartup so all schema lives in this file.
-- Not domain data: it is absent from the backup, and PostgresPersister's Danger Zone truncate names
-- event_log and command_log explicitly — so wiping or restoring the event log does not sign Ted out.
-- The text of forwarded booking emails no handler recognized (docs/BookingEmailReconciliationPlan.md
-- D13), kept until the email is linked or dismissed and then deleted. Deliberately NOT event data:
-- the event log records that an email arrived and what was done with it, never its text, so no
-- booking email lives on in the log or a backup. Not in the backup either; a restore loses pending
-- rows and Ted re-forwards those few. Emptied by the Danger Zone truncate with the event log, since
-- a row no event names is unreachable.
CREATE TABLE IF NOT EXISTS booking_email_source (
    booking_email_id UUID PRIMARY KEY,
    received_at TIMESTAMP WITH TIME ZONE NOT NULL,
    text_body TEXT NOT NULL,
    html_body TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS persistent_logins (
    username VARCHAR(64) NOT NULL,
    series VARCHAR(64) PRIMARY KEY,
    token VARCHAR(64) NOT NULL,
    last_used TIMESTAMP NOT NULL
);
