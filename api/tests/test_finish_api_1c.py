"""FINISH-API-1c (ADR-0032): PCs report unfinished downloads; vault-api notes
them. The reports here state no size, so nothing is started (the start rules
have their own file, ``test_finish_api_1d.py``).

Explicit times and the scheduler's clock seam: no sleeps, no thread.
"""

from __future__ import annotations

import json
import logging
import sqlite3
from dataclasses import replace
from datetime import datetime, timedelta

import pytest

from tests.conftest import TEST_API_KEY
from tests.test_agent_reports import make_client
from tests.test_finish_api_1b import (  # noqa: F401 - settings and conn are fixtures
    APP,
    APP2,
    DELAYS,
    MIN,
    T0,
    conn,
    fail_until_waiting,
    finish,
    job_count,
    newest,
    row,
    settings,
    trigger,
)
from vault_api import agent_reports, event_sweep, finish_list, jobs
from vault_api import scheduler as scheduler_module
from vault_api.agent_reports import AppState
from vault_api.db import SCHEMA_VERSION, get_connection, init_db
from vault_api.schedule_window import parse_window
from vault_api.scheduler import PrefillScheduler, fresh_client_snapshots

AUTH = {"X-Api-Key": TEST_API_KEY}
NEW_GAME = 2 | 1024
UPDATE = 2 | 4 | 1024
#: Offline after 2 x 10 minutes + 5 minutes.
INTERVAL = 600
WINDOW = 25 * MIN
LONG_AGO = T0 - timedelta(days=30)


def report(
    conn: sqlite3.Connection,
    at: datetime,
    appids: list[int],
    client: str = "pc",
    flags: int = NEW_GAME,
    interval: int | None = INTERVAL,
) -> None:
    """One agent report at ``at`` listing ``appids`` as unfinished."""
    states = json.dumps([{"appid": a, "state_flags": flags} for a in appids]) if appids else None
    conn.execute(
        "INSERT INTO agent_reports (client_id, reported_at, appids, "
        "report_interval_seconds, app_states) VALUES (?, ?, '[]', ?, ?)",
        (client, jobs.to_utc_iso(at), interval, states),
    )
    conn.commit()


def tick(conn, settings, now: datetime, started_at: datetime = LONG_AGO):
    clients, _excluded = fresh_client_snapshots(conn, now, 7)
    return finish_list.tick(
        conn, settings, now, clients=clients, started_at=started_at,
        is_current=event_sweep.is_cached_and_current,
    )


def set_row(conn, appid: int = APP, **values) -> None:
    assignments = ", ".join(f"{name} = ?" for name in values)
    conn.execute(f"UPDATE finish_list SET {assignments} WHERE appid = ?", (*values.values(), appid))
    conn.commit()


# ---------------------------------------------------------------------------
# Schema v36 and the report field
# ---------------------------------------------------------------------------


def test_v35_database_gains_app_states_and_keeps_its_reports(tmp_path) -> None:
    fresh, old = str(tmp_path / "fresh.db"), str(tmp_path / "old.db")
    init_db(fresh)
    init_db(old)
    c = get_connection(old)
    try:
        c.executescript(
            """
            DROP TABLE agent_reports;
            CREATE TABLE agent_reports (
                client_id TEXT NOT NULL, reported_at TEXT NOT NULL, appids TEXT NOT NULL,
                source_addr TEXT, agent_version TEXT, report_interval_seconds INTEGER,
                local_addrs TEXT
            );
            INSERT INTO agent_reports (client_id, reported_at, appids)
                VALUES ('pc', '2026-12-01T00:00:00Z', '[440]');
            INSERT INTO finish_list (appid, source, state, added_at) VALUES (440, 'miss', 'open', 'x');
            UPDATE schema_version SET version = 35;
            """
        )
    finally:
        c.close()
    init_db(old)
    init_db(old)

    def columns(path: str) -> list[tuple[str, str]]:
        c = get_connection(path)
        try:
            return [(r["name"], r["type"]) for r in c.execute("PRAGMA table_info(agent_reports)")]
        finally:
            c.close()

    assert columns(old) == columns(fresh)
    c = get_connection(old)
    try:
        assert c.execute("SELECT version FROM schema_version").fetchone()[0] == SCHEMA_VERSION >= 36
        snapshot = agent_reports.latest_snapshot(c, "pc")
        assert snapshot is not None and (snapshot.appids, snapshot.app_states) == ([440], ())
        assert row(c, 440) is not None
    finally:
        c.close()


def test_a_v35_database_that_already_has_the_column_is_upgraded(tmp_path) -> None:
    path = str(tmp_path / "vault.db")
    init_db(path)
    c = get_connection(path)
    try:
        report(c, T0, [APP])
        c.execute("UPDATE schema_version SET version = 35")
        c.commit()
        init_db(path)
        assert c.execute("SELECT version FROM schema_version").fetchone()[0] == SCHEMA_VERSION
        assert agent_reports.latest_snapshot(c, "pc").app_states == (AppState(APP, NEW_GAME),)  # type: ignore[union-attr]
    finally:
        c.close()


def post(client, **extra):
    return client.post(
        "/v1/agent/installed", json={"client_id": "pc", "appids": [10], **extra}, headers=AUTH
    )


def stored_states(settings) -> object:
    c = get_connection(settings.db_path)
    try:
        return c.execute(
            "SELECT app_states FROM agent_reports ORDER BY rowid DESC LIMIT 1"
        ).fetchone()[0]
    finally:
        c.close()


def test_a_report_with_the_field_is_stored_and_the_answer_does_not_change(tmp_path) -> None:
    client, api_settings = make_client(tmp_path)
    states = [
        {"appid": 4294967295, "state_flags": 4294967295, "bytes_total": 1000000000000000},
        {"appid": 1, "state_flags": 0, "bytes_total": 1},
        {"appid": 480, "state_flags": 1026},
        {"appid": 480, "state_flags": 6},
        {"appid": 570, "state_flags": 6, "bytes_total": None},
    ]
    with client:
        response = post(client, app_states=states)
        assert response.status_code == 200, response.text
        # Only `appids` counts for the diff.
        assert response.json() == {
            "client_id": "pc", "received": 1, "added": [10], "removed": [], "first_report": True,
        }
        assert json.loads(str(stored_states(api_settings))) == [
            {"appid": 1, "state_flags": 0, "bytes_total": 1},
            {"appid": 480, "state_flags": 1026},
            {"appid": 570, "state_flags": 6},
            {"appid": 4294967295, "state_flags": 4294967295, "bytes_total": 1000000000000000},
        ]
        for absent in ({}, {"app_states": None}, {"app_states": []}):
            body = post(client, **absent).json()
            assert (body["added"], body["removed"], body["first_report"]) == ([], [], False)
            assert stored_states(api_settings) is None


def test_500_entries_are_accepted_and_501_refused(tmp_path) -> None:
    client, _settings = make_client(tmp_path)
    states = [{"appid": n, "state_flags": 6} for n in range(1, 502)]
    with client:
        assert post(client, app_states=states[:500]).status_code == 200
        assert post(client, app_states=states).status_code == 422


@pytest.mark.parametrize("value", [True, "6", 6.0, 6.5, None, [], -1])
@pytest.mark.parametrize("key", ["appid", "state_flags", "bytes_total"])
def test_only_whole_json_numbers_are_accepted(tmp_path, key, value) -> None:
    client, _settings = make_client(tmp_path)
    entry = {"appid": 480, "state_flags": 6, "bytes_total": 5, key: value}
    expected = 200 if (key, value) == ("bytes_total", None) else 422
    with client:
        assert post(client, app_states=[entry]).status_code == expected


@pytest.mark.parametrize(
    "entry",
    [
        {"appid": 0, "state_flags": 6},
        {"appid": 4294967296, "state_flags": 6},
        {"appid": 480, "state_flags": 4294967296},
        {"appid": 480, "state_flags": 6, "bytes_total": 0},
        {"appid": 480, "state_flags": 6, "bytes_total": 1000000000000001},
        {"appid": 480},
        {"state_flags": 6},
        {"appid": 480, "state_flags": 6, "name": "x"},
        480,
    ],
)
def test_entries_outside_the_limits_are_refused(tmp_path, entry) -> None:
    client, _settings = make_client(tmp_path)
    with client:
        assert post(client, app_states=[entry]).status_code == 422


@pytest.mark.parametrize(
    "raw", ["{", "5", "null", "[1]", '[{"appid": 1}]', '[{"appid": true, "state_flags": 6}]', b"x"]
)
def test_an_unusable_stored_value_reads_as_nothing(settings, conn, raw) -> None:
    report(conn, T0, [APP])
    conn.execute("UPDATE agent_reports SET app_states = ?", (raw,))
    conn.commit()
    assert agent_reports.latest_snapshot(conn, "pc").app_states == ()  # type: ignore[union-attr]
    tick(conn, settings, T0)
    assert row(conn) is None


# ---------------------------------------------------------------------------
# The rules: which apps count, when is a PC offline
# ---------------------------------------------------------------------------


@pytest.mark.parametrize(
    ("flags", "unfinished"),
    [
        (NEW_GAME, True),
        (UPDATE, True),
        (NEW_GAME | 512, True),  # paused on purpose
        (4, False),  # plainly installed
        (6, False),  # update waits for its scheduled time
        (2, False),
        (0, False),
        (1024 | 1, False),  # uninstalled
        (UPDATE | 2048, False),
        (UPDATE | 4096, False),
        (1026 | 1048576, True),  # bits nobody told us about change nothing
        (1030 | 64, True),
        (4294967295, False),
    ],
)
def test_the_flag_rule(settings, conn, flags, unfinished) -> None:
    assert finish_list.is_unfinished(flags) is unfinished
    report(conn, T0, [APP], flags=flags)
    tick(conn, settings, T0)
    assert (row(conn) is not None) is unfinished


def offline(conn, now: datetime, started_at: datetime = LONG_AGO) -> bool:
    clients, _excluded = fresh_client_snapshots(conn, now, 7)
    return finish_list._listings(clients, started_at, now)[APP].any_offline


def test_offline_begins_after_the_presence_window(conn) -> None:
    report(conn, T0, [APP])
    assert not offline(conn, T0 + WINDOW)
    assert offline(conn, T0 + WINDOW + timedelta(seconds=1))


def test_an_agent_without_an_interval_is_offline_after_65_minutes(conn) -> None:
    report(conn, T0, [APP], interval=None)
    assert not offline(conn, T0 + 65 * MIN)
    assert offline(conn, T0 + 66 * MIN)


def test_no_pc_is_offline_right_after_a_start_of_vault_api(conn) -> None:
    report(conn, T0, [APP])
    start = T0 + timedelta(hours=5)
    assert not offline(conn, start, start)
    assert not offline(conn, start + WINDOW, start)
    assert offline(conn, start + WINDOW + timedelta(seconds=1), start)


def test_one_of_two_pcs_offline_is_enough(conn) -> None:
    report(conn, T0, [APP], "pc-1")
    report(conn, T0 + 20 * MIN, [APP], "pc-2")
    assert not offline(conn, T0 + 21 * MIN)
    assert offline(conn, T0 + 30 * MIN)


# ---------------------------------------------------------------------------
# Feed and remove
# ---------------------------------------------------------------------------


def test_a_listed_app_gets_one_open_row_without_a_job(settings, conn, caplog) -> None:
    report(conn, T0, [APP], "pc-1")
    report(conn, T0, [APP, 228980], "pc-2")  # 228980 is a tool app
    with caplog.at_level(logging.INFO, logger="vault_api.finish_list"):
        for minute in range(3):
            tick(conn, settings, T0 + minute * MIN)
    assert row(conn) == {
        "appid": APP, "source": "agent", "state": "open", "added_at": jobs.to_utc_iso(T0),
        "closed_at": None, "attempts": 0, "next_try_at": None, "job_id": None,
        "first_started_at": None,
    }
    assert row(conn, 228980) is None
    assert len(caplog.records) == 1


def test_a_new_game_of_unknown_size_never_starts(settings, conn) -> None:
    """The PC is offline, the row is due, also after a counted failure."""
    report(conn, T0, [APP])
    assert tick(conn, settings, T0).started is None
    for hours in (1, 5, 24, 100):
        assert tick(conn, settings, T0 + timedelta(hours=hours)).started is None
    set_row(conn, attempts=1, job_id=1, next_try_at=jobs.to_utc_iso(T0))
    assert tick(conn, settings, T0 + timedelta(hours=101)).started is None
    assert job_count(conn) == 0
    assert row(conn)["state"] == "open"  # type: ignore[index]


def test_a_pc_row_does_not_hold_up_a_due_miss_retry(settings, conn) -> None:
    report(conn, T0, [APP])
    tick(conn, settings, T0)
    fail_until_waiting(conn, settings, T0 + MIN, APP2)
    report(conn, T0 + 2 * MIN, [APP])
    assert tick(conn, settings, T0 + timedelta(hours=1)).started == APP2


@pytest.mark.parametrize("how", ["finished", "deleted", "silent for 7 days"])
def test_the_row_goes_when_no_pc_lists_the_app(settings, conn, how) -> None:
    report(conn, T0, [APP], "pc-1")
    report(conn, T0, [APP], "pc-2")
    tick(conn, settings, T0)
    now = T0 + MIN
    if how == "finished":
        report(conn, now, [], "pc-1")
        tick(conn, settings, now)
        assert row(conn) is not None  # pc-2 still lists it
        report(conn, now, [], "pc-2")
    elif how == "deleted":
        assert agent_reports.delete_client(conn, "pc-1")
        tick(conn, settings, now)
        assert row(conn) is not None
        assert agent_reports.delete_client(conn, "pc-2")
    else:
        now = T0 + timedelta(days=7)
        tick(conn, settings, now)
        assert row(conn) is not None
        now += timedelta(seconds=1)
    tick(conn, settings, now)
    assert row(conn) is None


def test_a_row_started_in_the_last_24_hours_stays_unlisted_and_reopens(settings, conn) -> None:
    report(conn, T0, [APP])
    tick(conn, settings, T0)
    started = jobs.to_utc_iso(T0)
    set_row(conn, first_started_at=started, attempts=3, job_id=7)
    report(conn, T0 + MIN, [])
    tick(conn, settings, T0 + MIN)
    assert row(conn)["state"] == "unlisted"  # type: ignore[index]

    report(conn, T0 + 2 * MIN, [APP])
    tick(conn, settings, T0 + 2 * MIN)
    found = row(conn)
    assert found is not None
    assert (found["state"], found["source"], found["attempts"]) == ("open", "agent", 0)
    assert (found["job_id"], found["closed_at"], found["first_started_at"]) == (None, None, started)

    report(conn, T0 + 3 * MIN, [])
    tick(conn, settings, T0 + timedelta(hours=24) - timedelta(seconds=1))
    assert row(conn) is not None
    tick(conn, settings, T0 + timedelta(hours=24))
    assert row(conn) is None


# ---------------------------------------------------------------------------
# Settling a row without a job
# ---------------------------------------------------------------------------


def test_a_row_without_a_job_adopts_an_active_one(settings, conn) -> None:
    jobs.enqueue_prefill(conn, APP)
    report(conn, T0, [APP])
    tick(conn, settings, T0)
    found = row(conn)
    assert found is not None and (found["job_id"], found["attempts"]) == (newest(conn), 1)
    finish(conn, newest(conn), jobs.STATUS_DONE)
    assert tick(conn, settings, T0 + MIN).closed == ((APP, "done"),)
    # Closed, but kept while a PC lists the app: no new row every minute.
    for minute in (2, 3):
        assert tick(conn, settings, T0 + minute * MIN) == finish_list.TickResult()
    assert row(conn)["state"] == "done"  # type: ignore[index]


def test_an_old_finished_job_is_not_adopted(settings, conn) -> None:
    jobs.enqueue_prefill(conn, APP)
    finish(conn, newest(conn))
    report(conn, T0, [APP])
    tick(conn, settings, T0)
    assert (row(conn)["job_id"], row(conn)["attempts"]) == (None, 0)  # type: ignore[index]


def test_a_row_without_a_job_is_done_once_the_cache_is_confirmed_current(settings, conn) -> None:
    jobs.ensure_app_row(conn, APP)
    report(conn, T0, [APP])

    def confirmed(at: datetime) -> None:
        conn.execute(
            "UPDATE apps SET status = 'done', needs_force = 0, last_manifest_check = ? "
            "WHERE appid = ?", (jobs.to_utc_iso(at), APP),
        )
        conn.commit()

    confirmed(T0 - MIN)
    assert tick(conn, settings, T0).closed == ()
    confirmed(T0 + MIN)
    assert tick(conn, settings, T0 + 2 * MIN).closed == ((APP, "done"),)


def test_a_known_not_owned_app_is_closed_without_a_job(settings, conn) -> None:
    jobs.enqueue_prefill(conn, APP)
    finish(conn, newest(conn), jobs.STATUS_NOT_OWNED)
    conn.execute("UPDATE jobs SET finished_at = ?", (jobs.to_utc_iso(T0),))
    conn.execute("UPDATE apps SET status = 'not_owned'")
    conn.commit()
    report(conn, T0, [APP])
    assert tick(conn, settings, T0).closed == ((APP, "not_owned"),)
    assert job_count(conn) == 1


# ---------------------------------------------------------------------------
# Miss trigger and PC for the same app; reopening
# ---------------------------------------------------------------------------


def test_an_open_miss_row_stays_miss_and_is_retried(settings, conn) -> None:
    fail_until_waiting(conn, settings)
    report(conn, T0, [APP])
    assert tick(conn, settings, T0 + DELAYS[0]).started == APP
    assert row(conn)["source"] == "miss"  # type: ignore[index]


@pytest.mark.parametrize("state", ["open", "done", "cancelled", "not_owned", "gave_up", "unlisted"])
def test_a_miss_takes_over_any_pc_row(settings, conn, state) -> None:
    report(conn, T0, [APP])
    tick(conn, settings, T0)
    set_row(conn, state=state, closed_at=None if state == "open" else "x", first_started_at="y")
    job_id = trigger(conn, settings, T0 + MIN)
    found = row(conn)
    assert found is not None
    assert (found["source"], found["state"], found["attempts"]) == ("miss", "open", 1)
    assert (found["job_id"], found["first_started_at"]) == (job_id, "y")


def gave_up(conn, settings, at: datetime) -> None:
    report(conn, T0, [APP])
    tick(conn, settings, T0)
    set_row(conn, state="gave_up", closed_at=jobs.to_utc_iso(at), attempts=5, job_id=1)


def test_giving_up_reopens_once_per_pc_session(settings, conn) -> None:
    closed = T0 + timedelta(hours=10)
    gave_up(conn, settings, closed)
    # Still off, and a report from before giving up does not count.
    tick(conn, settings, closed + MIN)
    assert row(conn)["state"] == "gave_up"  # type: ignore[index]
    tick(conn, settings, closed + MIN, started_at=closed)  # vault-api restarted
    assert row(conn)["state"] == "gave_up"  # type: ignore[index]

    # The PC is used again and still lists the game.
    back = closed + timedelta(hours=1)
    report(conn, back, [APP])
    tick(conn, settings, back)
    found = row(conn)
    assert found is not None
    assert (found["state"], found["source"], found["attempts"]) == ("open", "agent", 4)
    assert (found["job_id"], found["closed_at"], found["next_try_at"]) == (None, None, None)

    # The one try fails: given up again, and only the next session reopens it.
    jobs.enqueue_prefill(conn, APP)
    tick(conn, settings, back + MIN)
    finish(conn, newest(conn))
    assert tick(conn, settings, back + 2 * MIN).closed == ((APP, "gave_up"),)
    for minute in (3, 30, 300):
        tick(conn, settings, back + minute * MIN)
    assert row(conn)["state"] == "gave_up"  # type: ignore[index]


def test_no_reopening_while_one_listing_pc_is_off(settings, conn) -> None:
    closed = T0 + timedelta(hours=10)
    gave_up(conn, settings, closed)
    later = closed + timedelta(hours=1)
    report(conn, later, [APP], "pc-2")  # on; "pc" has been off since T0
    tick(conn, settings, later)
    assert row(conn)["state"] == "gave_up"  # type: ignore[index]


def test_a_restart_of_vault_api_is_not_a_pc_session(settings, conn) -> None:
    """PC A has been off since T0, PC B is on; both list the game."""
    closed = T0 + timedelta(hours=10)
    gave_up(conn, settings, closed)
    boot = closed + timedelta(hours=1)
    report(conn, boot, [APP], "pc-b")
    for minute in (0, 1, 24):
        tick(conn, settings, boot + minute * MIN, started_at=boot)
        assert row(conn)["state"] == "gave_up"  # type: ignore[index]
    # A is used again as well: that is a session.
    report(conn, boot + 24 * MIN, [APP])
    tick(conn, settings, boot + 24 * MIN, started_at=boot)
    assert row(conn)["state"] == "open"  # type: ignore[index]


@pytest.mark.parametrize("state", ["done", "cancelled", "not_owned"])
def test_other_closed_rows_never_reopen_while_listed(settings, conn, state) -> None:
    gave_up(conn, settings, T0 + MIN)
    set_row(conn, state=state)
    report(conn, T0 + 10 * MIN, [APP])
    tick(conn, settings, T0 + 10 * MIN)
    assert row(conn)["state"] == state  # type: ignore[index]


def test_a_deleted_game_opens_again_only_after_it_left_the_list(settings, conn) -> None:
    report(conn, T0, [APP])
    tick(conn, settings, T0)
    assert finish_list.cancel_deleted(conn, [APP]) == [APP]
    report(conn, T0 + 10 * MIN, [APP])
    tick(conn, settings, T0 + 10 * MIN)
    assert row(conn)["state"] == "cancelled"  # type: ignore[index]
    report(conn, T0 + 20 * MIN, [])
    tick(conn, settings, T0 + 20 * MIN)
    report(conn, T0 + 30 * MIN, [APP])
    tick(conn, settings, T0 + 30 * MIN)
    assert row(conn)["state"] == "open"  # type: ignore[index]


# ---------------------------------------------------------------------------
# Off switch, isolation, wiring
# ---------------------------------------------------------------------------


def test_switched_off_notes_nothing_but_still_drops_rows(settings, conn) -> None:
    off = replace(settings, finish_interrupted_downloads=False)
    report(conn, T0, [APP])
    tick(conn, off, T0)
    assert row(conn) is None

    tick(conn, settings, T0)
    fail_until_waiting(conn, settings, T0, APP2)
    report(conn, T0, [APP])  # fail_until_waiting ticks without the PCs
    tick(conn, settings, T0)
    tick(conn, off, T0 + MIN)
    assert row(conn) is not None
    assert agent_reports.delete_client(conn, "pc")
    tick(conn, off, T0 + 2 * MIN)
    assert row(conn) is None
    assert row(conn, APP2)["state"] == "open"  # type: ignore[index]


def test_unreadable_reports_leave_the_pc_rows_alone(settings, conn) -> None:
    report(conn, T0, [APP])
    tick(conn, settings, T0)
    fail = finish_list.tick(conn, settings, T0 + MIN, clients=None)
    assert fail == finish_list.TickResult()
    assert row(conn)["state"] == "open"  # type: ignore[index]


def test_the_log_shows_a_sample_of_many_apps(settings, conn, caplog) -> None:
    report(conn, T0, list(range(1, 201)))
    with caplog.at_level(logging.INFO, logger="vault_api.finish_list"):
        tick(conn, settings, T0)
    assert "(+150 more)" in caplog.text and "51" not in caplog.text


@pytest.mark.parametrize("step", ["_listings", "_feed_clients", "_remove"])
def test_a_failing_pc_part_does_not_stop_the_retries(
    settings, conn, monkeypatch, caplog, step
) -> None:
    fail_until_waiting(conn, settings)

    def explode(*args, **kwargs):
        raise sqlite3.OperationalError("simulated")

    monkeypatch.setattr(finish_list, step, explode)
    with caplog.at_level(logging.ERROR):
        assert tick(conn, settings, T0 + DELAYS[0]).started == APP
    assert "simulated" in caplog.text


def test_unreadable_not_owned_apps_do_not_stop_the_retries(
    settings, conn, monkeypatch, caplog
) -> None:
    report(conn, T0, [APP2])
    fail_until_waiting(conn, settings)
    monkeypatch.setattr(finish_list.jobs, "not_owned_appids", lambda *a: 1 / 0)
    with caplog.at_level(logging.ERROR):
        assert tick(conn, settings, T0 + DELAYS[0]).started == APP
    assert "could not read the not-owned apps" in caplog.text


def test_unreadable_reports_do_not_stop_the_schedulers_retries(
    settings, conn, monkeypatch, caplog
) -> None:
    settings = replace(settings, manifest_oracle="off")
    fail_until_waiting(conn, settings)
    monkeypatch.setattr(scheduler_module, "fresh_client_snapshots", lambda *a: 1 / 0)
    scheduler = PrefillScheduler(settings, clock=lambda: T0 + DELAYS[0])
    try:
        with caplog.at_level(logging.ERROR):
            scheduler._tick(conn)
    finally:
        scheduler.stop()
    assert "Could not read the PCs' reports" in caplog.text
    assert job_count(conn) == 2


class FakeTime:
    """Wall clock and monotonic clock of one scheduler, moved by hand."""

    def __init__(self, settings, conn) -> None:
        self.wall, self.mono, self._conn = T0, 0.0, conn
        self.scheduler = PrefillScheduler(
            replace(settings, manifest_oracle="off"), clock=lambda: self.wall
        )
        self.scheduler._monotonic = lambda: self.mono

    def advance(self, wall: timedelta, mono: timedelta | None = None) -> None:
        self.wall += wall
        self.mono += (wall if mono is None else mono).total_seconds()

    def ticks(self, minutes: int) -> None:
        for _ in range(minutes):
            self.advance(MIN)
            self.scheduler._tick(self._conn)

    def offline(self) -> bool:
        clients, _excluded = fresh_client_snapshots(self._conn, self.wall, 7)
        return finish_list._listings(clients, self.scheduler._started_at, self.wall)[APP].any_offline


@pytest.fixture
def time(settings, conn):  # noqa: F811
    fake = FakeTime(settings, conn)
    report(conn, T0, [APP])
    fake.scheduler._tick(conn)
    yield fake
    fake.scheduler.stop()


def test_normal_ticks_make_a_silent_pc_offline(time) -> None:
    time.ticks(25)
    assert not time.offline()
    time.ticks(1)
    assert time.offline()


@pytest.mark.parametrize("mono", [timedelta(0), timedelta(hours=8)])
def test_a_forward_jump_or_a_pause_between_ticks_restarts_the_waiting(time, mono, caplog) -> None:
    """Clock set forward or host suspended (monotonic stands still), or the
    process frozen (it runs on)."""
    time.ticks(5)
    time.advance(timedelta(hours=8), mono)
    with caplog.at_level(logging.INFO, logger="vault_api.scheduler"):
        time.ticks(25)
    assert not time.offline()
    assert caplog.text.count("between two ticks") == 1
    time.ticks(2)
    assert time.offline()


def test_a_clock_set_back_does_not_keep_pcs_online(time) -> None:
    """The clock was 8 hours ahead at the start, then corrected."""
    time.ticks(5)
    time.advance(timedelta(hours=-8))
    report(time._conn, time.wall, [APP])
    time.ticks(25)
    assert not time.offline()
    time.ticks(2)
    assert time.offline()


def test_a_suspend_during_a_tick_restarts_the_waiting(time, monkeypatch) -> None:
    time.ticks(5)
    with monkeypatch.context() as patched:
        patched.setattr(
            scheduler_module, "maybe_sweep",
            lambda *a, **k: time.advance(timedelta(hours=8), MIN),
        )
        time.ticks(1)
    time.ticks(1)
    assert not time.offline()
    time.ticks(26)
    assert time.offline()


def test_long_ticks_are_no_pause(time, monkeypatch) -> None:
    """A sweep of 10 minutes in every tick: the PC still becomes offline."""
    monkeypatch.setattr(
        scheduler_module, "maybe_sweep", lambda *a, **k: time.advance(10 * MIN)
    )
    time.ticks(3)
    assert time.scheduler._started_at == T0
    assert time.offline()


def test_the_scheduler_passes_reports_start_time_and_the_cache_check(
    settings, conn, monkeypatch
) -> None:
    """End to end: noted, nothing queued while the PC is off, and the start time
    is the first tick's."""
    settings = replace(settings, schedule_window=parse_window("03:00-04:00"), manifest_oracle="off")
    report(conn, T0, [APP])
    seen: list[dict[str, object]] = []
    real = finish_list.tick

    def recording(*args, **kwargs):
        seen.append(kwargs)
        return real(*args, **kwargs)

    monkeypatch.setattr(finish_list, "tick", recording)
    clock = [T0 + MIN]
    scheduler = PrefillScheduler(settings, clock=lambda: clock[0])
    try:
        for minute in range(1, 41):
            clock[0] = T0 + minute * MIN
            scheduler._tick(conn)
    finally:
        scheduler.stop()
    assert row(conn)["state"] == "open"  # type: ignore[index]
    assert job_count(conn) == 0
    assert [call["started_at"] for call in seen] == [T0 + MIN] * 40
    assert seen[0]["is_current"] is event_sweep.is_cached_and_current
    (client,) = seen[0]["clients"]  # type: ignore[misc]
    assert client.app_states == (AppState(APP, NEW_GAME),)
    assert client.report_interval_seconds == INTERVAL
