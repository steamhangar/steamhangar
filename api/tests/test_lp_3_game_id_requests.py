"""WP LP-3 (ADR-0034 §3, §4, §5): requests name a game as ``steam:570``.

``game_ids`` in the two prefill bodies, either form in the five paths and in
``members``. The old and the new form are sent to two equal servers, and the
whole answer is compared.
"""

from __future__ import annotations

import sqlite3
from collections.abc import Callable
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from tests.test_tool_apps_2b_group_delete import (
    AUTH,
    TOOL,
    _cached,
    _classify,
    _depot,
    _make,
    _map,
    _on_disk,
    _sql,
)
from vault_api import jobs
from vault_api.routers.cache import MAX_CONFIRMED_MEMBERS
from vault_api.validation import parse_game_id, parse_game_ref

GAME = 570
PACKAGE = 440  # a dlc grouped under GAME
OTHER = 730  # an unrelated cached game
UNOWNED = 1234  # its last prefill ended not_owned
MAX_ID = 4_294_967_295

BODY_ROUTES = ["/v1/prefill", "/v1/prefill/verify"]
#: The five routes with a game in the path (ADR-0034 §4).
PATH_ROUTES = [
    ("GET", "/v1/games/{}"),
    ("DELETE", "/v1/cache/{}"),
    ("GET", "/v1/cache/{}/delete-plan"),
    ("POST", "/v1/cache/{}/gc"),
    ("POST", "/v1/cache/{}/repair"),
]


def _library(base: Path) -> tuple[TestClient, Path, str]:
    base.mkdir()
    client, root, settings = _make(base)
    for depotid, owners in {
        571: [GAME],
        572: [GAME, OTHER],
        441: [PACKAGE],
        731: [OTHER],
        1235: [UNOWNED],
    }.items():
        _depot(root, depotid)
        for owner in owners:
            _map(client, depotid, owner)
    for appid in (GAME, PACKAGE, OTHER, UNOWNED):
        _cached(settings, appid)
    _classify(settings, GAME, "game", None)
    _classify(settings, PACKAGE, "dlc", GAME)
    now = jobs.utcnow_iso()
    _sql(
        settings,
        "INSERT INTO jobs (appid, type, status, created_at, finished_at) "
        "VALUES (?, 'prefill', ?, ?, ?)",
        (UNOWNED, jobs.STATUS_NOT_OWNED, now, now),
    )
    return client, root, settings.db_path


@pytest.fixture
def library(tmp_path: Path) -> tuple[TestClient, Path, str]:
    return _library(tmp_path / "one")


@pytest.fixture
def fresh(tmp_path: Path) -> Callable[[], tuple[TestClient, Path, str]]:
    """Each call builds another server with the same content."""
    built: list[int] = []

    def make() -> tuple[TestClient, Path, str]:
        built.append(1)
        return _library(tmp_path / f"server{len(built)}")

    return make


def _rows(db_path: str, statement: str) -> list[tuple]:
    conn = sqlite3.connect(db_path)
    try:
        return conn.execute(statement).fetchall()
    finally:
        conn.close()


def _state(db_path: str) -> tuple[list[tuple], list[tuple]]:
    return (
        _rows(db_path, "SELECT appid, type, status, gc_execute FROM jobs ORDER BY id"),
        _rows(db_path, "SELECT appid, status, needs_force FROM apps ORDER BY appid"),
    )


def _types(response) -> list[str]:
    assert response.status_code == 422, response.text
    return [error["type"] for error in response.json()["detail"]]


# --------------------------------------------------------------------------
# Bodies
# --------------------------------------------------------------------------


@pytest.mark.parametrize("route", BODY_ROUTES)
@pytest.mark.parametrize(
    "ids",
    [
        [GAME],
        [OTHER, GAME, PACKAGE],
        [GAME, OTHER, GAME],  # a duplicate
        [UNOWNED, GAME],  # verify skips the first one
        [GAME, TOOL],  # refused as a whole
        [999_999, MAX_ID],  # not tracked yet
    ],
)
def test_both_body_forms_give_equal_answers(fresh, route: str, ids: list[int]) -> None:
    old_client, _root, old_db = fresh()
    new_client, _root, new_db = fresh()
    old = old_client.post(route, json={"appids": ids}, headers=AUTH)
    new = new_client.post(route, json={"game_ids": [f"steam:{i}" for i in ids]}, headers=AUTH)

    assert old.status_code == (422 if TOOL in ids else 202), old.text
    assert (new.status_code, new.json()) == (old.status_code, old.json())
    skipped = "X-Skipped-Not-Owned"
    assert new.headers.get(skipped) == old.headers.get(skipped)
    if route.endswith("verify") and UNOWNED in ids:
        assert new.headers[skipped] == str(UNOWNED)
    assert _state(new_db) == _state(old_db)


def test_order_and_duplicates_are_kept(library) -> None:
    client, _root, _db = library
    body = {"game_ids": ["steam:730", "steam:570", "steam:730"]}
    refs = client.post("/v1/prefill", json=body, headers=AUTH).json()
    assert [(r["game_id"], r["deduplicated"]) for r in refs] == [
        ("steam:730", False),
        ("steam:570", False),
        ("steam:730", True),
    ]


@pytest.mark.parametrize("route", BODY_ROUTES)
def test_the_two_forms_dedupe_against_each_other(library, route: str) -> None:
    client, _root, _db = library
    (first,) = client.post(route, json={"appids": [GAME]}, headers=AUTH).json()
    (second,) = client.post(route, json={"game_ids": ["steam:570"]}, headers=AUTH).json()
    assert second == {**first, "deduplicated": True}


@pytest.mark.parametrize("route", BODY_ROUTES)
@pytest.mark.parametrize(
    "body",
    [
        {},
        {"game_ids": None},
        {"appids": None},
        {"game_ids": None, "appids": None},
        {"game_ids": ["steam:570"], "appids": [570]},
        {"game_ids": ["steam:570"], "appids": [440]},
    ],
)
def test_both_lists_or_neither_is_refused(library, route: str, body: dict) -> None:
    client, _root, db = library
    before = _state(db)
    assert _types(client.post(route, json=body, headers=AUTH)) == ["game_ids_or_appids"]
    assert _state(db) == before


@pytest.mark.parametrize("route", BODY_ROUTES)
@pytest.mark.parametrize(
    "body",
    [
        {"game_ids": ["steam:570"], "appids": None},
        {"game_ids": None, "appids": [570]},
    ],
)
def test_an_explicit_null_counts_as_not_given(library, route: str, body: dict) -> None:
    client, _root, _db = library
    response = client.post(route, json=body, headers=AUTH)
    assert response.status_code == 202, response.text
    assert [ref["appid"] for ref in response.json()] == [570]


@pytest.mark.parametrize("route", BODY_ROUTES)
@pytest.mark.parametrize("field", ["game_ids", "appids"])
def test_an_empty_list_is_refused(library, route: str, field: str) -> None:
    client, _root, _db = library
    assert _types(client.post(route, json={field: []}, headers=AUTH)) == ["too_short"]


@pytest.mark.parametrize("route", BODY_ROUTES)
@pytest.mark.parametrize(
    ("entry", "kind"),
    [
        # Not a string: a 422, never a 500.
        (570, "game_id_invalid"),
        (570.5, "game_id_invalid"),
        (None, "game_id_invalid"),
        (True, "game_id_invalid"),
        (["steam:570"], "game_id_invalid"),
        ({"game_id": "steam:570"}, "game_id_invalid"),
        # The bare number is only for paths and ``members``.
        ("570", "game_id_invalid"),
        ("", "game_id_invalid"),
        ("steam:0", "game_id_invalid"),
        ("steam:0570", "game_id_invalid"),
        (f"steam:{MAX_ID + 1}", "game_id_invalid"),
        ("steam:abc", "game_id_invalid"),
        ("Steam:570", "game_id_invalid"),
        (" steam:570", "game_id_invalid"),
        ("gog:570", "game_id_launcher"),
        ("depot:570", "game_id_launcher"),
        ("tmp:570", "game_id_launcher"),
    ],
)
def test_one_bad_entry_refuses_the_whole_body(library, route: str, entry, kind: str) -> None:
    client, _root, db = library
    before = _state(db)
    response = client.post(route, json={"game_ids": ["steam:570", entry]}, headers=AUTH)
    assert _types(response) == [kind]
    assert response.json()["detail"][0]["loc"] == ["body", "game_ids", 1]
    assert _state(db) == before


@pytest.mark.parametrize("value", ["steam:570", 570, True, {"0": "steam:570"}])
def test_game_ids_must_be_a_list(library, value) -> None:
    client, _root, _db = library
    response = client.post("/v1/prefill", json={"game_ids": value}, headers=AUTH)
    assert _types(response) == ["list_type"]


def test_an_unknown_field_is_still_refused(library) -> None:
    client, _root, _db = library
    body = {"game_ids": ["steam:570"], "gameids": []}
    assert _types(client.post("/v1/prefill", json=body, headers=AUTH)) == ["extra_forbidden"]


def test_the_old_field_keeps_its_type(library) -> None:
    """Numeric strings and no upper limit, as before (ADR-0034 §3)."""
    client, _root, _db = library
    refs = client.post("/v1/prefill", json={"appids": ["570", MAX_ID + 1]}, headers=AUTH).json()
    assert [ref["appid"] for ref in refs] == [570, MAX_ID + 1]
    response = client.post("/v1/prefill", json={"appids": ["steam:570"]}, headers=AUTH)
    assert _types(response) == ["int_parsing"]


# --------------------------------------------------------------------------
# Paths
# --------------------------------------------------------------------------


@pytest.mark.parametrize("new_form", ["steam:570", "steam%3A570", "steam%3a570"])
@pytest.mark.parametrize(("method", "path"), PATH_ROUTES)
def test_both_path_forms_give_equal_answers(
    fresh, method: str, path: str, new_form: str
) -> None:
    old_client, old_root, old_db = fresh()
    new_client, new_root, new_db = fresh()
    old = old_client.request(method, path.format(GAME), headers=AUTH)
    new = new_client.request(method, path.format(new_form), headers=AUTH)

    assert old.is_success, old.text
    assert old.json()["game_id"] == "steam:570"
    assert (new.status_code, new.json()) == (old.status_code, old.json())
    assert _state(new_db) == _state(old_db)
    assert _on_disk(new_root, 571) == _on_disk(old_root, 571) == (method != "DELETE")


@pytest.mark.parametrize("action", ["gc", "repair"])
def test_the_path_form_does_not_change_the_body(fresh, action: str) -> None:
    answers = []
    for form in ("570", "steam:570"):
        client, _root, db = fresh()
        response = client.post(
            f"/v1/cache/{form}/{action}", json={"execute": True}, headers=AUTH
        )
        assert response.is_success, response.text
        assert response.json()["execute"] is True
        answers.append((response.json(), _state(db)))
    assert answers[0] == answers[1]


@pytest.mark.parametrize("form", [str(MAX_ID), f"steam:{MAX_ID}", "1", "steam:1"])
@pytest.mark.parametrize(("method", "path"), PATH_ROUTES)
def test_a_valid_but_unknown_game_is_404(library, method: str, path: str, form: str) -> None:
    client, _root, _db = library
    response = client.request(method, path.format(form), headers=AUTH)
    assert response.status_code == 404
    assert response.json()["detail"].startswith("Unknown app")


@pytest.mark.parametrize(
    ("form", "kind"),
    [
        ("0", "game_id_invalid"),
        ("-1", "game_id_invalid"),
        ("0570", "game_id_invalid"),
        ("+570", "game_id_invalid"),
        ("5_70", "game_id_invalid"),
        ("%20570", "game_id_invalid"),
        ("570%0A", "game_id_invalid"),
        ("%D9%A5%D9%A7%D9%A0", "game_id_invalid"),  # Arabic-Indic digits
        ("570.0", "game_id_invalid"),
        (str(MAX_ID + 1), "game_id_invalid"),
        ("9" * 30, "game_id_invalid"),
        ("abc", "game_id_invalid"),
        ("steam:", "game_id_invalid"),
        ("steam:0", "game_id_invalid"),
        ("steam:0570", "game_id_invalid"),
        ("steam:570%0A", "game_id_invalid"),
        (f"steam:{MAX_ID + 1}", "game_id_invalid"),
        ("STEAM:570", "game_id_invalid"),
        ("gog:570", "game_id_launcher"),
        ("depot:570", "game_id_launcher"),
        ("tmp:570", "game_id_launcher"),
    ],
)
@pytest.mark.parametrize(("method", "path"), PATH_ROUTES)
def test_a_bad_path_id_is_422(library, method: str, path: str, form: str, kind: str) -> None:
    client, root, db = library
    before = _state(db)
    response = client.request(method, path.format(form), headers=AUTH)
    assert _types(response) == [kind]
    assert response.json()["detail"][0]["loc"] == ["path", "appid"]
    assert _state(db) == before
    assert _on_disk(root, 571)


def test_the_fixed_sibling_keeps_its_route(library) -> None:
    client, _root, _db = library
    assert client.get("/v1/cache/summary", headers=AUTH).status_code == 200
    assert _types(client.delete("/v1/cache/summary", headers=AUTH)) == ["game_id_invalid"]


@pytest.mark.parametrize(("method", "path"), PATH_ROUTES)
def test_the_new_path_form_needs_the_key_too(library, method: str, path: str) -> None:
    client, _root, _db = library
    assert client.request(method, path.format("steam:570")).status_code == 401


@pytest.mark.parametrize(
    ("method", "path"),
    [
        ("GET", "/v1/oracle/steam:570"),
        ("GET", "/v1/store/steam:570/details"),
        ("DELETE", "/v1/mapping/571/steam:570"),
    ],
)
def test_steam_functions_still_take_the_number_only(library, method: str, path: str) -> None:
    client, _root, _db = library
    assert _types(client.request(method, path, headers=AUTH)) == ["int_parsing"]


# --------------------------------------------------------------------------
# ``members``
# --------------------------------------------------------------------------


def _delete_group(client: TestClient, members: str, form: str = "570"):
    return client.delete(
        f"/v1/cache/{form}",
        params={"with_packages": "true", "members": members},
        headers=AUTH,
    )


def test_every_members_form_gives_the_same_grouped_delete(fresh) -> None:
    answers = []
    for form, members in [
        ("570", "570,440"),
        ("steam:570", "steam:570,steam:440"),
        ("570", "steam:570,440"),
        ("steam:570", "440,steam:440,570,steam:570"),  # duplicates across forms
    ]:
        client, root, db = fresh()
        response = _delete_group(client, members, form)
        assert response.status_code == 200, response.text
        assert not _on_disk(root, 571) and not _on_disk(root, 441)
        answers.append((response.json(), _state(db)))
    assert [m["game_id"] for m in answers[0][0]["members"]] == ["steam:570", "steam:440"]
    assert all(answer == answers[0] for answer in answers)


def test_the_plans_game_ids_confirm_the_delete(library) -> None:
    client, root, _db = library
    plan = client.get("/v1/cache/steam:570/delete-plan?with_packages=true", headers=AUTH).json()
    members = ",".join(m["game_id"] for m in plan["members"])
    assert _delete_group(client, members, plan["game_id"]).status_code == 200
    assert not _on_disk(root, 441)


def test_a_duplicate_across_forms_is_one_member(library) -> None:
    client, root, _db = library
    response = _delete_group(client, "steam:570,570")
    assert response.status_code == 409
    assert response.json()["detail"]["server_members"] == [PACKAGE, GAME]
    assert response.json()["detail"]["confirmed_members"] == [GAME]
    assert _on_disk(root, 571)


@pytest.mark.parametrize(
    "bad",
    ["", "0", "0440", "+440", " 440", "abc", str(MAX_ID + 1), "steam:", "steam:0440",
     f"steam:{MAX_ID + 1}", "Steam:440", "gog:440", "depot:440", "440;570"],
)
def test_a_bad_member_is_422_with_a_text(library, bad: str) -> None:
    client, root, _db = library
    response = _delete_group(client, f"steam:570,{bad}")
    assert response.status_code == 422
    detail = response.json()["detail"]
    assert isinstance(detail, str)
    assert "steam:<app id> or <app id>" in detail and "members[].game_id" in detail
    assert _on_disk(root, 571)


def test_the_missing_members_text_names_both_forms(library) -> None:
    client, _root, _db = library
    detail = client.delete("/v1/cache/570?with_packages=true", headers=AUTH).json()["detail"]
    assert "steam:<app id> or <app id>" in detail and "members[].game_id" in detail


def test_the_member_limit_counts_entries_of_both_forms(library) -> None:
    client, _root, _db = library
    entries = ["steam:570", "570"] * (MAX_CONFIRMED_MEMBERS // 2)
    assert _delete_group(client, ",".join(entries)).status_code == 409  # read, but not the set
    response = _delete_group(client, ",".join([*entries, "570"]))
    assert response.status_code == 422
    assert str(MAX_CONFIRMED_MEMBERS) in response.json()["detail"]


# --------------------------------------------------------------------------
# The parsers
# --------------------------------------------------------------------------


@pytest.mark.parametrize("value", [570, None, True, 570.0, b"steam:570", ["steam:570"], {}])
def test_the_parsers_refuse_a_non_string_without_a_type_error(value: object) -> None:
    for parse in (parse_game_id, parse_game_ref):
        with pytest.raises(ValueError) as caught:
            parse(value)
        assert caught.value.type == "game_id_invalid"


def test_only_the_reference_parser_takes_the_bare_number() -> None:
    assert parse_game_ref("570") == parse_game_ref("steam:570") == 570
    with pytest.raises(ValueError):
        parse_game_id("570")
