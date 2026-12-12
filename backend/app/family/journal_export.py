"""Exportul jurnalului de transparență (Țintă: „La fel, cu export”), ca fișier CSV.

Tot istoricul titularului, cele mai vechi intrări primele, cu aceleași informații ca în aplicație:
ora locală (fusul lui, din `availability`, altfel al familiei), semnalul pe înțeles, destinatarul,
numele câmpurilor trimise (niciodată valori), versiunea acordului, decizia și motivul.

- UTF-8 cu BOM și separatorul „;”, ca Excel-ul în română să deschidă direct coloanele și diacriticele.
- Injecția de formule: fiecare celulă stă între ghilimele; caracterele de control (tab, CR, LF…) devin
  spații, ghilimelele drepte din conținut devin ” (deci conținutul nu poate închide ghilimelele puse
  de CSV), iar un = + - @ de la începutul celulei sau de după orice „,”, „;”, spațiu, ghilimele ori
  apostrof din ea primește un apostrof în față. Așa nici un program care taie rândul după alt
  separator (virgulă, tab, spațiu) nu găsește o bucată care să înceapă cu o formulă.
- Aceleași coloane și etichete ca exportul din copia locală de pe telefon (`ui/journal/JournalCsv.kt`).
"""

from __future__ import annotations

import csv
import io
import re
from collections.abc import Iterable, Sequence
from dataclasses import dataclass
from datetime import datetime
from zoneinfo import ZoneInfo

from sqlalchemy import select
from sqlalchemy.orm import Session, aliased

from app.db import JournalEntry, Member
from app.family.availability import FALLBACK_TIME_ZONE, AvailabilityError, zone_of
from app.family.availability_store import member_time_zone

BOM = "\ufeff"
DELIMITER = ";"
LINE_END = "\r\n"
CONTROL_CHARS = re.compile(r"[\x00-\x1f\x7f]")
# re.ASCII: \s înseamnă aceleași caractere ca în Kotlin/Java (JournalCsv.kt), plus \u00a0 explicit.
FORMULA_START = re.compile(r"(^|[,;\s\u00a0\"'”“])([=+\-@])", re.ASCII)
STRAIGHT_QUOTE = '"'
TYPOGRAPHIC_QUOTE = "”"
DATE_FORMAT = "%Y-%m-%d %H:%M"
FILE_NAME = "jurnal-vatra-{day}.csv"
NO_RECIPIENT = "nimeni"

SIGNAL_LABELS = {
    "HELP_REQUEST": "Cerere de ajutor",
    "HELP_NOW": "Ajutor acum",
    "SHIELD_STATUS": "Starea scutului",
}
FIELD_LABELS = {
    "signal_id": "codul semnalului",
    "type": "tipul",
    "subject_id": "codul tău",
    "situation": "situația",
    "urgency": "urgența",
    "grant_id": "codul acordului",
    "grant_version": "versiunea acordului",
    "active": "dacă scutul e pornit",
    "created_at": "ora",
}
DECISION_LABELS = {"ALLOW": "Trimis", "REJECT": "Respins"}
REASON_LABELS = {
    "NO_CONSENT": "fără acordul tău",
    "EXPIRED": "acordul tău a expirat",
    "REVOKED": "ai oprit acest semnal",
    "EXTRA_FIELD": "conținea date nepermise",
    "MISSING_FIELD": "îi lipseau date",
    "BAD_SITUATION": "situația nu era din listă",
    "NOT_AUTO_SEND": "nu ai ales trimiterea automată",
    "UNKNOWN_TYPE": "tip de semnal necunoscut",
    "NO_RECIPIENT": "nu era nimeni care să-l primească",
    "BAD_VALUE": "un câmp avea o valoare greșită",
    "DUPLICATE_SIGNAL": "semnal trimis deja",
}


@dataclass(frozen=True)
class CsvExport:
    filename: str
    body: bytes
    rows: int


def header(time_zone: str) -> tuple[str, ...]:
    return (
        f"Data și ora ({time_zone})",
        "Semnalul",
        "Destinatarul",
        "Câmpurile trimise",
        "Versiunea acordului",
        "Decizia",
        "Motivul",
    )


def safe_cell(value: str) -> str:
    """Neutralizează formulele la începutul celulei și al oricărei bucăți de după „,”, „;”, spațiu,
    ghilimele sau apostrof.

    Excel/LibreOffice nu execută o celulă care începe cu apostrof; caracterele de control devin
    spații, ca să nu poată despărți celula în rânduri sau coloane noi, iar ghilimelele drepte devin
    ”, ca să nu poată închide ghilimelele celulei.
    """
    flat = CONTROL_CHARS.sub(" ", value).replace(STRAIGHT_QUOTE, TYPOGRAPHIC_QUOTE)
    return FORMULA_START.sub(r"\1'\2", flat)


def fields_text(fields: Iterable[str]) -> str:
    return ", ".join(FIELD_LABELS.get(field, f"„{field}”") for field in fields)


def reason_text(decision: str, reason: str | None) -> str:
    if decision != "REJECT":
        return ""
    return REASON_LABELS.get((reason or "").upper(), "motiv necunoscut")


def to_csv(rows: Sequence[Sequence[str]]) -> bytes:
    buffer = io.StringIO()
    writer = csv.writer(buffer, delimiter=DELIMITER, lineterminator=LINE_END, quoting=csv.QUOTE_ALL)
    writer.writerows([[safe_cell(cell) for cell in row] for row in rows])
    return (BOM + buffer.getvalue()).encode("utf-8")


def export_journal(db: Session, owner_id: str, now: datetime) -> CsvExport:
    """CSV-ul cu tot jurnalul titularului; numele fișierului poartă data lui locală de azi."""
    time_zone = member_time_zone(db, owner_id)
    zone = _zone(time_zone)
    recipient = aliased(Member)
    entries = db.execute(
        select(JournalEntry, recipient.display_name)
        .outerjoin(recipient, recipient.id == JournalEntry.recipient_id)
        .where(JournalEntry.owner_id == owner_id)
        .order_by(JournalEntry.created_at, JournalEntry.id)
    ).tuples()
    rows = [_row(entry, name, zone) for entry, name in entries]
    filename = FILE_NAME.format(day=now.astimezone(zone).strftime("%Y-%m-%d"))
    return CsvExport(filename=filename, body=to_csv([header(time_zone), *rows]), rows=len(rows))


def _row(entry: JournalEntry, recipient_name: str | None, zone: ZoneInfo) -> tuple[str, ...]:
    return (
        entry.created_at.astimezone(zone).strftime(DATE_FORMAT),
        SIGNAL_LABELS.get(entry.signal_type, entry.signal_type),
        recipient_name or NO_RECIPIENT,
        fields_text(entry.fields or []),
        "" if entry.grant_version is None else str(entry.grant_version),
        DECISION_LABELS.get(entry.decision, entry.decision),
        reason_text(entry.decision, entry.reason),
    )


def _zone(time_zone: str) -> ZoneInfo:
    try:
        return zone_of(time_zone)
    except AvailabilityError:
        return ZoneInfo(FALLBACK_TIME_ZONE)
