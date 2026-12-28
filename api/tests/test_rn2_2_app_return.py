"""WP RN2-2: the two Steam OpenID return pages side by side.

``/auth/steam/app-return`` serves the 0.1.x app, ``.../gamehangar`` the app
since v0.2.0 (ADR-0033). Pins, by literal: the complete answer of both pages
(so the old one cannot change by accident), that each path has its own fixed
target whatever the request says, and that both are treated alike by the
methods, the limits, the escaping, the headers and the API-key guard.
``test_d11_app_return.py`` pins the checks of the old page one by one.
"""

from __future__ import annotations

import asyncio

import pytest
from fastapi.testclient import TestClient

from tests.conftest import TEST_API_KEY

OLD = "/auth/steam/app-return"
NEW = "/auth/steam/app-return/gamehangar"
OLD_LINK = "steamvault://auth/openid-return?"
NEW_LINK = "gamehangar://auth/openid-return?"

PAGES = [pytest.param(OLD, OLD_LINK, id="old"), pytest.param(NEW, NEW_LINK, id="new")]
PATHS = [pytest.param(OLD, id="old"), pytest.param(NEW, id="new")]

QUERY = "state=abc&openid.mode=id_res&openid.sig=Zm9v%2BYg%3D%3D"

HEAD = """<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex">
"""

OLD_PAGE = HEAD + """\
<meta http-equiv="refresh" content="0;url=steamvault://auth/openid-return?state=abc&amp;openid.mode=id_res&amp;openid.sig=Zm9v%2BYg%3D%3D">
<title>Back to SteamHangar</title>
</head>
<body>
<main>
<h1>Back to SteamHangar</h1>
<p><a href="steamvault://auth/openid-return?state=abc&amp;openid.mode=id_res&amp;openid.sig=Zm9v%2BYg%3D%3D">Open SteamHangar</a> to finish signing in.</p>
<p>If the app does not open by itself, tap the link. The app checks the answer with Steam before it signs you in.</p>
</main>
</body>
</html>
"""

NEW_PAGE = HEAD + """\
<meta http-equiv="refresh" content="0;url=gamehangar://auth/openid-return?state=abc&amp;openid.mode=id_res&amp;openid.sig=Zm9v%2BYg%3D%3D">
<title>Back to GameHangar</title>
</head>
<body>
<main>
<h1>Back to GameHangar</h1>
<p><a href="gamehangar://auth/openid-return?state=abc&amp;openid.mode=id_res&amp;openid.sig=Zm9v%2BYg%3D%3D">Open GameHangar</a> to finish signing in.</p>
<p>If the app does not open by itself, tap the link. The app checks the answer with Steam before it signs you in.</p>
</main>
</body>
</html>
"""

REFUSED_TAIL = """</p>
<p>Start the sign-in again from the app.</p>
</main>
</body>
</html>
"""

OLD_REFUSED = HEAD + """\
<title>Not a Steam sign-in answer</title>
</head>
<body>
<main>
<h1>Not a Steam sign-in answer</h1>
<p>This address only forwards a Steam sign-in answer to the SteamHangar app, and this request does not carry one.""" + REFUSED_TAIL

NEW_REFUSED = HEAD + """\
<title>Not a Steam sign-in answer</title>
</head>
<body>
<main>
<h1>Not a Steam sign-in answer</h1>
<p>This address only forwards a Steam sign-in answer to the GameHangar app, and this request does not carry one.""" + REFUSED_TAIL


def _raw_get(client: TestClient, path: str, query: bytes) -> tuple[int, str]:
    """GET with the query bytes exactly as given.

    The test client percent-encodes quotes and brackets, so a hostile raw
    query has to go to the app (with all its middleware) directly.
    """
    sent: list[dict] = []

    async def receive() -> dict:
        return {"type": "http.request", "body": b"", "more_body": False}

    async def send(message: dict) -> None:
        sent.append(message)

    scope = {
        "type": "http", "asgi": {"version": "3.0"}, "http_version": "1.1",
        "method": "GET", "scheme": "http", "path": path, "raw_path": path.encode(),
        "root_path": "", "query_string": query, "headers": [(b"host", b"testserver")],
        "client": ("10.0.0.7", 40000), "server": ("testserver", 80), "state": {},
    }
    asyncio.run(client.app(scope, receive, send))
    status = next(m["status"] for m in sent if m["type"] == "http.response.start")
    body = b"".join(m.get("body", b"") for m in sent if m["type"] == "http.response.body")
    return status, body.decode("utf-8")


@pytest.mark.parametrize(
    ("path", "page", "refused"),
    [
        pytest.param(OLD, OLD_PAGE, OLD_REFUSED, id="old"),
        pytest.param(NEW, NEW_PAGE, NEW_REFUSED, id="new"),
    ],
)
def test_complete_answers(client: TestClient, path: str, page: str, refused: str) -> None:
    good = client.get(f"{path}?{QUERY}")
    assert (good.status_code, good.text) == (200, page)
    bad = client.get(path)
    assert (bad.status_code, bad.text) == (400, refused)


@pytest.mark.parametrize(("path", "link"), PAGES)
@pytest.mark.parametrize(
    "query",
    [
        "openid.mode=id_res&url=https://attacker.example/",
        "openid.mode=id_res&app=gamehangar&target=steamvault://auth/openid-return",
        "openid.mode=id_res&next=gamehangar://pair?key=x",
        "openid.mode=id_res/../../evil",
        "openid.mode=id_res&@attacker.example",
        "@attacker.example/&openid.mode=id_res",
        "//attacker.example&openid.mode=id_res",
        "openid.mode=id_res&x=%22%3E%3Cscript%3Ealert(1)%3C/script%3E",
        "openid.mode=id_res&x=%0d%0aLocation:%20https://attacker.example",
    ],
)
def test_target_comes_from_the_path_alone(
    client: TestClient, path: str, link: str, query: str
) -> None:
    status, body = _raw_get(client, path, query.encode("ascii"))
    assert status == 200
    escaped = (link + query).replace("&", "&amp;")
    # Exactly these two places name a target, both the page's own.
    assert body.count('href="') == 1 and f'<a href="{escaped}">' in body
    assert body.count("url=" + link) == 1
    assert f'content="0;url={escaped}">' in body
    assert "<script" not in body


@pytest.mark.parametrize("path", PATHS)
def test_request_headers_do_not_choose_the_target(client: TestClient, path: str) -> None:
    plain = client.get(f"{path}?{QUERY}")
    dressed = client.get(
        f"{path}?{QUERY}",
        headers={
            "Host": "attacker.example",
            "X-Forwarded-Host": "attacker.example",
            "Referer": "https://attacker.example/",
        },
    )
    assert dressed.status_code == 200
    assert dressed.text == plain.text
    assert "location" not in dressed.headers


@pytest.mark.parametrize("path", PATHS)
@pytest.mark.parametrize(
    "query",
    [
        b'openid.mode=id_res&x="><script>alert(1)</script>',
        b"openid.mode=id_res&x='onmouseover=alert(1)",
        b"openid.mode=id_res&x=a b",
        b"openid.mode=id_res&x=a\\b",
        b"openid.mode=id_res&x=a\r\nLocation: https://attacker.example",
        b"openid.mode=id_res&x=a\x00b",
        b"openid.mode=id_res&x=\xc3\xa9",
        b"openid.mode=id_res\n",
        b"url=https://attacker.example/",
        b"xopenid.mode=id_res",
        b"openid%2Emode=id_res",
        b"openid.mode=id_res&pad=" + b"a" * (8 * 1024),
    ],
)
def test_implausible_queries_get_no_link(
    client: TestClient, path: str, query: bytes
) -> None:
    status, body = _raw_get(client, path, query)
    assert status == 400
    assert "://" not in body
    assert "http-equiv" not in body
    assert "<script" not in body
    assert "attacker" not in body


@pytest.mark.parametrize(("path", "link"), PAGES)
def test_length_bound(client: TestClient, path: str, link: str) -> None:
    query = b"openid.mode=id_res&pad=".ljust(8 * 1024, b"a")
    status, body = _raw_get(client, path, query)
    assert status == 200 and link in body
    assert _raw_get(client, path, query + b"a")[0] == 400


@pytest.mark.parametrize("path", PATHS)
def test_methods(client: TestClient, path: str) -> None:
    head = client.head(f"{path}?{QUERY}")
    assert (head.status_code, head.content) == (200, b"")
    assert client.head(path).status_code == 400
    for method in ("POST", "PUT", "PATCH", "DELETE", "OPTIONS"):
        assert client.request(method, f"{path}?{QUERY}").status_code == 405, method


def test_both_pages_answer_with_the_same_headers(client: TestClient) -> None:
    for suffix, status in (("?" + QUERY, 200), ("", 400)):
        old = client.get(OLD + suffix)
        new = client.get(NEW + suffix)
        assert old.status_code == new.status_code == status
        old_headers = dict(old.headers)
        new_headers = dict(new.headers)
        # The names in the two bodies differ in length.
        old_headers.pop("content-length")
        new_headers.pop("content-length")
        assert new_headers == old_headers
        assert new_headers["content-type"] == "text/html; charset=utf-8"
        assert new_headers["cache-control"] == "no-store"
        assert new_headers["referrer-policy"] == "no-referrer"
        assert new_headers["x-frame-options"] == "DENY"
        assert "script-src 'self'" in new_headers["content-security-policy"]
        assert "frame-ancestors 'none'" in new_headers["content-security-policy"]
        assert "set-cookie" not in new_headers


@pytest.mark.parametrize("path", PATHS)
def test_public_without_a_key_and_only_outside_v1(client: TestClient, path: str) -> None:
    response = client.get(f"{path}?{QUERY}")
    assert response.status_code == 200
    assert TEST_API_KEY not in response.text
    assert client.get(f"/v1{path}?{QUERY}").status_code == 401


def test_no_other_name_below_the_path_is_a_page(client: TestClient) -> None:
    # The segment is a literal, not a parameter that picks a scheme.
    for name in ("evil", "GameHangar", "gamehangar/x", "https:%2F%2Fattacker.example"):
        response = client.get(f"{OLD}/{name}?{QUERY}")
        assert response.status_code == 404, name
        assert "openid-return" not in response.text
