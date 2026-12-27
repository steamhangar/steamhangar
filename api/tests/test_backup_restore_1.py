"""WP BACKUP-RESTORE-1: the restore commands in deploy/README.md, without Docker.

The script the README hands to the alpine container runs here under ``sh``
with /data and /backup pointed at temporary directories and ``chown`` stubbed.
The full commands run for real in deploy/tests/verify-stack.sh step 6m, which
finds the blocks by the markers checked here.
"""

from __future__ import annotations

import hashlib
import os
import re
import shutil
import subprocess
import tarfile
from pathlib import Path

import pytest

REPO_ROOT = Path(__file__).resolve().parents[2]
README = (REPO_ROOT / "deploy" / "README.md").read_text(encoding="utf-8")

pytestmark = pytest.mark.skipif(
    any(shutil.which(tool) is None for tool in ("sh", "tar", "gzip")),
    reason="needs a POSIX sh, tar and gzip",
)


def _block(name: str) -> str:
    marker = f"<!-- verify-stack.sh step 6m runs this block as it stands: {name} -->\n```bash\n"
    assert README.count(marker) == 1, f"the {name} block lost its marker"
    return README.split(marker)[1].split("\n```\n")[0]


def _make_archive(path: Path, files: dict[str, str]) -> None:
    source = path.parent / f"{path.name}.src"
    for name in ("data", "cfg"):
        (source / name).mkdir(parents=True)
    for name, text in files.items():
        (source / "data" / name).write_text(text)
    with tarfile.open(path, "w:gz") as archive:
        archive.add(source / "data", "data")
        archive.add(source / "cfg", "cfg")


def _restore(tmp_path: Path, archive: str) -> subprocess.CompletedProcess[str]:
    match = re.search(r"sh -ec '\n(.*?)\n\s*' sh \"\$file\"", _block("restore"), re.S)
    assert match, "the restore block no longer hands a script to the container"
    script = match[1].replace("/backup", str(tmp_path / "backup"))
    script = re.sub(r"(?<=[ \"])/data", str(tmp_path / "volume"), script)
    stubs = tmp_path / "bin"
    stubs.mkdir(exist_ok=True)
    log, unpacked = tmp_path / "chown.log", tmp_path / "volume" / ".restore"
    (stubs / "chown").write_text(
        f"#!/bin/sh\necho \"$*\" >> '{log}'\necho \"unpacked: $(ls '{unpacked}')\" >> '{log}'\n"
    )
    (stubs / "chown").chmod(0o755)
    return subprocess.run(
        ["sh", "-ec", script, "sh", archive],
        capture_output=True, text=True, timeout=30,
        env={**os.environ, "PATH": f"{stubs}:{os.environ['PATH']}"},
    )


@pytest.fixture
def volume(tmp_path: Path) -> Path:
    (tmp_path / "backup").mkdir()
    volume = tmp_path / "volume"
    volume.mkdir()
    for name in ("vault.db", "vault.db-wal", "vault.db-shm"):
        (volume / name).write_text(f"new {name}")
    (volume / "covers").mkdir()
    return volume


def _contents(volume: Path) -> dict[str, str]:
    return {p.name: p.read_text() if p.is_file() else "dir" for p in volume.iterdir()}


def test_restore_replaces_the_database_and_its_wal(tmp_path: Path, volume: Path) -> None:
    _make_archive(tmp_path / "backup" / "good.tar.gz", {"vault.db": "old"})
    result = _restore(tmp_path, "good.tar.gz")
    assert result.returncode == 0, result.stderr
    assert "database restored" in result.stdout
    # A write-ahead log of the newer database must never meet the old one.
    assert _contents(volume) == {"vault.db": "old", "covers": "dir"}
    log = (tmp_path / "chown.log").read_text().splitlines()
    assert log[0].startswith(f"101:101 {volume} ")
    # Not cfg/: the Steam login must never land on the database volume.
    assert log[1:] == ["unpacked: data"]


@pytest.mark.parametrize("kind", ["truncated", "no-database", "missing", "not-gzip"])
def test_unusable_archive_deletes_nothing(tmp_path: Path, volume: Path, kind: str) -> None:
    archive = tmp_path / "backup" / "bad.tar.gz"
    if kind == "no-database":
        _make_archive(archive, {})
    elif kind == "truncated":
        _make_archive(archive, {"vault.db": "old"})
        archive.write_bytes(archive.read_bytes()[:-20])
    elif kind == "not-gzip":
        archive.write_text("not an archive")
    before = _contents(volume)
    result = _restore(tmp_path, "bad.tar.gz")
    assert result.returncode != 0
    assert "database restored" not in result.stdout
    assert _contents(volume) == before


@pytest.mark.parametrize("name", ["backup", "restore"])
def test_services_stop_and_the_volume_is_checked_first(name: str) -> None:
    block = _block(name)
    stop = block.index("docker compose stop vault-api vault-runner")
    check = block.index("docker volume inspect steamhangar_vault-db")
    assert stop < check < block.index("docker run")
    assert re.search(r"docker volume inspect .* > /dev/null &&\n", block)


def test_verify_stack_reads_the_same_markers() -> None:
    script = (REPO_ROOT / "deploy" / "tests" / "verify-stack.sh").read_text(encoding="utf-8")
    assert "<!-- verify-stack.sh step 6m runs this block as it stands: $1 -->" in script


# --- the whole blocks, with a fake docker -----------------------------------
FAKE_DOCKER = """#!/bin/sh
printf '%s\\n' "$*" >> "$FAKE_LOG"
case "$1 $2" in
    "compose stop") [ "$FAKE_CASE" != stop-fails ] ;;
    "volume inspect") [ "$FAKE_CASE" != no-volume ] ;;
    "ps -q")
        [ "$FAKE_CASE" = in-use ] && echo 0123456789ab
        [ "$FAKE_CASE" != ps-fails ] ;;
    "run --rm")
        [ -f "$FAKE_ARCHIVE" ] && cat "$FAKE_ARCHIVE"
        [ "$FAKE_CASE" != run-fails ] ;;
    *) exit 99 ;;
esac
"""


def _run_block(tmp_path: Path, name: str, case: str) -> tuple[subprocess.CompletedProcess[str], str]:
    stubs = tmp_path / "bin"
    stubs.mkdir()
    (stubs / "docker").write_text(FAKE_DOCKER)
    (stubs / "docker").chmod(0o755)
    archive = tmp_path / "source.tar.gz"
    if name == "backup":
        _make_archive(archive, {} if case == "no-database" else {"vault.db": "old"})
    workdir = tmp_path / "deploy"
    workdir.mkdir()
    log = tmp_path / "docker.log"
    result = subprocess.run(
        ["sh", "-c", _block(name)], cwd=workdir, capture_output=True, text=True, timeout=30,
        env={
            **os.environ, "PATH": f"{stubs}:{os.environ['PATH']}",
            "FAKE_CASE": case, "FAKE_LOG": str(log), "FAKE_ARCHIVE": str(archive),
        },
    )
    return result, log.read_text()


@pytest.mark.parametrize("name", ["backup", "restore"])
def test_block_succeeds_when_everything_works(tmp_path: Path, name: str) -> None:
    result, log = _run_block(tmp_path, name, "good")
    assert result.returncode == 0, result.stderr
    assert "STOPPED" not in result.stderr
    assert "\nrun --rm " in log
    if name == "backup":
        assert result.stdout.splitlines()[-1] == "data/vault.db"
        (backup,) = (tmp_path / "deploy").iterdir()
        assert backup.stat().st_mode & 0o777 == 0o600


@pytest.mark.parametrize("name", ["backup", "restore"])
@pytest.mark.parametrize("case", ["stop-fails", "no-volume", "ps-fails", "in-use"])
def test_block_stops_before_docker_run(tmp_path: Path, name: str, case: str) -> None:
    result, log = _run_block(tmp_path, name, case)
    assert "\nrun " not in f"\n{log}"
    assert result.returncode != 0
    assert "STOPPED" in result.stderr


@pytest.mark.parametrize(
    ("name", "case"),
    [("backup", "run-fails"), ("backup", "no-database"), ("restore", "run-fails")],
)
def test_a_failure_in_the_container_is_not_hidden(tmp_path: Path, name: str, case: str) -> None:
    """run-fails still delivers a complete, readable archive."""
    result, log = _run_block(tmp_path, name, case)
    assert "\nrun " in log
    assert result.returncode != 0
    assert "STOPPED" in result.stderr


# --- step 6m runs only the pinned text --------------------------------------
VERIFY = (REPO_ROOT / "deploy" / "tests" / "verify-stack.sh").read_text(encoding="utf-8")


@pytest.mark.parametrize("name", ["backup", "restore"])
def test_pinned_checksums_match_the_readme(name: str) -> None:
    pinned = re.search(rf"^BR_SHA_{name.upper()}=([0-9a-f]{{64}})$", VERIFY, re.M)
    assert pinned
    actual = hashlib.sha256(f"{_block(name)}\n".encode()).hexdigest()
    assert pinned[1] == actual, (
        f"the {name} block in deploy/README.md changed. verify-stack.sh runs it on hosts "
        "with a real steamhangar project: read the block, check that every docker command "
        "still ends up on the verify project, then store the new value"
    )


def _br_block(tmp_path: Path, name: str, readme: str) -> tuple[str, Path]:
    pins = "\n".join(re.findall(r"^BR_SHA_\w+=.*$", VERIFY, re.M))
    function = re.search(r"^br_block\(\) \{\n.*?^\}$", VERIFY, re.M | re.S)
    assert function
    (tmp_path / "deploy").mkdir()
    (tmp_path / "deploy" / "README.md").write_text(readme, encoding="utf-8")
    (tmp_path / "work" / "br").mkdir(parents=True)
    runnable = tmp_path / "work" / "br" / f"{name}.sh"
    runnable.write_text("left over from an earlier call\n")
    script = (
        f"repo_root='{tmp_path}' work='{tmp_path / 'work'}' env_file=/e compose_file=/c\n"
        f"PROJECT=steamhangar-verify\nbad() {{ echo \"BAD $*\"; }}\n{pins}\n{function[0]}\n"
        f"if br_block {name} steamhangar-verify b.tar.gz; then echo RUN; else echo REFUSED; fi\n"
    )
    result = subprocess.run(["sh", "-c", script], capture_output=True, text=True, timeout=30)
    assert result.stderr == ""
    return result.stdout, runnable


@pytest.mark.parametrize("name", ["backup", "restore"])
def test_step_6m_rewrites_the_pinned_block_to_its_own_project(tmp_path: Path, name: str) -> None:
    out, runnable = _br_block(tmp_path, name, README)
    assert out == "RUN\n"
    text = runnable.read_text()
    assert "steamhangar_" not in text
    assert text.count("docker compose ") == text.count("-p 'steamhangar-verify' ") == 1
    assert "-v steamhangar-verify_vault-db:/data" in text


@pytest.mark.parametrize("name", ["backup", "restore"])
@pytest.mark.parametrize(
    ("old", "new"),
    [
        ("docker compose stop", "docker compose version; docker compose -p steamhangar stop"),
        ("docker compose stop", "docker stop steamhangar-vault-api-1; docker compose stop"),
        ("in_use", "used"),
    ],
)
def test_step_6m_refuses_a_changed_block(tmp_path: Path, name: str, old: str, new: str) -> None:
    out, runnable = _br_block(tmp_path, name, README.replace(old, new))
    assert "BAD " in out and "Look at the block before" in out
    assert out.endswith("REFUSED\n")
    assert not runnable.exists()


def test_step_6m_ignores_the_callers_compose_variables() -> None:
    run = re.search(r"^br_run\(\) \{\n.*?^\}$", VERIFY, re.M | re.S)
    assert run
    assert run[0].index("unset COMPOSE_FILE COMPOSE_PROJECT_NAME COMPOSE_PROFILES") < run[0].index("sh ")
