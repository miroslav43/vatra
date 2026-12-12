"""„Ajutor acum” și „Cere ajutor”: `POST /companion/help`, idempotentă prin `request_id`.

- `HELP_NOW`: către toți oamenii de sprijin activi, fără consimțământ (apăsat de om, regula 4);
  nu are `situation`.
- `HELP_REQUEST`: cu `situation` obligatoriu, prin poartă, către primul om de sprijin cu
  consimțământ valid.

Nu folosește modelul: merge identic cu LLM_ENABLED=false. La REJECT nu se deschide niciun
incident, respingerea rămâne în jurnal (commit), iar răspunsul este o eroare cu mesaj în română:
403 când lipsește permisiunea (NO_CONSENT, REVOKED, EXPIRED, NOT_AUTO_SEND), 409 când nu are
cui să plece (NO_RECIPIENT) sau `request_id` e al altcuiva (DUPLICATE_SIGNAL), 422 altfel.
"""

from __future__ import annotations

from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy.orm import Session

from app import gate
from app.api.auth import current_member
from app.contracts import GateDecision, HelpKind, HelpRequest, HelpResponse
from app.db import Member, get_db
from app.family.incidents import incident_summary
from app.gate import GateResult, Reason

router = APIRouter(tags=["help"])

_SITUATION_REQUIRED = "Cererea de ajutor are nevoie de situație (de exemplu URGENT)."
_NO_SITUATION_FOR_HELP_NOW = "„Ajutor acum” nu are situație: trimite doar request_id și kind."
_REJECTED: dict[str, tuple[int, str]] = {
    Reason.NO_CONSENT: (
        status.HTTP_403_FORBIDDEN,
        "Nu ai permis încă trimiterea cererilor de ajutor către un om de sprijin.",
    ),
    Reason.REVOKED: (
        status.HTTP_403_FORBIDDEN,
        "Ai oprit trimiterea cererilor de ajutor către oamenii tăi de sprijin.",
    ),
    Reason.EXPIRED: (
        status.HTTP_403_FORBIDDEN,
        "Permisiunea pentru cererile de ajutor a expirat. Pornește-o din nou din setări.",
    ),
    Reason.NOT_AUTO_SEND: (
        status.HTTP_403_FORBIDDEN,
        "Cererea nu poate pleca automat. Trimite-o tu, din aplicație.",
    ),
    Reason.NO_RECIPIENT: (
        status.HTTP_409_CONFLICT,
        "Nu ai niciun om de sprijin activ în familie căruia să-i trimitem cererea.",
    ),
    Reason.DUPLICATE_SIGNAL: (
        status.HTTP_409_CONFLICT,
        "Acest identificator de cerere a fost deja folosit. Încearcă din nou.",
    ),
}
_REJECTED_DEFAULT = (status.HTTP_422_UNPROCESSABLE_CONTENT, "Cererea de ajutor nu a trecut de verificare.")


@router.post("/companion/help", response_model=HelpResponse)
def request_help(
    body: HelpRequest,
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> HelpResponse:
    if body.kind is HelpKind.HELP_NOW:
        if body.situation is not None:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, _NO_SITUATION_FOR_HELP_NOW)
        result = gate.help_now(db, member.id, request_id=body.request_id)
    else:
        if body.situation is None:
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, _SITUATION_REQUIRED)
        result = gate.request_help(db, member.id, body.situation, auto=False, request_id=body.request_id)
    db.commit()
    if not result.allowed or result.incident_id is None:
        raise _rejection(result)
    state, delivery_status = incident_summary(db, result.incident_id)
    return HelpResponse(
        incident_id=result.incident_id,
        state=state,
        delivery_status=delivery_status,
        decision=GateDecision.ALLOW,
    )


def _rejection(result: GateResult) -> HTTPException:
    code, message = _REJECTED.get(result.reason or "", _REJECTED_DEFAULT)
    return HTTPException(code, message)
