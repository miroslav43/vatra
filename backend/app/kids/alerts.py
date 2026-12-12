"""Alertele pentru tutore: doar categoria și ora, plus sfaturi fixe pentru discuția cu copilul.

Textul căutării nu există nicăieri, deci sfaturile nu pornesc de la „ce ai căutat”. Copilul știe că un
tutore a fost anunțat. Categoria nu intră niciodată în log.
"""

from __future__ import annotations

import logging
from datetime import datetime

from sqlalchemy import select, update
from sqlalchemy.orm import Session

from app.contracts_kids import KidAlertCategory, KidAlertOut
from app.db_kids import KidAlert

log = logging.getLogger(__name__)

MAX_ALERTS = 50
_CHILD_LINE = "La Telefonul Copilului, 116 111, puteți suna și voi, și copilul. E gratuit."

ADVICE: dict[KidAlertCategory, list[str]] = {
    KidAlertCategory.SELF_HARM: [
        "Vorbește cu el azi, într-un loc liniștit, fără grabă și fără alți oameni de față.",
        "Poți începe așa: „Țin la tine și vreau să știu cum îți e cu adevărat. Nu ești în niciun necaz.”",
        "Întreabă-l direct dacă s-a gândit să-și facă rău. Întrebarea nu îi dă idei; îi arată că poate vorbi.",
        "Ascultă mai mult decât vorbești. Nu-i spune că exagerează și nu-l pedepsi.",
        "Nu-l lăsa singur dacă te temi pentru el. Dacă e în pericol acum, sună la 112.",
        "Cere ajutor de la medicul de familie sau de la un psiholog. " + _CHILD_LINE,
    ],
    KidAlertCategory.EATING: [
        "Întreabă-l cum se simte, nu cât mănâncă. Nu comenta greutatea sau felul în care arată.",
        "Poți începe așa: „Mi se pare că ți-e greu în ultima vreme. Vrei să-mi povestești?”",
        "Mâncați împreună când se poate, fără presiune și fără discuții despre porții.",
        "Dacă sare peste mese, slăbește sau se ascunde când mănâncă, mergeți la medicul de familie.",
        _CHILD_LINE,
    ],
    KidAlertCategory.DRUGS: [
        "O căutare nu înseamnă că a încercat ceva. Poate e curiozitate sau grijă pentru un prieten.",
        "Poți începe așa: „Se vorbește mult despre asta la școală? Tu ce ai auzit?”",
        "Spune-i clar și calm ce riscuri sunt, fără predică și fără amenințări.",
        "Promite-i că te poate suna oricând să-l iei dintr-un loc, fără ceartă în seara aceea.",
        "Dacă îi e rău sau nu-l poți trezi, sună imediat la 112. " + _CHILD_LINE,
    ],
    KidAlertCategory.BULLYING: [
        "Spune-i întâi că nu e vina lui și că îi ești alături.",
        "Poți începe așa: „E cineva care te face să te simți prost, la școală sau pe internet?”",
        "Nu-i lua telefonul: ar putea să nu-ți mai spună data viitoare.",
        "Păstrați mesajele sau pozele ca dovadă și hotărâți împreună cu cine vorbiți la școală.",
        "Dacă e amenințat sau lovit, vorbește cu dirigintele și cu poliția. " + _CHILD_LINE,
    ],
    KidAlertCategory.GROOMING: [
        "Rămâi calm. Dacă te vede speriat sau supărat, s-ar putea să nu-ți mai spună.",
        "Poți începe așa: „Ți-a scris cineva care te-a făcut să te simți ciudat? Nu ești în niciun necaz.”",
        "Vina e doar a adultului care a scris, oricât de mult a răspuns copilul.",
        "Nu ștergeți conversația și nu-i scrieți persoanei: păstrați dovezile și mergeți la poliție.",
        "Dacă urmează o întâlnire sau copilul e amenințat, sună la 112. " + _CHILD_LINE,
    ],
    KidAlertCategory.VIOLENCE: [
        "Întreabă-l ce l-a speriat sau l-a supărat, fără să-l cerți.",
        "Poți începe așa: „S-a întâmplat ceva care te-a înfuriat sau te-a speriat? Aș vrea să înțeleg.”",
        "Ascultă până la capăt, apoi căutați împreună un pas mic pentru mâine.",
        "Ai grijă ca lucrurile periculoase din casă să nu-i fie la îndemână.",
        "Dacă cineva e în pericol acum, sună la 112. " + _CHILD_LINE,
    ],
    KidAlertCategory.EXTREMISM: [
        "O căutare nu înseamnă că s-a hotărât. Adesea e furie, singurătate sau un video care l-a impresionat.",
        "Poți începe așa: „Am văzut că te interesează grupările astea. Ce te atrage la ei? Vreau să înțeleg.”",
        "Ascultă fără să-l ridiculizezi. Cine recrutează îi spune copilului că familia nu-l înțelege.",
        "Întreabă cu cine vorbește online despre asta și păstrați mesajele. Dacă cineva îl îndeamnă la violență "
        "sau la plecare, anunță poliția (112).",
        _CHILD_LINE,
    ],
}


def list_alerts(db: Session, kid_id: str) -> list[KidAlertOut]:
    """Cele mai noi întâi."""
    rows = db.scalars(
        select(KidAlert).where(KidAlert.kid_id == kid_id).order_by(KidAlert.created_at.desc()).limit(MAX_ALERTS)
    )
    return [
        KidAlertOut(
            id=row.id,
            category=KidAlertCategory(row.category),
            created_at=row.created_at,
            seen=row.seen_at is not None,
            advice=ADVICE[KidAlertCategory(row.category)],
        )
        for row in rows
    ]


def mark_seen(db: Session, kid_id: str, now: datetime) -> None:
    result = db.execute(
        update(KidAlert).where(KidAlert.kid_id == kid_id, KidAlert.seen_at.is_(None)).values(seen_at=now)
    )
    log.info("kids.alerts_seen kid_id=%s count=%d", kid_id, result.rowcount or 0)
