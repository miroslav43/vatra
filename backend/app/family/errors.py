"""Erorile zonei familiei, cu mesajul pentru om (în română). Rutele le traduc în coduri HTTP."""

from __future__ import annotations

from enum import StrEnum


class ErrorKind(StrEnum):
    NOT_FOUND = "not_found"
    FORBIDDEN = "forbidden"
    CONFLICT = "conflict"
    INVALID = "invalid"
    TOO_MANY = "too_many"


# Codul HTTP pentru fiecare tip de eroare (rutele construiesc HTTPException din el).
HTTP_STATUS: dict[ErrorKind, int] = {
    ErrorKind.NOT_FOUND: 404,
    ErrorKind.FORBIDDEN: 403,
    ErrorKind.CONFLICT: 409,
    ErrorKind.INVALID: 422,
    ErrorKind.TOO_MANY: 429,
}


class FamilyError(Exception):
    """O cerere pe care regulile familiei o refuză; `message` se poate arăta direct în aplicație."""

    def __init__(self, kind: ErrorKind, message: str) -> None:
        super().__init__(kind.value)
        self.kind = kind
        self.message = message

    @property
    def http_status(self) -> int:
        return HTTP_STATUS[self.kind]


def not_found(message: str) -> FamilyError:
    return FamilyError(ErrorKind.NOT_FOUND, message)


def forbidden(message: str) -> FamilyError:
    return FamilyError(ErrorKind.FORBIDDEN, message)


def conflict(message: str) -> FamilyError:
    return FamilyError(ErrorKind.CONFLICT, message)


def invalid(message: str) -> FamilyError:
    return FamilyError(ErrorKind.INVALID, message)


def too_many(message: str) -> FamilyError:
    return FamilyError(ErrorKind.TOO_MANY, message)
