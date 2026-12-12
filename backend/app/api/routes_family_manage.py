"""„Familia mea”: invitațiile trimise, numele și rolul meu, ieșirea din familie. Regulile: `family/manage.py`."""

from __future__ import annotations

from fastapi import APIRouter, Depends
from sqlalchemy.orm import Session

from app.api import EmptyRequest
from app.api.auth import current_member
from app.api.routes_account import adult_or_elder
from app.api.routes_kids import run
from app.contracts import MemberOut, OkResponse, Role
from app.contracts_family import InviteItem, MeUpdate
from app.db import Member, get_db, utcnow
from app.family import manage
from app.family.session import member_out
from app.kids import leaving

router = APIRouter(tags=["family"])


@router.get("/families/{family_id}/invites", response_model=list[InviteItem])
def list_invites(
    family_id: str, member: Member = Depends(current_member), db: Session = Depends(get_db)
) -> list[InviteItem]:
    return run(db, lambda: manage.list_invites(db, member, family_id, utcnow()))


@router.delete("/families/{family_id}/invites/{code}", response_model=OkResponse)
def cancel_invite(
    family_id: str, code: str, member: Member = Depends(current_member), db: Session = Depends(get_db)
) -> OkResponse:
    """Codul trimis nu mai merge. 404 dacă a fost deja folosit."""
    run(db, lambda: manage.cancel_invite(db, member, family_id, code))
    return OkResponse()


@router.patch("/me", response_model=MemberOut)
def update_me(
    body: MeUpdate, member: Member = Depends(adult_or_elder), db: Session = Depends(get_db)
) -> MemberOut:
    """Numele și rolul meu. Singur trec doar pe „bunic”: 409 dacă sunt tutore sau singurul adult."""

    def action() -> None:
        if body.display_name is not None:
            manage.rename(member, body.display_name)
        if body.role is not None:
            if body.role is Role.ELDER:
                leaving.refuse_if_guardian(db, member)
            manage.change_role(db, member, body.role)

    run(db, action)
    return member_out(member)


@router.post("/me/leave", response_model=OkResponse)
def leave_family(
    body: EmptyRequest | None = None, member: Member = Depends(adult_or_elder), db: Session = Depends(get_db)
) -> OkResponse:
    """Îmi șterge profilul și contul. 409 dacă un copil sau familia ar rămâne fără adult."""

    def action() -> None:
        leaving.release(db, member)
        manage.leave(db, member, utcnow())

    run(db, action)
    return OkResponse()


@router.post("/families/{family_id}/members/{member_id}/adult", response_model=MemberOut)
def make_adult(
    family_id: str, member_id: str, caller: Member = Depends(current_member), db: Session = Depends(get_db)
) -> MemberOut:
    """Un adult îi dă unui „bunic” rolul de „adult”: poate invita și poate fi tutore."""
    return member_out(run(db, lambda: manage.make_adult(db, caller, family_id, member_id, utcnow())))


@router.delete("/families/{family_id}/members/{member_id}", response_model=OkResponse)
def remove_member(
    family_id: str, member_id: str, caller: Member = Depends(current_member), db: Session = Depends(get_db)
) -> OkResponse:
    """Un adult scoate un profil nefolosit de 7 zile; 409 altfel."""

    def action() -> None:
        manage.require_adult_of(caller, family_id)
        now = utcnow()
        member = manage.removable(db, caller, member_id, now)
        leaving.release(db, member)
        manage.remove(db, caller, member, now)

    run(db, action)
    return OkResponse()
