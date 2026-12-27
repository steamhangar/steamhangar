"""WP BACKUP-RESTORE-1: the restore commands in deploy/README.md, without Docker.

The script the README hands to the alpine container runs here under ``sh``
with /data and /backup pointed at temporary directories and ``chown`` stubbed.
The full commands run for real in deploy/tests/verify-stack.sh step 6m, which
finds the blocks by the markers checked here.
"""

from __future__ import annotations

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
    (stubs / "chown").write_text(f"#!/bin/sh\necho \"$*\" >> '{tmp_path / 'chown.log'}'\n")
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
    assert f"101:101 {volume} " in (tmp_path / "chown.log").read_text()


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
