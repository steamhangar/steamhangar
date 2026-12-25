# ADR-0032: Finish Steam downloads a PC started and did not complete

Status: Proposed (operator's yes to the freeze exception pending)

Date: 2026-12-25

Related: ADR-0001 (cache is the progress store), ADR-0002 (stateless agent),
ADR-0008 (miss trigger), ADR-0014 (nightly sweep), ADR-0016 (freeze and its
client-priority addendum), ADR-0031 (component versions), roadmap entry
FINISH-INTERRUPTED-1.

File references are to the tree of v0.1.0-rc24 (`api/vault_api/` is
shortened to `api:`, `agent/go/` to `agent:`).

## Context

The operator's wish: a download started in Steam (new game or update) that
was not finished because the PC was shut down is completed by SteamHangar at
night, or as automatic downloads are configured.

Decided 2026-12-25:

- **FINISH-WINDOW-1**: no schedule window set: finish right away.
- **FINISH-UPDATES-1**: window set: updates of known games still start at
  once; the window applies to unfinished new games.
- **FINISH-VERSION-1**: rc25.

### What the code does today

| Case | Today | Where |
|---|---|---|
| Update of a cached game | The next event sweep (5 min) queues a prefill, day or night, if the depot belongs to exactly one app | api: `event_sweep.py:1049-1081`, `1207-1289` |
| New game | Nothing: its depots are unmapped, so its misses are counted only | api: `event_sweep.py:1061-1072` |
| Unfinished game in the agent report | Left out: only apps with StateFlags bit 4 are reported | agent: `report/report.go:266-275`, `acf/appmanifest.go:21-23` |
| Free disk space | No check before any prefill; the free space is only shown | api: `sizes.py:601`, used only for the summary at `:685` |
| Storage limit | Does not exist yet (CACHE-MAX-1, planned for v0.4.0) | roadmap |

**Is a failed miss-triggered prefill retried without a new miss? No, not by
the miss trigger, and with no schedule window by nothing at all.**

- Candidates come only from miss lines in the batch just read (api:
  `event_sweep.py:1078-1081`, passed at `:1860`). A failed app is not kept
  anywhere for the trigger.
- The failure path sets the app and the job to `error` and stops (api:
  `worker.py:820-832`; a run that exits 0 but reports a failed app:
  `worker.py:909`).
- Inside one job only "Unable to detect Lancache server!" is retried, three
  attempts (api: `prefill.py:581-620`, `674`). "Timeout connecting to Steam"
  is a plain failure.
- A new miss retries it, but not within the 60-minute cooldown of the first
  trigger (api: `event_sweep.py:1272`, `config.py:416`). With the PC off
  there is no new miss.
- With a window set, the next sweep queues it again if a PC reports the game
  installed or it holds cache content (api: `scheduler.py:762-843`). With no
  window that sweep never runs (`scheduler.py:781-783`), and the update check
  never downloads (`update_check.py:23-25`).

## What Steam writes for an unfinished app

Valve does not document `appmanifest_<appid>.acf`. "Documented" below means
published by independent community tools.

### Documented

- `StateFlags` is a set of bits. The values up to 4096 agree in all sources:
  1 Uninstalled, 2 UpdateRequired, 4 FullyInstalled, 8 Encrypted, 16 Locked,
  32 FilesMissing, 64 AppRunning, 128 FilesCorrupt, 256 UpdateRunning,
  512 UpdatePaused, 1024 UpdateStarted, 2048 Uninstalling,
  4096 BackupRunning ([Lutris][lutris], [game-scanner][gs-types]).
- Above 4096 both sources say 65536 Reconfiguring, 131072 Validating,
  262144 AddingFiles, 524288 Preallocating, 1048576 Downloading,
  2097152 Staging, 4194304 Committing, 8388608 UpdateStopping. The table in
  our own code (agent: `acf/acf.go:43-70`) has these three bits lower. It is
  a comment only and nothing uses it; the agent package corrects it. This
  design uses no bit above 4096.
- `1026` (1024 + 2) in a hand-written manifest means "an update is required
  and has been started previously" ([steam-appmanifest][sam]). A tool that
  creates such a file makes Steam start the install after a restart
  ([gist][gist-1026]).
- `BytesToDownload` and `BytesDownloaded` are the total and received bytes
  ([game-scanner][gs-acf]).
- `StagedDepots` lists depots and manifests of a pending update and
  `TargetBuildID` the build it leads to, but `StagedDepots` can be missing
  ([gist and comments][gist-staged]). One commenter there reports values 1030
  and 1542 for games with a pending update, i.e. 4 + 2 + 1024, the second
  with 512 added.

### Assumed, not documented

1. Steam writes the flags to disk when a download starts, not only when it
   exits. The agent's last report before the shutdown depends on this.
2. An unfinished new game has bits 2 and 1024 set and bit 4 clear.
3. An update that waits (queued or scheduled) has bit 2 but not 1024.
4. A pause sets bit 512. Whether a normal shutdown sets it too is unknown.
5. `BytesDownloaded` on disk is close to the real progress.
6. An unfinished manifest has a `name`; without one the agent skips the file
   with a warning (agent: `acf/appmanifest.go:54-56`).

### To be measured on a real PC (FINISH-MEASURE-1)

Read-only. The output holds no game names or ids, no Steam account and no
paths. Paste into PowerShell:

```powershell
$steam = (Get-ItemProperty 'HKCU:\Software\Valve\Steam').SteamPath
$libs = Select-String -Path "$steam\steamapps\libraryfolders.vdf" -Pattern '"path"\s+"(.+)"' | ForEach-Object { $_.Matches[0].Groups[1].Value -replace '\\\\', '\' }
Get-Date -Format 'HH:mm:ss'
foreach ($lib in $libs) {
  foreach ($f in Get-ChildItem "$lib\steamapps\appmanifest_*.acf" -ErrorAction SilentlyContinue) {
    $t = Get-Content $f.FullName -Raw
    if ($t -match '"StateFlags"\s+"4"') { continue }
    '--- written ' + $f.LastWriteTime.ToString('HH:mm:ss')
    [regex]::Matches($t, '"(StateFlags|UpdateResult|BytesToDownload|BytesDownloaded|BytesToStage|BytesStaged|AutoUpdateBehavior|ScheduledAutoUpdate)"\s+"\d*"') | ForEach-Object { $_.Value }
    'has name: ' + ($t -match '"name"\s+"[^"]+"')
    'has TargetBuildID: ' + ($t -match '"TargetBuildID"\s+"[1-9]')
    'has StagedDepots: ' + ($t -match '"StagedDepots"\s*\{\s*"')
    'has InstalledDepots: ' + ($t -match '"InstalledDepots"\s*\{\s*"')
  }
}
```

The command was written on Linux and has not been run on Windows.

| Run it | Answers |
|---|---|
| M1: new game, a few minutes into the download, Steam open | assumptions 1, 2, 5, 6 (the one that matters most) |
| M2: PC shut down normally during that download, then started again, **before** Steam starts (turn off its autostart first) | 4 |
| M3: download paused by hand | 4 |
| M4: a second new game queued behind the first | 2, 3 |
| M5: update of an installed game, during the download | 2 |
| M6: update waiting for its scheduled time, if one is available | 3 |

M1 and M5 are needed before FINISH-API-1b. The others refine it. All of them
only change a server-side rule (below), never the agent.

## What counts as "started and not finished"

An app counts when both hold:

1. **Unfinished**: the newest report of a PC lists the app with bit 1024 set
   and none of the bits 1, 2048 and 4096.
2. **The PC is gone**: it is "offline" by the existing presence rule
   (`agent_reports.presence`, api: `agent_reports.py:311`), i.e. no report
   for 2 x interval + 5 minutes. That is 25 minutes with the default of 10
   (agent/packaging/windows/install-task.ps1:257).

No further wait is added. A reboot or a short sleep ends within the 25
minutes. While the PC is online it finishes its own download.

| False positive | Handling |
|---|---|
| Download still running | PC is online, nothing starts |
| Agent stopped, PC still on | Looks offline, so a prefill can start. While the PC loads, client priority pauses it. Harmless: the bytes are wanted anyway |
| PC silent for more than 7 days | Not counted (existing limit, api: `scheduler.py:370-444`) |
| Update queued for a scheduled time | Bit 1024 not set (assumption 3) |
| Paused on purpose | Counted, see the open question FINISH-PAUSED-1 |
| Uninstall in progress | Bit 2048, not counted; afterwards the manifest is gone |
| Steam moves a game or verifies files | If bit 1024 is set, the game may be cached once although it was complete. No damage |
| Finished between the last report and the shutdown | The run serves most chunks from disk and ends quickly |

**Known gap:** a new game started less than one report interval (10 minutes)
before the shutdown is not reported and therefore not finished. Updates of
cached games are not affected (miss trigger).

## Decision

Report the raw flags, decide on the server, keep a small persistent list,
start one job at a time through the existing queue.

### 1. Agent: one optional field

`POST /v1/agent/installed` gains `app_states`: every app whose `StateFlags`
is not exactly 4.

```json
"app_states": [{"appid": 480, "state_flags": 1026, "bytes_left": 123456789}]
```

- `bytes_left` = `BytesToDownload - BytesDownloaded`; left out when either is
  missing, unreadable or the result is negative.
- `appids` is unchanged. An unfinished new game never appears there, so
  "installed" keeps its meaning in the diff, the sweep and the UI.
- The agent sends raw flags and decides nothing (ADR-0002). If a measurement
  or a Steam change corrects the rule, only the server changes.
- At most 500 entries, lowest app id first. The field is left out when empty.

**Old agent, new server:** no field, stored as NULL, that PC contributes
nothing. **New agent, old server:** servers forbid unknown fields and answer
422 for the whole report (api: `routers/agent.py:41-45`), and the agent
deliberately stopped resending in rc23 (agent: `client/client.go:36-56`). So
the agent resends **once** without `app_states`, only when the 422 names
exactly that field and nothing else as `extra_forbidden`. The reader for this
exists (`unknownOptionalFields`, `client.go:460`). `MinServerVersion` stays
rc17. The resend can go when the minimum server is rc25 or newer.

### 2. Schema v35

- `agent_reports.app_states` (nullable TEXT, JSON), through the existing
  per-column step. Retention and `DELETE /v1/clients/{id}` cover it already.
- `jobs.origin` (nullable TEXT; `interrupted` or NULL), through the existing
  per-column step.
- New table `finish_list`, one row per app:

| Column | Meaning |
|---|---|
| `appid` INTEGER PRIMARY KEY | |
| `source` TEXT | `agent` (listed by a PC) or `miss` (miss trigger) |
| `state` TEXT | `open`, `done`, `not_owned`, `cancelled`, `gave_up` |
| `added_at` TEXT | |
| `attempts` INTEGER | jobs started for this row |
| `next_try_at` TEXT, nullable | earliest next attempt |
| `job_id` INTEGER, nullable | the newest job that counts for this row |

The table names no PC; which PCs list an app comes from their newest report.

### 3. Working the list

New module `finish_list.py`, called from the scheduler tick (every 60 s) after
the event sweep, in its own `try` like the other steps there.
The event sweep imports it for the miss feed, so it must not import
`event_sweep` or `scheduler`; the scheduler passes in the client snapshots and
the `is_cached_and_current` check.

**Feed.**
- An app listed as unfinished gets an `open` row with source `agent`. Steam
  tool apps are skipped.
- The miss trigger adds or reopens a row with source `miss`, `attempts = 1`
  and the job it just queued. This is what retries a failed update.

**Settle.** The newest prefill job of the app from `job_id` on decides, so a
manual Retry counts too:

| Job | Row |
|---|---|
| queued, running, paused | wait |
| `done` | `done` |
| `not_owned` | `not_owned` |
| `cancelled` | `cancelled` (the operator said no) |
| `error`, or the row was deleted from the history | next attempt after 15 min, 1 h, 4 h, 12 h; after the fifth failure `gave_up` |

A row without a job is `done` at once when the cache was confirmed current
after `added_at` (`event_sweep.is_cached_and_current`), and `not_owned` when
the app is already known as such (`jobs.not_owned_appids`).

**Start.** At most one finish job is queued or running at a time; one paused
by hand does not block the others. A row may start when all hold:

1. It is `open`, `next_try_at` has passed and the app has no active job.
2. Source `miss`: no more. Source `agent`: a PC that lists it is offline.
3. The app is **known** (has a row in `depot_app_map`), or no window is set,
   or the window is open. An installed game that was never cached counts as
   new, because "finishing its update" means loading the whole game.
4. Free disk space stays above a reserve of 10 GiB after `bytes_left` (or
   without it, when unknown). Otherwise the row waits, without using up an
   attempt, and one log line says so.

Known apps go first, then the oldest row. The job goes through
`jobs.enqueue_prefill` with `origin = 'interrupted'`.

**Remove.** An `agent` row goes when no counted PC lists the app any more
(finished, uninstalled, cancelled in Steam, or the client was deleted). A
`miss` row goes when it is no longer `open`. Exception for both: a closed row
stays while a PC still lists the app, so a PC that is off for days does not
start the same game again every minute. A queued or running job is not
cancelled when its row goes.

### 4. What is respected, and how

| Rule | How |
|---|---|
| Client priority | Nothing to add: finish jobs are normal prefills, so the gate and the pause apply (api: `worker.py:243`, `client_priority.py`) |
| Ownership | An app the prefill account does not own runs once, ends `not_owned` with the existing text, and is not tried again while listed |
| Free space | The check in step 4. CACHE-MAX-1 later adds its limit at the same place |
| Window | FINISH-WINDOW-1 and FINISH-UPDATES-1, step 3. A job that started inside the window may run past its end, as in the sweep |
| Automatic downloads off | Finishing is on exactly when the miss trigger is on (`miss_trigger_enabled`, api: `config.py:1545`): event log set and cooldown above 0. See FINISH-SWITCH-1 |
| Queue | The per-app dedupe is unchanged. If a job already exists, the row waits for it |

### 5. Privacy

Newly stored: per PC report, the app id, state number and remaining bytes of
games that are not plainly installed. New in kind is that a game somebody has
only started to install becomes known to the server. It is kept as long as the
report (newest 20 per PC by default) and goes with the client. `finish_list`
holds app ids only. No path, file name or Steam account is sent. No API answer
lists the field; a started job shows the game on Downloads like any other. The
threat model gets one sentence. Nothing new leaves the LAN except the prefill
itself.

### 6. What the user sees

Minimal: `origin` on the job, and one line on the Downloads card in web and
app: "Finishing a download that a PC did not complete". A failure or "not
owned" shows as today. A retry is a new job, so up to five failed jobs (and
`job.failed` webhooks, if set) can appear for one game.

Optional extras, not part of this work: a list "waiting to be finished" with
the reason (window, space, next attempt), a notification on `gave_up`, a badge
on the game card, the name of the PC, a separate switch.

## Consequences

- An unfinished new game is loaded in full, as SteamPrefill selects its
  depots. That can be more than the PC would load (other languages or DLC). It
  then counts as cached and is kept current by the nightly sweep.
- When the PC comes back, Steam continues and gets the rest from the cache.
- With no window, a new game starts about 25 minutes after the shutdown, at
  any time of day.
- One finish per listing: if a new build appears while the PC stays off, the
  sweep and the miss trigger handle it, not this list.
- A crash between queueing the job and writing `job_id` is harmless: the next
  tick finds the active job and links it.

## Alternatives considered

- **A. Raw flags in the report, list on the server (chosen).** One field, one
  small table, existing queue.
- **B. Server only: map the unmapped depots of misses to an app** through the
  manifest oracle. No agent release, and no 10-minute gap. Rejected: the
  oracle is asked per app, not per depot, so the app would have to be guessed;
  and a miss cannot tell a finished download from an interrupted one.
- **C. Add unfinished games to `appids`.** No new field, the sweep would pick
  them up. Rejected: they would show as installed, nothing would run without a
  window, and failures would still not be retried.
- **D. A separate route for unfinished apps.** An old server answers 404, so
  no resend is needed. Rejected: two requests that can disagree, and one more
  route to secure, for a transition that ends with the next minimum version.
- **E. No table, derive everything from reports and jobs.** Rejected: clearing
  the history would reset the attempt count and could start an endless retry.
- **F. Let the agent report at shutdown.** Would close the 10-minute gap.
  Rejected for now: it needs a Windows service or a shutdown task.

## ADR-0016 freeze exception (text for the operator to accept)

> **Freeze exception: finish interrupted downloads (WP FINISH-INTERRUPTED-1).**
> The api/ freeze opens for exactly the following, for v0.1.0-rc25. core/ and
> dns/ are not touched.
>
> - **Files (api/vault_api/):**
>   - `finish_list.py` (new): the list, its rules, the retry times and the
>     disk reserve as constants.
>   - `db.py`: schema v35.
>   - `agent_reports.py`: store and read `app_states`.
>   - `jobs.py`: `origin` in the job reads, optional `origin` argument of
>     `enqueue_prefill`.
>   - `scheduler.py`: `app_states`, report time and interval in the client
>     snapshots; one call per tick.
>   - `event_sweep.py`: the miss trigger notes the job it queued in the list.
>     Its guards, cooldown and cap do not change.
>   - `routers/agent.py` and `routers/jobs.py`: the two fields below.
> - **Routes:** no new route. `POST /v1/agent/installed` accepts the optional
>   `app_states` (list of `appid`, `state_flags`, optional `bytes_left`; at
>   most 500). `GET /v1/jobs` and `GET /v1/jobs/{id}` gain the nullable
>   `origin` (`interrupted` or null).
> - **Schema v35:** nullable columns `agent_reports.app_states` and
>   `jobs.origin`, new table `finish_list`. No existing data is changed. Older
>   versions refuse a v35 database.
> - **Settings:** none new. Finishing is on when the miss trigger is on; a
>   cooldown of 0 turns both off. It follows the existing schedule window.
> - **Behaviour:** vault-api starts prefills on its own for downloads that an
>   offline PC left unfinished, and retries failed ones, also those of the
>   miss trigger, at most five attempts in total per game.
> - **Not in the exception:** changes to client priority, the sweep's
>   targets, the worker, SteamPrefill, a storage limit, and any list or
>   settings UI.
>
> Not frozen, listed for completeness: `agent/` (new field, one resend for old
> servers), `web/` and `app/` (one line on the job), tests, README files,
> `docs/security/threat-model.md`.

## Package split

Each package at most about 2 hours, reviewed as usual.

| Package | Files | Depends on | Tests |
|---|---|---|---|
| **FINISH-MEASURE-1** (operator) | none; result goes into this ADR | - | M1 and M5, the rest if possible |
| **FINISH-AGENT-1** | agent: `acf/acf.go` (bit table), `acf/appmanifest.go`, `report/report.go`, `client/client.go`, `cmd/vault-agent/main.go`, fixtures, `agent/README.md` | exception | flags 4, 6, 1026, 1030; missing and odd byte values; field left out when empty; cap; resend only for exactly this field, only once |
| **FINISH-API-1a** (schema and fields) | `db.py`, `agent_reports.py`, `jobs.py`, `routers/agent.py`, `routers/jobs.py`, api/README.md, threat model | exception | v34 file upgraded and opened twice; fresh and upgraded schema equal; report with and without the field; bool, negative and oversized values refused; `appids` diff unchanged |
| **FINISH-API-1b** (list, PC part) | `finish_list.py`, `scheduler.py`, api/README.md | 1a, M1, M5 | online/offline edge; window off, open, closed; known and new game; every settle row; retry times and the fifth failure; space; one at a time; PC returns, uninstalls, is deleted; done row not started again; trigger off |
| **FINISH-API-1c** (failed updates) | `event_sweep.py`, `finish_list.py` | 1b | failed miss job retried without a new miss and with the window closed; success removes the row; a new miss reopens it; cooldown and cap unchanged |
| **FINISH-WEB-1** | `web/js/views/downloads.js`, a small `lib/` helper, demo data | 1a | line for `interrupted`, none for null or unknown; updates in place |
| **FINISH-APP-1** | job model, downloads card, demo data | 1a | same cases as web, old server without the field |
| **FINISH-VERIFY-1** | release notes | all | on a real PC: start a new game, shut down, see the job after about 25 min; one with the window closed |

In parallel: FINISH-MEASURE-1, FINISH-AGENT-1 and FINISH-API-1a first; then
FINISH-API-1b, FINISH-WEB-1 and FINISH-APP-1; then FINISH-API-1c; then
FINISH-VERIFY-1. Changed web and app cards may need new goldens.

## Upgrade and rollback

- Order does not matter. Server first is the normal way, because the server
  offers the matching agent. New games are only finished for PCs with the new
  agent; the retry of failed updates works with old agents too.
- The agent changes, so rc25 releases a new agent version (ADR-0031). Its
  `minimum_version` stays `0.1.0-rc17`.
- First start: v35 adds two empty columns and one empty table. Old jobs have
  no origin, old failures are not retried.
- Rollback of the server: an older build refuses a v35 file (api:
  `db.py:1244-1249`), so it needs the database dump that `update.sh` takes
  before the upgrade. The new agent keeps working with the older server
  through the resend.
- Turning it off without a rollback: set the cache-miss trigger cooldown to 0.
  This also stops the miss trigger.

## Open questions for the operator

1. **The freeze exception** above: yes or no.
2. **FINISH-PAUSED-1: a download paused by hand, then the PC is shut down.**
   - Weg A (recommended): finish it too. A shutdown may set the same bit
     (assumption 4), and the cost is only traffic and disk space.
   - Weg B: leave paused downloads alone. Only possible if M2 and M3 show that
     Steam tells the two cases apart.
3. **FINISH-SWITCH-1: how to turn it off.**
   - Weg A (recommended): together with the cache-miss trigger, no new
     setting.
   - Weg B: an own switch "Finish interrupted downloads" (default on). Adds
     one setting to the exception (`config.py`, `settings_store.py`, web and
     app settings, about one more package).

[lutris]: https://github.com/lutris/lutris/blob/master/docs/steam.rst
[gs-types]: https://docs.rs/crate/game-scanner/1.0.4/source/src/steam/types.rs
[gs-acf]: https://docs.rs/game-scanner/1.1.4/src/game_scanner/steam/acf.rs.html
[sam]: https://github.com/dotfloat/steam-appmanifest/
[gist-1026]: https://gist.github.com/paulirish/758f262379092ff2910a
[gist-staged]: https://gist.github.com/NadnerbD/193484b9ac1a0b9e622feed5c332da48
