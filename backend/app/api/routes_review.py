"""Verificarea umană a contestațiilor: API-ul `/v1/review/*` și pagina recenzentului `/v1/review/`.

Toate cer `REVIEW_TOKEN` setat (altfel 404). API-ul cere și tokenul în `Authorization: Bearer`
(`review_auth.require_reviewer`); pagina e statică și publică cât timp funcția e pornită, fiindcă
nu conține date: le cere ea cu tokenul scris de recenzent, ținut doar în sessionStorage.

Domeniul stă în calea `POST /review/domains/{domain}`, deci în logul de acces uvicorn apare
`/v1/review/domains/***` (filtrul de mai jos), ca nginx (`infra/nginx/cluj.solemtrix.ro.conf`).
"""

from __future__ import annotations

import logging
import re

from fastapi import APIRouter, Depends, HTTPException, Path, Query, Response, status
from fastapi.responses import RedirectResponse
from sqlalchemy.orm import Session

from app.api.review_auth import NOT_FOUND, require_reviewer
from app.api.routes_web import SECURITY_HEADERS, WEB_DIR, _load_files
from app.config_shield import shield_settings
from app.contracts import DOMAIN_MAX_LENGTH, DOMAIN_PATTERN
from app.contracts_review import (
    ReviewAppealsResponse,
    ReviewDecisionRequest,
    ReviewDecisionResponse,
    ReviewStatsResponse,
    ReviewStatusFilter,
)
from app.db import get_db
from app.shield.names import log_tag, verdict_key
from app.shield.review import ReviewConflict, ReviewInvalid, appeal_queue, decide, review_stats

log = logging.getLogger("vatra.review")

_REVIEW_DOMAIN_PATH = re.compile(r"(/review/domains/)[^/?\s]+")


class _RedactReviewDomains(logging.Filter):
    """Logul de acces uvicorn: `/v1/review/domains/<domeniu>` → `/v1/review/domains/***`."""

    def filter(self, record: logging.LogRecord) -> bool:
        if isinstance(record.args, tuple):
            record.args = tuple(
                _REVIEW_DOMAIN_PATH.sub(r"\1***", arg) if isinstance(arg, str) else arg
                for arg in record.args
            )
        return True


logging.getLogger("uvicorn.access").addFilter(_RedactReviewDomains())


def _no_store(response: Response) -> None:
    response.headers["Cache-Control"] = "no-store"
    for name, value in SECURITY_HEADERS.items():
        response.headers[name] = value


api_router = APIRouter(
    prefix="/review", tags=["review"], dependencies=[Depends(require_reviewer), Depends(_no_store)]
)


@api_router.get("/appeals", response_model=ReviewAppealsResponse)
def get_appeals(
    status_filter: ReviewStatusFilter = Query(default="OPEN", alias="status"),
    db: Session = Depends(get_db),
) -> ReviewAppealsResponse:
    return appeal_queue(db, status_filter)


@api_router.post("/domains/{domain}", response_model=ReviewDecisionResponse)
def post_decision(
    body: ReviewDecisionRequest,
    domain: str = Path(max_length=DOMAIN_MAX_LENGTH, pattern=DOMAIN_PATTERN),
    db: Session = Depends(get_db),
) -> ReviewDecisionResponse:
    key = verdict_key(domain)
    try:
        result = decide(db, key, body.decision, body.category)
    except ReviewConflict as exc:
        db.rollback()
        raise HTTPException(status.HTTP_409_CONFLICT, str(exc)) from exc
    except ReviewInvalid as exc:
        db.rollback()
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, str(exc)) from exc
    db.commit()
    log.info(
        "review.decision dom=%s decision=%s action=%s appeals_closed=%d",
        log_tag(key), body.decision, result.action.value, result.appeals_closed,
    )
    return result


@api_router.get("/stats", response_model=ReviewStatsResponse)
def get_stats(db: Session = Depends(get_db)) -> ReviewStatsResponse:
    return review_stats(db)


# ------------------------------------------------------------------ pagina

PAGE_DIR = WEB_DIR / "review"
PAGE_INDEX = "index.html"
PAGE_FILES = (PAGE_INDEX, "review.css", "review.js", "review-api.js", "review-view.js")
_PAGE = _load_files(PAGE_DIR, PAGE_FILES)

page_router = APIRouter(tags=["review"], include_in_schema=False)


def _serve(name: str) -> Response:
    page_file = _PAGE.get(name)
    if not shield_settings.review_enabled or page_file is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, NOT_FOUND, headers=dict(SECURITY_HEADERS))
    cache = "no-store" if name == PAGE_INDEX else page_file.cache_control
    return Response(
        content=page_file.body,
        media_type=page_file.media_type,
        headers={**SECURITY_HEADERS, "Cache-Control": cache},
    )


@page_router.api_route("/review", methods=["GET", "HEAD"])
def page_without_slash() -> Response:
    if not shield_settings.review_enabled:
        raise HTTPException(status.HTTP_404_NOT_FOUND, NOT_FOUND)
    return RedirectResponse(url="review/", status_code=status.HTTP_308_PERMANENT_REDIRECT)


@page_router.api_route("/review/", methods=["GET", "HEAD"])
def page_index() -> Response:
    return _serve(PAGE_INDEX)


@page_router.api_route("/review/{name}", methods=["GET", "HEAD"])
def page_file(name: str) -> Response:
    return _serve(name)


# API-ul întâi: `/review/appeals` și `/review/stats` nu trebuie prinse de `/review/{name}`.
router = APIRouter()
router.include_router(api_router)
router.include_router(page_router)
