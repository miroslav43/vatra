"""Curățenia zilnică a zonei copilului, pe un fir separat, ca `onjn_job.py`.

Șterge tot ce s-a aflat despre copil mai vechi de HISTORY_DAYS (istoric, alerte, profiluri, propuneri, cereri la care
s-a răspuns, minutele din aplicații), aplicațiile dezinstalate de mult, notificările deja trimise, codurile
de conectare expirate și datele YouTube care se apropie de 30 de zile; pe cele aprobate sau cerute le ia din nou prin
`youtube.items_out`. Logurile: doar numere.
"""

from __future__ import annotations

import logging
import threading
import traceback
from datetime import datetime, timedelta

from sqlalchemy import delete, select, tuple_, update
from sqlalchemy.orm import Session

from app.contracts_kids import HISTORY_DAYS, KidRequestState, TargetKind
from app.db import Outbox, OutboxKind, OutboxStatus, session_scope, utcnow
from app.db_agent import HelpTarget, KidAgentAction, KidProfileCompare
from app.db_kids import KidAlert, KidApproval, KidEvent, KidProfile, KidRequest, KidTierAdvice, PairCode, YoutubeItem
from app.db_phone import AppItem, KidApp, KidAppUsage, KidPhoneState

log = logging.getLogger("vatra.worker.kids")

FIRST_RUN_DELAY_S = 120.0
INTERVAL_S = 24 * 3600.0
# Cu o zi înainte de cele 30 permise: până la următoarea rulare nimic nu le depășește.
YOUTUBE_MAX_AGE = timedelta(days=29)
PUSH_MAX_AGE = timedelta(days=3)
HELP_TARGET_AGE = timedelta(days=365)   # doar o amprentă: cât mai poate fi cerută din nou
APP_ITEM_AGE = timedelta(days=60)       # cele instalate se iau din nou la 30 de zile; ce e mai vechi nu mai are nimeni
PAIR_CODE_GRACE = timedelta(hours=1)   # dispozitivul mai primește 410, nu 404, imediat după expirare
_YOUTUBE_KINDS = (TargetKind.VIDEO.value, TargetKind.CHANNEL.value)


def run_once() -> None:
    from app.kids import youtube  # după init_db

    now = utcnow()
    with session_scope() as db:
        limit = now - timedelta(days=HISTORY_DAYS)
        events = db.execute(delete(KidEvent).where(KidEvent.at < limit)).rowcount
        old = _drop_old_traces(db, limit, now)
        codes = db.execute(delete(PairCode).where(PairCode.expires_at < now - PAIR_CODE_GRACE)).rowcount
        refresh, dropped = _drop_old_items(db, now)
    if refresh:
        with session_scope() as db:   # separat: cererile către YouTube nu țin ștergerile deschise
            youtube.items_out(db, refresh, now)
    log.info(
        "worker.kids_cleanup events=%d traces=%d pair_codes=%d youtube_dropped=%d youtube_refresh=%d",
        events or 0,
        old,
        codes or 0,
        dropped,
        len(refresh),
    )


def _drop_old_traces(db: Session, limit: datetime, now: datetime) -> int:
    """Alertele, profilurile și restul au aceeași vârstă maximă ca istoricul: atât îi promitem copilului."""
    rows = (
        (KidAlert, KidAlert.created_at < limit),
        (KidProfile, KidProfile.created_at < limit),
        (KidProfileCompare, KidProfileCompare.profile_at < limit),     # cât profilul din care e făcută
        (HelpTarget, HelpTarget.created_on < (now - HELP_TARGET_AGE).date()),
        (KidTierAdvice, KidTierAdvice.created_at < limit),
        (KidRequest, KidRequest.answered_at < limit),
        (KidApp, _gone_long_ago(limit)),
        (KidAppUsage, KidAppUsage.day < limit.date()),
        (KidPhoneState, KidPhoneState.reported_at < limit),
        (AppItem, AppItem.fetched_at < now - APP_ITEM_AGE),
        (
            Outbox,
            (Outbox.kind == OutboxKind.KID_PUSH.value)
            & (Outbox.status != OutboxStatus.PENDING.value)
            & (Outbox.created_at < now - PUSH_MAX_AGE),
        ),
    )
    # Decizia agentului rămâne, ca orice aprobare; motivul spune ce a văzut copilul, deci pleacă la termen.
    db.execute(
        update(KidAgentAction)
        .where(KidAgentAction.created_at < limit, KidAgentAction.reason.is_not(None))
        .values(reason=None)
    )
    db.execute(update(KidApp).where(KidApp.checked_at < limit, KidApp.reason.is_not(None)).values(reason=None))
    return sum(db.execute(delete(table).where(old)).rowcount or 0 for table, old in rows)


def _gone_long_ago(limit: datetime):
    """Dezinstalată și nefolosită de 30 de zile. Una hotărâtă de cineva rămâne: tutorele o vede printre cele oprite."""
    from app.kids.phone.apps import undecided  # după init_db

    used = select(KidAppUsage.day).where(
        KidAppUsage.kid_id == KidApp.kid_id, KidAppUsage.package == KidApp.package, KidAppUsage.day >= limit.date()
    )
    return KidApp.installed.is_(False) & (KidApp.first_seen_at < limit) & ~used.exists() & undecided()[0]


def _drop_old_items(db: Session, now: datetime) -> tuple[list[tuple[TargetKind, str]], int]:
    """Șterge toate datele YouTube vechi; întoarce ce e încă folosit și câte au fost șterse.

    Se șterg și cele folosite: dacă reîmprospătarea nu reușește, nu păstrăm date peste termen.
    """
    old = {
        (row.kind, row.youtube_id)
        for row in db.execute(
            delete(YoutubeItem)
            .where(YoutubeItem.fetched_at < now - YOUTUBE_MAX_AGE)
            .returning(YoutubeItem.kind, YoutubeItem.youtube_id)
        )
    }
    if not old:
        return [], 0
    used: set[tuple[str, str]] = set()
    for table, extra in ((KidApproval, ()), (KidRequest, (KidRequest.state == KidRequestState.OPEN.value,))):
        rows = db.execute(
            select(table.kind, table.target)
            .where(table.kind.in_(_YOUTUBE_KINDS), tuple_(table.kind, table.target).in_(old), *extra)
            .distinct()
        )
        used.update((row.kind, row.target) for row in rows)
    return [(TargetKind(kind), target) for kind, target in sorted(used)], len(old)


def _run_safely() -> None:
    try:
        run_once()
    except Exception as exc:  # noqa: BLE001 - firul nu se oprește la o eroare
        # Fără mesajul excepției (poate conține date); doar tipul și cadrele.
        log.error(
            "worker.kids_cleanup_failed type=%s\n%s",
            type(exc).__name__,
            "".join(traceback.format_tb(exc.__traceback__)),
        )


def _loop(stop: threading.Event) -> None:
    if stop.wait(FIRST_RUN_DELAY_S):
        return
    while True:
        _run_safely()
        if stop.wait(INTERVAL_S):
            return


def start(stop: threading.Event) -> threading.Thread:
    """Pornește curățenia zilnică; firul se oprește la același eveniment ca bucla principală."""
    thread = threading.Thread(target=_loop, args=(stop,), name="kids-cleanup", daemon=True)
    thread.start()
    log.info("worker.kids_cleanup started interval_s=%d", INTERVAL_S)
    return thread
