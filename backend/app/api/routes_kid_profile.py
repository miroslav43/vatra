"""Zona copilului: profilul săptămânal și propunerea de treaptă.

Tutorele: `/kids/{kid_id}/profile`, `/kids/{kid_id}/tier-advice/{advice_id}/answer` și notificarea lui săptămânală
`/kids/{kid_id}/theme-notify`. Copilul:
`/me/kid/profile`. Regulile sunt în `kids/profile_store.py` și `kids/advice_store.py`.
"""

from __future__ import annotations

from collections.abc import Callable
from typing import TypeVar

from fastapi import APIRouter, Depends, HTTPException
from sqlalchemy.orm import Session

from app.api import EmptyRequest
from app.contracts import OkResponse
from app.contracts_kids import KidProfileOut, MyProfileResponse, ProfileReply, ThemeNotify, TierAdviceAnswer
from app.db import get_db, utcnow
from app.family.errors import FamilyError
from app.kids import advice_store, profile_store, theme_notify
from app.kids.access import KidAccess, guardian_access, kid_access
from app.kids.agent import compare

router = APIRouter(tags=["kids"])

T = TypeVar("T")


def _run(db: Session, action: Callable[[], T]) -> T:
    """Rulează comanda și face commit; o eroare a regulilor devine HTTPException, cu rollback."""
    try:
        result = action()
    except FamilyError as exc:
        db.rollback()
        raise HTTPException(exc.http_status, exc.message) from None
    db.commit()
    return result


@router.get("/kids/{kid_id}/profile", response_model=KidProfileOut)
def get_profile(
    access: KidAccess = Depends(guardian_access),
    db: Session = Depends(get_db),
) -> KidProfileOut:
    """Ultimul profil, cu canalele propuse; 404 cât nu există încă unul."""
    return _run(db, lambda: profile_store.current_profile(db, access.settings))


@router.post("/kids/{kid_id}/profile", response_model=KidProfileOut)
def build_profile(
    body: EmptyRequest | None = None,
    access: KidAccess = Depends(guardian_access),
    db: Session = Depends(get_db),
) -> KidProfileOut:
    """Îl face acum: 409 dacă nu sunt destule date, 429 mai des de o dată la 10 minute."""
    now = utcnow()
    row = _run(db, lambda: profile_store.request_profile(db, access.kid, access.settings, now))
    compare.refresh(db, access.kid.id)
    return profile_store.profile_out(db, row, access.settings)


@router.post("/kids/{kid_id}/tier-advice/{advice_id}/answer", response_model=OkResponse)
def answer_tier_advice(
    advice_id: str,
    body: TierAdviceAnswer,
    access: KidAccess = Depends(guardian_access),
    db: Session = Depends(get_db),
) -> OkResponse:
    """Treapta se schimbă doar la `accept=true`; 409 dacă s-a răspuns deja."""
    now = utcnow()
    _run(db, lambda: advice_store.answer_advice(db, access.kid.id, access.caller.id, advice_id, body.accept, now))
    return OkResponse()


@router.get("/me/kid/profile", response_model=MyProfileResponse)
def get_my_profile(
    access: KidAccess = Depends(kid_access),
    db: Session = Depends(get_db),
) -> MyProfileResponse:
    return profile_store.my_profile(db, access.settings)


@router.post("/me/kid/profile/reply", response_model=OkResponse)
def reply_to_profile(
    body: ProfileReply,
    access: KidAccess = Depends(kid_access),
    db: Session = Depends(get_db),
) -> OkResponse:
    """Doar la treapta 3 (403 altfel); părintele vede răspunsul lângă profil."""
    _run(db, lambda: profile_store.save_reply(db, access.settings, body.text, utcnow()))
    return OkResponse()


@router.get("/kids/{kid_id}/theme-notify", response_model=ThemeNotify)
def get_theme_notify(access: KidAccess = Depends(guardian_access), db: Session = Depends(get_db)) -> ThemeNotify:
    """Notificarea săptămânală a tutorelui care întreabă (temele grele cresc mult); oprită implicit."""
    return ThemeNotify(on=theme_notify.is_on(db, access))


@router.put("/kids/{kid_id}/theme-notify", response_model=ThemeNotify)
def put_theme_notify(
    body: ThemeNotify, access: KidAccess = Depends(guardian_access), db: Session = Depends(get_db)
) -> ThemeNotify:
    _run(db, lambda: theme_notify.set_on(db, access, body.on, utcnow()))
    return ThemeNotify(on=body.on)
