"""Crearea unei familii și a invitațiilor (în demo familia vine din seed, 00-MASTER §3)."""

from __future__ import annotations

import logging
import secrets
import unicodedata
from dataclasses import dataclass
from datetime import datetime, timedelta
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from sqlalchemy.orm import Session

from app.contracts import CreateFamilyRequest, CreateInviteRequest, InviteOut, Role
from app.db import Device, Family, Invite, Member, new_id
from app.family import errors

log = logging.getLogger(__name__)

# Fără 0/O și 1/I, ca în seed, ca să se tasteze ușor.
INVITE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
INVITE_CODE_LENGTH = 10
INVITE_TTL = timedelta(days=7)
INVITE_MAX_USES = 1
_CODE_ATTEMPTS = 5

_BAD_TIME_ZONE = "Fusul orar nu este valid (exemplu: Europe/Bucharest)."
_ONLY_ADULTS = "Doar un adult din această familie poate crea invitații."
_NO_CODE = "Nu am putut genera un cod de invitație. Încearcă din nou."
_BAD_NAME = "Numele nu poate conține tab, rând nou sau alte caractere ascunse. Scrie-l din nou."


@dataclass(frozen=True)
class CreatedFamily:
    family: Family
    member: Member
    device: Device


def create_family(db: Session, body: CreateFamilyRequest, token_hash: str, now: datetime) -> CreatedFamily:
    """Familia, primul membru (ADULT) și dispozitivul lui, într-o singură tranzacție."""
    try:
        ZoneInfo(body.time_zone)
    except (ZoneInfoNotFoundError, ValueError) as exc:
        raise errors.invalid(_BAD_TIME_ZONE) from exc
    family = Family(id=new_id("fam"), name=_clean_name(body.family_name), time_zone=body.time_zone)
    member = Member(
        id=new_id("mem"),
        family_id=family.id,
        display_name=_clean_name(body.display_name),
        role=Role.ADULT.value,
        is_minor=False,
        created_at=now,
    )
    device = Device(id=new_id("dev"), member_id=member.id, token_hash=token_hash, created_at=now, last_seen_at=now)
    db.add(family)
    db.flush()
    db.add(member)
    db.flush()
    db.add(device)
    db.flush()
    log.info("family.created family_id=%s member_id=%s device_id=%s", family.id, member.id, device.id)
    return CreatedFamily(family=family, member=member, device=device)


def create_invite(
    db: Session, family_id: str, member: Member, body: CreateInviteRequest, now: datetime
) -> InviteOut:
    """Cod de unică folosință, valabil 7 zile; membrul nou se creează la `accept`."""
    if member.family_id != family_id or member.role != Role.ADULT.value:
        raise errors.forbidden(_ONLY_ADULTS)
    display_name = _clean_name(body.display_name)
    code = _unused_code(db)
    db.add(
        Invite(
            code=code,
            family_id=family_id,
            role=body.role.value,
            display_name=display_name,
            member_id=None,
            expires_at=now + INVITE_TTL,
            max_uses=INVITE_MAX_USES,
            uses=0,
        )
    )
    db.flush()
    # Codul nu intră în log (este un secret de unică folosință).
    log.info("invite.created family_id=%s role=%s by=%s", family_id, body.role.value, member.id)
    return InviteOut(code=code, role=body.role, display_name=display_name)


def _clean_name(value: str) -> str:
    """Numele fără spațiile de la capete; refuză caracterele de control (tab, rând nou, …)."""
    if any(unicodedata.category(char) == "Cc" for char in value.strip()):
        raise errors.invalid(_BAD_NAME)
    return value.strip()


def _unused_code(db: Session) -> str:
    for _ in range(_CODE_ATTEMPTS):
        code = "".join(secrets.choice(INVITE_ALPHABET) for _ in range(INVITE_CODE_LENGTH))
        if db.get(Invite, code) is None:
            return code
    raise errors.conflict(_NO_CODE)
