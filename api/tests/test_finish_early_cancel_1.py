"""FINISH-EARLY-CANCEL-1 (ADR-0032): a cancel or a deletion that comes before the
PC first reported the game as unfinished holds. Explicit times, no sleeps.
"""

from __future__ import annotations

import logging
from datetime import datetime, timedelta

import pytest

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
from tests.test_finish_api_1c import NEW_GAME, UPDATE, WINDOW, set_row
from tests.test_finish_api_1d import (  # noqa: F401 - disk is a fixture
    DAY,
    SECOND,
    cache,
    disk,
    report,
    tick,
)
from vault_api import finish_list, jobs

HOLDS = timedelta(minutes=30)


@pytest.fixture
def at(monkeypatch):
    """Set the time cancels and deletions are recorded with."""

    def set_time(moment: datetime) -> None:
        monkeypatch.setattr(jobs, "utcnow_iso", lambda: jobs.to_utc_iso(moment))

    set_time(T0)
    return set_time


def off_after(conn, settings, reported: datetime, flags: int = NEW_GAME) -> int | None:
    """The PC reports the game once, then stays off; what gets started."""
    report(conn, reported, {APP: flags})
    tick(conn, settings, reported)
    return tick(conn, settings, reported + WINDOW + SECOND).started


@pytest.mark.parametrize("by", ["miss trigger", "hand"])
@pytest.mark.parametrize("flags", [NEW_GAME, UPDATE])
def test_a_cancel_before_the_first_report_holds(
    settings, conn, at, caplog, by, flags
) -> None:
    cache(conn, settings, APP)
    if by == "hand":
        jobs.enqueue_prefill(conn, APP)
    else:
        trigger(conn, settings)
    jobs.cancel_job(conn, newest(conn))
    tick(conn, settings, T0 + MIN)
    with caplog.at_level(logging.INFO, logger="vault_api.finish_list"):
        assert off_after(conn, settings, T0 + 10 * MIN, flags) is None
    assert row(conn)["state"] == "cancelled"  # type: ignore[index]
    # Later sessions of the PC change nothing while it lists the game.
    assert off_after(conn, settings, T0 + DAY, flags) is None
    assert tick(conn, settings, T0 + 3 * DAY).started is None
    assert job_count(conn) == 1


def test_the_log_says_why_a_new_row_is_closed(settings, conn, at, caplog) -> None:
    jobs.enqueue_prefill(conn, APP)
    jobs.cancel_job(conn, newest(conn))
    with caplog.at_level(logging.INFO, logger="vault_api.finish_list"):
        off_after(conn, settings, T0 + 10 * MIN)
    assert caplog.text.count("was cancelled shortly before") == 1


@pytest.mark.parametrize("before", ["nothing", "waiting retry", "done", "started for a PC"])
def test_a_deletion_before_the_first_report_holds(settings, conn, at, before) -> None:
    if before == "waiting retry":
        fail_until_waiting(conn, settings)
    elif before == "done":
        finish(conn, trigger(conn, settings), jobs.STATUS_DONE)
    elif before == "started for a PC":
        report(conn, T0 - DAY, {APP: NEW_GAME})
        tick(conn, settings, T0 - DAY)
        set_row(
            conn, state="unlisted", first_started_at=jobs.to_utc_iso(T0 - 60 * MIN)
        )
        report(conn, T0 - MIN, {})
    finish_list.cancel_deleted(conn, [APP])
    jobs_before = job_count(conn)
    for minute in (1, 2, 3):
        tick(conn, settings, T0 + minute * MIN)
    assert off_after(conn, settings, T0 + 10 * MIN) is None
    assert off_after(conn, settings, T0 + 2 * DAY) is None
    assert row(conn)["state"] == "cancelled"  # type: ignore[index]
    assert job_count(conn) == jobs_before


@pytest.mark.parametrize("what", ["cancel", "deletion"])
@pytest.mark.parametrize(("after", "starts"), [(HOLDS - SECOND, False), (HOLDS, True)])
def test_a_download_long_after_it_is_finished_again(
    settings, conn, at, what, after, starts
) -> None:
    if what == "cancel":
        jobs.enqueue_prefill(conn, APP)
        jobs.cancel_job(conn, newest(conn))
    else:
        finish_list.cancel_deleted(conn, [APP])
    tick(conn, settings, T0 + after)  # the ticks go on until the PC reports
    assert off_after(conn, settings, T0 + after) == (APP if starts else None)


def test_the_mark_of_a_deletion_goes_after_the_period(settings, conn, at) -> None:
    assert finish_list.cancel_deleted(conn, [APP, APP2]) == []
    tick(conn, settings, T0 + HOLDS - SECOND)
    assert row(conn) is not None and row(conn, APP2) is not None
    tick(conn, settings, T0 + HOLDS)
    assert row(conn) is None and row(conn, APP2) is None


def test_a_deletion_during_a_long_tick_is_kept(settings, conn, at) -> None:
    """Its time is then later than the time the tick works with."""
    at(T0 + 5 * MIN)
    finish_list.cancel_deleted(conn, [APP])
    tick(conn, settings, T0)
    assert row(conn)["state"] == "cancelled"  # type: ignore[index]


def test_only_the_newest_prefill_counts(settings, conn, at) -> None:
    """Cancelled, then started again by hand and failed: not stopped."""
    jobs.enqueue_prefill(conn, APP)
    jobs.cancel_job(conn, newest(conn))
    jobs.enqueue_prefill(conn, APP)
    finish(conn, newest(conn))
    assert off_after(conn, settings, T0 + 10 * MIN) == APP


@pytest.mark.parametrize("what", ["cancel", "deletion"])
def test_a_new_miss_works_as_before(settings, conn, at, what) -> None:
    if what == "cancel":
        jobs.enqueue_prefill(conn, APP)
        jobs.cancel_job(conn, newest(conn))
        report(conn, T0 + MIN, {APP: NEW_GAME})
    else:
        finish_list.cancel_deleted(conn, [APP])
    tick(conn, settings, T0 + MIN)
    finish(conn, trigger(conn, settings, T0 + 5 * MIN))
    assert tick(conn, settings, T0 + 5 * MIN).waiting == (APP,)
    assert tick(conn, settings, T0 + 5 * MIN + DELAYS[0]).started == APP


def test_a_waiting_retry_is_stopped_by_starting_and_cancelling_a_prefill(
    settings, conn, at
) -> None:
    """What the README tells the operator to do between two attempts."""
    fail_until_waiting(conn, settings)
    jobs.enqueue_prefill(conn, APP)
    jobs.cancel_job(conn, newest(conn))
    assert tick(conn, settings, T0 + MIN).closed == ((APP, "cancelled"),)
    assert off_after(conn, settings, T0 + 10 * MIN) is None
