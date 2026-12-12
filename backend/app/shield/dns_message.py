"""Mesajele DNS ale DNS-ului de familie (DoH, RFC 8484): cititorul strict și răspunsurile noastre.

De ce un cititor propriu, minim, și nu dnspython:
- aceleași reguli ca pe telefon (`android/.../shield/DnsPacket.kt`), deci aceeași decizie pentru
  același pachet: întrebarea fără pointeri de compresie, etichetele citite ca octeți (un „.” dintr-o
  etichetă nu devine separator), potrivirea doar pe etichete de nume de gazdă;
- cererea nu se decodează și nu se recodează: la upstream pleacă exact octeții clientului (doar ID-ul
  se schimbă), deci nu putem schimba sensul unei cereri prin propria serializare;
- citim doar antetul și prima întrebare, cu fiecare lungime verificată: suprafața de atac e mică
  și nu adăugăm o dependență în producție (dnspython se folosește doar la verificare, din scratchpad).

Orice abatere ridică `DnsFormatError`, iar ruta răspunde 400; nicio altă excepție nu iese de aici.
"""

from __future__ import annotations

import struct
from dataclasses import dataclass

HEADER = 12
MAX_LABEL = 63
MAX_WIRE_NAME = 255  # RFC 1035: numele întreg, cu octeții de lungime
MAX_NAME = 253  # numele scris cu puncte
RCODE_SERVFAIL = 2
RCODE_NXDOMAIN = 3

_FLAG_QR = 0x8000
_FLAG_OPCODE = 0x7800
_FLAG_TC = 0x0200
_FLAG_RD = 0x0100
_FLAG_RA = 0x0080
_FLAG_CD = 0x0010
_LABEL_FLAGS = 0xC0  # pointer de compresie (11) sau etichetă extinsă (01, 10)
_TYPE_OPT = 41
_RR_FIXED = 10  # TYPE, CLASS, TTL, RDLENGTH
_HOST_CHARS = frozenset("abcdefghijklmnopqrstuvwxyz0123456789-_")


class DnsFormatError(ValueError):
    """Mesajul nu este o interogare DNS standard pe care o putem verifica."""


@dataclass(frozen=True)
class DnsQuery:
    """O interogare citită: octeții brut, ID-ul, flag-urile, etichetele primei întrebări.

    `labels` sunt cu litere mici, exact cum au venit (o etichetă poate conține orice octet).
    `question_end` este poziția de după QTYPE și QCLASS.
    """

    message: bytes
    id: int
    flags: int
    labels: tuple[str, ...]
    question_end: int


def is_host_label(label: str) -> bool:
    """1–63 de caractere din [a-z0-9-_], ca `DnsPacket.isHostLabel` de pe telefon."""
    return 0 < len(label) <= MAX_LABEL and all(char in _HOST_CHARS for char in label)


def host_name(labels: tuple[str, ...]) -> str | None:
    """Numele cu puncte, doar dacă fiecare etichetă e de nume de gazdă și încape în 253 de caractere."""
    if not labels or not all(is_host_label(label) for label in labels):
        return None
    name = ".".join(labels)
    return name if len(name) <= MAX_NAME else None


def trailing_host_labels(labels: tuple[str, ...]) -> tuple[str, ...]:
    """Etichetele valide de la final (`\\x01.exemplu.com` → `exemplu.com`), pentru potrivirea pe sufix."""
    start = len(labels)
    while start > 0 and is_host_label(labels[start - 1]):
        start -= 1
    return labels[start:]


def _u16(data: bytes, offset: int) -> int:
    return (data[offset] << 8) | data[offset + 1]


def _read_question(message: bytes) -> tuple[tuple[str, ...], int]:
    labels: list[str] = []
    pos = HEADER
    while True:
        if pos >= len(message):
            raise DnsFormatError("întrebare trunchiată")
        length = message[pos]
        pos += 1
        if length == 0:
            break
        if length & _LABEL_FLAGS:
            raise DnsFormatError("compresie sau etichetă extinsă în întrebare")
        if pos + length > len(message) or pos - HEADER + length >= MAX_WIRE_NAME:
            raise DnsFormatError("etichetă trunchiată sau nume prea lung")
        labels.append(message[pos:pos + length].lower().decode("latin-1"))
        pos += length
    if pos + 4 > len(message):
        raise DnsFormatError("lipsesc QTYPE și QCLASS")
    return tuple(labels), pos + 4


def parse_query(message: bytes) -> DnsQuery:
    """O interogare standard: QR=0, opcode QUERY, exact o întrebare, fără răspunsuri sau autoritate.

    Secțiunea suplimentară (de ex. OPT pentru EDNS) rămâne neatinsă și pleacă la upstream.
    """
    if len(message) < HEADER:
        raise DnsFormatError("mesaj prea scurt")
    flags = _u16(message, 2)
    if flags & _FLAG_QR or flags & _FLAG_OPCODE:
        raise DnsFormatError("nu este o interogare standard")
    if _u16(message, 4) != 1 or _u16(message, 6) or _u16(message, 8):
        raise DnsFormatError("se acceptă exact o întrebare, fără înregistrări de răspuns")
    labels, end = _read_question(message)
    return DnsQuery(message=bytes(message), id=_u16(message, 0), flags=flags, labels=labels, question_end=end)


def error_response(query: DnsQuery, rcode: int) -> bytes:
    """Antet + întrebarea copiată, fără înregistrări: același ID, QR=1, RD (și CD) din cerere, RA=1."""
    flags = _FLAG_QR | (query.flags & (_FLAG_RD | _FLAG_CD)) | _FLAG_RA | rcode
    header = struct.pack("!HHHHHH", query.id, flags, 1, 0, 0, 0)
    return header + query.message[HEADER:query.question_end]


def nxdomain(query: DnsQuery) -> bytes:
    """Blocarea: „domeniul nu există”. Fără SOA, deci fără cache negativ (o ridicare se vede imediat)."""
    return error_response(query, RCODE_NXDOMAIN)


def servfail(query: DnsQuery) -> bytes:
    return error_response(query, RCODE_SERVFAIL)


def with_id(message: bytes, message_id: int) -> bytes:
    return struct.pack("!H", message_id & 0xFFFF) + message[2:]


def is_response_to(message: bytes, message_id: int) -> bool:
    return len(message) >= HEADER and _u16(message, 0) == message_id and bool(_u16(message, 2) & _FLAG_QR)


def is_truncated(message: bytes) -> bool:
    return len(message) >= HEADER and bool(_u16(message, 2) & _FLAG_TC)


def _skip_name(message: bytes, pos: int) -> int | None:
    """Poziția de după un nume dintr-un răspuns (etichete sau pointer), sau None dacă e stricat."""
    while pos < len(message):
        length = message[pos]
        if length == 0:
            return pos + 1
        if length & _LABEL_FLAGS == _LABEL_FLAGS:
            return pos + 2 if pos + 2 <= len(message) else None
        if length & _LABEL_FLAGS:
            return None
        pos += 1 + length
    return None


def clamp_ttl(message: bytes, max_ttl: int) -> bytes:
    """O copie în care niciun TTL nu trece de `max_ttl` (OPT nu se atinge), ca `DnsPacket.clampTtl`.

    Pentru un domeniu aflat la clasificare: browserul nu ține adresa în cache, deci după un verdict
    BLOCK cererea următoare ajunge iar la noi. Un mesaj care nu se poate citi rămâne neschimbat.
    """
    if len(message) < HEADER:
        return message
    out = bytearray(message)
    pos = HEADER
    for _ in range(_u16(out, 4)):
        skipped = _skip_name(message, pos)
        if skipped is None or skipped + 4 > len(out):
            return message
        pos = skipped + 4
    for _ in range(_u16(out, 6) + _u16(out, 8) + _u16(out, 10)):
        skipped = _skip_name(message, pos)
        if skipped is None or skipped + _RR_FIXED > len(out):
            return message
        pos = skipped
        rtype, ttl = _u16(out, pos), struct.unpack_from("!I", out, pos + 4)[0]
        if rtype != _TYPE_OPT and ttl > max_ttl:
            struct.pack_into("!I", out, pos + 4, max_ttl)
        pos += _RR_FIXED + _u16(out, pos + 8)
        if pos > len(out):
            return message
    return bytes(out)
