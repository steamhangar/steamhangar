"""WP RN2-9 (ADR-0033): the compose project default and its pin, without Docker.

The Docker-rendered counterpart, with and without the pin, is step 3j of
deploy/tests/verify-stack.sh.
"""

from __future__ import annotations

import re
from pathlib import Path

import pytest

DEPLOY = Path(__file__).resolve().parents[2] / "deploy"
COMPOSE = (DEPLOY / "compose.yaml").read_text(encoding="utf-8")
ENV_EXAMPLE = (DEPLOY / ".env.example").read_text(encoding="utf-8")
README = (DEPLOY / "README.md").read_text(encoding="utf-8")

PIN = "COMPOSE_PROJECT_NAME=steamhangar"
CHECK = "docker compose config | grep '^name:'"


def _render(env: dict[str, str]) -> tuple[str, str]:
    """(project, vault-runner container name) as Compose resolves them:
    COMPOSE_PROJECT_NAME wins over the top-level ``name:``."""
    (default,) = re.findall(r"^name: (\S+)$", COMPOSE, re.M)
    project = env.get("COMPOSE_PROJECT_NAME") or default
    (container,) = re.findall(r"^    container_name: (\S+)$", COMPOSE, re.M)
    return project, re.sub(r"\$\{COMPOSE_PROJECT_NAME:-[^}]+\}", project, container)


def test_default_and_pinned_project() -> None:
    assert _render({}) == ("gamehangar", "gamehangar-vault-runner")
    key, old = PIN.split("=")
    assert _render({key: old}) == (old, f"{old}-vault-runner")


def test_the_container_name_fallback_is_the_project_default() -> None:
    (fallback,) = re.findall(r"\$\{COMPOSE_PROJECT_NAME:-([^}]+)\}", COMPOSE)
    assert fallback == _render({})[0]


def test_no_volume_or_network_has_a_fixed_name() -> None:
    """A fixed ``name:`` would ignore the pin."""
    assert not re.findall(r"^    name:", COMPOSE, re.M)


def test_env_example_offers_the_pin_but_does_not_set_it() -> None:
    """Set, it would give every new installation the old name."""
    assert f"\n#{PIN}\n" in ENV_EXAMPLE
    assert not re.search(r"^COMPOSE_PROJECT_NAME=", ENV_EXAMPLE, re.M)


@pytest.mark.parametrize("text", [ENV_EXAMPLE, README], ids=["env", "readme"])
def test_the_guides_name_the_check_and_the_way_back(text: str) -> None:
    flat = " ".join(re.sub(r"^#", "", text, flags=re.M).split())
    assert CHECK in flat
    assert re.search(r"not sign in to Steam and do not prefill there", flat, re.I)
    assert re.search(r"docker compose down` \(\**never with", flat)


def test_every_upgrade_block_ends_with_the_check_and_up_comes_after_it() -> None:
    """Pasted in one go, a block must not run ``up`` right after the check."""
    section = README.split("\n## Upgrading\n")[1].split("\n## ")[0]
    blocks = re.findall(r"^```bash\n(.*?)^```", section, re.M | re.S)
    checks = [i for i, block in enumerate(blocks) if "git pull" in block]
    assert len(checks) == 2
    for i in checks:
        assert CHECK in blocks[i].splitlines()[-1]
        assert "docker compose up" not in blocks[i]
        assert "docker compose up" in blocks[i + 1]
