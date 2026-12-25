"""The finish list: prefills vault-api completes on its own (ADR-0032).

The list core and the retry of failed miss-triggered prefills came with WP
FINISH-API-1b (behaviour 1 of the ADR's freeze exception). Before it, a
miss-triggered prefill that failed ("Timeout connecting to Steam") was only
tried again on a new miss, which never comes once the PC is off.

* **Feed** (``note_miss_job``): the miss trigger notes every job it queued.
* **Deletion** (``cancel_deleted``): a game deleted from the cache is not
  loaded again by a retry; only a new miss watches it again.
* **PC feed** (WP FINISH-API-1c): apps a PC reports as unfinished get a row
  with source ``agent``. Such a row is watched but NEVER started here: the
  start rules (offline, window, cap, space) are WP FINISH-API-1d.
* **Tick** (``tick``, once per scheduler tick): takes in what the PCs report,
  reads what became of the noted jobs, then queues at most ONE retry through ``jobs.enqueue_prefill``. A
  retry runs day or night (the schedule window is not consulted, like the miss
  trigger itself) and neither reads nor moves the trigger's cooldown.

On exactly when the miss trigger is on (``Settings.miss_trigger_enabled``).
While it is off nothing is noted, settled or started; open ``miss`` rows stay.

**A failed job is settled exactly once.** ``next_try_at`` is the marker:
NULL = the outcome of ``job_id`` has not been counted yet; set = it was a
failure, already counted, and the row waits. A row with it set is only started
or given a newer job, both of which clear it. That holds across restarts,
because nothing is kept in memory.

``event_sweep`` imports this module for the feed, so this module must not
import ``event_sweep`` or ``scheduler``.
"""

from __future__ import annotations

import logging
import sqlite3
from collections.abc import Callable, Collection, Sequence
from dataclasses import dataclass
from datetime import datetime, timedelta
from typing import Protocol

from vault_api import agent_reports, jobs, tool_apps
from vault_api.config import Settings

logger = logging.getLogger(__name__)

#: ``finish_list.source``: the miss trigger, or a PC lists the app as
#: unfinished.
SOURCE_MISS = "miss"
SOURCE_AGENT = "agent"

#: ``finish_list.state``. Everything but ``open`` is closed. The ADR's
#: ``not_cached`` belongs to the start rules (WP FINISH-API-1d).
STATE_OPEN = "open"
STATE_DONE = "done"
STATE_NOT_OWNED = "not_owned"
STATE_CANCELLED = "cancelled"
STATE_GAVE_UP = "gave_up"
#: No PC lists the app any more, but it was started for a PC within
#: ``STARTED_WINDOW`` and must still count for the daily cap.
STATE_UNLISTED = "unlisted"

#: How long a start for a PC is remembered (``first_started_at``).
STARTED_WINDOW = timedelta(hours=24)

#: Steam ``StateFlags`` bits (assumptions of ADR-0032, to be measured).
_UPDATE_STARTED = 1024
_NOT_UNFINISHED = 1 | 2048 | 4096

#: Wait after the first, second, third and fourth failure. The next failure
#: gives up. Constants on purpose (ADR-0032: no new settings).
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
class _Listing:
    """One app at least one PC lists as unfinished."""

    #: Newest ``reported_at`` of the PCs listing it.
    newest_report: str
    #: Counted from the start of vault-api at the earliest: may it be started?
    any_offline: bool
    #: By the age of the report alone: is a PC still away after giving up? A
    #: restart of vault-api must not look like a PC coming back.
    any_silent: bool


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
    good too, so the PC part's reopening rule cannot bring the game back.
    Returns the apps whose row was closed.
    """
    if not appids:
        return []
    marks = ", ".join("?" for _ in appids)
    with jobs.immediate_transaction(conn):
        rows = conn.execute(
            f"UPDATE finish_list SET state = ?, closed_at = ? "
            f"WHERE appid IN ({marks}) AND state IN (?, ?) RETURNING appid",
            (STATE_CANCELLED, jobs.utcnow_iso(), *appids, STATE_OPEN, STATE_GAVE_UP),
        ).fetchall()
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
    listings: dict[int, _Listing] = {}
    for client in clients:
        appids = [
            state.appid
            for state in client.app_states
            if is_unfinished(state.state_flags) and not tool_apps.is_tool_app(state.appid)
        ]
        reported = jobs.parse_utc_iso(client.reported_at)
        if not appids or reported is None:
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
        for appid in appids:
            known = listings.get(appid, _Listing(report, False, False))
            listings[appid] = _Listing(
                newest_report=max(known.newest_report, report),
                any_offline=known.any_offline or offline,
                any_silent=known.any_silent or silent,
            )
    return listings


def _feed_clients(
    conn: sqlite3.Connection, listings: dict[int, _Listing], now: datetime
) -> None:
    """Open a row for every listed app that has none, and reopen a row that
    gave up once somebody uses the PC again. Every other row stays as it is;
    a ``miss`` row in particular keeps its source."""
    if not listings:
        return
    opened: list[int] = []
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
                # Listed (again): a new count; first_started_at is kept, so a
                # listing that comes and goes cannot get around the daily cap.
                conn.execute(
                    """
                    INSERT INTO finish_list (appid, source, state, added_at, attempts)
                    VALUES (?, ?, ?, ?, 0)
                    ON CONFLICT(appid) DO UPDATE SET
                        source = excluded.source, state = excluded.state,
                        added_at = excluded.added_at, attempts = excluded.attempts,
                        job_id = NULL, next_try_at = NULL, closed_at = NULL
                    """,
                    (appid, SOURCE_AGENT, STATE_OPEN, jobs.to_utc_iso(now)),
                )
                opened.append(appid)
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
    if opened or reopened:
        logger.info(
            "finish-list: unfinished on a PC: new %s, open again %s.",
            agent_reports.sample_ids(opened), agent_reports.sample_ids(reopened),
        )


def _remove(conn: sqlite3.Connection, listed: Collection[int], now: datetime) -> None:
    """Drop the rows no PC lists any more, except open ``miss`` rows. A row
    started for a PC in the last 24 hours stays as ``unlisted`` until then."""
    remembered = jobs.to_utc_iso(now - STARTED_WINDOW)
    with jobs.immediate_transaction(conn):
        for row in conn.execute(
            "SELECT appid, source, state, first_started_at FROM finish_list"
        ).fetchall():
            appid = int(row["appid"])
            if appid in listed or (
                row["source"] == SOURCE_MISS and row["state"] == STATE_OPEN
            ):
                continue
            started = row["first_started_at"]
            if started is None or str(started) <= remembered:
                conn.execute("DELETE FROM finish_list WHERE appid = ?", (appid,))
            elif row["state"] != STATE_UNLISTED:
                conn.execute(
                    "UPDATE finish_list SET state = ?, closed_at = ? WHERE appid = ?",
                    (STATE_UNLISTED, jobs.to_utc_iso(now), appid),
                )


def _try_remove(
    conn: sqlite3.Connection, listings: dict[int, _Listing] | None, now: datetime
) -> None:
    if listings is None:  # unknown is not the same as "no PC lists anything"
        return
    try:
        _remove(conn, listings.keys(), now)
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
) -> TickResult:
    """One step: take in the PCs' lists, settle every open row, drop what is not
    needed any more, start one retry.

    ``clients`` are the newest reports that count (``scheduler`` applies the
    age limit), ``None`` when they could not be read: the PCs' rows then stay
    as they are. ``started_at`` is the start of vault-api.
    """
    enabled = settings.miss_trigger_enabled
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
        _try_remove(conn, listings, now)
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

    _try_remove(conn, listings, now)
    started = None if busy else _start_one(conn, now)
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
    or when the account does not own the app.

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
            SELECT id, status, stop_request, pause_reason FROM jobs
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


def _start_one(conn: sqlite3.Connection, now: datetime) -> int | None:
    """Queue the oldest due retry; ``None`` when nothing is due.

    ``miss`` rows only: a PC's row must pass the start rules of ADR-0032 first,
    and those come with WP FINISH-API-1d.

    A row that cannot be queued is skipped, so it never blocks the next one.
    """
    rows = conn.execute(
        """
        SELECT appid, attempts FROM finish_list
        WHERE state = ? AND source = ?
          AND next_try_at IS NOT NULL AND next_try_at <= ?
        ORDER BY added_at, appid
        """,
        (STATE_OPEN, SOURCE_MISS, jobs.to_utc_iso(now)),
    ).fetchall()
    for row in rows:
        appid = int(row["appid"])
        # Any active job, a GC job included; a prefill queued since the settle
        # step is adopted by the next tick.
        if jobs.active_job_for_app(conn, appid) is not None:
            continue
        try:
            job, created = jobs.enqueue_prefill(conn, appid)
        except tool_apps.ToolAppNotPrefillable:
            # Became a tool app with an upgrade: never prefilled any more.
            with jobs.immediate_transaction(conn):
                conn.execute(
                    "UPDATE finish_list SET state = ?, closed_at = ? "
                    "WHERE appid = ? AND state = ?",
                    (STATE_CANCELLED, jobs.to_utc_iso(now), appid, STATE_OPEN),
                )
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
                "UPDATE finish_list SET job_id = ?, attempts = ?, next_try_at = NULL "
                "WHERE appid = ? AND state = ?",
                (int(job["id"]), attempt, appid, STATE_OPEN),  # type: ignore[call-overload]
            ).rowcount
        if not noted:
            # The game was deleted from the cache since the row was read.
            if created:
                jobs.cancel_job(conn, int(job["id"]))  # type: ignore[call-overload]
            continue
        logger.info(
            "finish-list: queued prefill job %s for app %d again (attempt %d of %d).",
            job["id"], appid, attempt, MAX_ATTEMPTS,
        )
        return appid
    return None
