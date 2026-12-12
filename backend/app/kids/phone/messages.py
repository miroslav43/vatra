"""Mesajele periculoase de pe telefonul copilului: acordul tutorelui, verificarea și alerta (WP-K2, „Mesajele”).

Textul intră în bază într-un singur loc, `kid_message_alerts`, și doar dacă modelul confirmă pericolul și cel care
scrie sigur nu e din familie. Tot restul rămâne între copil și cardul lui. Fără un răspuns al modelului nu se salvează
nimic: telefonul mai încearcă. Logurile nu spun nici măcar ce a ieșit, doar că s-a verificat.
"""

from __future__ import annotations

import logging
from datetime import datetime, timedelta

from sqlalchemy import select
from sqlalchemy.dialects.postgresql import insert
from sqlalchemy.orm import Session

from app.api.ratelimit import SlidingWindowLimiter
from app.contracts_kids import KidAlertCategory
from app.contracts_phone import MESSAGES_CONSENT_VERSION, MessageCheck, MessageCheckOut, PhoneMessagesUpdate
from app.db import NAME_LENGTH, Family, Member, new_id
from app.db_kids import KidAlert, KidSettings
from app.db_phone import FRAGMENT_LENGTH, AppItem, KidApp, KidMessageAlert, KidPhoneSettings
from app.family import errors
from app.family.errors import ErrorKind, FamilyError
from app.kids import help_cards
from app.kids.access import KidAccess, guardian_ids, require_notice, still_open
from app.kids.phone.message_rules import Outcome, assess, looks_like_family
from app.kids.push import KidPush, notify_guardians

log = logging.getLogger("vatra.kids.phone")

UNKNOWN_APP = "o aplicație de mesaje"
ALERT_EVERY = timedelta(hours=12)
_PRIVATE = "PRIVATE"       # o aplicație de ajutor: nimic despre ea nu ajunge la tutore
# Câte verificări cere un copil modelului într-o oră.
_per_kid = SlidingWindowLimiter(limit=30, window_s=60 * 60)

_OFF = "Verificarea mesajelor nu e pornită."
_SLOW_DOWN = "Sunt prea multe mesaje de verificat acum. Mai încearcă peste puțin timp."
_NO_ANSWER = "Verificarea mesajelor nu răspunde acum. Mai încearcă peste câteva minute."


class CheckUnavailable(FamilyError):
    """Modelul n-a răspuns: 503. Nu s-a salvat nimic, iar telefonul mai încearcă."""

    def __init__(self) -> None:
        super().__init__(ErrorKind.CONFLICT, _NO_ANSWER)

    @property
    def http_status(self) -> int:
        return 503


# ------------------------------------------------------------- acordul


def enabled(db: Session, kid_id: str) -> bool:
    """Pornită de un tutore, cu textul de acum al acordului."""
    return _is_on(db, kid_id, lock=False)


def set_enabled(db: Session, access: KidAccess, body: PhoneMessagesUpdate, now: datetime) -> None:
    """Salvează ce a ales tutorele, cine e și când. Accesul îl verifică ruta."""
    kid_id = access.kid.id
    values = {
        "messages_enabled": body.enabled,
        "consent_version": body.consent_version,
        "updated_by": access.caller.id,
        "updated_at": now,
    }
    db.execute(
        insert(KidPhoneSettings)
        .values(kid_id=kid_id, **values)
        .on_conflict_do_update(index_elements=[KidPhoneSettings.kid_id], set_=values)
    )
    log.info("kids.messages_settings kid_id=%s enabled=%d by=%s", kid_id, body.enabled, access.caller.id)


def _is_on(db: Session, kid_id: str, *, lock: bool) -> bool:
    """`lock`: până la commit, un tutore care oprește verificarea așteaptă, deci nu se scrie nimic după ce a oprit-o."""
    query = select(KidPhoneSettings.messages_enabled, KidPhoneSettings.consent_version).where(
        KidPhoneSettings.kid_id == kid_id
    )
    row = db.execute(query.with_for_update(read=True) if lock else query).one_or_none()
    return row is not None and row.messages_enabled and row.consent_version >= MESSAGES_CONSENT_VERSION


# ------------------------------------------------------------- verificarea


def check(db: Session, access: KidAccess, body: MessageCheck, now: datetime) -> MessageCheckOut:
    """Cardul pentru copil și, doar la un pericol sigur venit din afara familiei, alerta pentru tutori.

    Face commit înainte de model, ca o conexiune la bază să nu aștepte după rețea; la final, apelantul.
    """
    require_notice(access)
    kid_id = access.kid.id
    if not enabled(db, kid_id):
        raise errors.conflict(_OFF)
    if _is_private(db, kid_id, body.app):
        return MessageCheckOut()
    if _per_kid.blocked(kid_id):
        raise errors.too_many(_SLOW_DOWN)
    _per_kid.hit(kid_id)
    title = app_titles(db, kid_id, {body.app}).get(body.app, body.app)
    relative = looks_like_family(body.sender, _family_names(db, access.kid.family_id))
    db.commit()
    verdict = assess(title, body.group, body.signs, body.messages, relative)
    if verdict is None:
        raise CheckUnavailable
    log.info("kids.message_checked kid_id=%s messages=%d", kid_id, len(body.messages))
    if verdict.outcome is Outcome.NOTHING:
        return MessageCheckOut()
    # Cât a răspuns modelul, zona, informarea sau verificarea s-au putut opri.
    if not still_open(db, access) or not _is_on(db, kid_id, lock=True):
        raise errors.conflict(_OFF)
    if verdict.outcome is Outcome.FAMILY:
        return MessageCheckOut(help=help_cards.message_family_card())
    if verdict.outcome is Outcome.DOUBT or verdict.category is None:
        return MessageCheckOut(help=help_cards.message_doubt_card())
    told, before = _alert(db, kid_id, body, verdict.category, body.messages[verdict.index], now)
    return MessageCheckOut(help=help_cards.message_alert_card(verdict.category, told, told_before=before))


def _alert(
    db: Session, kid_id: str, body: MessageCheck, category: KidAlertCategory, message: str, now: datetime
) -> tuple[bool, bool]:
    """(un tutore știe, știa deja de omul acesta). Cel mult o alertă la 12 ore pentru același om și aceeași aplicație."""
    if not guardian_ids(db, kid_id):
        return False, False
    # Cererile aceluiași copil intră pe rând, ca două mesaje simultane să nu dea două alerte.
    db.execute(select(KidSettings.kid_id).where(KidSettings.kid_id == kid_id).with_for_update())
    sender = clean(body.sender)[:NAME_LENGTH]
    recent = db.scalar(
        select(KidMessageAlert.alert_id)
        .where(
            KidMessageAlert.kid_id == kid_id,
            KidMessageAlert.package == body.app,
            KidMessageAlert.sender == sender,
            KidMessageAlert.created_at > now - ALERT_EVERY,
        )
        .limit(1)
    )
    if recent is not None:
        return True, True
    alert = KidAlert(id=new_id("kal"), kid_id=kid_id, category=category.value, created_at=now)
    db.add(alert)
    db.flush()      # rândul mesajului se leagă de el
    db.add(
        KidMessageAlert(
            alert_id=alert.id, kid_id=kid_id, package=body.app, sender=sender,
            fragment=clean(message)[:FRAGMENT_LENGTH], created_at=now,
        )
    )
    notify_guardians(db, kid_id, KidPush.KID_ALERT, now)
    db.flush()
    return True, False


def clean(text: str) -> str:
    """Fără caractere ascunse (baza nu primește NUL, iar unele întorc textul pe dos); emoji și rândurile rămân."""
    return "".join(char if char.isprintable() or char in "\n‍" else " " for char in text).strip()


def _family_names(db: Session, family_id: str) -> list[str]:
    """Toți membrii, plus numele familiei: o rudă cu același nume poate să nu fie în Vatra."""
    members = db.scalars(select(Member.display_name).where(Member.family_id == family_id)).all()
    family = db.scalar(select(Family.name).where(Family.id == family_id))
    return [*members, family] if family else list(members)


# ------------------------------------------------------------- aplicația


def app_titles(db: Session, kid_id: str, packages: set[str]) -> dict[str, str]:
    """Numele din Google Play, altfel cel de pe telefon. Un pachet despre care nu știm nimic lipsește."""
    on_phone = db.execute(
        select(KidApp.package, KidApp.title).where(KidApp.kid_id == kid_id, KidApp.package.in_(packages))
    )
    titles = {package: title for package, title in on_phone if title}
    in_store = db.execute(select(AppItem.package, AppItem.title).where(AppItem.package.in_(packages)))
    return titles | {package: title for package, title in in_store if title}


def _is_private(db: Session, kid_id: str, package: str) -> bool:
    return db.scalar(select(KidApp.state).where(KidApp.kid_id == kid_id, KidApp.package == package)) == _PRIVATE
