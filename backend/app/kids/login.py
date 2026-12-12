"""Copilul intră cu contul pus de tutore: pe telefonul lui, pe TV sau în browser.

Nu pe ascuns: fiecare dispozitiv nou îi anunță pe tutori, care îl pot scoate din „Copiii mei”.
"""

from __future__ import annotations

from datetime import datetime

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.contracts_accounts import LoginKind
from app.contracts_kids import KidDeviceKind
from app.db import Device, Member
from app.db_kids import KidSettings
from app.family import errors
from app.kids import pairing
from app.kids.push import KidPush, notify_guardians

_KINDS = {
    LoginKind.PHONE: KidDeviceKind.PHONE,
    LoginKind.TV: KidDeviceKind.TV,
    LoginKind.BROWSER: KidDeviceKind.BROWSER,
}
_NOT_HERE = "Pagina asta e pentru oamenii de sprijin. Contul tău merge pe telefon, pe televizor și în browser."
_NO_ZONE = "Un părinte trebuie să pornească întâi zona copilului, din „Copiii mei”."


def open_device(db: Session, kid: Member, kind: LoginKind, label: str, now: datetime) -> tuple[str, Device]:
    """Rândul copilului se blochează ca la ștergerea zonei: ori dispozitivul apare întâi și e deconectat de
    ștergere, ori ștergerea e întâi și nu mai are unde intra."""
    if kind not in _KINDS:
        raise errors.forbidden(_NOT_HERE)
    db.execute(select(Member.id).where(Member.id == kid.id).with_for_update(read=True))
    if db.scalar(select(KidSettings.kid_id).where(KidSettings.kid_id == kid.id)) is None:
        raise errors.conflict(_NO_ZONE)
    token, device = pairing.new_device(db, kid.id, _KINDS[kind], label, now)
    notify_guardians(db, kid.id, KidPush.KID_DEVICE, now)
    return token, device
