"""FINISH-API-1b (ADR-0032): failed miss-triggered prefills are retried.

Every test drives ``finish_list.tick`` (or the scheduler's ``_tick``) with an
explicit time: no sleeps, no thread.
"""

from __future__ import annotations

import logging
import sqlite3
from dataclasses import replace
from datetime import datetime, timedelta, timezone
from pathlib import Path

import pytest

from tests.test_event_sweep import append_log, event_line, make_settings, map_depot, write_log
from tests.test_tool_apps_2b_group_delete import (
    AUTH,
    D_HD2_OWN,
    HD2,
    OUTSIDE,
    PKG_A,
    _app,
    _grouped,
    _on_disk,
    hd2,  # noqa: F401 - fixture
)
from vault_api import deletion, event_sweep, finish_list, history, jobs, tool_apps
from vault_api.config import Settings
from vault_api.db import SCHEMA_VERSION, get_connection, init_db
from vault_api.schedule_window import parse_window
from vault_api.scheduler import PrefillScheduler

T0 = datetime(2026, 12, 1, 12, 0, 0, tzinfo=timezone.utc)
MIN = timedelta(minutes=1)
DELAYS = (15 * MIN, 60 * MIN, 240 * MIN, 720 * MIN)
APP = 440
APP2 = 730


@pytest.fixture
def settings(tmp_path: Path) -> Settings:
    settings = make_settings(tmp_path)
    init_db(settings.db_path)
    write_log(Path(settings.event_log_path))
    return settings


@pytest.fixture
def conn(settings: Settings):
    connection = get_connection(settings.db_path)
    try:
        yield connection
    finally:
        connection.close()


def trigger(conn: sqlite3.Connection, settings: Settings, now: datetime = T0, appid: int = APP) -> int:
    """The miss trigger queues a prefill for ``appid``; returns the job id."""
    result = event_sweep.run_miss_trigger(conn, settings, [appid], now)
    assert result.enqueued == (appid,)
    return newest(conn, appid)


def newest(conn: sqlite3.Connection, appid: int = APP) -> int:
    return int(conn.execute("SELECT MAX(id) FROM jobs WHERE appid = ?", (appid,)).fetchone()[0])


def job_count(conn: sqlite3.Connection) -> int:
    return int(conn.execute("SELECT COUNT(*) FROM jobs").fetchone()[0])


def row(conn: sqlite3.Connection, appid: int = APP) -> dict[str, object] | None:
    found = conn.execute("SELECT * FROM finish_list WHERE appid = ?", (appid,)).fetchone()
    return None if found is None else dict(found)


def finish(conn: sqlite3.Connection, job_id: int, status: str = jobs.STATUS_ERROR) -> None:
    """The worker's end of a job: app and job status."""
    appid = int(jobs.get_job(conn, job_id)["appid"])  # type: ignore[index,call-overload]
    if status in (jobs.STATUS_ERROR, jobs.STATUS_DONE):
        jobs.set_app_status(conn, appid, status)
    jobs.finish_job(conn, job_id, status, "Timeout connecting to Steam")


def tick(conn: sqlite3.Connection, settings: Settings, now: datetime) -> finish_list.TickResult:
    return finish_list.tick(conn, settings, now)


def fail_until_waiting(conn, settings, now: datetime = T0, appid: int = APP) -> int:
    job_id = trigger(conn, settings, now, appid)
    finish(conn, job_id)
    assert tick(conn, settings, now).waiting == (appid,)
    return job_id


# ---------------------------------------------------------------------------
# Schema v35
# ---------------------------------------------------------------------------


def test_v34_database_gains_an_empty_list_and_keeps_its_jobs(tmp_path) -> None:
    db_path = str(tmp_path / "old.db")
    init_db(db_path)
    c = get_connection(db_path)
    try:
        fresh = c.execute("SELECT sql FROM sqlite_master WHERE name = 'finish_list'").fetchone()[0]
        c.execute("DROP TABLE finish_list")
        c.execute("UPDATE schema_version SET version = 34")
        c.commit()
        jobs.enqueue_prefill(c, APP)
        finish(c, newest(c))
    finally:
        c.close()

    init_db(db_path)
    init_db(db_path)  # idempotent
    c = get_connection(db_path)
    try:
        assert c.execute("SELECT version FROM schema_version").fetchone()[0] == SCHEMA_VERSION >= 35
        upgraded = c.execute("SELECT sql FROM sqlite_master WHERE name = 'finish_list'").fetchone()[0]
        assert upgraded == fresh
        # A failure from before the upgrade is not retried.
        assert tick(c, make_settings(tmp_path), T0) == finish_list.TickResult()
        assert row(c) is None
        assert jobs.get_job(c, newest(c))["status"] == jobs.STATUS_ERROR  # type: ignore[index]
    finally:
        c.close()


# ---------------------------------------------------------------------------
# Feed
# ---------------------------------------------------------------------------


def test_the_miss_trigger_notes_its_job(settings, conn) -> None:
    job_id = trigger(conn, settings)
    assert row(conn) == {
        "appid": APP, "source": "miss", "state": "open", "added_at": jobs.to_utc_iso(T0),
        "closed_at": None, "attempts": 1, "next_try_at": None, "job_id": job_id,
        "first_started_at": None,
    }


def test_a_skipped_candidate_is_not_noted(settings, conn) -> None:
    jobs.enqueue_prefill(conn, APP)
    result = event_sweep.run_miss_trigger(conn, settings, [APP], T0)
    assert result.skipped_active == (APP,)
    assert row(conn) is None


def test_a_later_miss_starts_the_count_over(settings, conn) -> None:
    first = fail_until_waiting(conn, settings)
    # The PC part's stamp must survive a new trigger.
    conn.execute(
        "UPDATE finish_list SET attempts = 4, first_started_at = 'x', state = 'gave_up', "
        "closed_at = 'y'"
    )
    conn.commit()
    later = T0 + timedelta(hours=2)  # past the trigger's cooldown
    second = trigger(conn, settings, later)
    found = row(conn)
    assert found is not None and second > first
    assert (found["state"], found["attempts"], found["job_id"]) == ("open", 1, second)
    assert (found["next_try_at"], found["closed_at"]) == (None, None)
    assert (found["added_at"], found["first_started_at"]) == (jobs.to_utc_iso(later), "x")


# ---------------------------------------------------------------------------
# Settling
# ---------------------------------------------------------------------------


@pytest.mark.parametrize(
    ("status", "state"),
    [
        (jobs.STATUS_DONE, "done"),
        (jobs.STATUS_NOT_OWNED, "not_owned"),
        (jobs.STATUS_CANCELLED, "cancelled"),
    ],
)
def test_a_final_outcome_closes_and_removes_the_row(settings, conn, status, state) -> None:
    finish(conn, trigger(conn, settings), status)
    assert tick(conn, settings, T0) == finish_list.TickResult(closed=((APP, state),))
    # A cancel is remembered for a while (FINISH-EARLY-CANCEL-1).
    assert (row(conn) is not None) is (state == "cancelled")
    assert tick(conn, settings, T0 + timedelta(days=2)) == finish_list.TickResult()
    assert row(conn) is None
    assert job_count(conn) == 1


def test_a_queued_and_a_running_job_are_waited_for(settings, conn) -> None:
    trigger(conn, settings)
    before = row(conn)
    assert tick(conn, settings, T0 + timedelta(days=1)) == finish_list.TickResult()
    assert jobs.claim_next_job(conn) is not None
    assert tick(conn, settings, T0 + timedelta(days=1)) == finish_list.TickResult()
    assert row(conn) == before
    assert job_count(conn) == 1


def test_a_failure_is_settled_exactly_once(settings, conn) -> None:
    job_id = fail_until_waiting(conn, settings)
    counted = row(conn)
    assert counted is not None
    assert counted["next_try_at"] == jobs.to_utc_iso(T0 + DELAYS[0])
    # Later ticks, also over a new connection (a restart), change nothing.
    other = get_connection(settings.db_path)
    try:
        for minutes in (1, 5, 14):
            assert tick(other, settings, T0 + minutes * MIN) == finish_list.TickResult()
    finally:
        other.close()
    assert row(conn) == counted
    assert counted["job_id"] == job_id and counted["attempts"] == 1


def test_a_job_deleted_from_the_history_counts_as_one_failure(settings, conn) -> None:
    finish(conn, trigger(conn, settings))
    history.delete_history(conn, history.SCOPE_ALL, T0)
    assert job_count(conn) == 0
    assert tick(conn, settings, T0).waiting == (APP,)
    assert tick(conn, settings, T0 + MIN) == finish_list.TickResult()
    assert tick(conn, settings, T0 + DELAYS[0]).started == APP


# ---------------------------------------------------------------------------
# Retries
# ---------------------------------------------------------------------------


def test_each_retry_time_and_giving_up_after_the_fifth_failure(settings, conn, caplog) -> None:
    now = T0
    finish(conn, trigger(conn, settings))
    with caplog.at_level(logging.INFO, logger="vault_api.finish_list"):
        for index, delay in enumerate(DELAYS):
            assert tick(conn, settings, now).waiting == (APP,)
            assert tick(conn, settings, now + delay - timedelta(seconds=1)).started is None
            now += delay
            assert tick(conn, settings, now).started == APP
            found = row(conn)
            assert found is not None
            assert (found["attempts"], found["next_try_at"]) == (index + 2, None)
            assert found["job_id"] == newest(conn)
            finish(conn, newest(conn))
        assert tick(conn, settings, now).closed == ((APP, "gave_up"),)
    assert row(conn) is None
    assert job_count(conn) == finish_list.MAX_ATTEMPTS == 5
    assert [r.levelno for r in caplog.records].count(logging.WARNING) == 1
    # Four failures, four retries, one warning; nothing else.
    assert len(caplog.records) == 9

    caplog.clear()
    assert tick(conn, settings, now + timedelta(days=3)) == finish_list.TickResult()
    assert caplog.records == []

    # A later miss triggers again, with a fresh count.
    trigger(conn, settings, now + timedelta(days=3))
    assert row(conn)["attempts"] == 1  # type: ignore[index]


def test_a_retry_that_succeeds_ends_the_row(settings, conn) -> None:
    fail_until_waiting(conn, settings)
    assert tick(conn, settings, T0 + DELAYS[0]).started == APP
    finish(conn, newest(conn), jobs.STATUS_DONE)
    assert tick(conn, settings, T0 + DELAYS[0] + MIN).closed == ((APP, "done"),)
    assert row(conn) is None


def test_a_retry_leaves_the_triggers_cooldown_alone(settings, conn) -> None:
    fail_until_waiting(conn, settings)
    before = tuple(conn.execute("SELECT * FROM miss_trigger_state").fetchone())
    # 15 minutes: inside the 60-minute cooldown.
    assert tick(conn, settings, T0 + DELAYS[0]).started == APP
    assert tuple(conn.execute("SELECT * FROM miss_trigger_state").fetchone()) == before


def test_one_retry_at_a_time_oldest_first(settings, conn) -> None:
    fail_until_waiting(conn, settings)
    fail_until_waiting(conn, settings, T0 + MIN, APP2)
    due = T0 + timedelta(hours=1)
    assert tick(conn, settings, due).started == APP
    assert tick(conn, settings, due + MIN).started is None  # APP is queued
    assert jobs.claim_next_job(conn) is not None
    assert tick(conn, settings, due + 2 * MIN).started is None  # APP is running
    finish(conn, newest(conn))
    assert tick(conn, settings, due + 3 * MIN) == finish_list.TickResult(
        waiting=(APP,), started=APP2
    )


@pytest.mark.parametrize(("reason", "blocks"), [("client", True), ("manual", False)])
def test_a_paused_job_blocks_others_only_for_client_priority(
    settings, conn, reason, blocks
) -> None:
    fail_until_waiting(conn, settings, T0, APP2)
    trigger(conn, settings, T0 + MIN, APP)
    job = jobs.claim_next_job(conn)
    assert job is not None and job["appid"] == APP
    if reason == "client":
        assert jobs.request_client_pause(conn) == [job["id"]]
    else:
        jobs.request_pause(conn, int(job["id"]))  # type: ignore[call-overload]
    jobs.park_paused(conn, int(job["id"]), "stopped")  # type: ignore[call-overload]
    assert jobs.get_job(conn, newest(conn))["pause_reason"] == reason  # type: ignore[index]

    result = tick(conn, settings, T0 + timedelta(hours=1))
    assert result.started == (None if blocks else APP2)
    # Never replaced by a second job for the same app.
    assert row(conn)["attempts"] == 1  # type: ignore[index]


def test_the_client_priority_gate_holds_a_retry(settings, conn) -> None:
    fail_until_waiting(conn, settings)
    due = T0 + DELAYS[0]
    assert tick(conn, settings, due).started == APP
    # The worker's gate during a hold claims only jobs resumed by hand.
    assert jobs.claim_next_job(conn, overridden_only=True) is None
    for minutes in (1, 60, 600):
        assert tick(conn, settings, due + minutes * MIN) == finish_list.TickResult()
    assert job_count(conn) == 2
    assert row(conn)["attempts"] == 2  # type: ignore[index]


def test_another_active_job_of_the_app_is_not_doubled(settings, conn) -> None:
    fail_until_waiting(conn, settings)
    jobs.enqueue_gc(conn, APP, execute=False)
    due = T0 + DELAYS[0]
    assert tick(conn, settings, due).started is None
    finish(conn, newest(conn), jobs.STATUS_CANCELLED)
    assert tick(conn, settings, due + MIN).started == APP


# ---------------------------------------------------------------------------
# Manual Retry, crash, restart
# ---------------------------------------------------------------------------


@pytest.mark.parametrize(
    ("status", "expected"),
    [
        (jobs.STATUS_DONE, finish_list.TickResult(closed=((APP, "done"),))),
        (jobs.STATUS_ERROR, finish_list.TickResult(waiting=(APP,))),
    ],
)
def test_a_manual_retry_is_adopted_and_counts(settings, conn, status, expected) -> None:
    fail_until_waiting(conn, settings)
    jobs.enqueue_prefill(conn, APP)
    manual = newest(conn)
    assert tick(conn, settings, T0 + 2 * MIN) == finish_list.TickResult()
    found = row(conn)
    assert found is not None
    assert (found["job_id"], found["attempts"], found["next_try_at"]) == (manual, 2, None)
    finish(conn, manual, status)
    assert tick(conn, settings, T0 + 3 * MIN) == expected
    if status == jobs.STATUS_ERROR:
        # The second delay, not the first one again.
        assert row(conn)["next_try_at"] == jobs.to_utc_iso(T0 + 3 * MIN + DELAYS[1])  # type: ignore[index]


def test_a_crash_between_queueing_and_noting_counts_once(settings, conn, monkeypatch) -> None:
    fail_until_waiting(conn, settings)
    real = jobs.enqueue_prefill

    def crash(*args, **kwargs):
        real(*args, **kwargs)
        raise SystemExit("killed")  # not an Exception, like a dying process

    due = T0 + DELAYS[0]
    with monkeypatch.context() as patched:
        patched.setattr(finish_list.jobs, "enqueue_prefill", crash)
        with pytest.raises(SystemExit):
            tick(conn, settings, due)
    assert job_count(conn) == 2
    assert tick(conn, settings, due + MIN).started is None
    assert job_count(conn) == 2
    found = row(conn)
    assert found is not None
    assert (found["job_id"], found["attempts"], found["next_try_at"]) == (newest(conn), 2, None)


def test_restart_during_a_job_in_subprocess_mode_is_one_failure(settings, conn) -> None:
    trigger(conn, settings)
    assert jobs.claim_next_job(conn) is not None
    assert jobs.recover_stale_jobs(conn, queue_mode=False) == 1
    assert tick(conn, settings, T0 + MIN).waiting == (APP,)
    assert row(conn)["attempts"] == 1  # type: ignore[index]
    assert tick(conn, settings, T0 + MIN + DELAYS[0]).started == APP


def test_restart_during_a_job_in_queue_mode_keeps_waiting(settings, conn) -> None:
    job_id = trigger(conn, settings)
    assert jobs.claim_next_job(conn) is not None
    jobs.handoff_run(conn, job_id, True, "{}")
    assert jobs.recover_stale_jobs(conn, queue_mode=True) == 0
    assert tick(conn, settings, T0 + timedelta(hours=2)) == finish_list.TickResult()
    assert job_count(conn) == 1
    finish(conn, job_id, jobs.STATUS_DONE)
    assert tick(conn, settings, T0 + timedelta(hours=3)).closed == ((APP, "done"),)


# ---------------------------------------------------------------------------
# One bad row or a failing list stops nothing else
# ---------------------------------------------------------------------------


def test_a_failing_note_does_not_stop_the_miss_trigger(
    settings, conn, monkeypatch, caplog
) -> None:
    def locked(*args, **kwargs):
        raise sqlite3.OperationalError("database is locked")

    monkeypatch.setattr(finish_list, "note_miss_job", locked)
    with caplog.at_level(logging.ERROR):
        result = event_sweep.run_miss_trigger(conn, settings, [APP, APP2], T0)
    assert result.enqueued == (APP, APP2)
    assert caplog.text.count("could not be noted for retries") == 2


def test_an_app_that_became_a_tool_app_is_closed_and_blocks_nothing(
    settings, conn, monkeypatch
) -> None:
    fail_until_waiting(conn, settings, T0, APP)
    fail_until_waiting(conn, settings, T0 + MIN, APP2)
    monkeypatch.setattr(tool_apps, "TOOL_APPS", {APP: tool_apps.TOOL_APPS[228980]})
    due = T0 + timedelta(hours=1)
    assert tick(conn, settings, due).started == APP2
    assert row(conn, APP)["state"] == "cancelled"  # type: ignore[index]
    tick(conn, settings, due + timedelta(hours=1))
    assert row(conn, APP) is None
    assert newest(conn, APP) == 1


@pytest.mark.parametrize("step", ["settle", "queue"])
def test_a_row_that_raises_does_not_block_the_others(
    settings, conn, monkeypatch, caplog, step
) -> None:
    fail_until_waiting(conn, settings, T0, APP)
    fail_until_waiting(conn, settings, T0 + MIN, APP2)
    if step == "settle":
        # An unreadable value in the row itself.
        conn.execute("UPDATE finish_list SET attempts = 'x', next_try_at = 'z' WHERE appid = ?", (APP,))
        conn.commit()
    else:
        real = jobs.enqueue_prefill

        def failing(c, appid):
            if appid == APP:
                raise ValueError("simulated")
            return real(c, appid)

        monkeypatch.setattr(finish_list.jobs, "enqueue_prefill", failing)
    with caplog.at_level(logging.ERROR):
        assert tick(conn, settings, T0 + timedelta(hours=1)).started == APP2
    assert f"could not {step} app {APP}" in caplog.text


def test_a_row_closed_while_its_retry_is_queued_cancels_that_job(
    settings, conn, monkeypatch
) -> None:
    fail_until_waiting(conn, settings)
    real = jobs.enqueue_prefill

    def deleted_meanwhile(c, appid):
        result = real(c, appid)
        finish_list.cancel_deleted(c, [appid])
        return result

    monkeypatch.setattr(finish_list.jobs, "enqueue_prefill", deleted_meanwhile)
    assert tick(conn, settings, T0 + DELAYS[0]).started is None
    assert jobs.get_job(conn, newest(conn))["status"] == jobs.STATUS_CANCELLED  # type: ignore[index]


# ---------------------------------------------------------------------------
# Off switch and wiring
# ---------------------------------------------------------------------------


@pytest.mark.parametrize(
    "off",
    [
        {"miss_trigger_cooldown_minutes": 0},
        {"event_log_path": ""},
        {"finish_interrupted_downloads": False},
    ],
)
def test_the_retries_need_the_trigger_and_the_switch(settings, conn, off) -> None:
    fail_until_waiting(conn, settings)
    before = row(conn)
    due = T0 + timedelta(hours=1)
    assert tick(conn, replace(settings, **off), due) == finish_list.TickResult()
    assert row(conn) == before and job_count(conn) == 1
    assert tick(conn, settings, due).started == APP


def test_scheduler_retries_without_a_new_miss_outside_the_window(settings, conn) -> None:
    """End to end: one miss, a failure, the PC off; window closed throughout."""
    settings = replace(
        settings, schedule_window=parse_window("03:00-04:00"), manifest_oracle="off"
    )
    map_depot(conn, 441, APP)
    append_log(Path(settings.event_log_path), event_line(depot="441"))
    clock = [T0]
    scheduler = PrefillScheduler(settings, clock=lambda: clock[0])
    try:
        scheduler._tick(conn)
        first = newest(conn)
        finish(conn, first)
        clock[0] = T0 + MIN
        scheduler._tick(conn)
        assert newest(conn) == first
        clock[0] = T0 + MIN + DELAYS[0]
        scheduler._tick(conn)
        assert newest(conn) > first
        assert jobs.get_job(conn, newest(conn))["status"] == jobs.STATUS_QUEUED  # type: ignore[index]
    finally:
        scheduler.stop()


def test_a_failing_list_does_not_stop_the_nightly_sweep(settings, conn, monkeypatch, caplog) -> None:
    settings = replace(
        settings, schedule_window=parse_window("00:00-24:00"), manifest_oracle="off"
    )
    conn.execute(
        "INSERT INTO agent_reports (client_id, reported_at, appids) VALUES ('pc', ?, '[730]')",
        (jobs.to_utc_iso(T0),),
    )
    conn.commit()

    def explode(*args, **kwargs):
        raise RuntimeError("list exploded")

    monkeypatch.setattr(finish_list, "tick", explode)
    scheduler = PrefillScheduler(settings, clock=lambda: T0)
    try:
        with caplog.at_level(logging.ERROR):
            scheduler._tick(conn)
    finally:
        scheduler.stop()
    assert "list exploded" in caplog.text
    assert newest(conn, APP2) == 1


# ---------------------------------------------------------------------------
# Deleted from the cache: no retry brings the game back
# ---------------------------------------------------------------------------


@pytest.fixture
def cache(hd2, settings):  # noqa: F811
    """The grouped-delete cache and its API, plus trigger settings on its DB."""
    client, root, api_settings = hd2
    connection = get_connection(api_settings.db_path)
    try:
        yield client, root, replace(settings, db_path=api_settings.db_path), connection
    finally:
        connection.close()


def test_a_deletion_while_a_retry_waits_ends_it_before_files_go(cache, monkeypatch) -> None:
    client, root, settings, conn = cache
    fail_until_waiting(conn, settings, T0, HD2)
    due = T0 + timedelta(hours=1)
    seen: list[object] = []
    real = deletion.remove_depot_dir_settling

    def during_deletion(path):
        # The scheduler ticks on its own connection while files are removed.
        other = get_connection(settings.db_path)
        try:
            found = row(other, HD2)
            seen.append((found and found["state"], tick(other, settings, due).started))
        finally:
            other.close()
        return real(path)

    monkeypatch.setattr(deletion, "remove_depot_dir_settling", during_deletion)
    assert client.delete(f"/v1/cache/{HD2}", headers=AUTH).status_code == 200
    assert not _on_disk(root, D_HD2_OWN)
    assert seen[0] == ("cancelled", None)
    assert row(conn, HD2) is None
    assert tick(conn, settings, T0 + timedelta(days=2)) == finish_list.TickResult()
    assert job_count(conn) == 1

    # A new miss watches the game again, from the first attempt.
    later = T0 + timedelta(days=3)
    job_id = trigger(conn, settings, later, HD2)
    assert (row(conn, HD2)["job_id"], row(conn, HD2)["attempts"]) == (job_id, 1)  # type: ignore[index]
    finish(conn, job_id)
    assert tick(conn, settings, later).waiting == (HD2,)
    assert tick(conn, settings, later + DELAYS[0]).started == HD2


def test_a_partly_failed_deletion_ends_the_retry_too(cache, monkeypatch) -> None:
    client, _root, settings, conn = cache
    fail_until_waiting(conn, settings, T0, HD2)
    monkeypatch.setattr(
        deletion,
        "remove_depot_dir_settling",
        lambda path: (False, PermissionError("simulated")),
    )
    assert client.delete(f"/v1/cache/{HD2}", headers=AUTH).json()["failed"]
    conn.commit()
    assert conn.execute("SELECT status FROM apps WHERE appid = ?", (HD2,)).fetchone()[0] == "error"
    assert tick(conn, settings, T0 + timedelta(days=1)).started is None
    assert job_count(conn) == 1


def test_a_grouped_deletion_ends_the_retries_of_its_members_only(cache) -> None:
    client, _root, settings, conn = cache
    fail_until_waiting(conn, settings, T0, PKG_A)
    fail_until_waiting(conn, settings, T0, OUTSIDE)
    assert _grouped(client, HD2).status_code == 200
    # The other game failed as well, and is still retried.
    assert tick(conn, settings, T0 + timedelta(hours=1)).started == OUTSIDE
    assert row(conn, PKG_A) is None


def test_a_refused_deletion_keeps_the_retry(cache) -> None:
    client, _root, settings, conn = cache
    fail_until_waiting(conn, settings, T0, HD2)
    gc_job, _created = jobs.enqueue_gc(conn, HD2, execute=False)
    assert client.delete(f"/v1/cache/{HD2}", headers=AUTH).status_code == 409
    finish(conn, int(gc_job["id"]), jobs.STATUS_CANCELLED)  # type: ignore[call-overload]
    assert tick(conn, settings, T0 + timedelta(hours=1)).started == HD2


def test_given_up_is_closed_for_good_and_other_rows_stay(settings, conn) -> None:
    for appid, state in ((1, "open"), (2, "gave_up"), (3, "done"), (4, "open")):
        conn.execute(
            "INSERT INTO finish_list (appid, source, state, added_at) VALUES (?, 'miss', ?, 'x')",
            (appid, state),
        )
    conn.commit()
    assert finish_list.cancel_deleted(conn, [1, 2, 3]) == [1, 2]
    assert finish_list.cancel_deleted(conn, []) == []
    states = dict(conn.execute("SELECT appid, state FROM finish_list").fetchall())
    # A finished one is marked too, for a PC that lists the game only later.
    assert states == {1: "cancelled", 2: "cancelled", 3: "cancelled", 4: "open"}


@pytest.mark.parametrize("broken", [False, True])
def test_the_deletion_and_its_answer_do_not_change(cache, monkeypatch, caplog, broken) -> None:
    """Whether a row waits, and even when the list update fails."""
    client, root, settings, conn = cache
    fail_until_waiting(conn, settings, T0, HD2)
    if broken:
        def explode(*args, **kwargs):
            raise sqlite3.OperationalError("database is locked")

        monkeypatch.setattr(finish_list, "cancel_deleted", explode)
    with caplog.at_level(logging.ERROR):
        response = client.delete(f"/v1/cache/{HD2}", headers=AUTH)
    assert response.status_code == 200
    body = response.json()
    assert set(body) == {
        "appid", "game_id", "deleted_depots", "skipped_shared", "failed", "total_bytes_freed",
    }
    assert D_HD2_OWN in [depot["depotid"] for depot in body["deleted_depots"]]
    assert body["failed"] == []
    assert not _on_disk(root, D_HD2_OWN)
    assert _app(settings, HD2)["status"] == "idle"
    assert ("could not end its open retries" in caplog.text) is broken
