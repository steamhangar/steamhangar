-- The schema of version 36, frozen: the _DDL text of api/vault_api/db.py as
-- released with v0.1.0-rc25, copied unchanged. Input of
-- test_lp_4_launcher_column.py. Never edit it when the schema changes.

CREATE TABLE IF NOT EXISTS schema_version (
    version INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS apps (
    appid               INTEGER PRIMARY KEY,
    name                TEXT,
    status              TEXT NOT NULL DEFAULT 'idle',
    last_prefill_at     TEXT,
    last_manifest_check TEXT,
    -- v5 (WP 3.4): ADR-0006 decision 2. 1 = the next prefill for this app
    -- must run with --force; 0 = a non-forced run is enough (SteamPrefill's
    -- own up-to-date bookkeeping is trusted). DEFAULT 1 because a brand-new
    -- app row has never been filled -- see worker.py/deletion.py for who
    -- flips it and README.md's "needs_force lifecycle" table for the full
    -- state machine.
    needs_force         INTEGER NOT NULL DEFAULT 1
);

CREATE TABLE IF NOT EXISTS depot_app_map (
    depotid INTEGER NOT NULL,
    appid   INTEGER NOT NULL,
    PRIMARY KEY (depotid, appid)
);

-- plan §4's main lookup direction is appid -> depots (delete/size a game by
-- its depot list); the PK above only indexes depotid-first.
CREATE INDEX IF NOT EXISTS idx_depot_app_map_appid ON depot_app_map (appid);

CREATE TABLE IF NOT EXISTS jobs (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    appid       INTEGER NOT NULL,
    type        TEXT NOT NULL,
    status      TEXT NOT NULL DEFAULT 'idle',
    created_at  TEXT NOT NULL,
    started_at  TEXT,
    finished_at TEXT,
    log_excerpt TEXT,
    -- v4 (WP 3.3): SteamPrefill's own summary-table counters (ADR-0006
    -- decision 1). NULL for every job type/outcome that never reaches a
    -- parsed summary (GC jobs, a job that never finished, a finished job
    -- whose summary could not be parsed). summary_parse_ok is 0/1, not a
    -- real SQLite boolean (there isn't one) -- NULL means "not applicable",
    -- 0 means "parse failed", 1 means "parsed".
    updated           INTEGER,
    up_to_date        INTEGER,
    summary_parse_ok  INTEGER,
    -- v7 (WP 3.8): GC jobs only (ADR-0007's "dry-run by default"). NULL for
    -- every other job type, 0 = plan and report but delete NOTHING, 1 = the
    -- operator explicitly opted in to deletion via {"execute": true}. The
    -- worker reads THIS column, not a request-scoped variable, so a queued
    -- job that outlives a restart still carries the mode it was created with
    -- and an old job row still says which mode it ran in.
    gc_execute        INTEGER,
    -- v8 (WP 3.12): job control. paused_at is when this job was most recently
    -- suspended (NULL = never); it is NOT cleared on resume, because "when was
    -- this last paused" stays true afterwards and `status` is the authority on
    -- whether it is paused right now. stop_request is the pending operator
    -- request against a RUNNING job: NULL (nothing), 'cancel' or 'pause'. It is
    -- cleared by every terminal transition (jobs.finish_job), by park_paused
    -- once the pause has been honored, and by resume_job.
    paused_at         TEXT,
    stop_request      TEXT,
    -- v15 (WP S-1, ADR-0012): queue-mode hand-off between vault-api's worker
    -- (still the ONLY writer of every column above -- job lifecycle stays
    -- here) and the separate prefill_runner process (the only thing that ever
    -- writes run_result_json/run_completed_at, and the only writer of
    -- run_heartbeat_at once it owns a job -- see that column's note for the
    -- one write vault-api makes to it). NULL for every job that never goes
    -- through queue mode. See vault_api/jobs.py's "queue-mode job handoff"
    -- section for the full state machine and vault_api/prefill_queue.py for
    -- the encode/decode helpers.
    --
    -- run_use_force: the --force bit vault-api already decided (from
    -- apps.needs_force) at hand-off time. Written ONCE, by handoff_run, and
    -- never again -- a restarted vault-api process must honor exactly what it
    -- already told the runner, not re-derive a possibly-different value from
    -- apps.needs_force as it stands NOW.
    -- run_before_json: a JSON-encoded {depotid: [count, bytes, mtime]} depot
    -- signature snapshot (vault_api.sizes.DepotSignature), taken by vault-api
    -- immediately before hand-off. Persisted (not kept in worker memory only)
    -- for the same reattach reason as run_use_force: apply_observed_mapping's
    -- before/after diff must use the snapshot from BEFORE this run started,
    -- which a process that restarted mid-wait can no longer recompute
    -- honestly (a live re-scan at reattach time would already include
    -- whatever the runner wrote while vault-api was down).
    -- run_claimed_by / run_claimed_at: which runner instance is executing
    -- this job, and since when. NULL = unclaimed. Claiming is a
    -- compare-and-swap (jobs.claim_run) so two runner instances (a second
    -- replica, or a restarted one racing its own dangling row) can never both
    -- claim the same job.
    -- run_heartbeat_at: the runner lease clock. Stamped by vault-api ONCE,
    -- at hand-off (jobs.handoff_run, WP API-FIX-1 B2) so that "no runner
    -- claimed this within the lease" is measured from the moment a runner
    -- could have claimed it -- not from started_at, which predates
    -- vault-api's own pre-hand-off cache walk -- and then updated by the
    -- runner while SteamPrefill is in flight (piggybacked on
    -- prefill.run_prefill's existing 0.2s poll tick).
    -- Its staleness (jobs.run_is_stale) is the ONLY signal that a claimed job
    -- has a dead runner behind it -- there is deliberately no lease-stealing
    -- reclaim: once staleness is detected the JOB is failed (status leaves
    -- 'running'), which is what makes claim_run's `run_claimed_by IS NULL`
    -- check sufficient on its own (a terminal job can never be claimed again;
    -- see ADR-0012 §4 for why silent reclaim-and-retry was rejected).
    -- run_completed_at / run_result_json: non-NULL once the runner has a
    -- result. run_result_json is `{"success", "failure_reason", "exit_code",
    -- "output"}` -- the exact fields of prefill.PrefillResult -- so vault-api
    -- can reconstruct one and run the SAME post-run branch logic
    -- (worker.py's _finalize_prefill_result) regardless of which process
    -- actually ran SteamPrefill.
    run_use_force     INTEGER,
    run_before_json   TEXT,
    run_claimed_by    TEXT,
    run_claimed_at    TEXT,
    run_heartbeat_at  TEXT,
    run_completed_at  TEXT,
    run_result_json   TEXT,
    -- v31 (WP D20 QUEUE-ORDER-1a): operator-set queue order. NULL = never
    -- moved, the job queues by its own id (plain FIFO). A moved job carries
    -- an explicit integer key; the claim order is COALESCE(order_key, id),
    -- then id (vault_api/jobs.py, "Queue order").
    order_key         INTEGER,
    -- v34 (WP CAP-503-FIX-1a): why the job is paused or a pause is pending:
    -- 'manual' (operator) or 'client' (the client-priority controller,
    -- vault_api/client_priority.py). NULL reads as manual. Only 'client' is
    -- ever resumed automatically.
    pause_reason      TEXT,
    -- v34 (WP CAP-503-FIX-1a, operator Weg B): 1 = an operator resumed this
    -- job while the runner was held for a client; it runs alongside the
    -- device and is never client-paused. Cleared at every terminal
    -- transition and on a manual pause. NULL = no override.
    client_override   INTEGER
);

-- The job worker polls "give me the oldest queued job" on every tick and the
-- enqueue path asks "does this app already have a queued/running job?" on
-- every POST /v1/prefill. Both would otherwise scan the whole (append-only,
-- ever-growing) jobs table. Schema v2, WP 1.4.
CREATE INDEX IF NOT EXISTS idx_jobs_status_id ON jobs (status, id);
CREATE INDEX IF NOT EXISTS idx_jobs_appid_status ON jobs (appid, status);

-- not_owned_appids() filters finished jobs by status and a finished_at window
-- on every sweep and scheduler pass. Additive (IF NOT EXISTS runs on every
-- init_db), so it needs no schema version bump. NITS-1.
CREATE INDEX IF NOT EXISTS idx_jobs_status_finished ON jobs (status, finished_at);

-- One row per report (full-list snapshot), matching ADR-0002 literally:
-- the agent reports its complete installed-app-ID list every time; vault-api
-- derives additions/removals by diffing the two most recent rows per
-- client_id. appids is a JSON array of ints, e.g. "[440, 730]".
CREATE TABLE IF NOT EXISTS agent_reports (
    client_id   TEXT NOT NULL,
    reported_at TEXT NOT NULL,
    appids      TEXT NOT NULL,
    -- v9 (WP 3.11, ADR-0008): the network address this report arrived FROM,
    -- as seen at the TCP level. The join key between "which machine says it
    -- has these games installed" (this table) and "which address actually
    -- pulled bytes through the cache" (client_cache_stats) -- the event log
    -- knows only addresses, agent reports know only client_ids, and this
    -- column is the only thing connecting them.
    -- NULL when unknown: rows written before v9, and any request whose peer
    -- address the ASGI server did not report. Never guessed, and never
    -- derived from X-Forwarded-For (vault-api is not behind a proxy in this
    -- design, and a trusted-header story is a security decision nobody has
    -- made here).
    source_addr TEXT,
    -- v17 (WP AGENT-FEAT-1): what the agent said about itself in THIS
    -- report: its build version (VER-1 grammar) and its report interval in
    -- seconds (60..86400). NULL when it did not say (agents from before
    -- v17, a one-shot run without --interval); GET /v1/clients then shows
    -- "version unknown" and assumes a 30-minute interval for presence.
    agent_version           TEXT,
    report_interval_seconds INTEGER,
    -- v24 (WP AGENT-ADDR-1): the LAN addresses the agent stated for itself in
    -- THIS report, a JSON array of canonical IP literals (at most 8, no
    -- loopback/link-local). NULL when it stated none (agents from before
    -- v24); correlation then falls back to source_addr unless that is a
    -- forwarding hop (agent_reports.effective_addrs).
    local_addrs             TEXT,
    -- v36 (WP FINISH-API-1c, ADR-0032): the apps whose Steam StateFlags are
    -- not exactly 4 (plainly installed), a JSON array of
    -- {"appid", "state_flags"[, "bytes_total"]}. NULL when the agent stated
    -- none (also every agent from before v36). Raw values: the server decides
    -- what they mean (finish_list.is_unfinished).
    app_states              TEXT
);

CREATE INDEX IF NOT EXISTS idx_agent_reports_client_time
    ON agent_reports (client_id, reported_at DESC);

-- WP 3.2 / ADR-0006 decision 3: LATEST manifest state per (appid, depotid),
-- not a history table -- GC (ADR-0007) and the future staleness comparison
-- only ever need "what does vault-api currently believe this app's depot
-- manifest is", so a newer ingest for the same pair REPLACES the row
-- (vault_api/depot_manifests.py's upsert) rather than adding a new one.
--
-- appid: the app this row is attributed to for THIS mapping (usually the
-- job's own appid, i.e. the .bin filename's originalAppId).
-- containing_appid: the .bin filename's containingAppId -- the shared-depot
-- signal (research doc: e.g. 107100_228980_229002_...bin = app 107100
-- pulling a depot that "belongs" to app 228980). NULL for a cache-stored
-- manifest, which carries no such distinction.
-- manifestid is TEXT, not INTEGER, on purpose: SQLite's INTEGER storage is a
-- signed 64-bit value, and Steam manifest ids are u64 -- a real id CAN
-- exceed 2^63-1 even though every id observed during this project's research
-- (e.g. 3040704736299968944, ~3e18) stayed under it. TEXT never overflows
-- and this column is never used for arithmetic, only equality/lookup.
-- v14 (WP 4h.1) columns, see the SCHEMA_VERSION docstring block above for
-- the full reasoning: first_seen_at is written once at INSERT and never
-- updated again (the observation-window anchor); manifest_changed_at starts
-- equal to first_seen_at and only advances when a re-ingest's manifestid
-- actually differs; observation_count increments on every ingest.
CREATE TABLE IF NOT EXISTS depot_manifests (
    appid               INTEGER NOT NULL,
    containing_appid    INTEGER,
    depotid             INTEGER NOT NULL,
    manifestid          TEXT NOT NULL,
    chunk_count         INTEGER NOT NULL,
    total_bytes         INTEGER NOT NULL,
    recorded_at         TEXT NOT NULL,
    source              TEXT NOT NULL,
    first_seen_at       TEXT NOT NULL,
    manifest_changed_at TEXT NOT NULL,
    observation_count   INTEGER NOT NULL DEFAULT 1,
    PRIMARY KEY (appid, depotid)
);

-- Future GC (ADR-0007) needs "every app's current manifest for this depot"
-- (the shared-depot keep-set is a UNION across apps) -- the PK above only
-- indexes appid-first.
CREATE INDEX IF NOT EXISTS idx_depot_manifests_depotid ON depot_manifests (depotid);

-- WP 3.5: the scheduler's sweep bookkeeping. Exactly ONE row, forced by the
-- CHECK on the primary key -- this is process-wide state ("when did the last
-- sweep run"), not a per-something record, and a table that can only hold one
-- row cannot silently grow a second one that some future query then picks at
-- random. Writers use INSERT ... ON CONFLICT(id) DO UPDATE.
--
-- It lives in the DATABASE rather than in memory for one specific reason
-- (WP 3.5's crash-recovery rule): a restart in the middle of the window must
-- not sweep again immediately. In-memory state would reset to "never swept"
-- on every container restart, turning a crash loop -- or just an operator
-- editing .env a few times -- into a burst of Steam logins.
--
-- last_sweep_at is a UTC 'YYYY-MM-DDTHH:MM:SSZ' string, the same format every
-- other timestamp column in this database uses (jobs.utcnow_iso), so plain
-- string comparison sorts chronologically. The two counters are NULLABLE and
-- are deliberately set back to NULL when a sweep is claimed, then filled in
-- when it finishes: NULL therefore means "that sweep is still running, or the
-- process died part-way through it", which is honest, where a stale count
-- left over from the previous sweep would not be.
CREATE TABLE IF NOT EXISTS schedule_state (
    id                  INTEGER PRIMARY KEY CHECK (id = 1),
    last_sweep_at       TEXT,
    last_sweep_targets  INTEGER,
    last_sweep_enqueued INTEGER
);

-- WP 3.11 / ADR-0008: the cache-event sweep's bookkeeping. Single-row, same
-- CHECK(id = 1) device and the same reasoning as schedule_state above.
--
-- cursor_offset is THE durable contract of this feature: the byte offset in
-- vault-core's event log up to which every line has been read AND its effects
-- committed. It advances in the same transaction that writes those effects, so
-- a process that dies mid-sweep re-reads the batch from the last committed
-- offset instead of losing it (ADR-0008: "each line is read once, a sweep
-- failure re-reads instead of losing data"). It lives in the database for the
-- same reason schedule_state does: in memory it would reset to 0 on every
-- restart and re-ingest the whole file.
--
-- first_sweep_at is not decoration. Bypass detection has to distinguish "this
-- client never appears in the cache log" from "the log has not been running
-- long enough to know", and the age of the feed is the only honest source for
-- that (see routers/clients.py's fail-toward-not-suspecting rule).
--
-- The counters are diagnostics: the *_total ones accumulate across sweeps,
-- the last_* ones describe the most recent sweep only (NULL before the first
-- one). GET /v1/stats reads exactly this row.
--
-- truncate_denied_count / last_truncate_denied_at record when the sweeper
-- CANNOT rotate the file it is contractually responsible for. In the shipped
-- containers it can: since WP SEC-FIX-5 event.log is 101:101 inside a
-- root-only /vault/logs, and vault-api (uid 101) ftruncates it through a
-- verified fd (event_sweep.maybe_truncate). A denial means a deployment that
-- differs (a differently-owned or 0644 log from another writer). That is a
-- fail-soft condition, not an error -- sweeping stays correct because
-- correctness is cursor-based -- but it means the file grows without bound,
-- which an operator has to be able to SEE rather than infer from a full disk.
-- Hence a persisted counter next to the log warnings.
CREATE TABLE IF NOT EXISTS event_sweep_state (
    id                      INTEGER PRIMARY KEY CHECK (id = 1),
    cursor_offset           INTEGER NOT NULL DEFAULT 0,
    first_sweep_at          TEXT,
    last_sweep_at           TEXT,
    last_rotated_at         TEXT,
    lines_read_total        INTEGER NOT NULL DEFAULT 0,
    lines_skipped_total     INTEGER NOT NULL DEFAULT 0,
    last_lines              INTEGER,
    last_skipped            INTEGER,
    last_enqueued           INTEGER,
    last_dropped_by_cap     INTEGER,
    truncate_denied_count   INTEGER NOT NULL DEFAULT 0,
    last_truncate_denied_at TEXT,
    -- How often the sweeper had to step over a region whose "line" was longer
    -- than a whole read batch (4 MiB). Unreachable in normal operation --
    -- nginx bounds the URI field to 300 characters -- so a non-zero value here
    -- means something other than the event log is writing to that file, or it
    -- is corrupt. It is persisted rather than only logged because the
    -- alternative (the pre-review behaviour) was a SILENT PERMANENT STALL:
    -- the sweep re-read the same bytes forever, consumed nothing, and the only
    -- signal was an INFO line that read like progress.
    oversized_skips_total   INTEGER NOT NULL DEFAULT 0,
    last_oversized_at       TEXT,
    -- v23 (WP D15b): st_dev/st_ino of the file the cursor points into.
    -- Only st_ino decides (ZFS does not keep st_dev stable across reboots);
    -- log_dev is stored for diagnostics. A different inode on the next read means the log was replaced
    -- (rename rotation) and the cursor restarts at 0 even when the new file
    -- is already larger than the old offset. NULL until the first sweep
    -- after the upgrade records it.
    log_dev                   INTEGER,
    log_ino                   INTEGER,
    -- v23: rotations the SWEEPER DETECTED (file shrank below the cursor, or
    -- its inode changed) -- not the ones it did itself (last_rotated_at).
    rotations_detected_total  INTEGER NOT NULL DEFAULT 0,
    last_rotation_detected_at TEXT,
    -- v23: when the first sweep wrote into the traffic tiers; the honest
    -- start of every "all" range (NULL = the tiers are still empty).
    traffic_since             TEXT,
    -- v29: when the first sweep wrote into the 1-minute tier (NULL = empty).
    traffic_1m_since          TEXT
);

-- WP 3.11: per-client-address request statistics, one row per address per
-- sweep window (plan §5/§6 "per-client hit stats"). window_at is the sweep's
-- own UTC timestamp, so the row means "what this address did in the lines this
-- sweep consumed" -- NOT a fixed wall-clock bucket.
--
-- Writers use INSERT ... ON CONFLICT DO UPDATE with `col = col + excluded.col`.
-- That is what makes two sweeps landing in the same second merge instead of
-- raising, and it keeps the counters additive, which is the property the
-- crash-recovery story needs: the whole aggregate is applied in the same
-- transaction as cursor_offset, so a re-read batch is never double-counted.
--
-- requests = hits + misses + bypasses + errors, by construction. hits/misses/
-- bypasses count only lines whose HTTP status was 2xx (field 9 of the event
-- log exists precisely so a 403/404/502 is not counted as served traffic);
-- everything else lands in `errors`. bytes_served likewise sums bytes_sent on
-- 2xx lines only, so an error body's bytes never inflate a client's total.
CREATE TABLE IF NOT EXISTS client_cache_stats (
    client_addr  TEXT NOT NULL,
    window_at    TEXT NOT NULL,
    requests     INTEGER NOT NULL DEFAULT 0,
    hits         INTEGER NOT NULL DEFAULT 0,
    misses       INTEGER NOT NULL DEFAULT 0,
    bypasses     INTEGER NOT NULL DEFAULT 0,
    errors       INTEGER NOT NULL DEFAULT 0,
    bytes_served INTEGER NOT NULL DEFAULT 0,
    last_seen    TEXT NOT NULL,
    PRIMARY KEY (client_addr, window_at)
);

-- WP 3.11: which depots are being MISSed, and whether vault-api had a mapping
-- for them at the time. ADR-0008: "misses on unmapped depots are counted but
-- trigger nothing" -- this table is where that counting lands, and it is the
-- operator's answer to "what is my LAN downloading that I have no mapping
-- for". One row per depot (not per sighting), bounded by
-- event_sweep.MAX_DEPOT_MISS_ROWS on a least-recently-seen basis.
CREATE TABLE IF NOT EXISTS depot_miss_stats (
    depotid    INTEGER PRIMARY KEY,
    miss_count INTEGER NOT NULL DEFAULT 0,
    mapped     INTEGER NOT NULL DEFAULT 0,
    first_seen TEXT NOT NULL,
    last_seen  TEXT NOT NULL
);

-- WP 3.11 / ADR-0008: the miss trigger's per-app cooldown, persisted for the
-- same reason every other piece of sweep state is -- an in-memory cooldown
-- resets on restart, and "restart the container" would become "enqueue a
-- prefill for every app that misses in the next batch".
--
-- Written in its own committed transaction immediately AFTER the enqueue it
-- describes (see event_sweep.record_trigger): that ordering is deliberate, so
-- a crash between the two leaves a queued job with no cooldown -- which the
-- queue's own per-app dedupe then absorbs -- rather than a cooldown with no
-- job, which would suppress the trigger for an app nothing is filling.
CREATE TABLE IF NOT EXISTS miss_trigger_state (
    appid             INTEGER PRIMARY KEY,
    last_triggered_at TEXT NOT NULL,
    trigger_count     INTEGER NOT NULL DEFAULT 0
);

-- v35 (WP FINISH-API-1b, ADR-0032): vault_api/finish_list.py. No CHECK on
-- source/state: the PC part of the ADR adds values without a new schema step.
-- next_try_at is also the exactly-once marker: NULL = the outcome of job_id is
-- not counted yet, set = it failed, was counted, and this is the earliest
-- retry. first_started_at is used by the PC part only (its daily cap).
-- job_id is no foreign key: deleting the history deletes jobs, not this row.
CREATE TABLE IF NOT EXISTS finish_list (
    appid            INTEGER PRIMARY KEY,
    source           TEXT NOT NULL,
    state            TEXT NOT NULL,
    added_at         TEXT NOT NULL,
    closed_at        TEXT,
    attempts         INTEGER NOT NULL DEFAULT 0,
    next_try_at      TEXT,
    job_id           INTEGER,
    first_started_at TEXT
);

-- GET /v1/clients aggregates a client's statistics across every address it has
-- reported from; retention prunes per address. Both are address-keyed scans of
-- a table that grows one row per active address per sweep.
CREATE INDEX IF NOT EXISTS idx_client_cache_stats_addr
    ON client_cache_stats (client_addr, window_at DESC);

-- Retention drops the least-recently-seen depots; GET /v1/stats lists the most
-- recently seen ones. Both sort by last_seen.
CREATE INDEX IF NOT EXISTS idx_depot_miss_stats_last_seen
    ON depot_miss_stats (last_seen);

-- WP 3.13: generic webhook notifications. One row per client_id, holding the
-- LAST bypass_suspected verdict the cache-event sweep computed for it. This
-- is not user-facing state -- GET /v1/clients recomputes bypass_suspected
-- fresh on every request, same as before this table existed -- it exists
-- purely so a sweep can detect a client NEWLY flipping to bypass_suspected
-- (the only moment worth a webhook) instead of a client that has been
-- flagged for days firing again on every sweep tick. Populated only when
-- VAULT_WEBHOOK_URL is set and 'client.bypass_suspected' is one of the
-- configured VAULT_WEBHOOK_EVENTS -- an installation that never asked for
-- this webhook never gets a row here.
CREATE TABLE IF NOT EXISTS client_bypass_state (
    client_id        TEXT PRIMARY KEY,
    bypass_suspected INTEGER NOT NULL DEFAULT 0,
    updated_at       TEXT NOT NULL
);

-- WP 3.9 / ADR-0006 decision 4: the third-party manifest oracle's own
-- storage. THIRD-PARTY CLAIMS LIVE HERE AND NOWHERE ELSE -- nothing in
-- vault_api/oracle.py writes to depot_manifests, which stays vault-api's
-- first-hand record of manifests it parsed itself. Every row additionally
-- carries a `source` provenance tag naming the oracle that produced it, so a
-- future second oracle cannot be confused with this one.
--
-- One row per app: when it was last asked, and the public branch's build id
-- (operator information -- nothing branches on the build id).
-- v22 (WP TOOL-APPS-2a): app_type is the oracle's common.type mapped onto
-- vault_api/app_classification.py's vocabulary, parent_appid its
-- common.parent, name its common.name (display text, capped); NULL when the
-- answer did not carry them (and on every row stored before v22).
CREATE TABLE IF NOT EXISTS oracle_app_state (
    appid        INTEGER PRIMARY KEY,
    buildid      TEXT,
    checked_at   TEXT NOT NULL,
    source       TEXT NOT NULL,
    depot_count  INTEGER NOT NULL,
    branch_count INTEGER NOT NULL,
    app_type     TEXT,
    parent_appid INTEGER,
    name         TEXT
);

-- v22 (WP TOOL-APPS-2a): the content packages one oracle answer names for
-- its app: extended.listofdlc plus every depot's dlcappid. Same snapshot
-- semantics and provenance tag as oracle_branch_manifests; display data only
-- (vault_api/app_classification.py), never read by GC or deletion.
CREATE TABLE IF NOT EXISTS oracle_dlc_links (
    appid       INTEGER NOT NULL,
    dlc_appid   INTEGER NOT NULL,
    recorded_at TEXT NOT NULL,
    source      TEXT NOT NULL,
    PRIMARY KEY (appid, dlc_appid)
);

-- One row per (app, depot, OPEN branch). Password-protected branches are
-- never inserted at all (vault_api/oracle.py drops them at validation time):
-- their manifests are encrypted and uncoverable, so a gid that is absent from
-- this table cannot leak into a GC keep set through a forgotten WHERE clause.
-- `manifestid` is TEXT for the same reason depot_manifests.manifestid is:
-- Steam gids are u64 and SQLite's INTEGER storage is signed 64-bit.
--
-- Snapshot semantics: a refresh DELETEs the app's rows and re-inserts them in
-- one transaction, so a branch that disappeared upstream stops protecting
-- chunks instead of lingering forever.
CREATE TABLE IF NOT EXISTS oracle_branch_manifests (
    appid       INTEGER NOT NULL,
    depotid     INTEGER NOT NULL,
    branch      TEXT NOT NULL,
    manifestid  TEXT NOT NULL,
    recorded_at TEXT NOT NULL,
    source      TEXT NOT NULL,
    PRIMARY KEY (appid, depotid, branch)
);

-- GC asks "every open-branch manifest for THIS DEPOT, whichever app recorded
-- it" (a shared depot's beta chunks belong to the depot, not to one app) --
-- the appid-first primary key above does not serve that direction.
CREATE INDEX IF NOT EXISTS idx_oracle_branch_manifests_depotid
    ON oracle_branch_manifests (depotid);

-- v30 (WP D23 LIBRARY-META-1a): durable per-app metadata for the library
-- filters, kept apart from depot_app_map and oracle_app_state (it is display
-- data only: nothing in GC, deletion or the update check reads it).
-- Flags are 0/1 once a fetch succeeded; the whole row's absence means
-- "unknown". A column that is NULL on an existing row means "that answer did
-- not carry it" (e.g. no review figure yet), never "false". description,
-- developer and release_date are reserved for the optional store fill
-- (LIBRARY-META-1d) and stay NULL here. fail_count / next_try_at back off a
-- failing app so one bad id cannot be re-asked every night.
CREATE TABLE IF NOT EXISTS app_meta (
    appid          INTEGER PRIMARY KEY,
    flag_single    INTEGER,
    flag_multi     INTEGER,
    flag_coop      INTEGER,
    flag_vr        INTEGER,
    review_percent INTEGER,
    review_score   INTEGER,
    release_year   INTEGER,
    description    TEXT,
    developer      TEXT,
    release_date   TEXT,
    fetched_at     TEXT,
    source         TEXT,
    fail_count     INTEGER NOT NULL DEFAULT 0,
    next_try_at    TEXT
);

CREATE INDEX IF NOT EXISTS idx_app_meta_review_percent ON app_meta (review_percent);
CREATE INDEX IF NOT EXISTS idx_app_meta_release_year ON app_meta (release_year);

CREATE TABLE IF NOT EXISTS app_meta_genres (
    appid    INTEGER NOT NULL,
    genre_id INTEGER NOT NULL,
    PRIMARY KEY (appid, genre_id)
);

CREATE INDEX IF NOT EXISTS idx_app_meta_genres_genre ON app_meta_genres (genre_id);

-- v32 (WP D19-1a): the EXPECTED depots of a game that was never downloaded,
-- from one oracle answer fetched when a card was opened
-- (vault_api/depot_preview.py). An expectation, not an observation: never
-- merged into depot_app_map, never read by GC or deletion. `outcome` is
-- 'ok' | 'failed'; `fetched_at` drives the TTL. No column records who opened
-- the card.
CREATE TABLE IF NOT EXISTS depot_preview_state (
    appid      INTEGER PRIMARY KEY,
    outcome    TEXT NOT NULL,
    fetched_at TEXT NOT NULL,
    source     TEXT NOT NULL
);

-- One row per depot of the public branch. `manifest` = 0 for a depot without
-- a public manifest (DLC depots), whose sizes are NULL.
CREATE TABLE IF NOT EXISTS depot_preview (
    appid          INTEGER NOT NULL,
    depotid        INTEGER NOT NULL,
    manifest       INTEGER NOT NULL,
    size_bytes     INTEGER,
    download_bytes INTEGER,
    dlcappid       INTEGER,
    PRIMARY KEY (appid, depotid)
);

-- v33 (WP D19-1c): store details of a game card, from one appdetails and one
-- appreviews answer fetched when the card was opened
-- (vault_api/store_details.py). Third-party text, stored ALREADY sanitised
-- (tags stripped, length-capped) and rendered as plain text. `outcome` is
-- 'ok' | 'none' (store knows no such app: removed, region-locked, age-gated)
-- | 'failed'; `fetched_at` drives the TTL. `genres`, `developers` and
-- `modes` are JSON arrays of strings. No column records who opened the card.
CREATE TABLE IF NOT EXISTS store_details (
    appid           INTEGER PRIMARY KEY,
    outcome         TEXT NOT NULL,
    fetched_at      TEXT NOT NULL,
    description     TEXT,
    genres          TEXT,
    developers      TEXT,
    release_date    TEXT,
    modes           TEXT,
    review_summary  TEXT,
    review_positive INTEGER,
    review_negative INTEGER
);

-- WP 4a.6r / ADR-0004 addendum: opt-in Steam Web API relay (GetOwnedGames /
-- GetPlayerSummaries) for the web UI, which cannot call the Steam Web API
-- itself (no CORS headers on Valve's side). Exactly one row, forced by the
-- CHECK on the primary key -- there is one relay key for the whole vault, not
-- one per web-UI user. NEVER a password: this is a revocable, READ-SCOPED Web
-- API key the operator generates on Valve's site and enters once in the web
-- UI's settings (vault_api/steam_relay.py has the validator and the
-- boundaries). Cleared by DELETE /v1/steam/key; GET /v1/steam/key never
-- returns the value, only whether one is configured and its last 4 chars.
CREATE TABLE IF NOT EXISTS steam_relay_key (
    id         INTEGER PRIMARY KEY CHECK (id = 1),
    api_key    TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

-- Settings-API work package (ADR-0009): persisted overrides for a small,
-- named set of env-backed settings. One row per OVERRIDDEN key -- there is
-- no row for a key that has never been PATCHed, and DELETE (a PATCH with
-- `null`) removes the row entirely rather than storing a tombstone, which is
-- what makes "revert to the env value or built-in default" a plain absence
-- check instead of a NULL check. `value` is TEXT in the SAME string grammar
-- the corresponding VAULT_* env var would use (e.g. "180", "09:00-17:00",
-- "job.done,job.error") -- vault_api/settings_store.py validates a write
-- with the identical parser vault_api/config.py applies to the env var at
-- startup, so a value can never reach this table without already being
-- something the rest of the app can consume. `updated_at` is an ordinary UTC
-- 'YYYY-MM-DDTHH:MM:SSZ' timestamp, the same format every other timestamp
-- column in this database uses -- an audit breadcrumb ("when was this last
-- changed"), not something any read path branches on.
CREATE TABLE IF NOT EXISTS settings (
    key        TEXT PRIMARY KEY,
    value      TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

-- WP VER-2: vault-runner presence. One row per runner PROCESS (runner_id is
-- prefill_runner.make_runner_id(): hostname:pid:random), upserted by that
-- process about every 30 s whether or not it owns a job; rows not seen for a
-- day are pruned by the next write. Read only by GET /v1/about, which shows
-- the freshest row. build_version/build_commit/steamprefill_version hold what
-- the runner's own image says (vault_api.reported_identity /
-- steamprefill_version: a valid value, 'invalid', or NULL for "not baked"),
-- and vault-api validates them again on read. Timestamps use the one UTC
-- format of this database (jobs.TIMESTAMP_FORMAT).
-- WP API-FIX-5 (schema v18): real cover art per app, from Steam's store item
-- lookup (IStoreBrowseService/GetItems on api.steampowered.com, no key).
-- Written only by vault_api/cover_art.py's background refresher; read by
-- GET /v1/games[/{appid}] as `cover_url`. `cover_url` is NULL unless it passed
-- cover_art.valid_cover_url (https on shared.akamai.steamstatic.com or
-- cdn.akamai.steamstatic.com), and it is validated again on read.
-- `outcome` is 'found', 'none' (Steam has no cover for it) or 'failed' (the
-- lookup itself failed; a URL found earlier is kept). `attempts` counts
-- consecutive failures and drives the backoff; `next_check_at` (UTC, the one
-- timestamp format of this database) is when the refresher asks again.
-- No foreign key: an app row is never deleted, and a stray row is harmless.
CREATE TABLE IF NOT EXISTS app_cover_art (
    appid         INTEGER PRIMARY KEY,
    cover_url     TEXT,
    outcome       TEXT NOT NULL,
    attempts      INTEGER NOT NULL DEFAULT 0,
    checked_at    TEXT NOT NULL,
    next_check_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_app_cover_art_next_check
    ON app_cover_art (next_check_at);

-- WP D10 COVER-CACHE-1 (schema v21): cover images stored by vault-api in
-- <data dir>/covers/<appid>.img (vault_api/cover_cache.py). sha256,
-- content_type and size_bytes describe the stored file and are NULL while
-- none is stored; source_url is the cover_url it was downloaded from (a
-- different current cover_url means "download again"). attempts and
-- next_try_at are the download backoff. Served by GET /v1/covers/{appid}/
-- {signature}; the file's hash is checked on every read.
CREATE TABLE IF NOT EXISTS app_cover_file (
    appid        INTEGER PRIMARY KEY,
    source_url   TEXT,
    sha256       TEXT,
    content_type TEXT,
    size_bytes   INTEGER,
    stored_at    TEXT,
    attempts     INTEGER NOT NULL DEFAULT 0,
    next_try_at  TEXT
);

-- WP TOOL-APPS-2a (schema v22, ADR-0022 §1): which tracked app is a content
-- package of which game, and a fallback display name. Written only by the
-- background cover refresher (vault_api/app_classification.py). One row per
-- (app, source) -- 'store' (Steam's store item lookup) or 'steamcmd_api'
-- (the manifest oracle's stored answers) -- each holding only what that
-- source said, so provenance is per field; GET /v1/games merges them on
-- read, store first. app_type is the source's OWN type for the app (one
-- normalised lowercase vocabulary or NULL); linked = 1 when a cached
-- parent's listofdlc/dlcappid names the app (an inferred dlc, kept apart);
-- parent_appid is the RAW parent (nesting, cycles and tool apps are
-- resolved on read); name is capped plain text, shown only when apps.name
-- is empty and never copied into apps. Display data: nothing that
-- prefills, collects or deletes reads it.
CREATE TABLE IF NOT EXISTS app_classification (
    appid        INTEGER NOT NULL,
    source       TEXT NOT NULL,
    app_type     TEXT,
    parent_appid INTEGER,
    linked       INTEGER NOT NULL DEFAULT 0,
    name         TEXT,
    checked_at   TEXT,
    PRIMARY KEY (appid, source)
);

-- WP UPD-1: bookkeeping of the always-on update check. Single row, the same
-- CHECK(id = 1) device and claim-then-work rule as schedule_state, but a
-- SEPARATE row on purpose: the check runs whether the window is open or
-- closed (and on manual demand), so it must not share (and consume) the
-- prefill sweep's interval.
-- last_check_at is a UTC 'YYYY-MM-DDTHH:MM:SSZ' string stamped when a check
-- (scheduled or manual, see last_check_trigger) is CLAIMED; the counters,
-- last_check_finished_at and last_check_outcome are NULL while a check is in
-- flight (or the process died in one) and filled in when it finishes. v20
-- added the trigger, finish and outcome columns (ALTER step for v19).
CREATE TABLE IF NOT EXISTS update_check_state (
    id                      INTEGER PRIMARY KEY CHECK (id = 1),
    last_check_at           TEXT,
    last_check_apps         INTEGER,
    last_check_ok           INTEGER,
    last_check_stale        INTEGER,
    last_check_trigger      TEXT,
    last_check_finished_at  TEXT,
    last_check_outcome      TEXT
);

-- WP D15b (schema v23): event-log traffic statistics in three retention
-- tiers, bucketed by the EVENT time of each line (not the sweep time, unlike
-- client_cache_stats). tier is '5m', '1h' or '1d' (v29 adds '1m', see
-- vault_api/traffic.py; the column is free text); bucket_at is the UTC
-- start of the bucket ('YYYY-MM-DDTHH:MM:SSZ'). Every batch is folded into
-- ALL three tiers additively in the same transaction that advances the
-- event-sweep cursor, so each tier is complete for its retention on its own
-- (exactly-once, like client_cache_stats) and late lines land in the right
-- bucket of every tier. Retention (vault_api/traffic.py): 5m rows 48 h, 1h
-- rows 30 days, 1d rows forever. hits/misses/bypasses/bytes count 2xx lines
-- only; errors counts the rest; hit_bytes is what the cache served from
-- disk ("saved"), miss_bytes what it fetched upstream while serving.
CREATE TABLE IF NOT EXISTS client_traffic (
    tier         TEXT NOT NULL,
    bucket_at    TEXT NOT NULL,
    client_addr  TEXT NOT NULL,
    requests     INTEGER NOT NULL DEFAULT 0,
    hits         INTEGER NOT NULL DEFAULT 0,
    misses       INTEGER NOT NULL DEFAULT 0,
    bypasses     INTEGER NOT NULL DEFAULT 0,
    errors       INTEGER NOT NULL DEFAULT 0,
    bytes_served INTEGER NOT NULL DEFAULT 0,
    hit_bytes    INTEGER NOT NULL DEFAULT 0,
    miss_bytes   INTEGER NOT NULL DEFAULT 0,
    last_seen    TEXT NOT NULL,
    PRIMARY KEY (tier, client_addr, bucket_at)
);
CREATE INDEX IF NOT EXISTS idx_client_traffic_bucket
    ON client_traffic (tier, bucket_at);

-- WP D15b (v23): the same tiers per (client address, depot) for served lines
-- that carry a depot id -- "what is this client loading" (depot -> app via
-- depot_app_map at read time, so a mapping learned later still applies).
CREATE TABLE IF NOT EXISTS client_depot_traffic (
    tier         TEXT NOT NULL,
    bucket_at    TEXT NOT NULL,
    client_addr  TEXT NOT NULL,
    depotid      INTEGER NOT NULL,
    requests     INTEGER NOT NULL DEFAULT 0,
    bytes_served INTEGER NOT NULL DEFAULT 0,
    hit_bytes    INTEGER NOT NULL DEFAULT 0,
    last_seen    TEXT NOT NULL,
    PRIMARY KEY (tier, client_addr, depotid, bucket_at)
);
CREATE INDEX IF NOT EXISTS idx_client_depot_traffic_bucket
    ON client_depot_traffic (tier, bucket_at);

-- WP D15b (v23): server-wide sums per bucket plus the two values that are
-- NOT sums and therefore cannot be derived from coarser rows later:
-- peak_bucket_bytes (the largest 5-minute total inside this bucket -> peak
-- speed) and active_buckets (how many 5-minute buckets inside it carried
-- traffic -> average speed while loading). Maintained at write time.
CREATE TABLE IF NOT EXISTS server_traffic (
    tier              TEXT NOT NULL,
    bucket_at         TEXT NOT NULL,
    requests          INTEGER NOT NULL DEFAULT 0,
    hits              INTEGER NOT NULL DEFAULT 0,
    misses            INTEGER NOT NULL DEFAULT 0,
    bypasses          INTEGER NOT NULL DEFAULT 0,
    errors            INTEGER NOT NULL DEFAULT 0,
    bytes_served      INTEGER NOT NULL DEFAULT 0,
    hit_bytes         INTEGER NOT NULL DEFAULT 0,
    miss_bytes        INTEGER NOT NULL DEFAULT 0,
    peak_bucket_bytes INTEGER NOT NULL DEFAULT 0,
    active_buckets    INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (tier, bucket_at)
);

-- v25 (WP CACHE-COMPLETE-1a): per (app, depot) completeness against the
-- current build's manifest, written by the update check, read by GET
-- /v1/games. Replaced per app in one transaction; see
-- vault_api/cache_completeness.py for the formula and every status value.
-- manifestid is TEXT for the same u64 reason as depot_manifests.manifestid.
CREATE TABLE IF NOT EXISTS cache_completeness (
    appid             INTEGER NOT NULL,
    depotid           INTEGER NOT NULL,
    manifestid        TEXT,
    status            TEXT NOT NULL,
    source            TEXT,
    expected_bytes    INTEGER,
    present_bytes     INTEGER,
    chunk_count       INTEGER,
    missing_chunks    INTEGER,
    mismatched_chunks INTEGER,
    checked_at        TEXT NOT NULL,
    PRIMARY KEY (appid, depotid)
);

-- WP D15-NAMES (schema v26): a name the operator gave a client. key_type
-- 'ip' = key is a canonical IP literal (client_names.canonical_ip), the form
-- agent_reports.effective_addrs and the event log use; 'mac' is reserved for
-- MAC-keyed names once an agent reports MACs (the API refuses it today).
-- A name follows the ADDRESS, not an agent's client_id: GET /v1/clients and
-- GET /v1/clients/overview resolve it per client (client_names.py).
CREATE TABLE IF NOT EXISTS client_names (
    key_type   TEXT NOT NULL CHECK (key_type IN ('ip', 'mac')),
    key        TEXT NOT NULL,
    name       TEXT NOT NULL,
    updated_at TEXT NOT NULL,
    PRIMARY KEY (key_type, key)
);

-- WP D15-RUNNER (schema v27): runner identity in the cache log
-- (vault_api/runner_identity.py). runner_marks: one row per token the prefill
-- runner issued before sending GET /steamhangar/runner-mark/<token> through
-- vault-core; the sweep consumes a token on its first valid marker line.
CREATE TABLE IF NOT EXISTS runner_marks (
    token         TEXT PRIMARY KEY,
    issued_at     TEXT NOT NULL,
    runner_id     TEXT,
    consumed_at   TEXT,
    consumed_addr TEXT
);
CREATE INDEX IF NOT EXISTS idx_runner_marks_issued
    ON runner_marks (issued_at);

-- runner_address_periods: per accepted marker address, the first and last
-- marker of one continuous period (a gap longer than runner_identity.HOLD
-- opens a new row). Kept forever: the daily traffic tier is too.
CREATE TABLE IF NOT EXISTS runner_address_periods (
    id              INTEGER PRIMARY KEY AUTOINCREMENT,
    addr            TEXT NOT NULL,
    first_marked_at TEXT NOT NULL,
    last_marked_at  TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_runner_address_periods_addr
    ON runner_address_periods (addr, last_marked_at);

CREATE TABLE IF NOT EXISTS runner_presence (
    runner_id            TEXT PRIMARY KEY,
    build_version        TEXT,
    build_commit         TEXT,
    steamprefill_version TEXT,
    started_at           TEXT NOT NULL,
    last_seen            TEXT NOT NULL
);

-- WP UPD-FIX-1 (schema v28): one-time maintenance steps that need runtime
-- settings and therefore cannot run inside init_db (which only knows the
-- database path). One row per finished step; the first user is
-- manifest_ingest.repair_recorded_manifests.
CREATE TABLE IF NOT EXISTS maintenance_steps (
    name    TEXT PRIMARY KEY,
    done_at TEXT NOT NULL
);
