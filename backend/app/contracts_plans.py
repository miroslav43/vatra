"""Contractele planului comun și ale întrebării „a ajutat?” (coloana „Țintă”).

Enumerările (`PlanKind`, `PlanState`, `PlanAnswer`) sunt în `app.contracts`; aici stau constantele
și modelele rutelor `/v1/me/plans`. Oglinda Android: `core/model/PlanContracts.kt`.
"""

from __future__ import annotations

from datetime import datetime

from pydantic import Field

from app.contracts import MEMBER_ID_MAX_LENGTH, Model, PersonRef, PlanAnswer, PlanKind, PlanState

# Câte planuri ACTIVE poate avea un om în același timp.
MAX_ACTIVE_PLANS = 5
# Cât timp se mai văd planurile încheiate în `GET /me/plans`, și cel mult câte.
ENDED_PLANS_VISIBLE_DAYS = 30
MAX_ENDED_PLANS_LISTED = 50
# Propuneri noi pe zi (UTC) de la un om, în total și către același partener; peste ele, 429.
MAX_PROPOSALS_PER_DAY = 10
MAX_PROPOSALS_PER_PARTNER_PER_DAY = 6


class PlanCreate(Model):
    """`POST /me/plans`: propun un plan unui om din familia mea."""

    partner_id: str = Field(min_length=1, max_length=MEMBER_ID_MAX_LENGTH)
    kind: PlanKind


class PlanAnswerRequest(Model):
    """`POST /me/plans/{id}/answer`: răspunsul meu la „A ajutat planul?”, o singură dată."""

    answer: PlanAnswer


class PlanOut(Model):
    """Un plan văzut de unul dintre cei doi participanți.

    `partner` este celălalt om. `question_due` e doar pentru mine. `my_answer` și `partner_answer`
    sunt doar `HELPED` sau `NOT_REALLY`: `SKIPPED` nu se arată nimănui, nici celui care a sărit.
    """

    id: str
    kind: PlanKind
    state: PlanState
    proposed_by_me: bool
    partner: PersonRef
    created_at: datetime
    accepted_at: datetime | None = None
    ended_at: datetime | None = None
    ended_by_me: bool | None = None
    question_due: bool = False
    my_answer: PlanAnswer | None = None
    partner_answer: PlanAnswer | None = None
