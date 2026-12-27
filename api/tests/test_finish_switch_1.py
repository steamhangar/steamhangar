"""FINISH-SWITCH-1 (ADR-0032): the setting ``finish_interrupted_downloads``.

It covers both behaviours. The retries of miss-triggered prefills need the miss
trigger as well; finishing what an offline PC left does not.
"""

from __future__ import annotations

import logging
from dataclasses import replace

import pytest
from fastapi.testclient import TestClient

from tests.conftest import TEST_API_KEY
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
from tests.test_finish_api_1c import NEW_GAME, UPDATE, WINDOW
from tests.test_finish_api_1d import (  # noqa: F401 - disk is a fixture
    DAY,
    OFF,
    cache,
    disk,
    report,
    tick,
)
from vault_api import config, finish_list, jobs, settings_store, sizes
from vault_api.config import Settings
from vault_api.main import create_app
from vault_api.schedule_window import parse_window
from vault_api.scheduler import PrefillScheduler

KEY = "finish_interrupted_downloads"
ENV = "VAULT_FINISH_INTERRUPTED_DOWNLOADS"
AUTH = {"X-Api-Key": TEST_API_KEY}

#: Both ways to turn the miss trigger off.
TRIGGER_OFF = pytest.mark.parametrize(
    "trigger_off", [{"miss_trigger_cooldown_minutes": 0}, {"event_log_path": ""}]
)


# ---------------------------------------------------------------------------
# The setting
# ---------------------------------------------------------------------------


def test_default_is_on_and_env_parses_a_strict_bool(monkeypatch) -> None:
    assert config.DEFAULT_FINISH_INTERRUPTED_DOWNLOADS is True
    spec = settings_store.OVERRIDABLE_SPECS[KEY]
    assert (spec.env_var, spec.applies, spec.default, spec.expert, spec.risky) == (
        ENV, "next_sweep", True, False, False,
    )
    monkeypatch.setenv("VAULT_API_KEY", TEST_API_KEY)
    for blank in (None, ""):
        if blank is None:
            monkeypatch.delenv(ENV, raising=False)
        else:
            monkeypatch.setenv(ENV, blank)
        assert Settings.from_env().finish_interrupted_downloads is True
        assert ENV not in Settings.from_env().env_pinned
    monkeypatch.setenv(ENV, "off")
    off = Settings.from_env()
    assert off.finish_interrupted_downloads is False and ENV in off.env_pinned
    monkeypatch.setenv(ENV, "maybe")
    with pytest.raises(RuntimeError, match=ENV):
        Settings.from_env()


def _entry(client: TestClient) -> dict[str, object]:
    body = client.get("/v1/settings", headers=AUTH).json()
    return next(e for e in body["settings"] if e["key"] == KEY)


def test_patch_get_and_clear(settings, conn) -> None:
    client = TestClient(create_app(replace(settings, vault_api_key=TEST_API_KEY)))
    first = _entry(client)
    assert (first["effective"], first["source"]) == (True, "default")

    assert client.patch("/v1/settings", json={KEY: "false"}, headers=AUTH).status_code == 200
    stored = _entry(client)
    assert (stored["effective"], stored["source"], stored["editable"]) == (False, "db", True)
    assert settings_store.effective_settings(conn, settings).finish_interrupted_downloads is False

    for bad in ("maybe", "", False):
        assert client.patch("/v1/settings", json={KEY: bad}, headers=AUTH).status_code == 422
    assert client.patch("/v1/settings", json={KEY: None}, headers=AUTH).status_code == 200
    assert _entry(client)["effective"] is True


def test_an_env_value_wins_and_is_read_only(settings) -> None:
    pinned = replace(
        settings, vault_api_key=TEST_API_KEY, env_pinned=frozenset({ENV}),
        finish_interrupted_downloads=False,
    )
    client = TestClient(create_app(pinned))
    entry = _entry(client)
    assert (entry["effective"], entry["source"], entry["editable"]) == (False, "env", False)
    assert client.patch("/v1/settings", json={KEY: "true"}, headers=AUTH).status_code == 409


# ---------------------------------------------------------------------------
# What depends on what
# ---------------------------------------------------------------------------


@TRIGGER_OFF
@pytest.mark.parametrize("flags", [NEW_GAME, UPDATE])
def test_the_pc_part_needs_no_miss_trigger(settings, conn, trigger_off, flags) -> None:
    settings = replace(settings, **trigger_off)
    cache(conn, settings, APP)
    report(conn, T0, {APP: flags})
    assert tick(conn, settings, OFF).started == APP
    finish(conn, newest(conn))
    assert tick(conn, settings, OFF).waiting == (APP,)
    assert tick(conn, settings, OFF + DELAYS[0]).started == APP


def test_the_scheduler_finishes_with_no_event_log_and_a_stored_switch(settings, conn) -> None:
    """No event log and no window at boot: the tick still runs the list, and
    reads the stored switch each time."""
    settings = replace(settings, event_log_path="", manifest_oracle="off")
    report(conn, T0, {APP: NEW_GAME})
    settings_store.set_override(conn, KEY, "false")
    clock = [T0]
    scheduler = PrefillScheduler(settings, clock=lambda: clock[0])
    try:
        for minute in range(31):
            clock[0] = T0 + minute * MIN
            scheduler._tick(conn)
        assert job_count(conn) == 0 and row(conn) is None
        settings_store.set_override(conn, KEY, "true")
        clock[0] += MIN
        scheduler._tick(conn)
    finally:
        scheduler.stop()
    assert row(conn)["job_id"] == newest(conn)  # type: ignore[index]


@TRIGGER_OFF
def test_an_open_retry_does_not_hide_the_game_from_the_pc_part(
    settings, conn, trigger_off
) -> None:
    """Trigger off: no retry of its own, but the PC part may start the game,
    under all of its rules."""
    fail_until_waiting(conn, settings)
    off = replace(settings, **trigger_off)
    assert tick(conn, off, OFF).started is None

    report(conn, T0, {APP: NEW_GAME})
    closed = replace(off, schedule_window=parse_window("03:00-04:00"))
    assert tick(conn, closed, OFF).started is None
    assert tick(conn, off, OFF).started == APP
    found = row(conn)
    assert (found["source"], found["attempts"]) == ("miss", 2)  # type: ignore[index]
    # It takes one of the three daily slots.
    assert found["first_started_at"] == jobs.to_utc_iso(OFF)  # type: ignore[index]


@TRIGGER_OFF
def test_an_uncached_update_does_not_end_an_open_retry(
    settings, conn, monkeypatch, caplog, trigger_off
) -> None:
    cache(conn, settings, APP2)
    fail_until_waiting(conn, settings)
    off = replace(settings, **trigger_off)
    walks: list[str] = []
    real = sizes.scan_depot_dir_bytes
    monkeypatch.setattr(
        sizes, "scan_depot_dir_bytes", lambda root: walks.append(root) or real(root)
    )
    report(conn, T0, {APP: UPDATE})
    held: dict[int, str] = {}
    with caplog.at_level(logging.INFO, logger="vault_api.finish_list"):
        for minute in range(4):
            assert tick(conn, off, OFF + minute * MIN, held).started is None
    assert (row(conn)["state"], len(walks)) == ("open", 1)  # type: ignore[index]
    # No walk per minute, but one after a report, without a second log line.
    report(conn, OFF + 5 * MIN, {APP: UPDATE}, "pc-2")
    with caplog.at_level(logging.INFO, logger="vault_api.finish_list"):
        for minute in (5, 6, 7):
            assert tick(conn, off, OFF + minute * MIN, held).started is None
    assert len(walks) == 2
    assert caplog.text.count("waits:") == 1
    # The PC is used and goes off again: looked at once more.
    back = OFF + 10 * MIN
    report(conn, back, {APP: UPDATE})
    for later in (back, back + WINDOW + MIN, back + WINDOW + 2 * MIN):
        assert tick(conn, off, later, held).started is None
    assert len(walks) == 3
    # With the trigger on, the kept retry runs.
    assert tick(conn, settings, back + WINDOW + 3 * MIN, held).started == APP


@pytest.mark.parametrize("meanwhile", ["another list job", "switched off", "second PC off"])
def test_a_miss_row_is_looked_at_again_after_a_pc_session(settings, conn, meanwhile) -> None:
    """The PC comes and goes while the row is not judged, or while another PC
    that lists the game stays off: what got cached by then must be noticed."""
    cache(conn, settings, 100)
    fail_until_waiting(conn, settings)
    off = replace(settings, miss_trigger_cooldown_minutes=0)
    report(conn, T0, {APP: UPDATE})
    if meanwhile == "second PC off":
        report(conn, T0, {APP: UPDATE}, "pc-2")
    held: dict[int, str] = {}
    assert tick(conn, off, OFF, held).started is None

    during = off
    if meanwhile == "another list job":
        trigger(conn, settings, OFF, APP2)
    elif meanwhile == "switched off":
        during = replace(off, finish_interrupted_downloads=False)
    back = OFF + 10 * MIN
    report(conn, back, {APP: UPDATE})
    if meanwhile != "second PC off":
        assert tick(conn, during, back, held).started is None
    cache(conn, settings, APP)
    gone = back + WINDOW + MIN
    if meanwhile != "second PC off":
        assert tick(conn, during, gone, held).started is None
    if meanwhile == "another list job":
        finish(conn, newest(conn, APP2), jobs.STATUS_DONE)
    assert tick(conn, off, gone + MIN, held).started == APP


def test_a_running_miss_job_still_blocks_the_pc_part_with_the_trigger_off(settings, conn) -> None:
    trigger(conn, settings, T0, APP2)
    report(conn, T0, {APP: NEW_GAME})
    off = replace(settings, miss_trigger_cooldown_minutes=0)
    assert tick(conn, off, OFF).started is None
    finish(conn, newest(conn, APP2), jobs.STATUS_DONE)
    assert tick(conn, off, OFF + MIN).started == APP


# ---------------------------------------------------------------------------
# Off and on again
# ---------------------------------------------------------------------------


def test_the_miss_trigger_works_on_but_notes_nothing_while_off(settings, conn) -> None:
    off = replace(settings, finish_interrupted_downloads=False)
    finish(conn, trigger(conn, off))
    assert row(conn) is None
    assert tick(conn, settings, T0 + DAY).started is None
    assert job_count(conn) == 1


def test_off_and_on_continues_both_kinds_of_rows(settings, conn) -> None:
    off = replace(settings, finish_interrupted_downloads=False)
    report(conn, T0, {APP: NEW_GAME})
    tick(conn, settings, T0)
    finish(conn, trigger(conn, settings, T0, APP2))
    before = (row(conn), row(conn, APP2))
    for later in (OFF, OFF + DAY):
        assert tick(conn, off, later) == finish_list.TickResult()
    assert (row(conn), row(conn, APP2)) == before

    # On again: the failure is counted now, then retried after the usual wait.
    result = tick(conn, settings, OFF + DAY)
    assert (result.waiting, result.started) == ((APP2,), APP)
    finish(conn, newest(conn), jobs.STATUS_DONE)
    assert tick(conn, settings, OFF + DAY + DELAYS[0]).started == APP2


@pytest.mark.parametrize(
    ("status", "state"), [(jobs.STATUS_DONE, "done"), (jobs.STATUS_CANCELLED, "cancelled")]
)
def test_what_a_job_did_while_off_counts_when_on_again(settings, conn, status, state) -> None:
    fail_until_waiting(conn, settings)
    off = replace(settings, finish_interrupted_downloads=False)
    jobs.enqueue_prefill(conn, APP)
    assert tick(conn, off, T0 + MIN) == finish_list.TickResult()
    finish(conn, newest(conn), status)
    assert tick(conn, off, T0 + 2 * MIN) == finish_list.TickResult()
    assert row(conn)["state"] == "open"  # type: ignore[index]
    result = tick(conn, settings, T0 + DAY)
    assert (result.closed, result.started) == (((APP, state),), None)


def test_a_deletion_while_off_ends_the_retry(settings, conn) -> None:
    fail_until_waiting(conn, settings)
    # DELETE /v1/cache/{appid} calls this whatever the switch says.
    assert finish_list.cancel_deleted(conn, [APP]) == [APP]
    assert tick(conn, settings, T0 + DAY).started is None
