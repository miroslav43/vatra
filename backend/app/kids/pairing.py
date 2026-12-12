"""Conectarea unui TV sau a extensiei: codul de pe ecran, scris de tutore în „Copiii mei”.

Dispozitivul cere un cod și întreabă la 3 secunde. Codul și secretul de întrebare stau în bază doar ca
HMAC. Tokenul dispozitivului se creează abia la întrebarea de după conectare și pleacă o singură dată.
Codul nu intră niciodată în log.
"""

from __future__ import annotations

import logging
import re
import secrets
import unicodedata
from datetime import datetime, timedelta

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.api.auth import hash_token, issue_device_token
from app.api.ratelimit import ClientLimit, SlidingWindowLimiter
from app.contracts_accounts import PairPreview
from app.contracts_kids import (
    PAIR_CODE_LENGTH,
    PAIR_TTL_MINUTES,
    KidDeviceKind,
    PairPollResponse,
    PairStartRequest,
    PairStartResponse,
)
from app.db import Device, Family, Member, new_id
from app.db_kids import KidDevice, KidGuardian, KidSettings, PairCode
from app.family import errors
from app.family.errors import ErrorKind, FamilyError
from app.family.membership import INVITE_ALPHABET
from app.family.session import accept_response
from app.kids.access import KidAccess

log = logging.getLogger(__name__)

PAIR_TTL = timedelta(minutes=PAIR_TTL_MINUTES)
CLAIMED_GRACE = timedelta(minutes=1)   # cod scris în ultima clipă: dispozitivul mai apucă să întrebe
POLL_SECRET_BYTES = 32
_CODE_ATTEMPTS = 5
_HTTP_GONE = 410
_SEPARATORS = re.compile(r"[\s\-–.]+")
_CODE = re.compile(f"[{INVITE_ALPHABET}]{{{PAIR_CODE_LENGTH}}}")

_BAD_LABEL = "Scrie un nume pentru dispozitiv, de exemplu „Televizorul din sufragerie”."
_NO_CODE = "Nu am putut genera un cod. Încearcă din nou."
_UNKNOWN_SECRET = "Nu recunosc acest dispozitiv. Cere un cod nou."
_UNKNOWN_CODE = "Codul nu există. Verifică literele și cifrele de pe ecran."
_EXPIRED = "Codul a expirat. Cere unul nou pe dispozitiv."
_USED = "Codul a fost deja folosit. Cere unul nou pe dispozitiv."

_QUARTER_HOUR_S = 15 * 60
_HOUR_S = 60 * 60
# Coduri noi pe client: un dispozitiv cere unul la 10 minute, o casă are câteva.
pair_starts = ClientLimit(
    SlidingWindowLimiter(limit=30, window_s=_HOUR_S), SlidingWindowLimiter(limit=90, window_s=_HOUR_S)
)
# Coduri greșite: pe tutore și pe client, ca un cod de 6 caractere să nu poată fi ghicit.
claim_failures_client = ClientLimit(
    SlidingWindowLimiter(limit=20, window_s=_QUARTER_HOUR_S),
    SlidingWindowLimiter(limit=60, window_s=_QUARTER_HOUR_S),
)
claim_failures_guardian = SlidingWindowLimiter(limit=10, window_s=_QUARTER_HOUR_S)


class PairGone(FamilyError):
    """Cod expirat sau folosit: 410, ca aplicația să ceară altul."""

    def __init__(self, message: str) -> None:
        super().__init__(ErrorKind.CONFLICT, message)

    @property
    def http_status(self) -> int:
        return _HTTP_GONE


def uninstall_hash(device_id: str) -> str:
    """Semnul unei extensii conectate, în `kid_devices`; se golește când o deconectează tutorele."""
    return hash_token(f"uninstall:{device_id}")


def start(db: Session, body: PairStartRequest, now: datetime) -> PairStartResponse:
    """Un cod nou pentru ecran și secretul cu care întreabă dispozitivul."""
    label = "".join(" " if unicodedata.category(char) == "Cc" else char for char in body.label).strip()
    if not label:
        raise errors.invalid(_BAD_LABEL)
    code, code_hash = _unused_code(db)
    poll_secret = secrets.token_urlsafe(POLL_SECRET_BYTES)
    row = PairCode(
        id=new_id("pair"),
        code_hash=code_hash,
        poll_hash=hash_token(poll_secret),
        kind=body.kind.value,
        label=label,
        expires_at=now + PAIR_TTL,
        created_at=now,
    )
    db.add(row)
    db.flush()
    log.info("kids.pair_started pair_id=%s kind=%s", row.id, row.kind)
    return PairStartResponse(code=code, poll_secret=poll_secret, expires_at=row.expires_at)


def claim(db: Session, access: KidAccess, raw_code: str, now: datetime) -> None:
    """Tutorele scrie codul: 404 necunoscut, 410 expirat sau folosit.

    Repetarea de către același tutore nu strică nimic, cât dispozitivul nu și-a luat încă tokenul.
    """
    row = _by_code(db, raw_code)
    if row.used_at is None and row.kid_id == access.kid.id and row.claimed_by == access.caller.id:
        return
    if row.used_at is not None or row.kid_id is not None:
        raise PairGone(_USED)
    if row.expires_at <= now:
        raise PairGone(_EXPIRED)
    row.kid_id = access.kid.id
    row.claimed_by = access.caller.id
    row.expires_at = max(row.expires_at, now + CLAIMED_GRACE)
    db.flush()
    log.info("kids.pair_claimed pair_id=%s kid_id=%s by=%s", row.id, access.kid.id, access.caller.id)


def preview(db: Session, raw_code: str, now: datetime) -> PairPreview:
    """Ce dispozitiv arată codul, ca tutorele să confirme că e al lui; aceleași erori ca la `claim`."""
    row = _by_code(db, raw_code)
    if row.used_at is not None or row.kid_id is not None:
        raise PairGone(_USED)
    if row.expires_at <= now:
        raise PairGone(_EXPIRED)
    return PairPreview(kind=KidDeviceKind(row.kind), label=row.label)


def _by_code(db: Session, raw_code: str) -> PairCode:
    code = _SEPARATORS.sub("", raw_code).upper()
    row = None
    if _CODE.fullmatch(code):
        row = db.scalar(select(PairCode).where(PairCode.code_hash == hash_token(code)).with_for_update())
    if row is None:
        raise errors.not_found(_UNKNOWN_CODE)
    return row


def poll(db: Session, poll_secret: str, now: datetime) -> PairPollResponse:
    """PENDING până scrie tutorele codul, apoi READY cu tokenul, o singură dată.

    Rândul e blocat: din două întrebări simultane, a doua îl găsește folosit și primește 410. Copilul se blochează
    înaintea lui, ca la ștergerea zonei (`guardians.delete_zone`): ori dispozitivul apare întâi și e deconectat
    de ștergere, ori ștergerea e întâi și dispozitivul nu mai primește token.
    """
    found = db.execute(
        select(PairCode.id, PairCode.kid_id).where(PairCode.poll_hash == hash_token(poll_secret))
    ).one_or_none()
    if found is None:
        raise errors.not_found(_UNKNOWN_SECRET)
    if found.kid_id is not None:
        db.execute(select(Member.id).where(Member.id == found.kid_id).with_for_update(read=True))
    row = db.scalar(select(PairCode).where(PairCode.id == found.id).with_for_update())
    if row is None:
        raise PairGone(_EXPIRED)
    if row.used_at is not None:
        raise PairGone(_USED)
    if row.expires_at <= now:
        raise PairGone(_EXPIRED)
    if row.kid_id is None or found.kid_id is None:   # codul tocmai a fost scris: întrebarea următoare îl ia
        return PairPollResponse(state="PENDING")
    kid = db.get(Member, row.kid_id)
    family = db.get(Family, kid.family_id) if kid is not None else None
    if (
        kid is None
        or family is None
        or db.get(KidSettings, kid.id) is None
        or db.get(KidGuardian, (kid.id, row.claimed_by)) is None
    ):
        raise PairGone(_EXPIRED)   # zona copilului s-a șters sau omul nu-i mai e tutore
    token = _create_device(db, row, kid.id, now)
    return PairPollResponse(
        state="READY",
        session=accept_response(db, kid, family, token, with_people=False),
    )


def _create_device(db: Session, row: PairCode, kid_id: str, now: datetime) -> str:
    token, device = new_device(db, kid_id, KidDeviceKind(row.kind), row.label, now)
    row.used_at = now
    db.flush()
    log.info("kids.device_paired pair_id=%s device_id=%s", row.id, device.id)
    return token


def new_device(db: Session, kid_id: str, kind: KidDeviceKind, label: str, now: datetime) -> tuple[str, Device]:
    """Un dispozitiv al copilului, din cod sau din contul lui; întoarce și tokenul, care pleacă o singură dată."""
    token, token_hash = issue_device_token()
    device = Device(
        id=new_id("dev"), member_id=kid_id, token_hash=token_hash, created_at=now, last_seen_at=now
    )
    db.add(device)
    db.flush()
    db.add(
        KidDevice(
            device_id=device.id,
            kid_id=kid_id,
            kind=kind.value,
            label=label,
            uninstall_hash=uninstall_hash(device.id) if kind is KidDeviceKind.BROWSER else None,
            created_at=now,
        )
    )
    db.flush()
    log.info("kids.device_created kid_id=%s device_id=%s kind=%s", kid_id, device.id, kind.value)
    return token, device


def _unused_code(db: Session) -> tuple[str, str]:
    for _ in range(_CODE_ATTEMPTS):
        code = "".join(secrets.choice(INVITE_ALPHABET) for _ in range(PAIR_CODE_LENGTH))
        code_hash = hash_token(code)
        if db.scalar(select(PairCode.id).where(PairCode.code_hash == code_hash)) is None:
            return code, code_hash
    raise errors.conflict(_NO_CODE)
