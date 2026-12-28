"""WP LP-4 (ADR-0034 §8): the ``launcher`` column in ``apps`` and ``jobs``.

The old database is built from ``schema_v36.sql``, the frozen DDL of schema 36,
with rows in every table. (The MIG-1 fixture from the released v0.1.0 does not
exist yet.) Schema 36 has no triggers and no foreign keys, so there are none to
lose; the tests compare every object the file does have.
"""

from __future__ import annotations

import multiprocessing
import queue
import sqlite3
import threading
from contextlib import closing
from pathlib import Path

import pytest

from vault_api import db, jobs, mapping
from vault_api.db import SCHEMA_VERSION, get_connection, init_db

V36_DDL = (Path(__file__).parent / "schema_v36.sql").read_text(encoding="utf-8")

#: ``PRAGMA table_info`` of the new column: type, NOT NULL, default.
LAUNCHER = ("TEXT", 1, "'steam'")

_APPS = [
    # appid, name, status, last_prefill_at, last_manifest_check, needs_force
    (440, "Team Fortress 2", "done", "2026-12-01T03:10:00Z", None, 0),
    (570, "Dota 2 \u2013 \u30c6\u30b9\u30c8", "running", None, "2026-12-02T03:00:00Z", 1),
    (4294967295, None, "idle", None, None, 1),
]

_JOBS = [
    {
        "id": 1, "appid": 440, "type": "prefill", "status": "done",
        "created_at": "2026-12-01T03:00:00Z", "started_at": "2026-12-01T03:00:01Z",
        "finished_at": "2026-12-01T03:10:00Z", "log_excerpt": "ok\n\u2713 'quoted'",
        "updated": 1, "up_to_date": 0, "summary_parse_ok": 1,
        "run_use_force": 0, "run_before_json": '{"441": [1, 2, 3]}',
        "run_claimed_by": "runner-a", "run_claimed_at": "2026-12-01T03:00:02Z",
        "run_heartbeat_at": "2026-12-01T03:09:59Z",
        "run_completed_at": "2026-12-01T03:10:00Z",
        "run_result_json": '{"success": true}',
    },
    {
        "id": 2, "appid": 440, "type": "gc", "status": "done",
        "created_at": "2026-12-01T04:00:00Z", "gc_execute": 0,
    },
    # Handed off, not claimed: the runner takes it during the upgrade.
    {
        "id": 3, "appid": 570, "type": "prefill", "status": "running",
        "created_at": "2026-12-02T03:00:00Z", "started_at": "2026-12-02T03:00:01Z",
        "run_use_force": 1, "run_before_json": "{}",
        "run_heartbeat_at": "2026-12-02T03:00:02Z",
    },
    {
        "id": 4, "appid": 730, "type": "prefill", "status": "paused",
        "created_at": "2026-12-02T03:00:00Z", "paused_at": "2026-12-02T03:05:00Z",
        "pause_reason": "client", "order_key": -5, "client_override": None,
    },
]


def _generic_row(table: str, columns: list[sqlite3.Row], number: int) -> list[object]:
    row: list[object] = []
    for index, column in enumerate(columns):
        if column["name"] == "key_type":
            row.append("ip")
        elif column["type"] == "INTEGER":
            row.append(number if index == 0 else number * 1000 + index)
        else:
            row.append(f"{table}-{column['name']}-{number}")
    return row


def _build_v36(path: Path) -> str:
    """A filled database of schema 36: at least one row in every table."""
    with closing(get_connection(str(path))) as conn:
        conn.executescript(V36_DDL)
        conn.execute("INSERT INTO schema_version (version) VALUES (36)")
        conn.executemany("INSERT INTO apps VALUES (?, ?, ?, ?, ?, ?)", _APPS)
        for job in _JOBS:
            marks = ", ".join("?" for _ in job)
            conn.execute(
                f"INSERT INTO jobs ({', '.join(job)}) VALUES ({marks})", tuple(job.values())
            )
        # A pruned job: its id must not come back (AUTOINCREMENT).
        conn.execute(
            "INSERT INTO jobs (id, appid, type, created_at) VALUES (9, 1, 'prefill', 'x')"
        )
        conn.execute("DELETE FROM jobs WHERE id = 9")
        for table in _tables(conn) - {"schema_version", "apps", "jobs", "sqlite_sequence"}:
            columns = conn.execute(f"PRAGMA table_info({table})").fetchall()
            single = "CHECK (id = 1)" in _object_sql(conn)[("table", table)]
            for number in (1,) if single else (1, 2):
                marks = ", ".join("?" for _ in columns)
                conn.execute(
                    f"INSERT INTO {table} VALUES ({marks})",
                    _generic_row(table, columns, number),
                )
        conn.commit()
    return str(path)


def _tables(conn: sqlite3.Connection) -> set[str]:
    return {r[0] for r in conn.execute("SELECT name FROM sqlite_master WHERE type = 'table'")}


def _object_sql(conn: sqlite3.Connection) -> dict[tuple[str, str], str | None]:
    return {
        (r["type"], r["name"]): r["sql"]
        for r in conn.execute("SELECT type, name, sql FROM sqlite_master")
    }


def _content(db_path: str) -> dict[str, list[dict[str, object]]]:
    """Every row of every table by column name, without the version stamp."""
    with closing(get_connection(db_path)) as conn:
        return {
            table: [dict(r) for r in conn.execute(f"SELECT rowid AS rowid_, * FROM {table}")]
            for table in sorted(_tables(conn) - {"schema_version"})
        }


def _without_launcher(content: dict) -> dict:
    return {
        table: [{k: v for k, v in row.items() if k != "launcher"} for row in rows]
        for table, rows in content.items()
    }


def _schema(db_path: str) -> dict:
    """What SQLite enforces: columns and indexes, independent of DDL comments."""
    with closing(get_connection(db_path)) as conn:
        return {
            "objects": set(_object_sql(conn)),
            "columns": {
                t: [tuple(r) for r in conn.execute(f"PRAGMA table_xinfo({t})")]
                for t in _tables(conn)
            },
            "indexes": {
                t: sorted(
                    (
                        tuple(r)[1:],
                        tuple(tuple(c) for c in conn.execute(f"PRAGMA index_xinfo({r['name']})")),
                    )
                    for r in conn.execute(f"PRAGMA index_list({t})").fetchall()
                )
                for t in _tables(conn)
            },
        }


def _launcher(db_path: str, table: str) -> tuple | None:
    with closing(get_connection(db_path)) as conn:
        for r in conn.execute(f"PRAGMA table_info({table})"):
            if r["name"] == "launcher":
                return r["type"], r["notnull"], r["dflt_value"]
    return None


def _version(db_path: str) -> list[int]:
    with closing(get_connection(db_path)) as conn:
        return [r[0] for r in conn.execute("SELECT version FROM schema_version")]


def _assert_upgraded(db_path: str, before: dict) -> None:
    after = _content(db_path)
    assert _without_launcher(after) == before
    for table in ("apps", "jobs"):
        assert _launcher(db_path, table) == LAUNCHER
        assert after[table] and all(row["launcher"] == "steam" for row in after[table])
    assert _version(db_path) == [SCHEMA_VERSION]
    with closing(get_connection(db_path)) as conn:
        assert [r[0] for r in conn.execute("PRAGMA integrity_check")] == ["ok"]
        assert conn.execute("PRAGMA foreign_key_check").fetchall() == []


@pytest.fixture
def old(tmp_path: Path) -> str:
    return _build_v36(tmp_path / "vault.db")


def test_the_fixture_is_a_filled_v36_database(old) -> None:
    content = _content(old)
    assert _version(old) == [36]
    assert all(content.values()), [t for t, rows in content.items() if not rows]
    assert _launcher(old, "apps") is None and _launcher(old, "jobs") is None


def test_a_new_database_has_the_column(tmp_path) -> None:
    db_path = str(tmp_path / "vault.db")
    init_db(db_path)
    assert _version(db_path) == [SCHEMA_VERSION]
    assert SCHEMA_VERSION >= 37
    assert _launcher(db_path, "apps") == _launcher(db_path, "jobs") == LAUNCHER


def test_the_upgrade_keeps_every_row_and_object(old) -> None:
    before = _content(old)
    with closing(get_connection(old)) as conn:
        objects = _object_sql(conn)

    init_db(old)

    _assert_upgraded(old, before)
    with closing(get_connection(old)) as conn:
        upgraded = _object_sql(conn)
    changed = {("table", "apps"), ("table", "jobs")}
    assert {k: v for k, v in upgraded.items() if k in objects and k not in changed} == {
        k: v for k, v in objects.items() if k not in changed
    }


def test_a_new_and_an_upgraded_database_have_the_same_schema(old, tmp_path) -> None:
    fresh = str(tmp_path / "fresh.db")
    init_db(fresh)
    init_db(old)
    assert _schema(old) == _schema(fresh)


def test_a_second_start_changes_nothing(old) -> None:
    init_db(old)
    with closing(get_connection(old)) as conn:
        first = list(conn.iterdump())
        schema_cookie = conn.execute("PRAGMA schema_version").fetchone()[0]

    init_db(old)

    with closing(get_connection(old)) as conn:
        assert list(conn.iterdump()) == first
        assert conn.execute("PRAGMA schema_version").fetchone()[0] == schema_cookie


def test_the_existing_inserts_get_the_default(old) -> None:
    init_db(old)
    with closing(get_connection(old)) as conn:
        job, _dedup = jobs.enqueue_prefill(conn, 1091500)
        jobs.enqueue_gc(conn, 1091500, execute=False)
        mapping.upsert_mapping(conn, 1091501, 1091502, "Another game")
        assert job["id"] == 10  # after the pruned job 9
        for table in ("apps", "jobs"):
            assert conn.execute(f"SELECT DISTINCT launcher FROM {table}").fetchall()[0][0] == "steam"
            assert conn.execute(
                f"SELECT COUNT(*) FROM {table} WHERE launcher IS NOT 'steam'"
            ).fetchone()[0] == 0


def test_an_upgrade_interrupted_at_any_statement_continues(tmp_path, monkeypatch) -> None:
    """Stop before the first, second, ... statement of ``init_db``, then start
    again. No stop may lose a row, and the restart must finish the upgrade."""

    class Interrupted(Exception):
        pass

    class Connection(sqlite3.Connection):
        left = 0

        def _step(self) -> None:
            if self.left == 0:
                raise Interrupted
            self.left -= 1

        def execute(self, *args):
            self._step()
            return super().execute(*args)

        def executescript(self, *args):
            self._step()
            return super().executescript(*args)

        def commit(self):
            self._step()
            return super().commit()

    halfway = set()
    for allowed in range(1000):
        db_path = _build_v36(tmp_path / f"stop{allowed}.db")
        before = _content(db_path)

        def interrupting(path: str, allowed: int = allowed) -> sqlite3.Connection:
            get_connection(path).close()  # the pragmas that stay in the file
            conn = sqlite3.connect(path, factory=Connection)
            conn.row_factory = sqlite3.Row
            conn.left = allowed
            return conn

        with monkeypatch.context() as patch:
            patch.setattr(db, "get_connection", interrupting)
            try:
                init_db(db_path)
                finished = True
            except Interrupted:
                finished = False
        if finished:
            break

        assert _without_launcher(_content(db_path)) == before, allowed
        assert _version(db_path) == [36], allowed
        halfway.add(tuple(_launcher(db_path, t) is not None for t in ("jobs", "apps")))
        init_db(db_path)
        _assert_upgraded(db_path, before)

    assert finished
    # Not started, one column only, both columns but the old version number.
    assert halfway == {(False, False), (True, False), (True, True)}


def test_a_database_below_v5_gets_both_app_columns(tmp_path) -> None:
    db_path = str(tmp_path / "vault.db")
    with closing(get_connection(db_path)) as conn:
        conn.executescript(
            """
            CREATE TABLE schema_version (version INTEGER NOT NULL);
            INSERT INTO schema_version VALUES (1);
            CREATE TABLE apps (
                appid INTEGER PRIMARY KEY, name TEXT,
                status TEXT NOT NULL DEFAULT 'idle',
                last_prefill_at TEXT, last_manifest_check TEXT
            );
            INSERT INTO apps (appid, name) VALUES (440, 'Team Fortress 2');
            CREATE TABLE jobs (
                id INTEGER PRIMARY KEY AUTOINCREMENT, appid INTEGER NOT NULL,
                type TEXT NOT NULL, status TEXT NOT NULL DEFAULT 'idle',
                created_at TEXT NOT NULL, started_at TEXT, finished_at TEXT,
                log_excerpt TEXT
            );
            INSERT INTO jobs (appid, type, created_at) VALUES (440, 'prefill', 'x');
            CREATE TABLE agent_reports (
                client_id TEXT NOT NULL, reported_at TEXT NOT NULL, appids TEXT NOT NULL
            );
            """
        )
    init_db(db_path)
    init_db(db_path)
    content = _content(db_path)
    (app,), (job,) = content["apps"], content["jobs"]
    assert (app["name"], app["needs_force"], app["launcher"]) == ("Team Fortress 2", 1, "steam")
    assert (job["appid"], job["launcher"]) == (440, "steam")
    assert _launcher(db_path, "apps") == _launcher(db_path, "jobs") == LAUNCHER


def test_an_older_version_refuses_the_upgraded_file(old, monkeypatch) -> None:
    """The guard compares numbers, so the older version is simulated by its
    schema number."""
    init_db(old)
    after = _content(old)
    monkeypatch.setattr(db, "SCHEMA_VERSION", 36)
    with pytest.raises(RuntimeError, match="only understands up to 36"):
        init_db(old)
    assert _content(old) == after
    assert _version(old) == [SCHEMA_VERSION]  # imported: not the patched number


# --------------------------------------------------------------------------
# The runner has the same file open (it never creates or upgrades the schema)
# --------------------------------------------------------------------------


def _runner(db_path: str, started, stop, result) -> None:
    """The runner's own database calls in a loop, in its own process."""
    try:
        with closing(get_connection(db_path)) as conn:
            claims, beats = 0, 0
            while not stop.is_set():
                claims += jobs.claim_run(conn, "runner-b") is not None
                assert jobs.record_run_heartbeat(conn, 3, "runner-b")
                assert jobs.read_stop_request(conn, 3) is None
                beats += 1
                started.set()
            # On the connection opened before the upgrade.
            launcher = conn.execute("SELECT launcher FROM jobs WHERE id = 3").fetchone()[0]
        result.put((claims, beats > 0, launcher))
    except BaseException as exc:  # reported to the test, which fails on it
        result.put(repr(exc))
        started.set()


def test_the_upgrade_while_the_runner_works(old) -> None:
    before = _content(old)
    ctx = multiprocessing.get_context("spawn")
    started, stop, result = ctx.Event(), ctx.Event(), ctx.Queue()
    runner = ctx.Process(target=_runner, args=(old, started, stop, result))
    runner.start()
    try:
        assert started.wait(60)
        init_db(old)
    finally:
        stop.set()
        try:
            outcome = result.get(timeout=60)
        except queue.Empty:
            outcome = "no answer from the runner process"
        runner.join(60)
        if runner.is_alive():
            runner.kill()
    assert outcome == (1, True, "steam")

    # The runner's three columns of job 3 are its own writes; the rest is as before.
    after = _content(old)
    own = ("run_claimed_by", "run_claimed_at", "run_heartbeat_at")
    (job,) = [row for row in after["jobs"] if row["id"] == 3]
    assert job["run_claimed_by"] == "runner-b"
    for content in (before, after):
        for row in content["jobs"]:
            if row["id"] == 3:
                for column in own:
                    del row[column]
    assert _without_launcher(after) == before
    assert _version(old) == [SCHEMA_VERSION]


def test_the_upgrade_waits_for_a_write_in_progress(old) -> None:
    """The other process is inside a write transaction when vault-api starts."""
    before = _content(old)
    holding = threading.Event()

    def writer() -> None:
        with closing(get_connection(old)) as conn, jobs.immediate_transaction(conn):
            conn.execute("UPDATE apps SET name = 'renamed' WHERE appid = 440")
            holding.set()
            threading.Event().wait(0.5)

    thread = threading.Thread(target=writer)
    thread.start()
    try:
        assert holding.wait(10)
        init_db(old)
    finally:
        thread.join(10)
    before["apps"][0]["name"] = "renamed"
    _assert_upgraded(old, before)
