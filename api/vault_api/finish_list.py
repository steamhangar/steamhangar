"""The finish list: prefills vault-api completes on its own (ADR-0032).

The list core and the retry of failed miss-triggered prefills came with WP
FINISH-API-1b (behaviour 1 of the ADR's freeze exception). Before it, a
miss-triggered prefill that failed ("Timeout connecting to Steam") was only
tried again on a new miss, which never comes once the PC is off.

* **Feed** (``note_miss_job``): the miss trigger notes every job it queued.
* **Deletion** (``cancel_deleted``): a game deleted from the cache is not
  loaded again by a retry; only a new miss watches it again.
* **PC feed** (WP FINISH-API-1c): apps a PC reports as unfinished get a row
  with source ``agent``. Such a row starts, and is retried, only under the
  rules in ``_may_start`` (WP FINISH-API-1d): the PC is offline, a new game
  waits for the schedule window, an update needs cached content, at most
  ``MAX_STARTS`` games in 24 hours, ``SPACE_RESERVE_BYTES`` stay free.
* **Tick** (``tick``, once per scheduler tick): takes in what the PCs report,
  reads what became of the noted jobs, then queues at most ONE job through
  ``jobs.enqueue_prefill``. The retry of a ``miss`` row runs day or night (the
  schedule window is not consulted, like the miss trigger itself) and neither
  reads nor moves the trigger's cooldown.

On while ``Settings.finish_interrupted_downloads`` is (FINISH-SWITCH-1). While it
is off nothing is noted, settled or started; only rows of PCs that list nothing
any more go. The retries need the miss trigger as well
(``Settings.miss_trigger_enabled``). While only the trigger is off, open
``miss`` rows are settled but not retried, unless a PC lists the app: then the
PC part may start it, under its own rules.

**A failed job is settled exactly once.** ``next_try_at`` is the marker:
NULL = the outcome of ``job_id`` has not been counted yet; set = it was a
failure, already counted, and the row waits. A row with it set is only started
or given a newer job, both of which clear it. That holds across restarts,
because nothing that decides is kept in memory.

``event_sweep`` imports this module for the feed, so this module must not
import ``event_sweep`` or ``scheduler``.
"""

from __future__ import annotations

import logging
import os
import sqlite3
from collections.abc import Callable, Collection, Sequence
from dataclasses import dataclass
from datetime import datetime, timedelta
from typing import Protocol

from vault_api import agent_reports, deletion, jobs, sizes, tool_apps
from vault_api.config import Settings

logger = logging.getLogger(__name__)

#: ``finish_list.source``: the miss trigger, or a PC lists the app as
#: unfinished.
SOURCE_MISS = "miss"
SOURCE_AGENT = "agent"

#: ``finish_list.state``. Everything but ``open`` is closed.
STATE_OPEN = "open"
STATE_DONE = "done"
STATE_NOT_OWNED = "not_owned"
STATE_CANCELLED = "cancelled"
STATE_GAVE_UP = "gave_up"
#: An update of a game that holds no cache content: finishing it would load the
#: whole game (FINISH-UNCACHED-1).
STATE_NOT_CACHED = "not_cached"
#: No PC lists the app any more, but it was started for a PC within
#: ``STARTED_WINDOW`` and must still count for the daily cap.
STATE_UNLISTED = "unlisted"

#: How long a start for a PC is remembered (``first_started_at``).
STARTED_WINDOW = timedelta(hours=24)

#: FINISH-EARLY-CANCEL-1: a prefill cancelled by hand, or a game deleted from the
#: cache, up to this long before a PC first lists the game still counts. A PC
#: reports every 10 minutes by default, so this covers a missed report too, and it
#: ends soon enough for a download started anew later the same day.
CANCEL_HOLDS = timedelta(minutes=30)

#: Games started for PCs within ``STARTED_WINDOW``, retries aside.
MAX_STARTS = 3

#: Must stay free after the full download size of a game started for a PC.
SPACE_RESERVE_BYTES = 10 * 1024**3

#: Steam ``StateFlags`` bits (assumptions of ADR-0032, to be measured).
_INSTALLED = 4
_UPDATE_STARTED = 1024
#: FINISH-PAUSED-1: a download paused by hand (bit 512) counts as unfinished;
#: adding the bit here would leave paused ones alone.
_NOT_UNFINISHED = 1 | 2048 | 4096

#: Wait after the first, second, third and fourth failure. The next failure
#: gives up. Constants on purpose (ADR-0032: not settings).
RETRY_DELAYS = (
    timedelta(minutes=15),
    timedelta(hours=1),
    timedelta(hours=4),
    timedelta(hours=12),
)

#: Jobs that count per trigger, the trigger's own job included.
MAX_ATTEMPTS = len(RETRY_DELAYS) + 1

_CLOSING_STATES = {
    jobs.STATUS_DONE: STATE_DONE,
    jobs.STATUS_NOT_OWNED: STATE_NOT_OWNED,
    jobs.STATUS_CANCELLED: STATE_CANCELLED,
}


def is_unfinished(state_flags: int) -> bool:
    """Has Steam started, and not finished, downloading this app? The one place
    that interprets ``StateFlags``."""
    return bool(state_flags & _UPDATE_STARTED) and not state_flags & _NOT_UNFINISHED


class ClientSnapshot(Protocol):
    """What the list needs of a PC's newest report
    (``scheduler.FreshClientSnapshot``)."""

    @property
    def reported_at(self) -> str: ...
    @property
    def report_interval_seconds(self) -> int | None: ...
    @property
    def app_states(self) -> tuple[agent_reports.AppState, ...]: ...


#: ``event_sweep.is_cached_and_current``: (conn, appid, since).
IsCurrent = Callable[[sqlite3.Connection, int, str], bool]


@dataclass(frozen=True)
class _Entry:
    """One app as one PC lists it. ``offline`` and ``silent`` feed
    ``_Listing.any_offline`` and ``any_silent``."""

    report: str
    offline: bool
    silent: bool
    is_update: bool
    bytes_total: int | None


@dataclass(frozen=True)
class _Listing:
    """One app at least one PC lists as unfinished."""

    #: Newest ``reported_at`` of the PCs listing it.
    newest_report: str
    #: Counted from the start of vault-api at the earliest: may it be started?
    any_offline: bool
    #: By the age of the report alone: is a PC still away after giving up? A
    #: restart of vault-api must not look like a PC coming back.
    any_silent: bool
    #: Is it an update of an installed game (else a new game) on the offline
    #: PC (FINISH-MIXED-1)? ``None``: offline PCs disagree, or none is offline.
    is_update: bool | None
    #: Largest download size stated for that kind of download by any PC: the
    #: size of a patch says nothing about a new game. ``None`` when unknown.
    bytes_total: int | None


@dataclass(frozen=True)
class TickResult:
    """What one tick changed (for tests; the log says the same)."""

    #: ``(appid, state)`` of every row closed in this tick.
    closed: tuple[tuple[int, str], ...] = ()
    #: Apps whose failure was counted in this tick and that wait for a retry.
    waiting: tuple[int, ...] = ()
    #: The app a retry was queued for.
    started: int | None = None


def note_miss_job(
    conn: sqlite3.Connection, appid: int, job_id: int, now: datetime
) -> None:
    """The miss trigger queued ``job_id`` for ``appid``: watch it.

    Any existing row, open or closed, starts over with this job as its first
    attempt; only ``first_started_at`` (the PC part's daily cap) survives.
    """
    with jobs.immediate_transaction(conn):
        conn.execute(
            """
            INSERT INTO finish_list (appid, source, state, added_at, attempts, job_id)
            VALUES (?, ?, ?, ?, 1, ?)
            ON CONFLICT(appid) DO UPDATE SET
                source = excluded.source, state = excluded.state,
                added_at = excluded.added_at, attempts = excluded.attempts,
                job_id = excluded.job_id, next_try_at = NULL, closed_at = NULL
            """,
            (appid, SOURCE_MISS, STATE_OPEN, jobs.to_utc_iso(now), job_id),
        )


def cancel_deleted(conn: sqlite3.Connection, appids: Collection[int]) -> list[int]:
    """The operator deletes these apps from the cache: no retry may reload them.

    Called by ``DELETE /v1/cache/{appid}`` before the first file is removed.
    ``apps.status`` cannot replace this call: a partly failed deletion leaves
    'error', exactly like a failed prefill. A ``gave_up`` row is closed for
    good too, and so is a ``not_cached`` one, so the PC part's reopening rules
    cannot bring the game back. Every other app gets a ``cancelled`` row as well,
    kept for ``CANCEL_HOLDS`` (``_remove``), for a PC that has not reported the
    game yet.
    Returns the apps something was still waiting for.
    """
    if not appids:
        return []
    marks = ", ".join("?" for _ in appids)
    with jobs.immediate_transaction(conn):
        rows = conn.execute(
            f"SELECT appid FROM finish_list WHERE appid IN ({marks}) AND state IN (?, ?, ?)",
            (*appids, STATE_OPEN, STATE_GAVE_UP, STATE_NOT_CACHED),
        ).fetchall()
        now = jobs.utcnow_iso()
        conn.executemany(
            """
            INSERT INTO finish_list (appid, source, state, added_at, closed_at, attempts)
            VALUES (?, ?, ?, ?, ?, 0)
            ON CONFLICT(appid) DO UPDATE SET
                state = excluded.state, closed_at = excluded.closed_at
            """,
            [(appid, SOURCE_AGENT, STATE_CANCELLED, now, now) for appid in appids],
        )
    cancelled = sorted(int(row["appid"]) for row in rows)
    if cancelled:
        logger.info(
            "finish-list: no further retries for %s, deleted from the cache.", cancelled
        )
    return cancelled


def _listings(
    clients: Sequence[ClientSnapshot], started_at: datetime | None, now: datetime
) -> dict[int, _Listing]:
    """The unfinished apps of all PCs. Steam tool apps are left out.

    A PC is offline by ``agent_reports.presence``, counted from its last report
    or from the start of vault-api, whichever is later.
    """
    entries: dict[int, list[_Entry]] = {}
    for client in clients:
        states = [
            state
            for state in client.app_states
            if is_unfinished(state.state_flags) and not tool_apps.is_tool_app(state.appid)
        ]
        reported = jobs.parse_utc_iso(client.reported_at)
        if not states or reported is None:
            continue

        def offline_since(moment: datetime, interval: int | None) -> bool:
            state, _after = agent_reports.presence(jobs.to_utc_iso(moment), interval, now)
            return state == "offline"

        interval = client.report_interval_seconds
        silent = offline_since(reported, interval)
        offline = silent and (
            started_at is None or offline_since(max(reported, started_at), interval)
        )
        report = jobs.to_utc_iso(reported)
        for state in states:
            entries.setdefault(state.appid, []).append(
                _Entry(
                    report=report,
                    offline=offline,
                    silent=silent,
                    is_update=bool(state.state_flags & _INSTALLED),
                    bytes_total=state.bytes_total,
                )
            )
    return {appid: _combine(of_app) for appid, of_app in entries.items()}


def _combine(entries: list[_Entry]) -> _Listing:
    kinds = {entry.is_update for entry in entries if entry.offline}
    is_update = kinds.pop() if len(kinds) == 1 else None
    known_sizes = [
        entry.bytes_total
        for entry in entries
        if entry.is_update == is_update and entry.bytes_total is not None
    ]
    return _Listing(
        newest_report=max(entry.report for entry in entries),
        any_offline=any(entry.offline for entry in entries),
        any_silent=any(entry.silent for entry in entries),
        is_update=is_update,
        bytes_total=max(known_sizes, default=None),
    )


def _just_now(moment: object, now: datetime) -> bool:
    """Within ``CANCEL_HOLDS``? Either side of ``now``, which is the start of the
    tick: a deletion during a long tick is newer."""
    at = jobs.parse_utc_iso(str(moment)) if moment is not None else None
    return at is not None and abs(now - at) < CANCEL_HOLDS


def _just_cancelled(conn: sqlite3.Connection, appid: int, now: datetime) -> bool:
    """Was the app's newest prefill cancelled by hand just now?"""
    job = conn.execute(
        "SELECT status, finished_at FROM jobs WHERE appid = ? AND type = ? "
        "ORDER BY id DESC LIMIT 1",
        (appid, jobs.JOB_TYPE_PREFILL),
    ).fetchone()
    return (
        job is not None
        and job["status"] == jobs.STATUS_CANCELLED
        and _just_now(job["finished_at"], now)
    )


def _feed_clients(
    conn: sqlite3.Connection, listings: dict[int, _Listing], now: datetime
) -> None:
    """Open a row for every listed app that has none, and reopen a row that
    gave up once somebody uses the PC again, or that was closed as an update of
    an uncached game once the offline PC has the game as new. A new row starts as
    ``cancelled`` when the game's prefill was just cancelled. Every other row
    stays as it is; a ``miss`` row in particular keeps its source."""
    if not listings:
        return
    opened: list[int] = []
    refused: list[int] = []
    reopened: list[int] = []
    with jobs.immediate_transaction(conn):
        rows = {
            int(row["appid"]): row
            for row in conn.execute("SELECT appid, state, closed_at FROM finish_list")
        }
        for appid in sorted(listings):
            listing = listings[appid]
            row = rows.get(appid)
            if row is None or row["state"] == STATE_UNLISTED:
                # Listed (again): a new count. first_started_at is kept, so a
                # listing that comes and goes cannot get around the daily cap
                # (``_waits_for``).
                cancelled = _just_cancelled(conn, appid, now)
                conn.execute(
                    """
                    INSERT INTO finish_list
                        (appid, source, state, added_at, closed_at, attempts)
                    VALUES (?, ?, ?, ?, ?, 0)
                    ON CONFLICT(appid) DO UPDATE SET
                        source = excluded.source, state = excluded.state,
                        added_at = excluded.added_at, attempts = excluded.attempts,
                        job_id = NULL, next_try_at = NULL, closed_at = excluded.closed_at
                    """,
                    (
                        appid,
                        SOURCE_AGENT,
                        STATE_CANCELLED if cancelled else STATE_OPEN,
                        jobs.to_utc_iso(now),
                        jobs.to_utc_iso(now) if cancelled else None,
                    ),
                )
                (refused if cancelled else opened).append(appid)
            elif (
                row["state"] == STATE_GAVE_UP
                and row["closed_at"] is not None
                and listing.newest_report > str(row["closed_at"])
                and not listing.any_silent
            ):
                # One more try per PC session, not five.
                conn.execute(
                    "UPDATE finish_list SET state = ?, source = ?, attempts = ?, "
                    "job_id = NULL, next_try_at = NULL, closed_at = NULL WHERE appid = ?",
                    (STATE_OPEN, SOURCE_AGENT, MAX_ATTEMPTS - 1, appid),
                )
                reopened.append(appid)
            elif row["state"] == STATE_NOT_CACHED and listing.is_update is False:
                # Only an update is ever closed like that, so it cannot repeat
                # while the PCs stay as they are. Attempts and times are kept:
                # still at most MAX_ATTEMPTS jobs per listing.
                conn.execute(
                    "UPDATE finish_list SET state = ?, closed_at = NULL WHERE appid = ?",
                    (STATE_OPEN, appid),
                )
                reopened.append(appid)
    if opened or reopened:
        logger.info(
            "finish-list: unfinished on a PC: new %s, open again %s.",
            agent_reports.sample_ids(opened), agent_reports.sample_ids(reopened),
        )
    if refused:
        logger.info(
            "finish-list: unfinished on a PC, but not finished here: %s, the prefill "
            "was cancelled shortly before.", agent_reports.sample_ids(refused),
        )


def _remove(conn: sqlite3.Connection, listed: Collection[int], now: datetime) -> None:
    """Drop the rows no PC lists any more, except open ``miss`` rows. A row
    started for a PC in the last 24 hours stays as ``unlisted`` until then, and
    a ``cancelled`` one as it is for ``CANCEL_HOLDS``."""
    remembered = jobs.to_utc_iso(now - STARTED_WINDOW)
    with jobs.immediate_transaction(conn):
        for row in conn.execute(
            "SELECT appid, source, state, closed_at, first_started_at FROM finish_list"
        ).fetchall():
            appid = int(row["appid"])
            if appid in listed or (
                row["source"] == SOURCE_MISS and row["state"] == STATE_OPEN
            ):
                continue
            if row["state"] == STATE_CANCELLED and _just_now(row["closed_at"], now):
                continue
            started = row["first_started_at"]
            if started is None or not remembered < str(started) <= jobs.to_utc_iso(now):
                conn.execute("DELETE FROM finish_list WHERE appid = ?", (appid,))
            elif row["state"] != STATE_UNLISTED:
                conn.execute(
                    "UPDATE finish_list SET state = ?, closed_at = ? WHERE appid = ?",
                    (STATE_UNLISTED, jobs.to_utc_iso(now), appid),
                )


def _try_remove(
    conn: sqlite3.Connection,
    listings: dict[int, _Listing] | None,
    now: datetime,
    held: dict[int, str],
) -> None:
    if listings is None:  # unknown is not the same as "no PC lists anything"
        return
    try:
        _remove(conn, listings.keys(), now)
        if held:
            waiting = {
                int(row["appid"])
                for row in conn.execute(
                    "SELECT appid FROM finish_list WHERE state = ?", (STATE_OPEN,)
                )
            }
            for appid in held.keys() - waiting:
                del held[appid]
    except Exception:
        logger.exception("finish-list: could not drop rows no longer needed.")


def tick(
    conn: sqlite3.Connection,
    settings: Settings,
    now: datetime,
    *,
    clients: Sequence[ClientSnapshot] | None = (),
    started_at: datetime | None = None,
    is_current: IsCurrent | None = None,
    held: dict[int, str] | None = None,
) -> TickResult:
    """One step: take in the PCs' lists, settle every open row, drop what is not
    needed any more, start one job.

    ``clients`` are the newest reports that count (``scheduler`` applies the
    age limit), ``None`` when they could not be read: the PCs' rows then stay
    as they are. ``started_at`` is the start of vault-api. ``held`` is the
    caller's memory of which app waits for what, passed to every tick so that
    waiting is logged once. It decides nothing but how often the disk is walked
    for a ``miss`` row (``_HELD_NOT_CACHED``).
    """
    held = {} if held is None else held
    enabled = settings.finish_interrupted_downloads  # FINISH-SWITCH-1
    listings: dict[int, _Listing] | None = None
    try:
        if clients is not None:
            listings = _listings(clients, started_at, now)
            if enabled:
                _feed_clients(conn, listings, now)
    except Exception:
        # The retries below do not depend on it.
        logger.exception("finish-list: could not take in the PCs' lists.")
    if not enabled:
        # Off: nothing is noted, settled or started, but the rows of a PC that
        # was deleted or lists nothing any more still go.
        _try_remove(conn, listings, now, held)
        return TickResult()

    closed: list[tuple[int, str]] = []
    waiting: list[int] = []
    busy = False
    rows = conn.execute(
        "SELECT appid, job_id FROM finish_list WHERE state = ? ORDER BY added_at, appid",
        (STATE_OPEN,),
    ).fetchall()
    not_owned: set[int] = set()
    if any(row["job_id"] is None for row in rows):  # nothing else asks for it
        try:
            not_owned = jobs.not_owned_appids(conn, now)
        except Exception:
            logger.exception("finish-list: could not read the not-owned apps.")
    for row in rows:
        appid = int(row["appid"])
        try:
            outcome = _settle(conn, appid, now, is_current, not_owned)
        except Exception:
            # One bad row must not keep the others from being settled.
            logger.exception("finish-list: could not settle app %d; skipped.", appid)
            continue
        if outcome.closed is not None:
            closed.append((appid, outcome.closed))
        elif outcome.failed:
            waiting.append(appid)
        busy = busy or outcome.busy

    _try_remove(conn, listings, now, held)
    started = None if busy else _start_one(conn, settings, now, listings or {}, held)
    return TickResult(closed=tuple(closed), waiting=tuple(waiting), started=started)


@dataclass(frozen=True)
class _Outcome:
    closed: str | None = None
    #: A failure was counted now.
    failed: bool = False
    #: The row's job is queued, running or paused for client priority.
    busy: bool = False


def _settle(
    conn: sqlite3.Connection,
    appid: int,
    now: datetime,
    is_current: IsCurrent | None,
    not_owned: Collection[int],
) -> _Outcome:
    """Apply the outcome of the app's newest prefill job to its open row.

    A row without a job (from a PC) adopts the app's active one; without any,
    it is over when the cache was confirmed current since the row was added,
    when the account does not own the app, or when a job for it was cancelled
    by hand since then (queued and cancelled between two ticks).

    Read and write share one ``BEGIN IMMEDIATE``: a manual Retry arrives on an
    HTTP thread and must land either before or after this decision.
    """
    with jobs.immediate_transaction(conn):
        row = conn.execute(
            "SELECT job_id, attempts, next_try_at, added_at FROM finish_list "
            "WHERE appid = ? AND state = ?",
            (appid, STATE_OPEN),
        ).fetchone()
        if row is None:
            return _Outcome()
        # 0 = no job yet; real ids start at 1.
        job_id = int(row["job_id"] or 0)
        attempts = int(row["attempts"])
        counted = row["next_try_at"] is not None

        job = conn.execute(
            """
            SELECT id, status, stop_request, pause_reason, finished_at FROM jobs
            WHERE appid = ? AND type = ? AND id >= ?
            ORDER BY id DESC LIMIT 1
            """,
            (appid, jobs.JOB_TYPE_PREFILL, job_id),
        ).fetchone()

        if job_id == 0 and (job is None or job["status"] not in jobs.ACTIVE_STATUSES):
            if is_current is not None and is_current(conn, appid, str(row["added_at"])):
                over = STATE_DONE
            elif appid in not_owned:
                over = STATE_NOT_OWNED
            elif (
                job is not None
                and job["status"] == jobs.STATUS_CANCELLED
                and str(job["finished_at"]) >= str(row["added_at"])
            ):
                over = STATE_CANCELLED
            else:
                return _Outcome()
            conn.execute(
                "UPDATE finish_list SET state = ?, closed_at = ? WHERE appid = ?",
                (over, jobs.to_utc_iso(now), appid),
            )
            return _Outcome(closed=over)

        if job is not None and int(job["id"]) > job_id:
            # A manual Retry, a sweep, or our own retry whose job_id a crash
            # kept from being written: adopted, and it counts.
            job_id = int(job["id"])
            attempts += 1
            counted = False
            conn.execute(
                "UPDATE finish_list SET job_id = ?, attempts = ?, next_try_at = NULL "
                "WHERE appid = ?",
                (job_id, attempts, appid),
            )

        status = None if job is None else str(job["status"])
        if status in jobs.ACTIVE_STATUSES:
            paused_by_hand = (
                status == jobs.STATUS_PAUSED
                and jobs.effective_pause_reason(dict(job)) == jobs.PAUSE_REASON_MANUAL
            )
            return _Outcome(busy=not paused_by_hand)

        state = None if status is None else _CLOSING_STATES.get(status)
        if state is None:
            if counted:
                return _Outcome()
            # 'error', or the row was deleted from the history: a failure.
            if attempts < MAX_ATTEMPTS:
                retry_at = now + RETRY_DELAYS[max(attempts, 1) - 1]
                conn.execute(
                    "UPDATE finish_list SET next_try_at = ? WHERE appid = ?",
                    (jobs.to_utc_iso(retry_at), appid),
                )
            else:
                state = STATE_GAVE_UP
        if state is not None:
            conn.execute(
                "UPDATE finish_list SET state = ?, closed_at = ? WHERE appid = ?",
                (state, jobs.to_utc_iso(now), appid),
            )

    # Logged after the commit, once per change: a counted row never gets here
    # again.
    if state is None:
        logger.info(
            "finish-list: prefill job %d for app %d failed (attempt %d of %d); "
            "next attempt at %s.",
            job_id, appid, attempts, MAX_ATTEMPTS, jobs.to_utc_iso(retry_at),
        )
        return _Outcome(failed=True)
    if state == STATE_GAVE_UP:
        logger.warning(
            "finish-list: giving up on app %d after %d failed attempts (last job "
            "%d). A later cache miss or a manual prefill tries again.",
            appid, attempts, job_id,
        )
    return _Outcome(closed=state)


def _close(conn: sqlite3.Connection, appid: int, state: str, now: datetime) -> None:
    with jobs.immediate_transaction(conn):
        conn.execute(
            "UPDATE finish_list SET state = ?, closed_at = ? WHERE appid = ? AND state = ?",
            (state, jobs.to_utc_iso(now), appid, STATE_OPEN),
        )


def _cache_readable(cache_root: str) -> bool:
    """Can ``depot/`` be listed? ``sizes`` reports a missing or unreadable one
    as an empty cache, which must not close a row for good."""
    try:
        with os.scandir(os.path.join(cache_root, "depot")):
            return True
    except OSError:
        return False


def _is_cached(conn: sqlite3.Connection, cache_root: str, appid: int) -> bool | None:
    """Does the app hold cache content? ``None``: the cache is empty, which is
    what an unmounted volume looks like, or cannot be read. A walk over the
    whole cache, unless it is unreadable."""
    if not _cache_readable(cache_root):
        return None
    depot_bytes = sizes.scan_depot_dir_bytes(cache_root)
    if not depot_bytes:
        return None
    if appid in deletion.appids_with_cache_content(conn, depot_bytes):
        return True
    # Still there after the walk? Else the volume went away during it.
    return False if _cache_readable(cache_root) else None


#: Why an open ``miss`` row waits while the trigger is off. Kept with the newest
#: report it is based on: the disk is walked again once a listing PC reported.
_HELD_NOT_CACHED = "its unfinished update is not in the cache"


def _hold(held: dict[int, str], appid: int, reason: str) -> None:
    """Log once that a row starts to wait, and for what."""
    if held.get(appid) != reason:
        logger.info("finish-list: app %d waits: %s.", appid, reason)
        held[appid] = reason


def _waits_for(
    conn: sqlite3.Connection,
    settings: Settings,
    now: datetime,
    listing: _Listing,
    first_started_at: str | None,
    first_start: bool,
) -> str | None:
    """The limit that holds a PC's app back, as text for the log, or None."""
    if first_start:
        # Retries of a started game take no slot. Closed and unlisted rows
        # count, and so does one a miss has taken over. A row remembers one
        # start only, so a game that was listed again must not start twice
        # within the window: the second start would not be counted.
        remembered = jobs.to_utc_iso(now - STARTED_WINDOW)
        if first_started_at is not None and first_started_at > remembered:
            return "it was already started for a PC in the last 24 hours"
        started = conn.execute(
            "SELECT COUNT(*) FROM finish_list "
            "WHERE first_started_at > ? AND first_started_at <= ?",
            (remembered, jobs.to_utc_iso(now)),
        ).fetchone()[0]
        if started >= MAX_STARTS:
            return f"{MAX_STARTS} games were started for PCs in the last 24 hours"
    free = sizes.free_disk_bytes(settings.cache_root)
    if listing.bytes_total is None or free is None:
        # An update of a cached game may start, as through the miss trigger.
        return None if listing.is_update else "download size or free space unknown"
    if free - listing.bytes_total < SPACE_RESERVE_BYTES:
        return "less than 10 GiB would stay free"
    return None


def _may_start(
    conn: sqlite3.Connection,
    settings: Settings,
    now: datetime,
    appid: int,
    listing: _Listing | None,
    first_started_at: str | None,
    first_start: bool,
    held: dict[int, str],
    is_miss: bool,
) -> bool:
    """The start rules for a PC's row (ADR-0032, "Start"), retries included.
    ``is_miss``: an open ``miss`` row judged here because the trigger is off. It
    is never closed here, so that its retry goes on with the trigger."""
    if listing is None or not listing.any_offline:
        return False
    if listing.is_update is None:
        # FINISH-MIXED-1: the entry of the offline PC decides, and there is not
        # one answer. Nothing is started.
        _hold(
            held, appid,
            "one offline PC lists it as a new game, another as an update",
        )
        return False
    if (
        not listing.is_update
        and settings.schedule_window is not None
        and not settings.schedule_window.contains(now)
    ):
        return False

    reason = _waits_for(conn, settings, now, listing, first_started_at, first_start)
    if reason is not None:
        _hold(held, appid, reason)
        return False

    # Last, because it walks the disk. The walk of a filled cache ends in a
    # start, a closed row or, for a miss row, the note in ``held``, so it does
    # not repeat every minute.
    note = f"{_HELD_NOT_CACHED} (last report {listing.newest_report})"
    if is_miss and listing.is_update and held.get(appid) == note:
        return False
    cached = _is_cached(conn, settings.cache_root, appid) if listing.is_update else True
    if cached is None:
        _hold(held, appid, "the cache directory is empty or cannot be read")
        return False
    if not cached and is_miss:
        if not held.get(appid, "").startswith(_HELD_NOT_CACHED):
            _hold(held, appid, _HELD_NOT_CACHED)
        held[appid] = note
        return False
    held.pop(appid, None)
    if not cached:
        # FINISH-UNCACHED-1: do not load the whole game for an update.
        _close(conn, appid, STATE_NOT_CACHED, now)
        logger.info(
            "finish-list: the unfinished update of app %d is not started, "
            "because the game is not in the cache.", appid,
        )
        return False
    return True


def _start_one(
    conn: sqlite3.Connection,
    settings: Settings,
    now: datetime,
    listings: dict[int, _Listing],
    held: dict[int, str],
) -> int | None:
    """Queue one due job; ``None`` when nothing is due or allowed.

    Miss-triggered retries first, then the PCs' updates, then their new games,
    each oldest first. A row that cannot be queued is skipped, so it never
    blocks the next one. With the miss trigger off there are no miss retries;
    an open ``miss`` row is then judged like a PC's row. It stays a ``miss``
    row: once the trigger is on again, a new game started that way is retried
    under the miss rules (no window, cap or space check).
    """
    retry_misses = settings.miss_trigger_enabled
    # A row with a job and no next_try_at is not settled yet: never due.
    rows = conn.execute(
        """
        SELECT appid, source, attempts, added_at, first_started_at FROM finish_list
        WHERE state = ?
          AND (next_try_at <= ?
               OR (source = ? AND next_try_at IS NULL AND job_id IS NULL))
        ORDER BY added_at, appid
        """,
        (STATE_OPEN, jobs.to_utc_iso(now), SOURCE_AGENT),
    ).fetchall()

    def order(row: sqlite3.Row) -> int:
        if row["source"] == SOURCE_MISS and retry_misses:
            return 0
        listing = listings.get(int(row["appid"]))
        return 1 if listing is not None and listing.is_update else 2

    for row in sorted(rows, key=order):
        appid = int(row["appid"])
        for_pc = row["source"] == SOURCE_AGENT or not retry_misses
        # Not started since it was listed: a new start, not a retry.
        first_started_at = row["first_started_at"]
        if first_started_at is not None and first_started_at > jobs.to_utc_iso(now):
            first_started_at = None  # written while the clock was ahead
        first_start = first_started_at is None or first_started_at < row["added_at"]
        try:
            # Any active job, a GC job included; a prefill queued since the
            # settle step is adopted by the next tick.
            if jobs.active_job_for_app(conn, appid) is not None:
                continue
            if for_pc and not _may_start(
                conn, settings, now, appid, listings.get(appid),
                first_started_at, first_start, held, row["source"] == SOURCE_MISS,
            ):
                continue
            job, created = jobs.enqueue_prefill(conn, appid)
        except tool_apps.ToolAppNotPrefillable:
            # Became a tool app with an upgrade: never prefilled any more.
            _close(conn, appid, STATE_CANCELLED, now)
            logger.info(
                "finish-list: app %d is a Steam tool app now; no further retries.", appid
            )
            continue
        except Exception:
            logger.exception("finish-list: could not queue app %d; skipped.", appid)
            continue
        # A crash before this write is harmless: the job is newer than the
        # stored job_id, so the next tick adopts it with the same count.
        attempt = int(row["attempts"]) + 1
        with jobs.immediate_transaction(conn):
            noted = conn.execute(
                "UPDATE finish_list SET job_id = ?, attempts = ?, next_try_at = NULL, "
                "first_started_at = COALESCE(?, first_started_at) "
                "WHERE appid = ? AND state = ?",
                (
                    int(job["id"]),  # type: ignore[call-overload]
                    attempt,
                    jobs.to_utc_iso(now) if for_pc and created and first_start else None,
                    appid,
                    STATE_OPEN,
                ),
            ).rowcount
        if not noted:
            # The game was deleted from the cache since the row was read.
            if created:
                jobs.cancel_job(conn, int(job["id"]))  # type: ignore[call-overload]
            continue
        logger.info(
            "finish-list: queued prefill job %s for app %d%s (attempt %d of %d).",
            job["id"], appid,
            ", left unfinished by an offline PC" if for_pc else " again",
            attempt, MAX_ATTEMPTS,
        )
        return appid
    return None
