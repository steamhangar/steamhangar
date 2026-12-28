"""Base classes for response models that name a Steam game (ADR-0034 §2).

They add ``game_id`` / ``parent_game_id`` as computed fields, so the places
that build a response keep passing only the Steam numbers. Computed fields are
also sent with ``response_model_exclude_unset`` and follow ``model_copy``.

A model for a Steam-only function (oracle, store, mapping, relay) does not use
these: it has ``appid`` and no ``game_id``. ``tests/test_lp_2_game_id.py``
walks all routes and holds the list of those exceptions.

Subclasses repeat ``appid: int`` (and ``parent_appid``) in their own body: the
web's drift guards read the field list from the class text.
"""

from __future__ import annotations

from pydantic import BaseModel, computed_field

from vault_api.validation import format_game_id


class SteamGameOut(BaseModel):
    """Names one Steam game."""

    #: Steam-only: the Steam app id.
    appid: int

    @computed_field
    @property
    def game_id(self) -> str:
        """Launcher-neutral id, ``steam:<appid>``. Opaque for clients."""
        return format_game_id(self.appid)


class SteamGameWithParentOut(SteamGameOut):
    """Names one Steam game and the game it is grouped under, if any."""

    #: Steam-only: the parent's Steam app id.
    parent_appid: int | None = None

    @computed_field
    @property
    def parent_game_id(self) -> str | None:
        """The parent's ``game_id``, null exactly when ``parent_appid`` is."""
        return None if self.parent_appid is None else format_game_id(self.parent_appid)
