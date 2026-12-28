"""WP RN2-2: the ``User-Agent`` of every request vault-api sends (ADR-0033).

Pinned by literal and read from the request itself, so a call site that stops
using its constant is caught as well.
"""

from __future__ import annotations

import http.server
import threading

import pytest

from vault_api import cover_cache, oracle, runner_mark, steam_relay


class _Captured(Exception):
    """Ends the call once the request was seen; nothing leaves the test."""


@pytest.mark.parametrize(
    ("module", "send", "expected"),
    [
        pytest.param(
            cover_cache,
            lambda: cover_cache.fetch_image(
                "https://cdn.akamai.steamstatic.com/steam/apps/730/library_600x900.jpg"
            ),
            "GameHangar-vault-api/0.1 (+https://github.com/, cover cache)",
            id="cover-cache",
        ),
        pytest.param(
            oracle,
            lambda: oracle.http_fetch("https://oracle.example/v1/info/730"),
            "GameHangar-vault-api/0.1 (+https://github.com/, self-hosted)",
            id="oracle",
            # The real function up to the opener, which is faked below.
            marks=pytest.mark.real_http_fetch,
        ),
        pytest.param(
            steam_relay,
            lambda: steam_relay.http_fetch(steam_relay.OWNED_GAMES_PATH, {"key": "x"}),
            "GameHangar-vault-api/0.1 (+https://github.com/, self-hosted relay)",
            id="steam-relay",
        ),
    ],
)
def test_outgoing_user_agent(
    monkeypatch: pytest.MonkeyPatch, module, send, expected: str
) -> None:
    seen: list[str | None] = []

    def capture(request, timeout=None):
        seen.append(request.get_header("User-agent"))
        raise _Captured

    monkeypatch.setattr(module._OPENER, "open", capture)
    with pytest.raises(_Captured):
        send()
    assert seen == [expected]


def test_runner_user_agent_on_the_wire() -> None:
    seen: list[str | None] = []

    class Handler(http.server.BaseHTTPRequestHandler):
        def do_GET(self) -> None:  # noqa: N802
            seen.append(self.headers.get("User-Agent"))
            self.send_response(204)
            self.end_headers()

        def log_message(self, *args: object) -> None:
            pass

    server = http.server.HTTPServer(("127.0.0.1", 0), Handler)
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        answer = runner_mark.http_get(
            "127.0.0.1", server.server_address[1], "/lancache-heartbeat", 5.0
        )
    finally:
        server.shutdown()
        server.server_close()
    assert answer is not None and answer[0] == 204
    assert seen == ["gamehangar-runner"]
