"""The finish list: prefills vault-api completes on its own (ADR-0032).

This is the list core and the retry of failed miss-triggered prefills (WP
FINISH-API-1b, behaviour 1 of the ADR's freeze exception). Before it, a
miss-triggered prefill that failed ("Timeout connecting to Steam") was only
tried again on a new miss, which never comes once the PC is off.

* **Feed** (``note_miss_job``): the miss trigger notes every job it queued.
* **Deletion** (``cancel_deleted``): a game deleted from the cache is not
  loaded again by a retry; only a new miss watches it again.
* **Tick** (``tick``, once per scheduler tick): reads what became of the noted
  jobs, then queues at most ONE retry through ``jobs.enqueue_prefill``. A
  retry runs day or night (the schedule window is not consulted, like the miss
  trigger itself) and neither reads nor moves the trigger's cooldown.

On exactly when the miss trigger is on (``Settings.miss_trigger_enabled``).
While it is off the rows stay as they are.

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
from collections.abc import Collection
from dataclasses import dataclass
from datetime import datetime, timedelta

from vault_api import jobs, tool_apps
from vault_api.config import Settings

logger = logging.getLogger(__name__)

#: ``finish_list.source``. ``agent`` (a PC lists the app as unfinished) is
#: reserved for the PC part of ADR-0032.
SOURCE_MISS = "miss"

#: ``finish_list.state``. Everything but ``open`` is closed. The ADR's other
#: closed states (``not_cached``, ``unlisted``) belong to the PC part.
STATE_OPEN = "open"
STATE_DONE = "done"
STATE_NOT_OWNED = "not_owned"
STATE_CANCELLED = "cancelled"
STATE_GAVE_UP = "gave_up"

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


def tick(conn: sqlite3.Connection, settings: Settings, now: datetime) -> TickResult:
    """One step: settle every open row, drop the closed ones, start one retry."""
    if not settings.miss_trigger_enabled:
        return TickResult()

    closed: list[tuple[int, str]] = []
    waiting: list[int] = []
    busy = False
    appids = [
        int(row["appid"])
        for row in conn.execute(
            "SELECT appid FROM finish_list WHERE state = ? ORDER BY added_at, appid",
            (STATE_OPEN,),
        )
    ]
    for appid in appids:
        try:
            outcome = _settle(conn, appid, now)
        except Exception:
            # One bad row must not keep the others from being settled.
            logger.exception("finish-list: could not settle app %d; skipped.", appid)
            continue
        if outcome.closed is not None:
            closed.append((appid, outcome.closed))
        elif outcome.failed:
            waiting.append(appid)
        busy = busy or outcome.busy

    if conn.execute(
        "SELECT 1 FROM finish_list WHERE state != ? LIMIT 1", (STATE_OPEN,)
    ).fetchone():
        # No PC lists apps yet (the ADR's PC part), so a closed row (also one
        # closed by a deletion) has no further use: the next trigger writes a
        # fresh one.
        with jobs.immediate_transaction(conn):
            conn.execute("DELETE FROM finish_list WHERE state != ?", (STATE_OPEN,))

    started = None if busy else _start_one(conn, now)
    return TickResult(closed=tuple(closed), waiting=tuple(waiting), started=started)


@dataclass(frozen=True)
class _Outcome:
    closed: str | None = None
    #: A failure was counted now.
    failed: bool = False
    #: The row's job is queued, running or paused for client priority.
    busy: bool = False


def _settle(conn: sqlite3.Connection, appid: int, now: datetime) -> _Outcome:
    """Apply the outcome of the app's newest prefill job to its open row.

    Read and write share one ``BEGIN IMMEDIATE``: a manual Retry arrives on an
    HTTP thread and must land either before or after this decision.
    """
    with jobs.immediate_transaction(conn):
        row = conn.execute(
            "SELECT job_id, attempts, next_try_at FROM finish_list "
            "WHERE appid = ? AND state = ?",
            (appid, STATE_OPEN),
        ).fetchone()
        if row is None or row["job_id"] is None:
            return _Outcome()
        job_id = int(row["job_id"])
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

    A row that cannot be queued is skipped, so it never blocks the next one.
    """
    rows = conn.execute(
        """
        SELECT appid, attempts FROM finish_list
        WHERE state = ? AND next_try_at IS NOT NULL AND next_try_at <= ?
        ORDER BY added_at, appid
        """,
        (STATE_OPEN, jobs.to_utc_iso(now)),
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
