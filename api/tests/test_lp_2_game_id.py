"""WP LP-2 (ADR-0034 §1, §2): the game id parser and formatter, and
``game_id`` / ``parent_game_id`` next to every ``appid`` / ``parent_appid`` in
the answers.

The walk covers every response model of every route, nested ones included, and
reads the types from pydantic's ``model_fields`` (forward references resolved).
"""

from __future__ import annotations

import typing
from collections.abc import Iterator
from pathlib import Path

import pytest
from fastapi.routing import APIRoute
from pydantic import BaseModel
from pydantic_core import PydanticCustomError

from tests.conftest import TEST_API_KEY
from tests.test_tool_apps_2b_group_delete import (  # noqa: F401 - ``hd2`` is a fixture
    AUTH,
    GAME_CHILD,
    HD2,
    OUTSIDE,
    PKG_A,
    _grouped,
    hd2,
)
from vault_api.config import Settings
from vault_api.main import create_app
from vault_api.validation import (
    RESERVED_LAUNCHERS,
    STEAM_LAUNCHER,
    format_game_id,
    parse_game_id,
)

# --------------------------------------------------------------------------
# Grammar
# --------------------------------------------------------------------------


@pytest.mark.parametrize("appid", [1, 570, 1_000_000_000, 4_294_967_295])
def test_a_steam_id_round_trips(appid: int) -> None:
    assert format_game_id(appid) == f"steam:{appid}"
    assert parse_game_id(format_game_id(appid)) == appid


@pytest.mark.parametrize(
    "value",
    [
        "",
        "570",
        ":570",
        "steam",
        "steam:",
        "steam:0",
        "steam:0570",
        "steam:+570",
        "steam:-570",
        "steam:5_70",
        "steam:570.0",
        "steam:abc",
        "steam:4294967296",
        "steam:10000000000",
        "Steam:570",
        " steam:570",
        "steam:570 ",
        "steam: 570",
        "steam:570\n",
        "steam:570:1",
        "steam:570/1",
        "steam:\u0665\u0667\u0660",  # Arabic-Indic digits
        "\uff53team:570",  # full-width s
        "1gog:570",
        "-gog:570",
        "go_g:570",
        "a" * 17 + ":570",
        "gog:",
        "gog:a b",
        "gog:a%2Fb",
        "gog:\u00e4",
        "gog:" + "a" * 129,
    ],
)
def test_a_malformed_id_is_invalid(value: str) -> None:
    with pytest.raises(PydanticCustomError) as caught:
        parse_game_id(value)
    assert caught.value.type == "game_id_invalid"


@pytest.mark.parametrize(
    "value",
    [
        "gog:570",
        "g:a",
        "epic-games2:Az09._-",
        "gog:..",
        "a" * 16 + ":" + "b" * 128,
        "depot:570",
        "tmp:570",
    ],
)
def test_a_well_formed_id_of_another_launcher_has_its_own_type(value: str) -> None:
    with pytest.raises(PydanticCustomError) as caught:
        parse_game_id(value)
    assert caught.value.type == "game_id_launcher"


def test_the_error_is_a_value_error_a_validator_can_let_through() -> None:
    assert issubclass(PydanticCustomError, ValueError)


def test_reserved_names_are_not_a_launcher() -> None:
    assert RESERVED_LAUNCHERS == {"depot", "tmp"}
    assert STEAM_LAUNCHER not in RESERVED_LAUNCHERS


@pytest.mark.parametrize("stored", [0, -1, 4_294_967_296, 2**63 - 1])
def test_the_formatter_never_raises_on_a_stored_number(stored: int) -> None:
    assert format_game_id(stored) == f"steam:{stored}"


# --------------------------------------------------------------------------
# Walk over all response models
# --------------------------------------------------------------------------

#: ADR-0034 §2, the "yes" rows.
WITH_GAME_ID = {
    "GameSummary",
    "GameDetail",
    "PrefillJobRef",
    "JobSummary",
    "JobDetail",
    "TopConsumerOut",
    "CacheDeletionOut",
    "DeleteMemberOut",
    "KeptChildOut",
    "DeletePlanOut",
    "PlanMemberOut",
    "BlockingJobOut",
    "GcJobRef",
    "RepairOut",
    "JobThroughputOut",
    "LoadingJobOut",
    "LoadingAppOut",
    "RecentAppOut",
}
WITH_PARENT_GAME_ID = {"GameSummary", "GameDetail"}
#: The "no" rows: Steam functions keep the number only.
STEAM_ONLY = {
    "MappingUpsertResponse",
    "MappingEntry",
    "OracleViewOut",
    "OracleRefreshOut",
    "DepotPreviewOut",
    "OwnedGameOut",
    "StoreDetailsOut",
}


def _models_in(annotation: object) -> Iterator[type[BaseModel]]:
    if isinstance(annotation, type) and issubclass(annotation, BaseModel):
        yield annotation
    for arg in typing.get_args(annotation):
        yield from _models_in(arg)


def _all_response_models(tmp_path: Path) -> dict[str, type[BaseModel]]:
    """Only ``BaseModel`` responses are walked: a route that returns a bare
    dict or a ``Response`` declares no fields to check."""
    app = create_app(
        Settings(
            vault_api_key=TEST_API_KEY,
            db_path=str(tmp_path / "vault.db"),
            cache_root=str(tmp_path / "cache"),
            log_level="INFO",
        )
    )
    todo = [
        model
        for route in app.routes
        if isinstance(route, APIRoute)
        for model in _models_in(route.response_model)
    ]
    found: dict[str, type[BaseModel]] = {}
    while todo:
        model = todo.pop()
        if model.__name__ in found:
            assert found[model.__name__] is model, f"two models named {model.__name__}"
            continue
        found[model.__name__] = model
        for info in model.model_fields.values():
            todo.extend(_models_in(info.annotation))
    return found


@pytest.fixture
def models(tmp_path: Path) -> dict[str, type[BaseModel]]:
    return _all_response_models(tmp_path)


def test_every_model_with_an_appid_has_a_game_id(models) -> None:
    with_appid = {name for name, m in models.items() if "appid" in m.model_fields}
    with_game_id = {name for name, m in models.items() if "game_id" in m.model_computed_fields}
    assert with_appid - STEAM_ONLY == with_game_id
    assert STEAM_ONLY <= with_appid, "a stale exception"
    assert with_game_id == WITH_GAME_ID


def test_every_model_with_a_parent_appid_has_a_parent_game_id(models) -> None:
    with_parent = {name for name, m in models.items() if "parent_appid" in m.model_fields}
    with_parent_game_id = {
        name for name, m in models.items() if "parent_game_id" in m.model_computed_fields
    }
    assert with_parent == with_parent_game_id == WITH_PARENT_GAME_ID


def test_no_other_model_has_a_single_app_id_under_another_name(models) -> None:
    """Lists end in ``appids`` and stay numbers (ADR-0034 §2)."""
    others = {
        (name, field)
        for name, model in models.items()
        for field in model.model_fields
        if field.endswith(("appid", "app_id")) and field not in ("appid", "parent_appid")
    }
    assert others == {("PreviewDlcDepotOut", "dlcappid")}


def test_the_new_field_means_the_same_and_appid_stays_a_required_number(models) -> None:
    for name in WITH_GAME_ID:
        model = models[name]
        assert model.model_fields["appid"].annotation is int, name
        assert model.model_fields["appid"].is_required(), name
        assert model.model_construct(appid=570).game_id == "steam:570", name
        extra = {"game_id", "parent_game_id"} if name in WITH_PARENT_GAME_ID else {"game_id"}
        assert set(model.model_computed_fields) == extra, name
    for name in WITH_PARENT_GAME_ID:
        model = models[name]
        assert model.model_construct(appid=1, parent_appid=570).parent_game_id == "steam:570"
        assert model.model_construct(appid=1, parent_appid=None).parent_game_id is None


# --------------------------------------------------------------------------
# Over HTTP
# --------------------------------------------------------------------------


def _assert_twins(value: object) -> int:
    """Every object with ``appid`` carries the equal ``game_id``; the count."""
    if isinstance(value, list):
        return sum(_assert_twins(item) for item in value)
    if not isinstance(value, dict):
        return 0
    count = sum(_assert_twins(item) for item in value.values())
    if "appid" in value:
        assert value["game_id"] == f"steam:{value['appid']}"
        count += 1
    if "parent_appid" in value:
        parent = value["parent_appid"]
        assert value["parent_game_id"] == (None if parent is None else f"steam:{parent}")
    return count


def test_games_carry_both_ids(hd2) -> None:  # noqa: F811
    client, _root, _settings = hd2
    rows = client.get("/v1/games", headers=AUTH).json()
    assert _assert_twins(rows) == len(rows) > 0
    by_id = {row["game_id"]: row for row in rows}
    assert by_id[f"steam:{PKG_A}"]["parent_game_id"] == f"steam:{HD2}"
    assert by_id[f"steam:{OUTSIDE}"]["parent_game_id"] is None

    detail = client.get(f"/v1/games/{PKG_A}", headers=AUTH).json()
    assert detail["appid"] == PKG_A
    assert detail["parent_appid"] == HD2
    assert _assert_twins(detail) == 1


def test_jobs_and_summary_carry_the_id(hd2) -> None:  # noqa: F811
    client, _root, _settings = hd2
    refs = client.post("/v1/prefill", json={"appids": [HD2, HD2]}, headers=AUTH).json()
    # The second one went through ``model_copy``.
    assert [ref["game_id"] for ref in refs] == [f"steam:{HD2}"] * 2
    assert _assert_twins(client.get("/v1/jobs", headers=AUTH).json()) == 1
    assert _assert_twins(client.get(f"/v1/jobs/{refs[0]['job_id']}", headers=AUTH).json()) == 1
    assert _assert_twins(client.get("/v1/cache/summary", headers=AUTH).json()) > 0
    plan = client.get(f"/v1/cache/{HD2}/delete-plan", headers=AUTH).json()
    assert plan["blocked_by"][0]["game_id"] == f"steam:{HD2}"


def test_the_grouped_delete_and_its_plan_carry_the_id_at_every_level(hd2) -> None:  # noqa: F811
    client, _root, _settings = hd2
    plan = client.get(f"/v1/cache/{HD2}/delete-plan?with_packages=true", headers=AUTH).json()
    rows = len(plan["members"]) + len(plan["kept_children"])
    assert _assert_twins(plan) == 1 + rows
    # Number lists get no twin.
    assert all(isinstance(owner, int) for d in plan["delete_depots"] for owner in d["owners"])

    response = _grouped(client, HD2)
    assert response.status_code == 200, response.text
    body = response.json()
    assert _assert_twins(body) == 1 + rows
    assert f"steam:{GAME_CHILD}" in {child["game_id"] for child in body["kept_children"]}


def test_a_plain_delete_gains_exactly_one_field(hd2) -> None:  # noqa: F811
    """The route answers with ``response_model_exclude_unset``."""
    client, _root, _settings = hd2
    body = client.delete(f"/v1/cache/{HD2}", headers=AUTH).json()
    assert body["game_id"] == f"steam:{HD2}"
    assert set(body) - {"game_id"} == {
        "appid",
        "deleted_depots",
        "skipped_shared",
        "failed",
        "total_bytes_freed",
    }


def test_the_mapping_answers_stay_as_they_are(hd2) -> None:  # noqa: F811
    client, _root, _settings = hd2
    rows = client.get("/v1/mapping", headers=AUTH).json()
    assert rows and all(set(row) == {"depotid", "appid"} for row in rows)
