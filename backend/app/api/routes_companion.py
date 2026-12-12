"""Însoțitorul (zona privată): verificarea unui mesaj și apelul în timp real.

Stub din WP-00a, ca Android să lucreze pe contract. Banda B îl înlocuiește:
`POST /companion/check` în WP-B1, WebSocket-ul `/companion/call` în WP-B2.
Nu importă nimic din `app.companions` și nu citește, nu salvează, nu loghează textul primit.
"""

from __future__ import annotations

from fastapi import APIRouter, Depends, WebSocket

from app.api.auth import current_member
from app.contracts import CheckRequest, CheckResponse, Pattern, Risk
from app.db import Member

router = APIRouter(tags=["companion"])

_DEMO_CHECK = CheckResponse(
    check_id="chk_demo000000000000000000",
    risk=Risk.HIGH,
    patterns=[Pattern.CHANGED_NUMBER, Pattern.URGENT_MONEY],
    headline="Atenție: pare o înșelătorie",
    detail=(
        "Cineva spune că și-a schimbat numărul și cere bani urgent. "
        "Nu trimite nimic până nu vorbești cu Andrei, la numărul pe care îl știi."
    ),
    button_label="Îl sun pe Andrei",
)

_WS_NOT_IMPLEMENTED_REASON = "Neimplementat încă (WP-B2)"


@router.post("/companion/check", response_model=CheckResponse)
def check_message(
    body: CheckRequest,
    member: Member = Depends(current_member),
) -> CheckResponse:
    """Răspuns fix, din contract, indiferent de text (WP-B1 pune aici lanțul de agenți)."""
    return _DEMO_CHECK


@router.websocket("/companion/call")
async def call_socket(websocket: WebSocket) -> None:
    await websocket.accept()
    await websocket.close(code=1000, reason=_WS_NOT_IMPLEMENTED_REASON)
