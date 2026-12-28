# ADR-0034: Launcher-neutral game identity (`game_id`)

Status: Accepted 2026-12-28 (scope decided by the operator, Q20-5 Weg A)

Date: 2026-12-28

Related: ADR-0001 (path mirror), ADR-0003 (depot mapping), ADR-0020 (:443
passthrough), ADR-0021 (one upstream pool and cap), ADR-0029 (versions),
ADR-0032 (schema 35 and 36), `docs/planning/v0.2.0.md` section 3.5, roadmap
entry D17.

File references are to the v0.2.0 branch at schema 36. `api:` stands for
`api/vault_api/`, `routers:` for `api/vault_api/routers/`, `app:` for
`app/app/src/main/java/dev/steamvault/app/`.

## Context

Every game is a Steam app id, a number, in the database (`api:db.py:359`,
`:384`), the API and both apps. After 1.0.0 other launchers may follow (D17),
and their ids are not all numbers. The contract freezes with 1.0.0, so the
identity changes now, additively: no installed app may break.

Facts this rests on:

- The app ignores unknown response fields (`app:net/VaultJson.kt`); a missing
  or null `appid` breaks it.
- Request bodies refuse unknown fields (`routers:jobs.py:46`), so a 0.1.x
  server answers `game_ids` with 422, even when its value is null.
- The web UI is served by vault-api and always matches it. The Android app
  can meet an older server.

## Decision

### 1. Grammar

```
game_id   = launcher ":" id
launcher  = [a-z][a-z0-9-]{0,15}
id        = [A-Za-z0-9._-]{1,128}
```

- ASCII only, the whole string must match, case-sensitive, no trimming and no
  normalising. At most 145 characters. Two games are the same exactly when the
  strings are equal.
- The only launcher accepted now is `steam`. Its id is narrower:
  `[1-9][0-9]{0,9}` and at most 4294967295 (`MAX_UINT32`,
  `api:agent_reports.py:76`). So `steam:0570`, `steam:0`, `Steam:570` and
  `steam:+570` are refused; every game has one spelling.
- Reserved, never a launcher name: `depot` and `tmp` (see section 7).
- `game_id` is never used as a file or folder name: the colon is not allowed
  on Windows, and `.` and `..` are valid ids.

**Opaque for clients.** A client compares, stores and returns it, and never
takes it apart to get an app id. For Steam functions it uses the `appid` next
to it. One helper per client may build `steam:<appid>`, for the cases in
section 9; the app's request encoder there is the only other exception.

**One parser, one formatter** in `api:validation.py`. The parser takes a
string and returns the Steam app id as `int`; all code behind the routers
keeps working with that number. The formatter returns `f"steam:{appid}"` and
never raises on a stored number.

### 2. Responses

Every object that names one Steam game by `appid` in the routers games, jobs,
cache, clients and traffic also gets `game_id: str`. Where `parent_appid`
exists, `parent_game_id: str | null` is next to it, null exactly when
`parent_appid` is null. `appid` stays required and is documented as
Steam-only. No existing field changes its name, type or meaning.

Complete list, from all response models in this tree:

| Model | Reference | Route | `game_id` |
|---|---|---|---|
| `GameSummary` | `routers:games.py:160` | `GET /v1/games` | yes, plus `parent_game_id` |
| `GameDetail` | `routers:games.py:498` | `GET /v1/games/{..}` | yes, plus `parent_game_id` |
| `PrefillJobRef` | `routers:jobs.py:52` | the four `POST /v1/prefill...` | yes |
| `JobSummary` | `routers:jobs.py:61` | `GET /v1/jobs` | yes |
| `JobDetail` | `routers:jobs.py:115` | `GET /v1/jobs/{job_id}` | yes, inherited |
| `TopConsumerOut` | `routers:cache.py:45` | `GET /v1/cache/summary` | yes |
| `CacheDeletionOut` | `routers:cache.py:211` | `DELETE /v1/cache/{..}` | yes |
| `DeleteMemberOut` | `routers:cache.py:182` | same, `members[]` | yes |
| `KeptChildOut` | `routers:cache.py:198` | same and `delete-plan`, `kept_children[]` | yes |
| `DeletePlanOut` | `routers:cache.py:833` | `GET /v1/cache/{..}/delete-plan` | yes |
| `PlanMemberOut` | `routers:cache.py:807` | same, `members[]` | yes |
| `BlockingJobOut` | `routers:cache.py:826` | same, `blocked_by[]` | yes |
| `GcJobRef` | `routers:cache.py:962` | `POST /v1/cache/{..}/gc` | yes |
| `RepairOut` | `routers:cache.py:1103` | `POST /v1/cache/{..}/repair` | yes |
| `JobThroughputOut` | `routers:traffic.py:259` | `GET /v1/throughput`, `jobs[]` | yes |
| `LoadingJobOut` | `routers:traffic.py:339` | `GET /v1/throughput` and `/live`, `loading_sources[].job` | yes |
| `LoadingAppOut` | `routers:traffic.py:502` | `loading_sources[].apps[]`; `GET /v1/clients/overview`, `loading_now` and `live_now` | yes |
| `RecentAppOut` | `routers:traffic.py:518` | `GET /v1/clients/overview`, `recent_apps[]` | yes |
| `MappingUpsertResponse`, `MappingEntry` | `routers:mapping.py:50`, `:55` | `/v1/mapping` | no, Steam function |
| `OracleViewOut`, `OracleRefreshOut`, `DepotPreviewOut` | `routers:oracle.py:63`, `:79`, `:145` | `/v1/oracle/{appid}...` | no, Steam function |
| `PreviewDlcDepotOut` (`dlcappid`) | `routers:oracle.py:140` | `/v1/oracle/{appid}/preview` | no, Steam function |
| `OwnedGameOut` | `routers:steam.py:93` | `GET /v1/steam/owned-games` | no, Steam function |
| `StoreDetailsOut` | `routers:store_details.py:30` | `GET /v1/store/{appid}/details` | no, Steam function |

`ClientOut` (`routers:clients.py:115`) names no game, only `app_count`. rc25
added no response field with an app id: its `app_states` is request-only
(`routers:agent.py:102`).

**Bare number lists stay numbers and get no twin.** They hold Steam facts
(depots, agent reports of Steam games, "not owned" from SteamPrefill):

| Field | Where |
|---|---|
| `shared_with_uncached`, `shared_with`, `recorded_only` | `DeletedDepotOut`, `SkippedSharedDepotOut`, `PlannedDepotOut` (`routers:cache.py:136`, `:151`, `:816`) |
| `owners` | `PlannedDepotOut` |
| `installed_appids` | `ClientActivityOut` (`routers:traffic.py:547`) |
| `added`, `removed` | `InstalledReportResponse` (`routers:agent.py:161`) |
| `server_members`, `confirmed_members` | 409 body of the grouped delete (`routers:cache.py`, `delete_cached_app`) |
| header `X-Skipped-Not-Owned` | `POST /v1/prefill/verify`, `/incomplete` (`routers:jobs.py:417`) |

A client that looks one of them up in a list keyed by `game_id` uses its
`steam:<appid>` helper. The outgoing webhook (`api:webhooks.py:447`) and log
lines keep `appid` too.

*For LP-2:* pydantic computed fields on two small base classes (one with
`appid`, one adding `parent_appid`) cover all rows without touching the places
that build the objects. Checked with the pinned versions: they also appear
with `response_model_exclude_unset`, which `DELETE /v1/cache/{..}` uses, and
after `model_copy`. The plain delete answer therefore gains exactly one field.
The test walks the response models of all routes, nested ones included: a
model with `appid` has `game_id`, one with `parent_appid` has
`parent_game_id`, except an allowlist equal to the "no" rows above.
`PreviewDlcDepotOut` has only `dlcappid`, so the walk does not meet it and it
is not in the allowlist; a second assertion pins that no other model has a single
app id under another name (lists are in the table above).
The walk must resolve forward references
(`LoadingSourceOut.apps` names `LoadingAppOut` before it is defined): read the
types from pydantic's `model_fields`, not from the raw annotations.

### 3. Request bodies

`POST /v1/prefill` and `POST /v1/prefill/verify` (shared `PrefillRequest`,
`routers:jobs.py:43`) take one of:

```json
{"game_ids": ["steam:570", "steam:440"]}
{"appids": [570, 440]}
```

- Exactly one of the two. An explicit null counts as not given. Both, or
  neither: 422. An empty list: 422, as today.
- `game_ids` holds JSON strings in the full form. `"570"` and `570` in it are
  refused.
- `appids` keeps accepting numeric strings, but gets the upper limit of
  `game_ids`: an entry above 4294967295 is 422 (`less_than_equal`). Changed on
  2026-12-28 (API-APPID-MAX-1): without a limit a number beyond 64 bits was a
  500, and one above 32 bits got a row whose `game_id` the paths refuse. Only
  these two bodies have it (`PrefillAppId` in `api:validation.py`); `AppId`,
  which the Steam functions of section 6 use, is unchanged.
- One bad entry refuses the whole request; nothing is queued. Order,
  duplicates, dedupe and the tool-app refusal are the same for both forms, so
  equal ids give equal answers.
- `/v1/prefill/cached` and `/v1/prefill/incomplete` take no body; unchanged.

### 4. Paths and `members`

Accepted in the path: `steam:570` or `570`, for

- `GET /v1/games/{..}`
- `DELETE /v1/cache/{..}`
- `GET /v1/cache/{..}/delete-plan`
- `POST /v1/cache/{..}/gc`
- `POST /v1/cache/{..}/repair`

`570` follows the Steam id rule of section 1. The path parameter keeps its
name `appid` in code (it is part of the 422 body, `loc`).

- **Encoding:** `steam:570`, `steam%3A570` and `steam%3a570` are the same
  request; the server decodes before routing. No character of the id grammar
  needs encoding, and there is no slash. An encoded slash (`%2F`) is decoded
  too and then separates path segments; it is never part of an id.
- **Building URLs:** always from the absolute path. `steam:570` alone,
  resolved as a relative link, reads as a URL with the scheme `steam`.
- **Route conflicts:** none. The only fixed sibling is
  `GET /v1/cache/summary`, and `GET /v1/cache/{..}` does not exist. `summary`
  is not a valid id, so `DELETE /v1/cache/summary` stays 422. Later fixed
  siblings below `/v1/games/` or `/v1/cache/` must contain a letter and no
  colon, and be declared before the parameter route.
- **`members`** (`routers:cache.py`, `_parse_members`): each comma-separated
  entry may have either form, mixed or not; `steam:570,570` is one member. The
  comma is not in the grammar. The entry limit and the comparison with the
  server's own set are unchanged. The web's `URLSearchParams` writes the colon
  as `%3A`; the largest possible list (1024 entries) is then a URL of about
  21.5 KB instead of 13 KB, which the server accepts (checked), so the client
  needs no special encoding. Real groups are far smaller.

*For LP-3:* a `BeforeValidator` on an `int` path parameter does this and
leaves the handlers alone (checked: all three spellings reach the handler as
570).

### 5. Error codes

| Case | Answer |
|---|---|
| Malformed id in path or `game_ids` | 422, `detail[].type` = `game_id_invalid` |
| Well-formed, launcher other than `steam` | 422, `detail[].type` = `game_id_launcher` |
| `game_ids` and `appids`: both or neither | 422, `detail[].type` = `game_ids_or_appids` |
| Bad entry in `members` | 422 with a string `detail`, as today |
| Valid id, unknown game or no depots | 404, as today |
| Tool app; active job; changed members | 422; 409; 409, as today |

Well-formed means that the general grammar of section 1 matches; `steam:abc`
is `game_id_invalid`. A non-string in `game_ids` may keep pydantic's own type.
Clients decide by the status code; the type is for logs and tests. Existing
`detail` texts stay, except the two that describe the `members` format
(`routers:cache.py:281` and `:294`): they name both forms and
`members[].game_id`.

Some odd inputs change, none sent by our clients:

- `GET /v1/games/0` (and negative numbers) answered 404 and is now 422.
- Numbers above 4294967295 in paths, `members` and `appids` are now 422.
- Spellings that only Python's `int()` accepts (`0570`, `+570`) are now 422 in
  paths, and leading zeros also in `members`.

### 6. What stays Steam-only

Unchanged in path, body and answer: `/v1/oracle`, `/v1/store`, `/v1/mapping`,
`/v1/steam`, `/v1/covers` (also its signature check in `api:body_guard.py`),
`POST /v1/agent/installed` including `app_states`, `sort=appid`, webhooks, and
all settings. They take `appid`; `steam:570` is refused there as today. The
agent does not change.

### 7. Rules for later launchers (text, no code now)

- **Listing rule.** A game, job or traffic entry of another launcher is only
  returned to a client that asked for that launcher in the same request.
  Without asking, every list holds Steam entries only and every entry has
  `appid`. How a client asks (a query parameter) is decided in D17; an older
  server ignores an unknown query parameter and returns Steam only. The rule
  covers single objects too, for example `loading_sources[].job`. Totals in
  bytes may include other launchers. v0.2.0 needs no filter, because no such
  row can exist.
- **Cache rule.** Content of another launcher goes to
  `/vault/cache/<launcher>/`, never below `depot/`. GC and the event sweep
  only accept `depot/<id>/chunk/` (`api:gc.py`, `api:event_sweep.py`), so a
  sibling folder is safe from them. This is why `depot` can never be a
  launcher name; `tmp` cannot either, because vault-core answers 404 for
  everything below `/tmp/` (`core/docker/nginx.conf.template:892`). Steam
  content stays in `depot/`; `/vault/cache/steam/` is not
  used. The total in `GET /v1/cache/summary` counts depots only
  (`api:sizes.py:501`), so the package that adds a sibling must also count it.
- **Front door.** vault-core stays the only listener on :80 and :443 of the
  vault address (`core/docker/nginx.conf.template:596`, `:1045`) and
  dispatches by Host or SNI. A second cache for some launchers may only sit
  behind it, so the rate and connection caps (ADR-0015, ADR-0021) cover
  everything.

### 8. Schema step (LP-4)

`launcher TEXT NOT NULL DEFAULT 'steam'` in `apps` and `jobs`, in `_DDL` for
new files and as a guarded `ALTER TABLE ... ADD COLUMN` for existing ones.

- **Number:** 37 today (`SCHEMA_VERSION = 36`, `api:db.py:352`); LP-4 takes
  the next free one when it is merged.
- **`jobs`:** one entry in `_POST_V1_JOB_COLUMNS`; that step already runs on
  every existing database. The docstring of `_add_missing_job_columns` says
  that all added columns are nullable without a default (`api:db.py:1413`);
  that is no longer true and LP-4 corrects it.
- **`apps`:** `_add_missing_app_columns` runs only for files below version 5
  (`api:db.py`, `init_db`). It must run on every existing database, like the
  `jobs` step. A guard per column makes a repeated start a no-op.
- No CHECK constraint (it could not be widened without rebuilding the table),
  no index, no data step, no primary key rebuilt. No other table gets the
  column: the rest hold Steam data.
- **No code reads or writes the column in v0.2.0.** The inserts
  (`api:jobs.py:337`, `:551`, `:610`, `api:mapping.py:61`,
  `api:map_attrib.py:414`) rely on the default, and `game_id` comes from the
  formatter.

**Limit, stated so that D17 does not trip over it:** the column does not make
these tables ready for other launchers. `apps.appid` is an
`INTEGER PRIMARY KEY`: SQLite refuses a text id there ("datatype mismatch"),
and two launchers with the same number would collide. Much code also reads
every `apps` row as a Steam app (for example `api:oracle_names.py:98`,
`api:cover_art.py:336`, `api:cache_completeness.py:881`). Where other
launchers' games are stored is therefore a decision of the D17 ADR. Until
then no code may write a value other than `steam`.

**Rollback.** An older server refuses the newer file (downgrade guard in
`init_db`), so going back needs the database backup from before the upgrade;
everything recorded since is lost. Cache files are not touched. LP-2 and LP-3
alone need no backup. An older app works against v0.2.0, the new app against
0.1.x. A web tab left open across a rollback still sends `game_ids` and
`steam:` paths; the older server answers 422 until the page is reloaded.

### 9. Clients

**Web (LP-5)** keys all lists, maps, selections and data attributes by
`game_id` as a string (no `Number(...)` on it, as `views/library.js` and
`views/downloads.js` do today with `appid`). It sends `game_ids`, `steam:`
paths via `encodeURIComponent`, and `members` from `members[].game_id`. The
helper `steam:<appid>` is only for data of Steam functions (owned games) and
the number lists of section 2. Demo data carries `game_id`. Two places need
more than a renamed key:

- **Stored ids.** `steamvault.updateCheckDueSeen` in `localStorage` holds app
  ids as integers (`web/js/components/notifications.js:54-67`), and the reader
  drops everything that is not an integer. The key stays. The reader accepts
  strings and turns stored integers into `steam:<n>`; the two numeric sorts in
  `web/js/lib/notification-log.js:242` and `:255` become string sorts. Without
  this, the "update check due" entry shows as unread again after every reload.
  An older web after a rollback drops the strings and shows it as unread once.
  No other stored value of the web holds game ids.
- **Integer checks.** `parentAppidOf` (`web/js/lib/content-groups.js:31`)
  returns null for anything but an integer. It must read `parent_game_id`, or
  all grouping silently disappears.

**Android (LP-6, LP-7).** 0.1.x servers send no `game_id`:

- Models read `game_id: String? = null` and expose a non-null `gameId`: the
  server's value, or `steam:<appid>` if it is missing or null. The same for
  the parent, which stays null when `parent_appid` is null. `appid` stays
  `Int`. Only `gameId` is used as a key from there on.
- **Requests:** the API client has one encoder. An id `steam:<number>` is
  sent in the old form (path `570`, body `appids`, plain number in `members`);
  any other id is sent as it is, and a list with at least one such id goes out
  as `game_ids`. This works with every server, needs no version check and no
  second try, and cannot go wrong when a server is rolled back. The builder
  and this encoder are the only places in the app that know the prefix
  `steam:`.
- The body must not contain the other field, not even as null: 0.1.x refuses
  unknown fields, and `VaultJson` writes defaults (`encodeDefaults = true`).
- No stored data needs converting: the new application id (RN2-12) is a new
  install.
- Owned games, covers, store and oracle calls keep using `appid`.

### 10. How long the bare number is accepted

`appids`, `570` in paths and plain `members` entries are accepted **at least
until 1.0.0**. Whether they go is decided with the contract freeze, together
with this fact: the Android app of section 9 uses them, so they can only be
dropped after an app release that sends the new form and a minimum app version
that requires it. `appid` in responses has no end date.

## Package map

| Package | Builds | Sections |
|---|---|---|
| LP-2 | parser, formatter, response fields, walking test, `api/README.md` | 1, 2 |
| LP-3 | `game_ids`, paths, `members`, error types, `api/README.md` | 3, 4, 5 |
| LP-4 | schema step, `api/README.md` | 8 |
| LP-5 | web | 9 |
| LP-6 | app models, API client, encoder; tests with and without `game_id` in the answers | 9 |
| LP-7 | app navigation, lists, state keyed by `gameId` | 9 |

LP-4 tests: a new file, an upgraded v36 file with rows, a file below v5, and a
second start. The MIG-1 fixture exists only after the `v0.1.0` tag; until then
the test builds its v36 file itself, as the existing schema tests do.

## Consequences

- Responses grow by about 25 bytes per game, and nothing breaks for installed
  apps.
- Every Steam game has two names in the API until at least 1.0.0. That is the
  price of an additive change.
- The database column carries no information yet; the API contract and the
  string keys in both apps are what makes D17 cheaper.

## Alternatives considered

- **Replace `appid` by `game_id`.** Rejected: breaks every installed app and
  script.
- **Two fields, `launcher` and `id`.** Rejected: every key, path and list
  entry would need both, and one forgotten half is a wrong game.
- **Twins for the bare number lists.** Rejected: many more fields for data
  that only Steam produces.
- **The app detects whether the server knows `game_ids`.** Rejected: state
  that is unknown before the first answer and wrong after a rollback, for no
  gain while all ids are Steam ids.
- **Composite primary keys `(launcher, id)` now.** Rejected: rebuilds most
  tables for rows that do not exist, and D17 may choose separate tables.
