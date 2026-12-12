"""Rutele API (prefix /v1, adăugat în main.py) și câteva piese comune ale routerelor."""

from __future__ import annotations

from fastapi import HTTPException, status

from app.contracts import Model


class EmptyRequest(Model):
    """Corpul `{}` al rutelor care nu primesc date (accept, close)."""


def not_implemented(work_package: str) -> HTTPException:
    return HTTPException(
        status_code=status.HTTP_501_NOT_IMPLEMENTED,
        detail=f"Neimplementat încă ({work_package})",
    )
