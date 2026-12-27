"""FINISH-API-1d (ADR-0032): when vault-api starts what an offline PC left
unfinished. Explicit times, no sleeps, no thread; the disk's free space is a
stub, the cache is a real directory.
"""

from __future__ import annotations

import json
import logging
import os
from dataclasses import replace
from datetime import datetime, timedelta
from pathlib import Path

import pytest

from tests.test_event_sweep import map_depot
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
from tests.test_finish_api_1c import INTERVAL, LONG_AGO, NEW_GAME, UPDATE, WINDOW, set_row
from vault_api import event_sweep, finish_list, jobs, sizes
from vault_api.schedule_window import parse_window
from vault_api.scheduler import PrefillScheduler, fresh_client_snapshots

GIB = 1024**3
SIZE = 30 * GIB
#: The first moment a PC that reported at T0 counts as offline.
OFF = T0 + WINDOW + timedelta(seconds=1)
DAY = timedelta(hours=24)
SECOND = timedelta(seconds=1)


@pytest.fixture(autouse=True)
def disk(monkeypatch) -> dict[str, int | None]:
    """The stubbed free space; plenty unless a test changes it."""
    space: dict[str, int | None] = {"free": 1000 * GIB}
    monkeypatch.setattr(sizes, "free_disk_bytes", lambda _root: space["free"])
    return space


def report(
    conn, at: datetime, apps: dict[int, int], client: str = "pc", size: int | None = SIZE
) -> None:
    """One agent report: ``apps`` maps app id to StateFlags."""
    states = [
        {"appid": appid, "state_flags": flags, **({} if size is None else {"bytes_total": size})}
        for appid, flags in apps.items()
    ]
    conn.execute(
        "INSERT INTO agent_reports (client_id, reported_at, appids, "
        "report_interval_seconds, app_states) VALUES (?, ?, '[]', ?, ?)",
        (client, jobs.to_utc_iso(at), INTERVAL, json.dumps(states) if states else None),
    )
    conn.commit()


def tick(conn, settings, now: datetime, held=None, started_at: datetime = LONG_AGO):
    clients, _excluded = fresh_client_snapshots(conn, now, 7)
    return finish_list.tick(
        conn, settings, now, clients=clients, started_at=started_at,
        is_current=event_sweep.is_cached_and_current, held=held,
    )


def cache(conn, settings, appid: int, on_disk: bool = True) -> None:
    """Map a depot to the app, with or without bytes in the cache."""
    map_depot(conn, appid + 1, appid)
    if on_disk:
        chunk = Path(settings.cache_root) / "depot" / str(appid + 1) / "chunk" / "aa" / "aabb"
        chunk.parent.mkdir(parents=True, exist_ok=True)
        chunk.write_bytes(b"1" * 100)


# ---------------------------------------------------------------------------
# Offline
# ---------------------------------------------------------------------------


def test_a_new_game_starts_once_its_pc_is_offline(settings, conn, caplog) -> None:
    report(conn, T0, {APP: NEW_GAME})
    assert tick(conn, settings, OFF - SECOND).started is None
    with caplog.at_level(logging.INFO, logger="vault_api.finish_list"):
        assert tick(conn, settings, OFF).started == APP
    found = row(conn)
    assert found is not None
    assert (found["attempts"], found["job_id"]) == (1, newest(conn))
    assert found["first_started_at"] == jobs.to_utc_iso(OFF)
    assert "left unfinished by an offline PC (attempt 1 of 5)" in caplog.text
    assert tick(conn, settings, OFF + MIN).started is None
    assert job_count(conn) == 1


def test_nothing_starts_right_after_a_start_of_vault_api(settings, conn) -> None:
    report(conn, T0, {APP: NEW_GAME})
    boot = T0 + timedelta(hours=5)
    assert tick(conn, settings, boot + WINDOW, started_at=boot).started is None
    assert tick(conn, settings, boot + WINDOW + SECOND, started_at=boot).started == APP


def test_one_offline_pc_is_enough(settings, conn) -> None:
    report(conn, T0, {APP: NEW_GAME}, "off")
    report(conn, OFF, {APP: NEW_GAME}, "on")
    assert tick(conn, settings, OFF).started == APP


@pytest.mark.parametrize("cached", [True, False])
def test_offline_pcs_that_disagree_about_new_or_update_start_nothing(
    settings, conn, cached
) -> None:
    """The decision names one offline PC; nothing may be downloaded here."""
    cache(conn, settings, APP2)
    cache(conn, settings, APP, on_disk=cached)
    report(conn, T0, {APP: NEW_GAME}, "pc-1")
    report(conn, T0, {APP: UPDATE}, "pc-2")
    assert tick(conn, settings, OFF).started is None
    assert tick(conn, settings, OFF + DAY).started is None
    assert row(conn)["state"] == "open"  # type: ignore[index]


@pytest.mark.parametrize("online_first", [False, True])
@pytest.mark.parametrize(
    ("offline", "online", "cached", "state", "starts"),
    [
        (NEW_GAME, UPDATE, False, "open", True),
        (UPDATE, NEW_GAME, True, "open", True),
        (UPDATE, NEW_GAME, False, "not_cached", False),
    ],
)
def test_the_entry_of_the_offline_pc_decides(
    settings, conn, online_first, offline, online, cached, state, starts
) -> None:
    cache(conn, settings, APP2)
    cache(conn, settings, APP, on_disk=cached)
    report(conn, T0, {APP: offline}, "z-off" if online_first else "a-off")
    report(conn, OFF, {APP: online}, "on")
    assert tick(conn, settings, OFF).started == (APP if starts else None)
    assert row(conn)["state"] == state  # type: ignore[index]


@pytest.mark.parametrize(("offline", "starts"), [(NEW_GAME, False), (UPDATE, True)])
def test_the_window_follows_the_offline_pc(settings, conn, offline, starts) -> None:
    settings = replace(settings, schedule_window=parse_window("03:00-04:00"))
    cache(conn, settings, APP)
    report(conn, T0, {APP: offline}, "off")
    report(conn, OFF, {APP: UPDATE if offline == NEW_GAME else NEW_GAME}, "on")
    assert tick(conn, settings, OFF).started == (APP if starts else None)


def test_the_size_of_a_patch_is_not_the_size_of_a_new_game(settings, conn, caplog) -> None:
    report(conn, T0, {APP: NEW_GAME}, "off", size=None)
    report(conn, OFF, {APP: UPDATE}, "on", size=1000)
    with caplog.at_level(logging.INFO, logger="vault_api.finish_list"):
        assert tick(conn, settings, OFF).started is None
    assert "download size or free space unknown" in caplog.text


def test_an_offline_update_ignores_the_size_of_a_new_game(settings, conn, disk) -> None:
    cache(conn, settings, APP)
    disk["free"] = 11 * GIB
    report(conn, T0, {APP: UPDATE}, "off", size=1000)
    report(conn, OFF, {APP: NEW_GAME}, "on", size=SIZE)
    assert tick(conn, settings, OFF).started == APP


@pytest.mark.parametrize(("free", "starts"), [(SIZE + 10 * GIB, True), (SIZE, False)])
def test_an_online_pcs_new_game_size_covers_a_missing_one(
    settings, conn, disk, free, starts
) -> None:
    disk["free"] = free
    report(conn, T0, {APP: NEW_GAME}, "off", size=None)
    report(conn, OFF, {APP: NEW_GAME}, "on", size=SIZE)
    assert tick(conn, settings, OFF).started == (APP if starts else None)


@pytest.mark.parametrize("update_first", [True, False])
def test_the_order_in_which_the_pcs_go_offline_does_not_matter(
    settings, conn, update_first
) -> None:
    """Uncached game: the PC with the update alone starts nothing, the PC with
    the new game alone starts it, whichever was off first."""
    cache(conn, settings, APP2)
    report(conn, T0, {APP: UPDATE if update_first else NEW_GAME}, "first")
    report(conn, OFF, {APP: NEW_GAME if update_first else UPDATE}, "second")
    assert tick(conn, settings, OFF).started == (None if update_first else APP)
    assert row(conn)["state"] == ("not_cached" if update_first else "open")  # type: ignore[index]
    if update_first:
        # The first PC is used again, then only the second one is off.
        now = OFF + WINDOW + SECOND
        report(conn, now, {APP: UPDATE}, "first")
        assert tick(conn, settings, now).started == APP
    found = row(conn)
    assert (found["state"], found["attempts"], job_count(conn)) == ("open", 1, 1)  # type: ignore[index]


def test_a_reopened_row_keeps_to_every_limit(settings, conn, disk, caplog) -> None:
    cache(conn, settings, APP2)
    report(conn, T0, {APP: UPDATE}, "pc-1")
    report(conn, OFF, {APP: NEW_GAME}, "pc-2")
    tick(conn, settings, OFF)
    assert row(conn)["state"] == "not_cached"  # type: ignore[index]
    # Both off: they disagree, the row stays closed.
    now = OFF + WINDOW + SECOND
    assert tick(conn, settings, now).started is None
    assert row(conn)["state"] == "not_cached"  # type: ignore[index]

    report(conn, now, {APP: UPDATE}, "pc-1")
    held: dict[int, str] = {}
    closed = replace(settings, schedule_window=parse_window("03:00-04:00"))
    disk["free"] = 0
    with caplog.at_level(logging.INFO, logger="vault_api.finish_list"):
        for minute in range(3):
            assert tick(conn, closed, now + minute * MIN, held).started is None
            assert tick(conn, settings, now + minute * MIN, held).started is None
    assert caplog.text.count("open again") == 1
    assert caplog.text.count("less than 10 GiB would stay free") == 1
    assert (row(conn)["state"], row(conn)["attempts"]) == ("open", 0)  # type: ignore[index]
    disk["free"] = 1000 * GIB
    recent = jobs.to_utc_iso(now - MIN)
    for appid in (1, 2, 3):
        conn.execute(
            "INSERT INTO finish_list (appid, source, state, added_at, first_started_at) "
            "VALUES (?, 'agent', 'unlisted', 'x', ?)", (appid, recent),
        )
    conn.commit()
    assert tick(conn, settings, now + 3 * MIN, held).started is None
    conn.execute("DELETE FROM finish_list WHERE appid = 3")
    set_row(conn, added_at=jobs.to_utc_iso(now), first_started_at=recent)
    assert tick(conn, settings, now + 4 * MIN, held).started is None  # once a day
    set_row(conn, first_started_at=None)
    assert tick(conn, settings, now + 5 * MIN, held).started == APP


def test_alternating_pcs_do_not_get_more_than_five_attempts(settings, conn) -> None:
    cache(conn, settings, APP2)
    now = T0
    for _session in range(12):
        # Off with the update, then off with the new game.
        report(conn, now, {APP: UPDATE}, "pc-1")
        report(conn, now + WINDOW, {APP: NEW_GAME}, "pc-2")
        if tick(conn, settings, now + WINDOW + SECOND).started is not None:
            finish(conn, newest(conn))
        now += 13 * 60 * MIN
        report(conn, now, {APP: UPDATE}, "pc-1")
        if tick(conn, settings, now).started is not None:
            finish(conn, newest(conn))
            tick(conn, settings, now)
        now += MIN
    assert job_count(conn) == 5


def test_a_deleted_game_is_not_reopened_from_not_cached(settings, conn) -> None:
    cache(conn, settings, APP2)
    report(conn, T0, {APP: UPDATE}, "pc-1")
    tick(conn, settings, OFF)
    assert finish_list.cancel_deleted(conn, [APP]) == [APP]
    now = OFF + WINDOW + SECOND
    report(conn, OFF, {APP: NEW_GAME}, "pc-2")
    report(conn, now, {APP: UPDATE}, "pc-1")
    assert tick(conn, settings, now).started is None
    assert row(conn)["state"] == "cancelled"  # type: ignore[index]


def test_a_retry_follows_the_offline_pc_and_waits_while_offline_pcs_disagree(
    settings, conn, caplog
) -> None:
    report(conn, T0, {APP: NEW_GAME}, "pc-1")
    assert tick(conn, settings, OFF).started == APP
    finish(conn, newest(conn))
    # A second PC with an update is on: the retry keeps the new-game rules.
    report(conn, OFF, {APP: UPDATE}, "pc-2")
    held: dict[int, str] = {}
    assert tick(conn, settings, OFF, held).waiting == (APP,)
    now = OFF + DELAYS[0]
    assert tick(conn, settings, now, held).started == APP
    finish(conn, newest(conn))
    assert tick(conn, settings, now, held).waiting == (APP,)

    # Now it is off as well: the next retry waits and uses no attempt.
    now += DELAYS[1]
    with caplog.at_level(logging.INFO, logger="vault_api.finish_list"):
        for minute in range(3):
            assert tick(conn, settings, now + minute * MIN, held).started is None
    assert [r.getMessage() for r in caplog.records] == [
        f"finish-list: app {APP} waits: one offline PC lists it as a new game, "
        "another as an update."
    ]
    assert row(conn)["attempts"] == 2  # type: ignore[index]
    # The second PC is used again: only the first one is offline.
    report(conn, now + 5 * MIN, {APP: UPDATE}, "pc-2")
    assert tick(conn, settings, now + 5 * MIN, held).started == APP
    assert row(conn)["attempts"] == 3  # type: ignore[index]


def test_a_miss_retry_runs_while_pcs_disagree(settings, conn) -> None:
    fail_until_waiting(conn, settings)
    report(conn, T0, {APP: NEW_GAME}, "pc-1")
    report(conn, T0, {APP: UPDATE}, "pc-2")
    assert tick(conn, settings, OFF).started == APP


# ---------------------------------------------------------------------------
# Window
# ---------------------------------------------------------------------------


def test_a_new_game_waits_for_the_window(settings, conn) -> None:
    """T0 is 12:00; the window opens at 14:00."""
    settings = replace(settings, schedule_window=parse_window("14:00-15:00"))
    report(conn, T0, {APP: NEW_GAME})
    assert tick(conn, settings, T0 + 120 * MIN - SECOND).started is None
    assert (row(conn)["attempts"], row(conn)["next_try_at"]) == (0, None)  # type: ignore[index]
    assert tick(conn, settings, T0 + 120 * MIN).started == APP


def test_the_retry_of_a_new_game_waits_for_the_window_too(settings, conn) -> None:
    settings = replace(settings, schedule_window=parse_window("14:00-15:00"))
    report(conn, T0, {APP: NEW_GAME})
    begin = T0 + 175 * MIN  # 14:55
    assert tick(conn, settings, begin).started == APP
    finish(conn, newest(conn))
    assert tick(conn, settings, begin).waiting == (APP,)
    assert tick(conn, settings, begin + DELAYS[0]).started is None  # 15:10
    report(conn, begin + DAY - 60 * MIN, {APP: NEW_GAME})
    assert tick(conn, settings, begin + DAY).started == APP


def test_an_update_of_a_cached_game_ignores_the_window(settings, conn) -> None:
    settings = replace(settings, schedule_window=parse_window("03:00-04:00"))
    cache(conn, settings, APP)
    report(conn, T0, {APP: UPDATE})
    assert tick(conn, settings, OFF).started == APP


# ---------------------------------------------------------------------------
# Updates need cached content
# ---------------------------------------------------------------------------


@pytest.mark.parametrize("mapped", [True, False])
def test_an_update_of_a_game_that_is_not_cached_is_closed(
    settings, conn, monkeypatch, caplog, mapped
) -> None:
    cache(conn, settings, APP2)  # another game is cached
    if mapped:
        cache(conn, settings, APP, on_disk=False)
    walks: list[str] = []
    real = sizes.scan_depot_dir_bytes
    monkeypatch.setattr(
        sizes, "scan_depot_dir_bytes", lambda root: walks.append(root) or real(root)
    )
    report(conn, T0, {APP: UPDATE})
    with caplog.at_level(logging.INFO, logger="vault_api.finish_list"):
        for minute in range(4):
            assert tick(conn, settings, OFF + minute * MIN).started is None
    assert row(conn)["state"] == "not_cached"  # type: ignore[index]
    assert caplog.text.count("not in the cache") == 1
    assert len(walks) == 1
    # The PC is used again and still lists it: stays closed.
    report(conn, OFF + 10 * MIN, {APP: UPDATE})
    assert tick(conn, settings, OFF + DAY).started is None
    assert job_count(conn) == 0


@pytest.mark.parametrize("how", ["missing", "not a directory", "no permission"])
def test_an_unreadable_cache_keeps_the_update_waiting(
    settings, conn, monkeypatch, caplog, how
) -> None:
    cache(conn, settings, APP)
    depot, away = Path(settings.cache_root) / "depot", Path(settings.cache_root) / "away"
    real = os.scandir

    def refused(path="."):
        if str(path) == str(depot):
            raise PermissionError("simulated")
        return real(path)

    if how == "no permission":
        monkeypatch.setattr(os, "scandir", refused)
    else:
        depot.rename(away)
        if how == "not a directory":
            depot.write_text("x")
    report(conn, T0, {APP: UPDATE})
    held: dict[int, str] = {}
    with caplog.at_level(logging.INFO, logger="vault_api.finish_list"):
        for minute in range(3):
            assert tick(conn, settings, OFF + minute * MIN, held).started is None
    assert caplog.text.count("the cache directory is empty or cannot be read") == 1
    assert (row(conn)["state"], row(conn)["attempts"]) == ("open", 0)  # type: ignore[index]

    # The volume is back.
    if how == "no permission":
        monkeypatch.setattr(os, "scandir", real)
    else:
        if how == "not a directory":
            depot.unlink()
        away.rename(depot)
    assert tick(conn, settings, OFF + 5 * MIN, held).started == APP


@pytest.mark.parametrize("empty_depots", [False, True])
@pytest.mark.parametrize("cached", [APP, APP2])
def test_an_empty_cache_keeps_the_update_waiting(
    settings, conn, caplog, empty_depots, cached
) -> None:
    """An unmounted volume looks like that. Judged once anything is cached."""
    depot = Path(settings.cache_root) / "depot"
    (depot / str(APP + 1) / "chunk" if empty_depots else depot).mkdir(parents=True)
    report(conn, T0, {APP: UPDATE})
    held: dict[int, str] = {}
    with caplog.at_level(logging.INFO, logger="vault_api.finish_list"):
        for minute in range(3):
            assert tick(conn, settings, OFF + minute * MIN, held).started is None
    assert caplog.text.count("the cache directory is empty or cannot be read") == 1
    assert (row(conn)["state"], row(conn)["attempts"]) == ("open", 0)  # type: ignore[index]

    cache(conn, settings, cached)
    started = tick(conn, settings, OFF + 5 * MIN, held).started
    assert started == (APP if cached == APP else None)
    assert row(conn)["state"] == ("open" if cached == APP else "not_cached")  # type: ignore[index]


def test_a_volume_that_goes_away_during_the_walk_closes_nothing(
    settings, conn, monkeypatch
) -> None:
    cache(conn, settings, APP)
    depot = Path(settings.cache_root) / "depot"

    def vanishing(_root):
        depot.rename(depot.with_name("away"))
        return {APP2 + 1: 100}  # what the walk still saw

    monkeypatch.setattr(sizes, "scan_depot_dir_bytes", vanishing)
    report(conn, T0, {APP: UPDATE})
    assert tick(conn, settings, OFF).started is None
    assert row(conn)["state"] == "open"  # type: ignore[index]


# ---------------------------------------------------------------------------
# Three games in 24 hours
# ---------------------------------------------------------------------------


def run_to_done(conn, settings, now: datetime) -> int:
    started = tick(conn, settings, now).started
    assert started is not None
    finish(conn, newest(conn, started), jobs.STATUS_DONE)
    return started


def test_the_fourth_game_waits_until_a_slot_is_24_hours_old(settings, conn, caplog) -> None:
    report(conn, T0, {appid: NEW_GAME for appid in (1, 2, 3, 4)})
    held: dict[int, str] = {}
    assert [run_to_done(conn, settings, OFF + n * MIN) for n in range(3)] == [1, 2, 3]
    with caplog.at_level(logging.INFO, logger="vault_api.finish_list"):
        for minute in (3, 4, 5, 600):
            assert tick(conn, settings, OFF + minute * MIN, held).started is None
        assert tick(conn, settings, OFF + DAY - SECOND, held).started is None
    # Waiting costs no attempt and is logged once.
    assert (row(conn, 4)["attempts"], row(conn, 4)["next_try_at"]) == (0, None)  # type: ignore[index]
    assert [r.getMessage() for r in caplog.records] == [
        "finish-list: app 4 waits: 3 games were started for PCs in the last 24 hours."
    ]
    assert tick(conn, settings, OFF + DAY, held).started == 4
    assert held == {}


def test_updates_take_slots_too_and_a_game_no_pc_lists_any_more_keeps_its_slot(
    settings, conn
) -> None:
    cache(conn, settings, 100)
    report(conn, T0, {100: UPDATE, 2: NEW_GAME, 3: NEW_GAME})
    assert [run_to_done(conn, settings, OFF + n * MIN) for n in range(3)] == [100, 2, 3]
    # The PC reports only another game now; the three rows become 'unlisted'.
    report(conn, OFF + 3 * MIN, {4: NEW_GAME})
    later = OFF + 3 * MIN + WINDOW + SECOND
    assert tick(conn, settings, later).started is None
    assert row(conn, 2)["state"] == "unlisted"  # type: ignore[index]
    assert tick(conn, settings, OFF + DAY).started == 4


def test_a_game_that_a_miss_took_over_still_counts(settings, conn) -> None:
    report(conn, T0, {appid: NEW_GAME for appid in (1, 2, 3, 4)})
    for n in range(3):
        run_to_done(conn, settings, OFF + n * MIN)
    finish(conn, trigger(conn, settings, OFF + 5 * MIN, 1), jobs.STATUS_DONE)
    assert tick(conn, settings, OFF + 6 * MIN).started is None


def test_a_retry_takes_no_slot(settings, conn) -> None:
    report(conn, T0, {appid: NEW_GAME for appid in (1, 2, 3, 4)})
    assert tick(conn, settings, OFF).started == 1
    finish(conn, newest(conn, 1))
    assert [run_to_done(conn, settings, OFF + n * MIN) for n in (1, 2)] == [2, 3]
    now = OFF + MIN + DELAYS[0]
    assert tick(conn, settings, now).started == 1
    assert row(conn, 1)["first_started_at"] == jobs.to_utc_iso(OFF)  # type: ignore[index]


def test_an_adopted_job_takes_no_slot(settings, conn) -> None:
    jobs.enqueue_prefill(conn, APP)
    report(conn, T0, {APP: NEW_GAME})
    tick(conn, settings, OFF)
    assert row(conn)["attempts"] == 1  # type: ignore[index]
    assert row(conn)["first_started_at"] is None  # type: ignore[index]


def test_a_start_from_the_future_blocks_nothing(settings, conn) -> None:
    """Written while the clock was ahead: no slot, no day of waiting."""
    future = jobs.to_utc_iso(T0 + 30 * DAY)
    report(conn, T0, {appid: NEW_GAME for appid in (1, 2, 3, 4)})
    tick(conn, settings, T0)
    conn.execute("UPDATE finish_list SET first_started_at = ?", (future,))
    conn.commit()
    assert tick(conn, settings, OFF).started == 1
    assert row(conn, 1)["first_started_at"] == jobs.to_utc_iso(OFF)  # type: ignore[index]
    # It is not kept as 'unlisted' for a month either.
    report(conn, OFF, {1: NEW_GAME})
    tick(conn, settings, OFF + MIN)
    assert row(conn, 2) is None


def test_waiting_is_forgotten_with_its_row(settings, conn, disk, caplog) -> None:
    disk["free"] = 0
    held: dict[int, str] = {}
    with caplog.at_level(logging.INFO, logger="vault_api.finish_list"):
        for begin in (T0, T0 + DAY):
            report(conn, begin, {APP: NEW_GAME})
            tick(conn, settings, begin + WINDOW + SECOND, held)
            assert list(held) == [APP]
            report(conn, begin + 40 * MIN, {})
            tick(conn, settings, begin + 40 * MIN, held)
            assert held == {}
    assert caplog.text.count("less than 10 GiB would stay free") == 2


@pytest.mark.parametrize("other_games", [0, 3])
def test_a_flapping_list_starts_a_game_once_in_24_hours(
    settings, conn, other_games, caplog
) -> None:
    report(conn, T0, {APP: NEW_GAME})
    assert run_to_done(conn, settings, OFF) == APP
    # Gone from the list, then back with the same game.
    report(conn, OFF + MIN, {})
    tick(conn, settings, OFF + MIN)
    assert row(conn)["state"] == "unlisted"  # type: ignore[index]
    back = OFF + 2 * MIN
    report(conn, back, {APP: NEW_GAME})
    held: dict[int, str] = {}
    with caplog.at_level(logging.INFO, logger="vault_api.finish_list"):
        for later in (0 * MIN, 30 * MIN, DAY - 3 * MIN):
            assert tick(conn, settings, back + later, held).started is None
    assert caplog.text.count("already started for a PC") == 1
    assert row(conn)["attempts"] == 0  # type: ignore[index]

    # A day later it needs a slot like any other game.
    now = OFF + DAY
    for appid in range(1, other_games + 1):
        conn.execute(
            "INSERT INTO finish_list (appid, source, state, added_at, first_started_at) "
            "VALUES (?, 'agent', 'unlisted', 'x', ?)", (appid, jobs.to_utc_iso(now - MIN)),
        )
    conn.commit()
    started = tick(conn, settings, now, held).started
    if other_games:
        assert started is None
    else:
        assert started == APP
        assert row(conn)["first_started_at"] == jobs.to_utc_iso(now)  # type: ignore[index]


# ---------------------------------------------------------------------------
# Space
# ---------------------------------------------------------------------------


def test_ten_gib_must_stay_free(settings, conn, disk, caplog) -> None:
    report(conn, T0, {APP: NEW_GAME})
    held: dict[int, str] = {}
    disk["free"] = SIZE + 10 * GIB - 1
    with caplog.at_level(logging.INFO, logger="vault_api.finish_list"):
        for minute in range(3):
            assert tick(conn, settings, OFF + minute * MIN, held).started is None
    assert caplog.text.count("less than 10 GiB would stay free") == 1
    assert row(conn)["attempts"] == 0  # type: ignore[index]
    disk["free"] = SIZE + 10 * GIB
    assert tick(conn, settings, OFF + 5 * MIN, held).started == APP


def test_a_full_disk_holds_an_update_of_known_size_too(settings, conn, disk) -> None:
    cache(conn, settings, APP)
    report(conn, T0, {APP: UPDATE})
    disk["free"] = SIZE
    assert tick(conn, settings, OFF).started is None
    assert row(conn)["state"] == "open"  # type: ignore[index]


@pytest.mark.parametrize("unknown", ["size", "free space"])
@pytest.mark.parametrize("flags", [NEW_GAME, UPDATE])
def test_unknown_size_or_space(settings, conn, disk, caplog, unknown, flags) -> None:
    cache(conn, settings, APP)
    report(conn, T0, {APP: flags}, size=None if unknown == "size" else SIZE)
    if unknown == "free space":
        disk["free"] = None
    with caplog.at_level(logging.INFO, logger="vault_api.finish_list"):
        started = tick(conn, settings, OFF).started
    assert started == (APP if flags == UPDATE else None)
    assert ("download size or free space unknown" in caplog.text) is (flags == NEW_GAME)


def test_the_largest_stated_size_counts(settings, conn, disk) -> None:
    disk["free"] = SIZE + 10 * GIB
    report(conn, T0, {APP: NEW_GAME}, "pc-1", size=SIZE + 1)
    report(conn, T0, {APP: NEW_GAME}, "pc-2", size=SIZE)
    report(conn, T0, {APP: NEW_GAME}, "pc-3", size=None)
    assert tick(conn, settings, OFF).started is None


# ---------------------------------------------------------------------------
# Order, retries, isolation
# ---------------------------------------------------------------------------


def test_miss_retries_first_then_updates_then_new_games(settings, conn) -> None:
    cache(conn, settings, 100)
    report(conn, T0, {1: NEW_GAME, 100: UPDATE})
    tick(conn, settings, T0)
    fail_until_waiting(conn, settings, T0 + MIN, APP2)
    order = []
    # fail_until_waiting ticked without the PCs, so their rows are listed anew.
    for n in range(3):
        order.append(run_to_done(conn, settings, OFF + n * MIN))
    assert order == [APP2, 100, 1]


def test_a_held_back_game_does_not_block_a_smaller_one(settings, conn, disk) -> None:
    disk["free"] = 50 * GIB
    report(conn, T0, {1: NEW_GAME}, "pc-1", size=45 * GIB)
    report(conn, T0, {2: NEW_GAME}, "pc-2", size=GIB)
    assert tick(conn, settings, OFF).started == 2


def test_a_failing_check_blocks_only_its_own_row(settings, conn, monkeypatch, caplog) -> None:
    def broken(_root):
        raise OSError("simulated")

    (Path(settings.cache_root) / "depot").mkdir(parents=True)
    monkeypatch.setattr(sizes, "scan_depot_dir_bytes", broken)
    report(conn, T0, {100: UPDATE, 1: NEW_GAME})
    with caplog.at_level(logging.ERROR):
        assert tick(conn, settings, OFF).started == 1
    assert "could not queue app 100" in caplog.text
    assert row(conn, 100)["state"] == "open"  # type: ignore[index]


def test_five_attempts_then_one_per_pc_session(settings, conn) -> None:
    report(conn, T0, {APP: NEW_GAME})
    now = OFF
    for delay in (*DELAYS, None):
        assert tick(conn, settings, now).started == APP
        finish(conn, newest(conn))
        result = tick(conn, settings, now)
        if delay is None:
            assert result.closed == ((APP, "gave_up"),)
        else:
            assert tick(conn, settings, now + delay - SECOND).started is None
            now += delay
    assert job_count(conn) == 5
    assert tick(conn, settings, now + DAY).started is None

    # Used again, still unfinished: nothing while it is on, one try once off.
    back = now + DAY
    report(conn, back, {APP: NEW_GAME})
    assert tick(conn, settings, back).started is None
    assert tick(conn, settings, back + WINDOW + SECOND).started == APP
    finish(conn, newest(conn))
    assert tick(conn, settings, back + WINDOW + MIN).closed == ((APP, "gave_up"),)
    assert tick(conn, settings, back + 3 * DAY).started is None
    assert job_count(conn) == 6


def test_a_job_that_ends_between_settling_and_starting_is_not_started_again(
    settings, conn
) -> None:
    """job_id set, no next_try_at: not settled yet, so never due."""
    report(conn, T0, {APP: NEW_GAME})
    tick(conn, settings, OFF)
    finish(conn, newest(conn))
    clients, _excluded = fresh_client_snapshots(conn, OFF, 7)
    listings = finish_list._listings(clients, LONG_AGO, OFF)
    assert finish_list._start_one(conn, settings, OFF, listings, {}) is None


@pytest.mark.parametrize(("cancelled_at", "starts"), [(T0 - MIN, True), (T0 + MIN, False)])
def test_a_cancel_by_hand_between_two_ticks_counts(settings, conn, cancelled_at, starts) -> None:
    """Queued and cancelled without any tick seeing the job active. A cancel
    from before the game was listed does not count."""
    report(conn, T0, {APP: NEW_GAME})
    tick(conn, settings, T0)
    jobs.enqueue_prefill(conn, APP)
    jobs.cancel_job(conn, newest(conn))
    conn.execute("UPDATE jobs SET finished_at = ?", (jobs.to_utc_iso(cancelled_at),))
    conn.commit()
    result = tick(conn, settings, OFF)
    assert result.started == (APP if starts else None)
    if not starts:
        assert result.closed == ((APP, "cancelled"),)
        assert tick(conn, settings, OFF + DAY).started is None


@pytest.mark.parametrize("due_retry", [False, True])
def test_a_game_deleted_from_the_cache_is_not_started(settings, conn, due_retry) -> None:
    report(conn, T0, {APP: NEW_GAME})
    tick(conn, settings, T0)
    if due_retry:
        set_row(conn, attempts=1, job_id=1, next_try_at=jobs.to_utc_iso(T0))
    assert finish_list.cancel_deleted(conn, [APP]) == [APP]
    for hours in (1, 24, 100):
        assert tick(conn, settings, T0 + timedelta(hours=hours)).started is None
    assert job_count(conn) == 0


def test_switched_off_starts_nothing(settings, conn) -> None:
    report(conn, T0, {APP: NEW_GAME})
    tick(conn, settings, T0)
    off = replace(settings, finish_interrupted_downloads=False)
    assert tick(conn, off, OFF) == finish_list.TickResult()
    assert job_count(conn) == 0


def test_the_scheduler_starts_it_and_logs_waiting_once(settings, conn, disk, caplog) -> None:
    settings = replace(settings, manifest_oracle="off")
    report(conn, T0, {APP: NEW_GAME})
    clock = [T0]
    scheduler = PrefillScheduler(settings, clock=lambda: clock[0])
    try:
        scheduler._tick(conn)
        disk["free"] = 0
        with caplog.at_level(logging.INFO, logger="vault_api.finish_list"):
            for minute in range(1, 30):
                clock[0] = T0 + minute * MIN
                scheduler._tick(conn)
        assert caplog.text.count("waits:") == 1
        assert job_count(conn) == 0
        disk["free"] = 1000 * GIB
        clock[0] = T0 + 30 * MIN
        scheduler._tick(conn)
    finally:
        scheduler.stop()
    assert row(conn)["job_id"] == newest(conn)  # type: ignore[index]
