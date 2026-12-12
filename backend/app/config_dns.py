"""Configurarea DNS-ului de familie (DoH), din variabile de mediu.

Separat de `config.py`, ca alte funcții să-și poată adăuga acolo câmpuri fără ciocniri.

- `PUBLIC_BASE_URL`: adresa publică a API-ului, din care se face URL-ul DoH arătat omului
  (implicit `https://cluj.solemtrix.ro`, fără `/` la final);
- `DNS_UPSTREAM`: rezolvatorul către care pleacă cererile permise, o adresă IP (implicit `9.9.9.9`,
  Quad9), pe UDP și TCP 53.
"""

from __future__ import annotations

import ipaddress
import os
from dataclasses import dataclass
from urllib.parse import urlsplit

from app.config import ConfigError

DEFAULT_PUBLIC_BASE_URL = "https://cluj.solemtrix.ro"
DEFAULT_DNS_UPSTREAM = "9.9.9.9"
_URL_SCHEMES = frozenset({"https", "http"})  # http doar pentru rulări locale


@dataclass(frozen=True)
class DnsSettings:
    public_base_url: str
    upstream: str


def _env(name: str, default: str) -> str:
    raw = os.environ.get(name)
    return raw.strip() if raw and raw.strip() else default


def _base_url(raw: str) -> str:
    parts = urlsplit(raw)
    if parts.scheme not in _URL_SCHEMES or not parts.netloc or parts.query or parts.fragment:
        raise ConfigError(f"PUBLIC_BASE_URL trebuie să fie de forma https://gazdă, nu {raw!r}")
    return raw.rstrip("/")


def _upstream(raw: str) -> str:
    try:
        return str(ipaddress.ip_address(raw))
    except ValueError as exc:
        raise ConfigError(f"DNS_UPSTREAM trebuie să fie o adresă IP, nu {raw!r}") from exc


def load_dns_settings() -> DnsSettings:
    return DnsSettings(
        public_base_url=_base_url(_env("PUBLIC_BASE_URL", DEFAULT_PUBLIC_BASE_URL)),
        upstream=_upstream(_env("DNS_UPSTREAM", DEFAULT_DNS_UPSTREAM)),
    )


dns_settings = load_dns_settings()
