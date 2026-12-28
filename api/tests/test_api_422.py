"""API-APPID-MAX-1 and API-422-ECHO-1: bad input is a 422, never a 500."""

from __future__ import annotations

from pathlib import Path

import pytest
from fastapi.exception_handlers import request_validation_exception_handler
from fastapi.exceptions import RequestValidationError
from fastapi.testclient import TestClient

from tests.conftest import TEST_API_KEY
from vault_api.config import Settings
from vault_api.main import create_app

HEADERS = {"X-Api-Key": TEST_API_KEY, "Content-Type": "application/json"}
BODY_ROUTES = ["/v1/prefill", "/v1/prefill/verify"]
MAX_ID = 4_294_967_295


def _client(base: Path, *, plain: bool = False) -> TestClient:
    (base / "cache" / "depot").mkdir(parents=True)
    app = create_app(
        Settings(
            vault_api_key=TEST_API_KEY,
            db_path=str(base / "vault.db"),
            cache_root=str(base / "cache"),
            log_level="INFO",
        )
    )
    if plain:  # FastAPI's own handler
        app.add_exception_handler(RequestValidationError, request_validation_exception_handler)
    # A crash is the 500 a client would get, not an exception in the test.
    return TestClient(app, raise_server_exceptions=False)


@pytest.fixture
def client(tmp_path: Path) -> TestClient:
    return _client(tmp_path)


def _send(client: TestClient, route: str, body: str, method: str = "POST"):
    """``body`` as raw text: a JSON encoder would refuse some of it."""
    return client.request(method, route, content=body, headers=HEADERS)


def _nothing_queued(client: TestClient) -> bool:
    return client.get("/v1/jobs", headers=HEADERS).json() == []


@pytest.mark.parametrize("route", BODY_ROUTES)
@pytest.mark.parametrize("entry", [MAX_ID + 1, 2**63, 2**64, 10**40])
@pytest.mark.parametrize("quote", ["", '"'])
def test_an_appid_above_32_bits_is_refused(client, route: str, entry: int, quote: str) -> None:
    response = _send(client, route, f'{{"appids": [570, {quote}{entry}{quote}]}}')
    assert response.status_code == 422, response.text
    (error,) = response.json()["detail"]
    assert (error["type"], error["loc"]) == ("less_than_equal", ["body", "appids", 1])
    assert _nothing_queued(client)


@pytest.mark.parametrize("route", BODY_ROUTES)
def test_the_largest_appid_is_accepted(client, route: str) -> None:
    response = _send(client, route, f'{{"appids": [{MAX_ID}]}}')
    assert response.status_code == 202, response.text


@pytest.mark.parametrize("route", BODY_ROUTES)
@pytest.mark.parametrize("field", ["appids", "game_ids"])
@pytest.mark.parametrize(
    ("entry", "echo"),
    [
        ("NaN", "nan"),
        ("Infinity", "inf"),
        ("-Infinity", "-inf"),
        (r'"\ud800"', r"\ud800"),
        (r'"a\udfffb"', r"a\udfffb"),
        (r'["\u00e9", {"\ud800": NaN}]', ["\u00e9", {r"\ud800": "nan"}]),
    ],
)
def test_input_an_answer_cannot_repeat(client, route: str, field: str, entry: str, echo) -> None:
    response = _send(client, route, f'{{"{field}": [{entry}]}}')
    assert response.status_code == 422, response.text
    assert response.headers["content-type"] == "application/json"
    (error,) = response.json()["detail"]
    assert set(error) - {"ctx"} == {"type", "loc", "msg", "input"}
    assert error["loc"] == ["body", field, 0]
    assert error["input"] == echo
    assert _nothing_queued(client)


def test_a_lone_surrogate_as_a_field_name(client) -> None:
    response = _send(client, "/v1/prefill", r'{"appids": [570], "\ud800": 1}')
    assert response.status_code == 422, response.text
    (error,) = response.json()["detail"]
    assert error["loc"][0] == "body"
    assert r"\ud800" in str(error["input"]) + str(error["loc"])


@pytest.mark.parametrize(
    ("method", "route", "body"),
    [
        ("PUT", "/v1/mapping/1", r'{"appid": "\ud800"}'),
        ("PUT", "/v1/mapping/1", '{"appid": NaN}'),
        ("POST", "/v1/agent/installed", r'{"client_id": "\ud800", "appids": []}'),
        ("POST", "/v1/agent/installed", '{"client_id": "pc", "appids": [NaN]}'),
    ],
)
def test_the_handler_covers_every_route(client, method: str, route: str, body: str) -> None:
    response = _send(client, route, body, method)
    assert response.status_code == 422, response.text
    assert response.json()["detail"]


def test_every_other_422_is_byte_identical(tmp_path) -> None:
    ours = _client(tmp_path / "ours")
    plain = _client(tmp_path / "plain", plain=True)
    requests = [
        ("POST", "/v1/prefill", "{}"),
        ("POST", "/v1/prefill", ""),
        ("POST", "/v1/prefill", "{not json"),
        ("POST", "/v1/prefill", '"text"'),
        ("POST", "/v1/prefill", '{"appids": []}'),
        ("POST", "/v1/prefill", '{"appids": [0, true, null, 1.5, "x", "\u00e9\u2713", "nan"]}'),
        ("POST", "/v1/prefill", r'{"appids": ["\ud83d\ude00", "\u0000"]}'),
        ("POST", "/v1/prefill", '{"appids": [1], "game_ids": ["steam:1"]}'),
        ("POST", "/v1/prefill", '{"game_ids": ["gog:1", "steam:0", 1e308]}'),
        ("PUT", "/v1/mapping/x", '{"appid": -1, "appId": 1}'),
        ("POST", "/v1/agent/installed", '{"client_id": " pc", "appids": [], "local_addrs": [1]}'),
        ("GET", "/v1/games/0", ""),
        ("GET", "/v1/jobs?limit=x", ""),
    ]
    for method, route, body in requests:
        mine = _send(ours, route, body, method)
        other = _send(plain, route, body, method)
        assert mine.status_code == other.status_code == 422, (route, body, mine.text)
        assert mine.content == other.content, (route, body)
        assert mine.headers == other.headers, (route, body)
