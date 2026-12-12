"""`GET /me/journal/export`: jurnalul meu întreg, ca fișier CSV de descărcat (principiul 10).

Doar jurnalul celui care cere. Răspunsul nu se păstrează în cache; logul are doar id-ul, numărul
de rânduri și durata.
"""

from __future__ import annotations

import logging
import time

from fastapi import APIRouter, Depends
from fastapi.responses import Response
from sqlalchemy.orm import Session

from app.api.auth import current_member
from app.db import Member, get_db, utcnow
from app.family.journal_export import export_journal

router = APIRouter(tags=["me"])
log = logging.getLogger("vatra.api")

CSV_MEDIA_TYPE = "text/csv; charset=utf-8"


@router.get(
    "/me/journal/export",
    response_class=Response,
    responses={200: {"content": {"text/csv": {}}, "description": "Jurnalul, CSV (UTF-8 cu BOM, „;”)"}},
)
def export_my_journal(
    member: Member = Depends(current_member),
    db: Session = Depends(get_db),
) -> Response:
    started = time.monotonic()
    export = export_journal(db, member.id, utcnow())
    log.info(
        "journal.export member_id=%s rows=%d ms=%d",
        member.id, export.rows, (time.monotonic() - started) * 1000,
    )
    return Response(
        content=export.body,
        media_type=CSV_MEDIA_TYPE,
        headers={
            "Content-Disposition": f'attachment; filename="{export.filename}"',
            "Cache-Control": "no-store",
            "X-Content-Type-Options": "nosniff",
        },
    )
