"""Shared request-validation types (WP 2.4 review) and the game id (ADR-0034).

One place, so the coercion semantics of an app id cannot drift apart between
the endpoints that accept one. Before this module, ``POST /v1/prefill`` and
``POST /v1/agent/installed`` each declared their own
``Annotated[int, Field(ge=1)]`` — identical by coincidence, not by
construction.
"""

from __future__ import annotations

import re
from typing import Annotated, Any

from pydantic import BeforeValidator, Field
from pydantic_core import PydanticCustomError

from vault_api.agent_reports import MAX_UINT32


def reject_bool(value: Any) -> Any:
    """Refuse ``true``/``false`` where an id is expected.

    Pydantic's default (lax) mode accepts a JSON boolean for an ``int`` field
    because ``bool`` is an ``int`` subclass in Python, so ``[true]`` would
    silently become app id 1 — a real Steam app id, not an obvious error.

    That mattered even before it was a validation question: the *read* path
    already refuses booleans (``agent_reports._decode_appids`` excludes them
    when decoding a stored snapshot), so without this the write path was the
    more permissive of the two and could store a value its own reader would
    then drop. A JSON client that sends ``true`` for an app id is broken; it
    should be told so (422) rather than have vault-api guess.
    """
    if isinstance(value, bool):
        raise ValueError("must be an integer app id, not a boolean")
    return value


#: A Steam app id in a request body: a positive integer, never a boolean.
#: Numeric strings ("440") are still coerced — that is Pydantic's documented
#: lax-mode behavior and it applies uniformly to every endpoint using this
#: type; the ``ge=1`` bound is enforced after the coercion, so "0" is a 422.
AppId = Annotated[int, BeforeValidator(reject_bool), Field(ge=1)]

#: An entry of ``appids`` in the two prefill bodies: an ``AppId`` up to the
#: limit of ``game_ids`` (Steam app ids have 32 bits). Without it a number
#: beyond 64 bits reached the insert and overflowed there (API-APPID-MAX-1).
PrefillAppId = Annotated[AppId, Field(le=MAX_UINT32)]


# --------------------------------------------------------------------------
# Game id, ``<launcher>:<id>`` (ADR-0034 §1)
# --------------------------------------------------------------------------

#: The only launcher accepted now.
STEAM_LAUNCHER = "steam"

#: Never a launcher name: other launchers get ``/vault/cache/<launcher>/``,
#: ``depot`` is Steam's folder there and vault-core answers 404 below ``/tmp/``.
RESERVED_LAUNCHERS = frozenset({"depot", "tmp"})

# Explicit ASCII classes (``\d`` and ``\w`` would match Unicode); always used
# with ``fullmatch`` (``$`` would accept a trailing newline).
_GAME_ID = re.compile(r"([a-z][a-z0-9-]{0,15}):([A-Za-z0-9._-]{1,128})")
_STEAM_ID = re.compile(r"[1-9][0-9]{0,9}")


def parse_game_id(value: object) -> int:
    """The Steam app id named by a full game id such as ``steam:570``.

    Takes any object, because a request body can hold anything: a non-string
    is a malformed id.

    Raises ``PydanticCustomError`` (a ``ValueError``, so a validator can let it
    through as a 422) with the type ``game_id_invalid`` for a malformed id and
    ``game_id_launcher`` for a well-formed id of a launcher other than Steam.
    """
    match = _GAME_ID.fullmatch(value) if isinstance(value, str) else None
    if match is None:
        raise _invalid_game_id()
    launcher, launcher_id = match.groups()
    if launcher != STEAM_LAUNCHER:
        raise PydanticCustomError(
            "game_id_launcher", "Unknown launcher: only 'steam' is accepted"
        )
    appid = _parse_steam_id(launcher_id)
    if appid is None:
        raise _invalid_game_id()
    return appid


def parse_game_ref(value: object) -> int:
    """The Steam app id named by ``steam:570`` or the bare number ``570``.

    For paths and ``members`` (ADR-0034 §4). Both forms follow the same Steam
    id rule; the errors are those of ``parse_game_id``.
    """
    appid = _parse_steam_id(value) if isinstance(value, str) else None
    return parse_game_id(value) if appid is None else appid


def _parse_steam_id(text: str) -> int | None:
    if _STEAM_ID.fullmatch(text) is None or int(text) > MAX_UINT32:
        return None
    return int(text)


def _invalid_game_id() -> PydanticCustomError:
    return PydanticCustomError(
        "game_id_invalid", "Not a valid game id: expected 'steam:<app id>'"
    )


def format_game_id(appid: int) -> str:
    """The game id of a Steam app. Never raises on a stored number."""
    return f"{STEAM_LAUNCHER}:{appid}"


#: An entry of ``game_ids`` in a request body: the full form only. The value
#: behind the validator is the Steam app id.
GameId = Annotated[int, BeforeValidator(parse_game_id)]

#: The game in a path, ``steam:570`` or ``570``. The value a handler gets is
#: the Steam app id. Declare it as ``appid: GameRef``, never with a
#: ``= Path(...)`` default: FastAPI then drops the validator and reads a plain
#: ``int``.
GameRef = Annotated[int, BeforeValidator(parse_game_ref)]
