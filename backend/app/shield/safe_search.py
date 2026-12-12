"""Căutarea sigură Google, impusă de DNS-ul de familie, ca pe telefon (`android/.../shield/SafeSearch.kt`).

Mecanismul e cel oficial, publicat de Google pentru școli și familii: paginile de căutare (www.google.com,
google.ro…) se rezolvă la `forcesafesearch.google.com`, a cărui adresă Google o ține fixă. Răspundem direct cu
ea, fără o cerere în plus. Nu e o blocare: căutarea merge, doar fără imaginile și rezultatele explicite.
- YouTube nu e aici: pe laptop îl ține extensia, cu lista aprobată de părinte, pe care „Modul restricționat”
  impus din DNS ar putea-o încurca. Pe telefon (fără listă) scutul îl impune.
- Bing nu e aici: adresele lui `strict.bing.com` se schimbă, iar una veche ar închide căutarea de tot. În
  browser îl acoperă extensia.
"""

from __future__ import annotations

import ipaddress
import re
import struct

from app.shield.dns_message import HEADER, DnsQuery

TYPE_A = 1
TYPE_AAAA = 28
TTL_S = 300

_GOOGLE = (ipaddress.IPv4Address("216.239.38.120"), ipaddress.IPv6Address("2001:4860:4802:32::78"))

# Doar numele paginilor de căutare: mail.google.com, docs.google.com și restul rămân neatinse.
_GOOGLE_SEARCH = re.compile(r"^(?:www\.)?google\.(?:com?\.)?[a-z]{2,3}$")

_FLAG_QR, _FLAG_RD, _FLAG_RA, _FLAG_CD = 0x8000, 0x0100, 0x0080, 0x0010
_NAME_POINTER = 0xC00C   # numele din întrebare, de la poziția 12


def safe_addresses(name: str) -> tuple[ipaddress.IPv4Address, ipaddress.IPv6Address] | None:
    """(IPv4, IPv6) pentru o pagină de căutare Google; None dacă numele nu e unul de schimbat."""
    return _GOOGLE if _GOOGLE_SEARCH.match(name) else None


def question_type(query: DnsQuery) -> int:
    return struct.unpack_from("!H", query.message, query.question_end - 4)[0]


def safe_response(query: DnsQuery, addresses: tuple[ipaddress.IPv4Address, ipaddress.IPv6Address]) -> bytes:
    """Răspunsul cu adresa sigură: A sau AAAA după întrebare; la alt tip (HTTPS, MX…), fără înregistrări."""
    qtype = question_type(query)
    ipv4, ipv6 = addresses
    record = ipv4 if qtype == TYPE_A else ipv6 if qtype == TYPE_AAAA else None
    answers = b""
    if record is not None:
        data = record.packed
        answers = struct.pack("!HHHIH", _NAME_POINTER, qtype, 1, TTL_S, len(data)) + data
    flags = _FLAG_QR | (query.flags & (_FLAG_RD | _FLAG_CD)) | _FLAG_RA
    header = struct.pack("!HHHHHH", query.id, flags, 1, 1 if answers else 0, 0, 0)
    return header + query.message[HEADER:query.question_end] + answers
