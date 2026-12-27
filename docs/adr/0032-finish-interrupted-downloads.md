# ADR-0032: Finish Steam downloads a PC started and did not complete

Status: Accepted 2026-12-27 with the exception as amended below; the PC part was
releasable only after the measurement (M1, M5), which passed on 2026-12-27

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

1. **Go/no-go for the PC part:** Steam writes the flags to disk while a
   download runs, not only when it exits. The last report before the shutdown
   is all the server gets. If this is false, the packages for the PC part are
   not released; the retry of failed updates does not depend on it.
2. An unfinished new game has bits 2 and 1024 set and bit 4 clear; an
   unfinished update has all three set.
3. An update that waits (queued or scheduled) has bit 2 but not 1024.
4. A pause sets bit 512. Whether a normal shutdown sets it too is unknown.
5. `BytesToDownload` is on disk and above 0 soon after the start. Without it
   a new game waits (see "Start").

A manifest may also lack a `name` early on. Today the agent skips such a file
(agent: `acf/appmanifest.go:54-56`); the new field must not depend on it.

### To be measured on a real PC (FINISH-MEASURE-1)

Read-only. The output holds no game names or ids, no Steam account and no
paths. Each game is shown by its running number in the list of installed
files. Paste into PowerShell:

```powershell
$steam = (Get-ItemProperty 'HKCU:\Software\Valve\Steam').SteamPath
$libs = Select-String -Path "$steam\steamapps\libraryfolders.vdf" -Pattern '"path"\s+"(.+)"' | ForEach-Object { $_.Matches[0].Groups[1].Value -replace '\\\\', '\' }
$n = 0
'now ' + (Get-Date).ToString('HH:mm:ss')
foreach ($lib in $libs) {
  foreach ($f in Get-ChildItem "$lib\steamapps\appmanifest_*.acf" -ErrorAction SilentlyContinue) {
    $n++
    $t = Get-Content $f.FullName -Raw
    if ($t -match '"StateFlags"\s+"4"') { continue }
    "--- game $n, written " + $f.LastWriteTime.ToString('HH:mm:ss')
    [regex]::Matches($t, '"(StateFlags|UpdateResult|BytesToDownload|BytesDownloaded|BytesToStage|BytesStaged|AutoUpdateBehavior|ScheduledAutoUpdate)"\s+"-?\d*"') | ForEach-Object { $_.Value }
    'has name: ' + ($t -match '"name"\s+"[^"]+"')
    'has TargetBuildID: ' + ($t -match '"TargetBuildID"\s+"[1-9]')
    'has StagedDepots: ' + ($t -match '"StagedDepots"\s*\{\s*"')
    'has InstalledDepots: ' + ($t -match '"InstalledDepots"\s*\{\s*"')
  }
}
```

The command was run on a Windows PC on 2026-12-27 (as a function; for the
update without the last three lines) and works.

| Run it | Answers |
|---|---|
| M1: new game, about 2 minutes into the download, Steam open; **again about 5 minutes later**, download still running | assumptions 1, 2, 5, the name (go/no-go) |
| M2: PC shut down normally during that download, then started again, **before** Steam starts (turn off its autostart first) | 4 |
| M3: download paused by hand | 4 |
| M4: a second new game queued behind the first | 3 |
| M5: update of an installed game, during the download | 2 |
| M6: update waiting for its scheduled time, if one is available | 3 |

M1 and M5 gate the merge of the PC part, not its coding. If a flag means
something else than assumed, only one server-side function changes. If Steam
does not write the file during a download at all (assumption 1), no server
rule helps; the PC part would need another source on the PC and a new design.

### Results (2026-12-27, one Windows PC, download limit on)

| Run | StateFlags | BytesToDownload | Notes |
|---|---|---|---|
| M1, first reading | 1042 (1024 + 16 + 2) | 62773015344 | file written 50 s earlier; has a name |
| M1, 11 minutes later, still running | 1042 | same | file not written again since the first reading |
| Steam exited during that download | 1042 | same at the top level | file written on exit, now with BytesDownloaded 3613492192, UpdateResult 4 |
| M5, update of an installed game | 1030 (1024 + 4 + 2) | 13767977488 | one reading, BytesDownloaded still 0; has a name |

- **Go.** Assumption 1 holds: the state is on disk while the download runs.
  Assumption 2 holds for a new game and for an update, assumption 5 for both.
- Bit 16 (Locked) was set for the new game. The rule ignores it, so nothing
  changes.
- Exiting Steam keeps bit 1024 and does not set 512. On exit Steam also writes
  nested `BytesToDownload` entries; the agent reads only the top-level one.
- Progress is not written while the download runs, so BytesDownloaded in a
  report can be 0 although much is loaded. This design does not use it.
- Not measured: M2 (Windows shutdown), M3, M4, M6. Assumption 3 and the pause
  bit stay assumptions. FINISH-VERIFY-1 covers the shutdown.

## What counts as "started and not finished"

An app counts when both hold:

1. **Unfinished**: the newest report of a PC lists the app with bit 1024 set
   and none of the bits 1, 2048 and 4096.
2. **The PC is gone**: it is "offline" by the existing presence rule
   (`agent_reports.presence`, api: `agent_reports.py:311`), i.e. no report
   for 2 x interval + 5 minutes. That is 25 minutes with the default of 10
   (agent/packaging/windows/install-task.ps1:257). The time counts from the
   last report or from the start of vault-api, whichever is later. A clock jump
   or a pause of the server (suspended host, frozen container) counts as a new
   start: during it no report could arrive, or the age of one is unknown.
   Gaps of up to 2 minutes beyond the usual minute between ticks are ignored.

A reboot or a short sleep ends within the 25 minutes. While the PC is online
it finishes its own download.

Client priority, named below, needs the event log. Without one it is off, and a
running prefill does not pause for a PC.

| Case | Handling |
|---|---|
| Download still running | PC is online, nothing starts |
| vault-api was down or restarted | No PC is judged offline before vault-api has been up for that PC's whole presence window |
| Agent stopped, or the network between PC and server is down | Looks offline, so a prefill can start. While the PC loads through the cache, client priority pauses it, if there is an event log |
| Sleep or hibernation | Same as a shutdown: offline after 25 minutes. On wake-up the task catches up its missed run and the PC is online again |
| PC returns while the job runs | The job stays. With an event log, client priority pauses it while the PC loads and resumes it after the idle gap; what the PC loaded is then served from disk |
| Two PCs list the same game | One row. One of them being offline is enough; client priority, if there is an event log, protects the other |
| Old 30-minute tasks | They state no interval, so 30 minutes is assumed and the PC is offline after 65 minutes (api: `agent_reports.py:88`, `311-343`) |
| PC silent for more than 7 days | Not counted (existing limit, api: `scheduler.py:370-444`) |
| Drive or library not readable | The agent skips it with a warning (agent: `acf/discover.go:145-155`), so its games drop out of the report like uninstalled ones and come back as new entries. With no readable library no report is sent at all (`cmd/vault-agent/main.go:200-208`) |
| Update queued for a scheduled time | Bit 1024 not set (assumption 3) |
| Paused on purpose | Counted, see FINISH-PAUSED-1 |
| Uninstall in progress | Bit 2048, not counted; afterwards the manifest is gone |
| Steam moves a game or verifies files | If bit 1024 is set, a cached game may get one cheap extra run. A game not in the cache is not loaded (see "Start") |
| Finished between the last report and the shutdown | The run serves most chunks from disk and ends quickly |

**Known limits**

- A renamed PC leaves its old id behind. The old id counts as offline until its
  last report is 7 days old or the client is deleted, so a game it listed can
  be started although the PC is on. With an event log,
  client priority still protects the PC.
- A freeze of the process in the middle of a tick looks like a long tick and is
  not noticed, so PCs can count as offline right after it.
- A new game started less than one report interval (10 minutes) before the
  shutdown is not reported and not finished. Follow-up **FINISH-GAP-1**.
  Updates of cached games are not affected (miss trigger).
- Steam Deck and Linux: the prefill passes no `--os` (api: `prefill.py:463`),
  so it loads the tool's default, assumed to be the Windows depots
  (ADR-0024). That fits games run through Proton. A native Linux game would
  not be finished: its Windows files would be loaded instead.

## Decision

Report the raw flags, decide on the server, keep a small persistent list,
start one job at a time through the existing queue.

### 1. Agent: one optional field

`POST /v1/agent/installed` gains `app_states`: every app whose `StateFlags`
is not exactly 4.

```json
"app_states": [{"appid": 480, "state_flags": 1026, "bytes_total": 123456789}]
```

| Value | Allowed | Outside the range the agent |
|---|---|---|
| `appid` | 1 to 4294967295 | drops the entry |
| `state_flags` | 0 to 4294967295 | drops the entry |
| `bytes_total` (`BytesToDownload`, optional) | 1 to 1000000000000000 | leaves out this value |
| entries | at most 500, lowest app id first | drops the rest |

- `bytes_total` is the whole download, not what is left. Part of it is
  usually cached already, so the space estimate errs on the high side.
- The server accepts whole JSON numbers only and answers 422 outside these
  ranges. The agent filters first, so one odd manifest never costs the report.
- A manifest without `name` is still used for `app_states`. It never enters
  `appids`, and never hides a complete manifest of the same app in another
  library.
- An app with a complete copy (`StateFlags` exactly 4) in any Steam library of
  the PC is left out of `app_states`, even when another library holds an
  unfinished manifest with a name. `appids` does not change.
- `appids` is unchanged. An unfinished new game never appears there, so
  "installed" keeps its meaning in the diff, the sweep and the UI.
- The agent sends raw flags and decides nothing (ADR-0002).
- The field is left out when empty.

**Old agent, new server:** no field, stored as NULL, that PC contributes
nothing. **New agent, old server:** servers forbid unknown fields and answer
422 for the whole report (api: `routers/agent.py:41-45`), and the agent
deliberately stopped resending in rc23 (agent: `client/client.go:36-56`). So
the agent resends **once** without `app_states`, and only when every entry of
the 422 is `extra_forbidden` at exactly `["body", "app_states"]`. The existing
reader `unknownOptionalFields` (`client.go:460`) cannot tell this, because it
skips other errors, so a separate strict check is added. `app_states` also
joins `report.OptionalFields`. `MinServerVersion` stays rc17. The resend can
go when the minimum server is rc25 or newer.

### 2. Schema v35 and v36

- **v35**: new table `finish_list`, one row per app (below), with all its
  columns, also those only the PC part uses.
- **v36**, with the PC part: `agent_reports.app_states` (nullable TEXT, JSON),
  through the existing per-column step. Retention and
  `DELETE /v1/clients/{id}` cover it already.

| Column | Meaning |
|---|---|
| `appid` INTEGER PRIMARY KEY | |
| `source` TEXT | `agent` (listed by a PC) or `miss` (miss trigger) |
| `state` TEXT | `open`, `done`, `not_owned`, `cancelled`, `gave_up`, `not_cached`, `unlisted` |
| `added_at` TEXT | |
| `closed_at` TEXT, nullable | when it left `open`; NULL while open |
| `attempts` INTEGER | jobs that counted for this row |
| `next_try_at` TEXT, nullable | set = the last job is settled as failed, earliest next attempt; NULL = no settled failure |
| `job_id` INTEGER, nullable | the newest job that counts for this row |
| `first_started_at` TEXT, nullable | when the list first started a job for an `agent` row, for the daily cap |

The table names no PC; which PCs list an app comes from their newest report.

### 3. Working the list

New module `finish_list.py`, called from the scheduler tick (every 60 s) after
the event sweep, in its own `try` like the other steps there. The event sweep
imports it for the miss feed, so it must not import `event_sweep` or
`scheduler`; the scheduler passes in the client snapshots, its own start time
and the `is_cached_and_current` check.

**Feed**

- *Miss trigger.* The app gets a row with source `miss`, `attempts = 1` and
  the job just queued. An existing row, open or closed, is turned into exactly
  that: `miss` wins, because such a row may run at any time.
- *PC.* An app listed as unfinished gets an `open` row with source `agent` if
  it has none. An existing `miss` row stays `miss`. Steam tool apps are
  skipped.
- *Reopen.* A `gave_up` row goes back to `open`, source `agent`, when a
  listing PC has reported after `closed_at` and no listing PC is offline
  (here by the age of its report alone, so that a restart of vault-api is not
  mistaken for a PC coming back): somebody uses the PC again and the game is
  still unfinished. It keeps 4
  attempts, so each further PC session gives one more try, not five. A
  `not_cached` row goes back to `open`, with its attempts and times, when the
  offline PC has the game as new and no offline PC has it as an update.
  `done`, `cancelled` and `not_owned` stay closed while the app is listed, and
  so does `not_cached` otherwise.

**Deleted from the cache**

A game deleted from the cache is not loaded again by a retry.
`DELETE /v1/cache/{appid}` sets the `open`, `gave_up` and `not_cached` rows of
every app it deletes (packages included) to `cancelled`. It does so once, after
its own checks (409, cache root) and committed before the first file is removed, so no
retry starts during a long deletion, and a partly failed one counts too. If
this step fails, it is logged and the deletion goes on. `apps.status` is no
substitute: a partly failed deletion leaves `error`, like a failed prefill.
Garbage collection needs no rule, because it never removes a whole game.

The same unfinished state on a PC does not reopen such a row, and neither does
further use of that PC. Only these open it again:

- A new cache miss that triggers a prefill (miss feed above).
- For `agent` rows: no counted PC lists the app any more, so the row goes (see
  "Remove"), and later a PC lists it as unfinished again.

A prefill started by hand runs as usual, without a row.

**Cancelled or deleted before the first report (FINISH-EARLY-CANCEL-1)**

A PC lists a game up to one report interval after its download began. A cancel or
deletion in that time holds as well, for 30 minutes: an app first listed (or
listed again) while its newest prefill job was cancelled within the last 30
minutes gets a row that is `cancelled` at once, and a deletion leaves a
`cancelled` row for every deleted app, which stays for 30 minutes even if no PC
lists it. Once listed, such a row is like any other `cancelled` one. 30 minutes
cover the default interval of 10 minutes and a missed report, and are short
enough for a download started anew later. A PC with a longer interval can still
list the game too late.

**Settle**

An open row without a `job_id` adopts the app's active prefill job (for
example one started by hand). A prefill job newer than `job_id` is adopted the
same way, so a manual Retry counts too. Adopting counts as an attempt. The job
then decides. If the app's newest prefill job was cancelled by hand after the
row was added, the row is `cancelled` even when no tick saw the job active.

| Job | Row |
|---|---|
| queued, running, paused | wait |
| `done` | `done` |
| `not_owned` | `not_owned` |
| `cancelled` | `cancelled` (the operator said no) |
| `error`, or the job was deleted from the history | next attempt after 15 min, 1 h, 4 h, 12 h; after the fifth failure `gave_up`, with one warning in the log |

A failed job is settled exactly once: settling sets `next_try_at` (or closes
the row), and a row with `next_try_at` set is not settled again, only started
or given a newer job.

A lost Steam login counts as a failure like any other. If nobody logs in again
within about 17 hours, every waiting row has given up, and a later login
resumes nothing without a new miss. The QR login planned for a later minor
version is to let jobs wait for the login instead.

A row whose app has become a Steam tool app (after an upgrade) is closed as
`cancelled` when its retry is due, because tool apps are never prefilled. An
error on one row is logged and never holds up the others.

| Transition | Sets |
|---|---|
| Miss feed, new row or any existing one | `source` miss, `state` open, `added_at` now, `attempts` 1, `job_id` the new job; clears `next_try_at` and `closed_at`; keeps `first_started_at` |
| Start, or adopting a job | `job_id`, `attempts` + 1; clears `next_try_at`. A first start for an `agent` row also sets `first_started_at` |
| Failure, attempts 1 to 4 | `next_try_at` |
| Close (any reason), also `gave_up` and `not_cached` to `cancelled` by a deletion | `state`, `closed_at` |
| Reopen after `gave_up` | `state` open, `source` agent, `attempts` 4; clears `job_id`, `next_try_at`, `closed_at`; keeps `first_started_at` |
| Reopen after `not_cached` | `state` open; clears `closed_at`; keeps everything else |
| No longer listed, `first_started_at` in the last 24 hours | `state` unlisted, `closed_at` |
| Listed the first time or again, newest prefill cancelled in the last 30 minutes | like a new `agent` row, but `state` cancelled, `closed_at` now |
| Deletion, app without a waiting row | `state` cancelled, `closed_at` now |
| Listed again after `unlisted` | like a new `agent` row (`attempts` 0, `added_at` now), but keeps `first_started_at` |

A row without a job is `done` at once when the cache was confirmed current
after `added_at` (`event_sweep.is_cached_and_current`), and `not_owned` when
the app is already known as such (`jobs.not_owned_appids`).

**Start**

At most one row starts per tick, and only while no open row has a queued or
running job. A job paused for client priority counts as running; one paused by
hand does not block the others.

*Every row:* it is `open`, `next_try_at` has passed and the app has no active
job.

*Source `miss`:* nothing more. A retry runs day or night, like the miss
trigger itself, and may fall inside the trigger's 60-minute cooldown. It does
not touch that cooldown.

*Source `agent`:* all of these as well.

1. A PC that lists the app is offline.
2. **Update (bit 4 set):** the game must hold cache content
   (`deletion.appids_with_cache_content`; a mapping alone is not enough).
   Then it may start at once. If not, the row becomes `not_cached` and nothing
   is loaded: "finishing" it would load the whole game. The nightly sweep
   loads installed games anyway when a window is set. See FINISH-UNCACHED-1.
   This needs a disk walk, so it is the last check, made right before
   queueing. While the cache directory is empty or
   cannot be read, the row waits instead: an unmounted volume looks like that.
3. **New game (bit 4 clear):** no window is set, or the window is open.
4. **Cap:** the list has started fewer than **3** games for PCs in the last 24
   hours. Retries of a started game do not count. A game that leaves the list
   and comes back is a new start, not a retry, and one game is started at most
   once in 24 hours, so a list that comes and goes cannot get around the cap.
5. **Space:** free space minus `bytes_total` is at least **10 GiB**. If the
   size or the free space (`sizes.free_disk_bytes`) is unknown, a new game
   waits and an update may start, as it does today through the miss trigger.
   If several PCs list the game, the largest size stated for the same kind of
   download counts, and one PC's known size covers another's missing one. The
   size of an update is never used for a new game, nor the other way round.

**FINISH-MIXED-1 (decided 2026-12-27, Weg B):** if one PC lists the game as new
and another as an update, the entry of the offline PC decides whether point 2
or 3 applies, for retries too. An online PC's entry does not count for that.
The old id of a renamed PC is an offline PC (up to 7 days). If several offline
PCs disagree among themselves, the row waits (open: FINISH-MIXED-2). A `miss`
row for the same game is still retried. A row closed as `not_cached` for one PC
opens again when only a PC that has the game as new is offline (see "Reopen"),
so the order in which the PCs were used does not matter. The window, the cap,
once in 24 hours and the space check apply to it as usual.

A row held back by 4, 5, an empty or unreadable cache or disagreeing offline
PCs waits without using up an attempt; one log line says
so when it starts to wait. Miss retries go first, then updates, then new games,
each oldest first; with the miss trigger off, a `miss` row is ordered like a
PC's row. The job goes through `jobs.enqueue_prefill`, unchanged.

**Remove**

- An `agent` row, open or closed, goes when no counted PC lists the app any
  more (finished, uninstalled, cancelled in Steam, client deleted).
- A `miss` row stays while it is `open`, listed or not. Once closed, it goes
  when no counted PC lists the app.
- A `cancelled` row stays for 30 minutes, listed or not (see "Cancelled or
  deleted before the first report").
- Closed rows stay while listed, so a PC that is off for days does not start
  the same game again every minute.
- A row with `first_started_at` in the last 24 hours is kept as `unlisted`
  until then, so the cap cannot be bypassed. Listed again, it reopens.
- A queued or running job is not cancelled when its row goes.

### 4. What is respected, and how

| Rule | How |
|---|---|
| Client priority | Needs an event log. Nothing to add: these are normal prefills, so the gate and the pause apply (api: `worker.py:243`, `client_priority.py`) |
| Ownership | An app the prefill account does not own runs once, ends `not_owned` with the existing text, and is not tried again while listed |
| Free space and volume | Points 4 and 5 above. The space is checked when the job is queued, not while it runs. CACHE-MAX-1 later adds its limit at the same place |
| Window | Only unfinished new games wait for it. A job that started inside may run past its end, as in the sweep |
| Switch | `finish_interrupted_downloads`, on by default, turns off both parts. The retries also need the miss trigger (`miss_trigger_enabled`: event log set and cooldown above 0); the PC part does not. See FINISH-SWITCH-1 |
| Queue | The per-app dedupe is unchanged |

**The switch (FINISH-SWITCH-1, Weg B).** `finish_interrupted_downloads`,
read once per tick. The scheduler thread always runs, so the PC part needs
neither a window nor an event log. Without an event log, however, client priority is off
(existing behaviour), so a running prefill does not pause when the PC returns.

- *Switched off:* nothing is noted, settled or started. Rows no PC lists any
  more still go, and a deletion still ends its row. A queued or running job goes
  on.
- *On again:* open rows continue. The newest job of a game is read first, so
  what was finished or cancelled meanwhile closes the row; a retry that became
  due starts. A prefill triggered while off is watched only if the game already
  had an open row.
- *Only the miss trigger off:* open `miss` rows are settled but not retried. If
  a PC lists the game, the row may start under the rules for source `agent`, so
  that it does not hide the game from the PC part. It is not closed as
  `not_cached` there; the cache is scanned for it once, and again only after a
  PC that lists it reported. It stays a `miss` row: with the trigger on again, a new
  game started that way is retried under the rules for source `miss` (no
  window, cap or space check).

### 5. Privacy

Newly stored: per PC report, the app id, state number and download size of
games that are not plainly installed. New in kind is that a game somebody has
only started to install becomes known to the server. It is kept as long as the
report (newest 20 per PC by default) and goes with the client. `finish_list`
holds app ids, times and counters only. No path, file name or Steam account is
sent. No API answer
lists the field; a started job shows the game on Downloads like any other. The
threat model gets one sentence. Nothing new leaves the LAN except the prefill
itself.

### 6. What the user sees

A normal prefill on Downloads; the server log says why it started. Failures
and "not owned" show as today. A retry is a new job, so up to five failed jobs
can appear for one game, and up to five `job.error` webhooks if one is set.
The release notes must say this.

Optional follow-up **FINISH-ORIGIN-1**: a reason on the job (`jobs.origin`)
and one line on the Downloads card in web and app. Further extras: a list
"waiting to be finished" with the reason, a notification on `gave_up`, a badge
on the game card.

## Consequences

- An unfinished new game is loaded in full, as SteamPrefill selects its
  depots. That can be more than the PC would load (other languages or DLC),
  which is what the reserve is for. It then counts as cached and is kept
  current by the nightly sweep.
- When the PC comes back, Steam continues and gets the rest from the cache.
- With no window, a new game starts about 25 minutes after the shutdown, at
  any time of day.
- One finish per listing: if a new build appears while the PC stays off, the
  sweep and the miss trigger handle it, not this list.
- A crash between queueing the job and writing `job_id` is harmless: the next
  tick adopts the active job. Such a start does not take one of the 3 daily
  slots.
- A crash in the miss trigger between queueing the job and noting it leaves
  that job unwatched: it runs as usual, but if it fails, only a new miss tries
  again, as before this ADR.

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
  Not now: on Windows the agent is a scheduled task that runs once and exits,
  so there is nothing that could react to a shutdown. Kept as FINISH-GAP-1.
- **G. Send the bytes left instead of the total.** Rejected: it trusts a
  progress value that may be old, and an estimate that is too low is worse
  than one that is too high.

## ADR-0016 freeze exception

Accepted by the operator on 2026-12-27, amended the same day by the one setting
of FINISH-SWITCH-1 (Weg B): the files `config.py` and `settings_store.py`, the
field in the settings answer and request, the switch in the web and app
settings, and what each behaviour depends on. Nothing else was amended.

> **Freeze exception: finish interrupted downloads (WP FINISH-INTERRUPTED-1).**
> The api/ freeze opens for exactly the following, for v0.1.0-rc25. core/ and
> dns/ are not touched.
>
> - **Files (api/vault_api/):**
>   - `finish_list.py` (new): the list, its rules and its limits as constants.
>   - `db.py`: schema v35 and v36.
>   - `agent_reports.py`: store and read `app_states` (v36).
>   - `scheduler.py`: one call per tick; with v36 also `app_states`, report
>     time and interval in the client snapshots and the scheduler's start
>     time.
>   - `event_sweep.py`: the miss trigger notes the job it queued in the list.
>     Its guards, cooldown and cap do not change.
>   - `routers/cache.py`: deleting a game from the cache ends its open retry;
>     the deletion itself does not change.
>   - `routers/agent.py`: the field below (v36).
>   - `config.py`, `settings_store.py`: the one setting below.
> - **Routes:** no new route. The answer of `GET /v1/settings` and the answer
>   and request of `PATCH /v1/settings` carry the one setting below; no other
>   answer changes. `POST /v1/agent/installed` accepts the optional
>   `app_states`: at most 500 entries of `appid`, `state_flags` and optional
>   `bytes_total`.
> - **Schema, two steps:** v35 is the new table `finish_list` (behaviour 1).
>   v36 is the nullable column `agent_reports.app_states` (behaviour 2). No
>   existing data is changed. Older versions refuse a newer database.
> - **Dropped on a measurement no-go:** if the measurement on a real PC shows
>   that Steam does not write its state while a download runs, v36,
>   `app_states` and behaviour 2 are not released. Behaviour 1 is.
> - **Settings:** exactly one new, "Finish interrupted downloads"
>   (`finish_interrupted_downloads`), on by default, with a switch in the web and
>   app settings. It covers both behaviours. Behaviour 1 needs this setting and
>   the miss trigger; behaviour 2 depends on this setting only.
> - **Behaviour 1, failed miss-triggered prefills:** they are retried without
>   a new miss, after 15 minutes, 1, 4 and 12 hours. That is at most five
>   attempts per trigger, the first one included; a later miss can trigger
>   again as today. The retries run day or night, ignore the schedule window
>   and may run inside the trigger's 60-minute cooldown. A lost Steam login
>   counts as a failure: after about 17 hours without a new login the retries
>   have given up, and logging in later does not resume them.
> - **Behaviour 2, downloads an offline PC left unfinished:** vault-api starts
>   them on its own.
>   - A new game is loaded in full. It waits for the schedule window; without
>     a window it starts at any time of day.
>   - An update starts at once, but only for a game that is in the cache. A
>     game that is installed but not cached is not loaded.
>   - A PC counts as offline after 2 x its report interval + 5 minutes without
>     a report, and never before vault-api itself has been up for that long.
>   - Limits: at most 3 games started in 24 hours; retries of a started game
>     do not count. At least 10 GiB must stay free after the full download
>     size. If the size or the free space is unknown, a new game waits, but an
>     update of a cached game starts.
>   - Failures are retried at the same times, at most five attempts per
>     listing. After giving up there is one more try each time the PC was used
>     again, reported the game as still unfinished and went offline.
> - **Both behaviours:** a game deleted from the cache in the meantime is not
>   loaded again by a retry.
> - **Not in the exception:** changes to jobs, the worker, client priority,
>   the sweep's targets, SteamPrefill, a storage limit, and any UI other than
>   the one switch.
>
> Not frozen, listed for completeness: `agent/` (new field, one resend for old
> servers), tests, README files, `docs/security/threat-model.md`.

## Package split

Each package at most about 2 hours, reviewed as usual. All code packages need
the accepted exception.

| Package | Files | Depends on | Tests |
|---|---|---|---|
| **FINISH-MEASURE-1** (operator) | none; result goes into this ADR | - | M1 and M5, the rest if possible |
| **FINISH-API-1b** (schema v35, list core, retry of failed updates) | `db.py`, `finish_list.py`, `event_sweep.py`, `scheduler.py` (call), `routers/cache.py` (call), api/README.md | - | v34 file upgraded and opened twice; failed miss job retried without a new miss, with the window closed and inside the cooldown; every settle row; exactly-once settling; retry times and the fifth failure; one at a time; manual pause does not block; manual Retry adopted; restart during a job in both runner modes; new miss on an open row; trigger guards unchanged; trigger off |
| **FINISH-API-1c** (schema v36, field, PC feed) | `db.py`, `agent_reports.py`, `routers/agent.py`, `finish_list.py`, `scheduler.py` (snapshots, start time), api/README.md, threat model | 1b | v35 file upgraded; report with and without the field; each range edge, bool, string and float refused; `appids` diff unchanged; the flag rule as one constant function, one case per row of the table above; offline edge; **no PC offline right after a vault-api start**; two PCs; PC returns, uninstalls, is deleted; a row without a job adopts an active one; `miss` over `agent`, also on a closed row; reopen after `gave_up` once per PC session, not with one PC off and one on, not after `done` or `cancelled` |
| **FINISH-API-1d** (PC start rules) | `finish_list.py`, api/README.md | 1c | window off, open, closed; update of a cached, an uncached and a mapped-only game; cap including unlisted rows, 24-hour edge; space, unknown size, unknown free space; waiting uses no attempt and logs once |
| **FINISH-SWITCH-API-1** | api: `config.py`, `settings_store.py`, `finish_list.py`, `event_sweep.py`, api/README.md, env examples and compose passthrough | 1d | default, env, stored value; each behaviour with the switch and the miss trigger on and off; off and on again |
| **FINISH-SWITCH-UI-1** | the switch in the web and app settings | FINISH-SWITCH-API-1 | shown, saved, read-only when set by env |
| **FINISH-AGENT-1** | agent: `acf/acf.go` (bit table), `acf/appmanifest.go`, `acf/discover.go`, `report/report.go`, `client/client.go`, `cmd/vault-agent/main.go`, fixtures, `agent/README.md` | - | flags 4, 6, 1026, 1030; no name; same app complete in another library; every limit; left out when empty; resend only for exactly this field and only once, not when another error is in the list |
| **FINISH-VERIFY-1** | release notes (see below) | all | on a real PC: start a new game, shut down, see the job after about 25 min; one with the window closed |

Release notes, part of FINISH-VERIFY-1:

- Up to five failed jobs and `job.error` webhooks per game; the limits (3 games
  in 24 hours, 10 GiB).
- Installs that had the miss trigger or the event log off now start downloads on
  their own after the upgrade, as soon as a PC runs the new agent: it is on by
  default, and without a window at any hour. Off with the setting "Finish
  interrupted downloads" or `VAULT_FINISH_INTERRUPTED_DOWNLOADS=false`.
- Without an event log a running prefill does not pause for the returning PC.

Order: FINISH-MEASURE-1, FINISH-API-1b and FINISH-AGENT-1 in parallel, then 1c
and 1d one after the other (same module), then FINISH-VERIFY-1. If 1c turns
out larger than 2 hours, schema and field are split off first.

**Gate (passed 2026-12-27):** 1c, 1d and FINISH-AGENT-1 may be coded before the measurement but are
merged only after M1 (go) and M5. If M1 says no-go, v36 and the field are
dropped and rc25 ships 1b, which is useful alone and needs no new agent.

Follow-ups, not in rc25: **FINISH-ORIGIN-1** (reason on the job, web and app
line, needs its own exception), **FINISH-GAP-1** (the 10-minute gap).

## Upgrade and rollback

- Order does not matter. Server first is the normal way, because the server
  offers the matching agent. New games are only finished for PCs with the new
  agent; the retry of failed updates works with old agents too.
- The agent changes, so rc25 releases a new agent version (ADR-0031). Its
  `minimum_version` stays `0.1.0-rc17`.
- First start: v35 adds one empty table, v36 one empty column. Old failures
  are not retried.
- Rollback of the server: an older build refuses a v35 or v36 file (api:
  `db.py:1244-1249`), so it needs the database backup taken before the
  upgrade. The new agent keeps working with the older server through the
  resend.
- Turning it off without a rollback: the setting "Finish interrupted
  downloads".

## Questions for the operator, answered 2026-12-27

1. **The freeze exception** above, with its limits (3 games per 24 hours,
   10 GiB reserve): yes or no. **Yes**, with the amendment above.
2. **FINISH-UNCACHED-1: an interrupted update of a game that is installed but
   not in the cache.**
   - Weg A (recommended): do not start it. With a window set, the nightly
     sweep loads installed games anyway.
   - Weg B: load the whole game, under the same rules as a new one (window,
     cap, space). For a small patch this can mean 100 GB. Because
     `bytes_total` is then only the patch, the space check would need another
     size source.
   - **Decided: Weg A.**
3. **FINISH-PAUSED-1: a download paused by hand, then the PC is shut down.**
   - Weg A (recommended): finish it too. A shutdown may set the same bit
     (assumption 4), and the cost is only traffic and disk space.
   - Weg B: leave paused downloads alone. Only possible if M2 and M3 show that
     Steam tells the two cases apart.
   - **Decided: Weg A.**
4. **FINISH-SWITCH-1: how to turn it off.**
   - Weg A (recommended): together with the cache-miss trigger, no new
     setting. Plainly: switching it off also stops the automatic updates by
     day that follow a PC's download; only the nightly sweep is left, if a
     window is set.
   - Weg B: an own switch "Finish interrupted downloads" (default on). Adds
     one setting to the exception (`config.py`, `settings_store.py`, web and
     app settings, about one more package).
   - **Decided: Weg B.**
5. **FINISH-MIXED-1: one PC lists a game as new, another as an update.**
   - Weg A (recommended): the update rules as soon as one PC lists it as an
     unfinished update, so it starts only when it is cached.
   - Weg B: the rules of the offline PC's own entry, so a full download is
     possible.
   - **Decided 2026-12-27: Weg B.**

Open since 2026-12-27: **FINISH-MIXED-2, several offline PCs disagree among
themselves.**

- Weg A (recommended): each offline PC's entry is judged on its own; one that
  may start is enough.
- Weg B: the PC that reported last decides.
- Until decided, the row waits.

[lutris]: https://github.com/lutris/lutris/blob/master/docs/steam.rst
[gs-types]: https://docs.rs/crate/game-scanner/1.0.4/source/src/steam/types.rs
[gs-acf]: https://docs.rs/game-scanner/1.1.4/src/game_scanner/steam/acf.rs.html
[sam]: https://github.com/dotfloat/steam-appmanifest/
[gist-1026]: https://gist.github.com/paulirish/758f262379092ff2910a
[gist-staged]: https://gist.github.com/NadnerbD/193484b9ac1a0b9e622feed5c332da48
