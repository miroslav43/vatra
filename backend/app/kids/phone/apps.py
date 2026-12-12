"""Aplicațiile unui copil: care nu se opresc niciodată, care nu se arată nimănui și care se mai verifică o dată.

O aplicație de ajutor (Telefonul Copilului, violență în familie) primește starea PRIVATE și dispare din tot ce vede un
tutore, cu tot cu minute: el poate fi chiar omul de care copilul se ferește. Funcțiile nu fac commit, iar numele
aplicațiilor și pachetele nu intră în log.
"""

from __future__ import annotations

from collections.abc import Collection
from datetime import datetime, timedelta
from typing import Any

from sqlalchemy import delete, func, select, update
from sqlalchemy.orm import Session

from app.contracts_kids import Decision, TargetKind
from app.contracts_phone import AppState
from app.db_agent import KidAgentAction
from app.db_kids import KidApproval, KidRequest
from app.db_phone import KidApp, KidAppUsage
from app.kids import danger
from app.kids.agent import ledger

APP = TargetKind.APP.value
NEW, OK, CHECK = AppState.NEW.value, AppState.OK.value, AppState.CHECK.value
PRIVATE = "PRIVATE"                  # doar în `kid_apps`: nu iese niciodată din server
HOLD = timedelta(minutes=10)         # cât așteaptă o aplicație abia apărută să fie verificată, înainte s-o vadă un tutore

_VATRA = "ro.vatra"                  # `applicationId` din android/app/build.gradle.kts
# Fără ele telefonul nu mai e telefon: apelurile, mesajele SMS, setările, ecranul de pornire, ceasul, camera, sistemul.
# Lista e scrisă pe nume întregi: o aplicație oarecare își poate alege un nume care „sună” a sistem.
_PROTECTED = frozenset({
    "android", "com.android.systemui", "com.google.android.gms", "com.google.android.gsf", "com.google.android.webview",
    "com.android.webview", "com.android.permissioncontroller", "com.google.android.permissioncontroller",
    "com.android.packageinstaller", "com.google.android.packageinstaller", "com.android.stk",
    # apelurile și contactele
    "com.android.phone", "com.android.server.telecom", "com.android.incallui", "com.android.dialer",
    "com.google.android.dialer", "com.samsung.android.dialer", "com.samsung.android.incallui", "com.android.contacts",
    "com.google.android.contacts", "com.samsung.android.app.contacts", "com.samsung.android.contacts",
    "com.huawei.contacts", "com.hihonor.contacts", "com.android.emergency", "com.google.android.apps.safetyhub",
    "com.sec.android.app.safetyassurance", "com.android.cellbroadcastreceiver",
    "com.google.android.cellbroadcastreceiver",
    # SMS
    "com.android.mms", "com.android.messaging", "com.google.android.apps.messaging", "com.samsung.android.messaging",
    # setările
    "com.android.settings", "com.android.settings.intelligence", "com.google.android.settings.intelligence",
    "com.samsung.android.lool", "com.miui.securitycenter",
    # ecranul de pornire
    "com.android.launcher", "com.android.launcher3", "com.google.android.apps.nexuslauncher",
    "com.sec.android.app.launcher", "com.miui.home", "com.mi.android.globallauncher", "com.huawei.android.launcher",
    "com.hihonor.android.launcher", "com.oppo.launcher", "com.android.launcher2", "net.oneplus.launcher",
    "com.motorola.launcher3", "com.bbk.launcher2", "com.sonymobile.home", "com.nothing.launcher",
    "com.transsion.hilauncher", "com.transsion.XOSLauncher", "com.tcl.android.launcher",
    # ceasul
    "com.android.deskclock", "com.google.android.deskclock", "com.sec.android.app.clockpackage",
    "com.coloros.alarmclock", "com.oneplus.deskclock", "com.huawei.deskclock", "com.hihonor.deskclock",
    # camera
    "com.android.camera", "com.android.camera2", "com.google.android.GoogleCamera", "com.sec.android.app.camera",
    "com.huawei.camera", "com.hihonor.camera", "com.oppo.camera", "com.oneplus.camera", "com.motorola.camera",
    "com.motorola.camera2", "com.motorola.camera3", "com.sonyericsson.android.camera", "com.nothing.camera",
})
# Numele lor nu spune nimic, tocmai ca să nu fie recunoscute de cine se uită pe telefon.
_HELP_APPS = frozenset({
    "com.vodafone.brightsky.ro", "com.newtonmobile.hestia", "com.domestic.violence.evisafe",
})


def is_protected(package: str) -> bool:
    """Nu se oprește niciodată, orice ar hotărî un om sau agentul."""
    return package in _PROTECTED or package == _VATRA or package.startswith(f"{_VATRA}.")


def is_help_app(package: str, title: str) -> bool:
    """Fără model: după titlu, după listă sau după site-ul din numele pachetului (`ro.telefonulcopilului.…`)."""
    site = ".".join(reversed(package.lower().split(".")))
    return package in _HELP_APPS or danger.is_help_site(site) or danger.hides_title(title)


def is_private(db: Session, kid_id: str, package: str) -> bool:
    row = db.execute(
        select(KidApp.state, KidApp.title).where(KidApp.kid_id == kid_id, KidApp.package == package)
    ).one_or_none()
    return is_help_app(package, row.title if row else "") or (row is not None and row.state == PRIVATE)


def hide(db: Session, kid_id: str, packages: Collection[str]) -> None:
    """De acum, la tutore nu mai există: nici în listă, nici în minute, nici printre cereri."""
    if not packages:
        return
    db.execute(
        update(KidApp)
        .where(KidApp.kid_id == kid_id, KidApp.package.in_(packages))
        .values(state=PRIVATE, reason=None)
    )
    db.execute(delete(KidAppUsage).where(KidAppUsage.kid_id == kid_id, KidAppUsage.package.in_(packages)))
    db.execute(
        delete(KidRequest).where(
            KidRequest.kid_id == kid_id, KidRequest.kind == APP, KidRequest.target.in_(packages)
        )
    )


def visible(db: Session, kid_id: str, now: datetime, checking: bool) -> list[KidApp]:
    """Ce are voie să afle un tutore, și profilul pe care îl citește el.

    `checking`: agentul e pornit, deci o aplicație abia apărută mai așteaptă puțin. Altfel una de ajutor s-ar vedea până
    trece verificarea pe la ea. Dacă verificarea nu reușește, după `HOLD` apare ca neverificată.
    """
    rows = db.scalars(
        select(KidApp)
        .where(KidApp.kid_id == kid_id, KidApp.state != PRIVATE)
        .execution_options(populate_existing=True)
    )
    return [
        row for row in rows
        if not (checking and row.state == NEW and row.checked_at is None and row.first_seen_at > now - HOLD)
    ]


# ------------------------------------------------------------- verificarea


def undecided() -> tuple[Any, ...]:
    """Condiția SQL „nimeni n-a hotărât încă”: nici agentul, nici un om, nici măcar scoțând o decizie din listă."""
    decided = select(KidApproval.id).where(
        KidApproval.kid_id == KidApp.kid_id, KidApproval.kind == APP, KidApproval.target == KidApp.package
    )
    closed = select(KidAgentAction.id).where(
        KidAgentAction.kid_id == KidApp.kid_id,
        KidAgentAction.target_kind == APP,
        KidAgentAction.target == KidApp.package,
        KidAgentAction.state.in_(ledger.BY_HUMAN),
    )
    return ~decided.correlate(KidApp).exists(), ~closed.correlate(KidApp).exists()


def recheck(db: Session, *which: Any) -> int:
    """Profil nou sau agent abia pornit: ce a aflat agentul se verifică din nou. Ce a hotărât un om rămâne."""
    again = update(KidApp).where(KidApp.state.in_((OK, CHECK)), *which, *undecided()).values(state=NEW, reason=None)
    return db.execute(again.execution_options(synchronize_session=False)).rowcount or 0


def to_check(db: Session, kid_id: str, after: datetime | None) -> int:
    """Aplicațiile ajunse la „De verificat” de la ultima notificare și încă fără răspuns."""
    newer = (KidApp.checked_at > after,) if after else ()
    return (
        db.scalar(
            select(func.count()).select_from(KidApp).where(
                KidApp.kid_id == kid_id, KidApp.state == CHECK, KidApp.installed.is_(True), *newer, *undecided()
            )
        )
        or 0
    )


def blocked(db: Session, kid_id: str) -> list[str]:
    """Pachetele oprite, cele mai noi întâi."""
    found = db.scalars(
        select(KidApproval.target)
        .where(
            KidApproval.kid_id == kid_id, KidApproval.kind == APP, KidApproval.decision == Decision.DENY.value
        )
        .order_by(KidApproval.updated_at.desc(), KidApproval.id)
    )
    return [package for package in found if not is_protected(package)]
