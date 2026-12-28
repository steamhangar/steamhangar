"""The one handler for request validation errors (API-422-ECHO-1).

FastAPI's 422 answer repeats the refused input. A JSON body can hold values
that an answer cannot: ``NaN`` and ``Infinity`` (Python's parser accepts them)
and lone surrogates such as ``"\\ud800"``. Building the answer then failed and
the client got a 500 for its own bad input.
"""

from __future__ import annotations

import math
from typing import Any

from fastapi import FastAPI, Request
from fastapi.encoders import jsonable_encoder
from fastapi.exception_handlers import request_validation_exception_handler
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse


def install_validation_error_handler(app: FastAPI) -> None:
    app.add_exception_handler(RequestValidationError, _handle)


async def _handle(request: Request, exc: RequestValidationError) -> JSONResponse:
    """FastAPI's own answer, unchanged, whenever it can be written. Otherwise
    the same shape with the unwritable values spelled out as text."""
    try:
        return await request_validation_exception_handler(request, exc)
    except ValueError:  # NaN or Infinity; UnicodeEncodeError is one too
        return JSONResponse(
            status_code=422,
            content={"detail": _writable(jsonable_encoder(exc.errors()))},
        )


def _writable(value: Any) -> Any:
    """``value`` with ``nan``, ``inf`` and lone surrogates as plain ASCII text."""
    if isinstance(value, float) and not math.isfinite(value):
        return str(value)
    if isinstance(value, str):
        return value.encode("utf-8", "backslashreplace").decode("utf-8")
    if isinstance(value, list):
        return [_writable(item) for item in value]
    if isinstance(value, dict):
        return {_writable(key): _writable(item) for key, item in value.items()}
    return value
