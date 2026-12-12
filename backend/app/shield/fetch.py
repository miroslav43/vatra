"""Deschide pagina publică a unui domeniu, cu protecție SSRF.

Reguli (WP-A3):
- doar http/https, doar porturile 80 și 443, fără `user:parolă@` în adresă;
- numele se rezolvă în DNS înainte de fiecare cerere (și la fiecare redirecționare); dacă
  vreo adresă nu este publică (privată, loopback, link-local, multicast, rezervată, IPv4 și
  IPv6, inclusiv IPv4 ascuns în IPv6), cererea nu pleacă;
- conexiunea merge la adresa verificată (fără a doua rezolvare: fără DNS rebinding);
  numele rămâne în `Host` și în SNI, iar certificatul se verifică pe nume;
- redirecționările se urmează de mână, cel mult 3; totul durează cel mult 4 s;
- se citește cel mult ~1 MB, cu un User-Agent generic, fără proxy din mediu.

În log: un contor, eticheta domeniului (hash), rezultatul, durata. Niciodată domeniul sau URL-ul.
"""

from __future__ import annotations

import asyncio
import ipaddress
import itertools
import logging
import socket
import time
from dataclasses import dataclass

import httpx

from app.shield.extract import BodyError, PageText, html_text, plain_text, read_limited
from app.shield.names import is_valid_domain, log_tag

log = logging.getLogger("vatra.shield.fetch")

TOTAL_TIMEOUT_S = 4.0
MAX_REDIRECTS = 3
ALLOWED_SCHEMES = frozenset({"http", "https"})
ALLOWED_PORTS = frozenset({80, 443})
DEFAULT_PORTS = {"http": 80, "https": 443}
REDIRECT_CODES = frozenset({301, 302, 303, 307, 308})
USER_AGENT = "Mozilla/5.0 (compatible; PageCheck/1.0)"
REQUEST_HEADERS = {
    "User-Agent": USER_AGENT,
    "Accept": "text/html,application/xhtml+xml;q=0.9,text/plain;q=0.5",
    "Accept-Language": "ro,en;q=0.8",
    "Accept-Encoding": "identity",
}
_NAT64 = ipaddress.ip_network("64:ff9b::/96")
_counter = itertools.count(1)


@dataclass(frozen=True)
class PageSnapshot:
    domain: str
    final_domain: str
    redirects: tuple[str, ...]  # domeniile prin care a trecut, în ordine, fără cel de pornire
    title: str
    description: str
    text: str


class FetchRefused(Exception):
    """Cererea nu pleacă sau nu continuă; `reason` este un cod scurt, bun de logat."""

    def __init__(self, reason: str) -> None:
        super().__init__(reason)
        self.reason = reason


@dataclass(frozen=True)
class _Hop:
    url: httpx.URL
    host: str  # numele ASCII (IDNA), pentru Host, SNI și lanț
    ip: str


def is_public_ip(raw: str) -> bool:
    """Doar adrese globale, unicast; IPv4 ascuns în IPv6 se verifică și el."""
    try:
        ip = ipaddress.ip_address(raw.split("%", 1)[0])
    except ValueError:
        return False
    if isinstance(ip, ipaddress.IPv6Address):
        embedded = ip.ipv4_mapped or ip.sixtofour or (ip.teredo[1] if ip.teredo else None)
        if embedded is None and ip in _NAT64:
            embedded = ipaddress.IPv4Address(int(ip) & 0xFFFFFFFF)
        if embedded is not None and not is_public_ip(str(embedded)):
            return False
    blocked = (
        ip.is_private or ip.is_loopback or ip.is_link_local or ip.is_multicast
        or ip.is_reserved or ip.is_unspecified
    )
    return ip.is_global and not blocked


def _check_url(url: httpx.URL) -> tuple[str, int]:
    """Schema, portul și numele; întoarce (nume ASCII, port)."""
    if url.scheme not in ALLOWED_SCHEMES:
        raise FetchRefused("bad_scheme")
    if url.userinfo:
        raise FetchRefused("userinfo")
    port = url.port or DEFAULT_PORTS[url.scheme]
    if port not in ALLOWED_PORTS:
        raise FetchRefused("bad_port")
    return _ascii_host(url), port


def _ascii_host(url: httpx.URL) -> str:
    """Numele în forma ASCII (IDNA) folosită la conexiune și la cheile din bază."""
    try:
        host = url.raw_host.decode("ascii").strip().rstrip(".").lower()
    except UnicodeDecodeError as exc:
        raise FetchRefused("bad_host") from exc
    if not host:
        raise FetchRefused("bad_host")
    return host


async def resolve_public(host: str, port: int) -> str:
    """Rezolvă numele; refuză dacă vreuna dintre adrese nu este publică. Preferă IPv4."""
    loop = asyncio.get_running_loop()
    try:
        infos = await loop.getaddrinfo(host, port, type=socket.SOCK_STREAM)
    except (socket.gaierror, UnicodeError) as exc:
        raise FetchRefused("dns_error") from exc
    addresses = [str(info[4][0]) for info in infos]
    if not addresses:
        raise FetchRefused("dns_error")
    if not all(is_public_ip(address) for address in addresses):
        raise FetchRefused("blocked_address")
    ipv4 = [address for address in addresses if ":" not in address]
    return (ipv4 or addresses)[0]


async def _prepare(url: httpx.URL) -> _Hop:
    host, port = _check_url(url)
    ip = await resolve_public(host, port)
    return _Hop(url=url, host=host, ip=ip)


def _pinned_request(client: httpx.AsyncClient, hop: _Hop) -> httpx.Request:
    """Cererea spre adresa verificată; numele rămâne în Host și în SNI."""
    port = hop.url.port
    host_header = hop.host if port is None else f"{hop.host}:{port}"
    extensions = {"sni_hostname": hop.host} if hop.url.scheme == "https" else {}
    return client.build_request(
        "GET",
        hop.url.copy_with(host=hop.ip),
        headers={**REQUEST_HEADERS, "Host": host_header},
        extensions=extensions,
    )


async def _page_text(response: httpx.Response) -> PageText:
    content_type = response.headers.get("content-type", "").lower()
    is_html = not content_type or "html" in content_type
    if not is_html and not content_type.startswith("text/"):
        raise FetchRefused("not_text")
    try:
        body = await read_limited(
            response.aiter_raw(), response.headers.get("content-encoding", "")
        )
    except BodyError as exc:
        raise FetchRefused(exc.reason) from exc
    if is_html:
        return await asyncio.to_thread(html_text, body)
    return plain_text(body, response.charset_encoding)


async def _follow(
    client: httpx.AsyncClient, start: httpx.URL, chain: list[str]
) -> tuple[_Hop, PageText]:
    """Urmează redirecționările. `chain` primește fiecare țintă imediat ce e citită din Location,
    înainte de orice verificare sau cerere: dacă pasul următor eșuează, lanțul rămâne cunoscut
    (o redirecționare spre un domeniu blocat dă verdictul lui chiar dacă ținta nu răspunde)."""
    hop = await _prepare(start)
    for _ in range(MAX_REDIRECTS + 1):
        response = await client.send(_pinned_request(client, hop), stream=True)
        try:
            if response.status_code in REDIRECT_CODES:
                location = response.headers.get("location", "").strip()
                if not location:
                    raise FetchRefused("bad_redirect")
                try:
                    target = hop.url.join(location)
                except httpx.InvalidURL as exc:
                    raise FetchRefused("bad_redirect") from exc
                redirect_host = _ascii_host(target)
                if not (is_valid_domain(redirect_host) or is_public_ip(redirect_host)):
                    raise FetchRefused("bad_redirect")
                chain.append(redirect_host)
            elif 200 <= response.status_code < 300:
                return hop, await _page_text(response)
            else:
                raise FetchRefused(f"http_{response.status_code // 100}xx")
        finally:
            await response.aclose()
        if len(chain) > MAX_REDIRECTS:
            raise FetchRefused("too_many_redirects")
        hop = await _prepare(target)  # verificarea completă, la fiecare redirecționare
    raise FetchRefused("too_many_redirects")


async def _fetch(domain: str, chain: list[str]) -> PageSnapshot:
    timeout = httpx.Timeout(TOTAL_TIMEOUT_S)
    async with httpx.AsyncClient(
        follow_redirects=False, trust_env=False, timeout=timeout, http2=False
    ) as client:
        last_error: FetchRefused | None = None
        for scheme in ("https", "http"):
            try:
                hop, page = await _follow(client, httpx.URL(f"{scheme}://{domain}/"), chain)
            except httpx.HTTPError as exc:
                # TLS sau conexiune eșuată pe https: încercăm o dată pe http.
                last_error = FetchRefused(f"{type(exc).__name__}")
                continue
            return PageSnapshot(
                domain=domain,
                final_domain=hop.host,
                redirects=_unique(chain),
                title=page.title,
                description=page.description,
                text=page.text,
            )
        raise last_error or FetchRefused("unreachable")


def _unique(chain: list[str]) -> tuple[str, ...]:
    return tuple(dict.fromkeys(chain))


def _chain_only(domain: str, chain: list[str]) -> PageSnapshot | None:
    """La eșec: fără text, dar cu redirecționările văzute până atunci (sau None dacă n-au fost)."""
    if not chain:
        return None
    redirects = _unique(chain)
    return PageSnapshot(
        domain=domain, final_domain=redirects[-1], redirects=redirects,
        title="", description="", text="",
    )


async def fetch_page(domain: str) -> PageSnapshot | None:
    """Pagina publică a domeniului; la eșec doar lanțul de redirecționări, fără text, sau None
    (refuzată, inaccesibilă, prea lentă, nu e text, fără nicio redirecționare)."""
    number = next(_counter)
    started = time.perf_counter()
    outcome = "ok"
    snapshot: PageSnapshot | None = None
    chain: list[str] = []
    try:
        if not is_valid_domain(domain):
            raise FetchRefused("bad_domain")
        snapshot = await asyncio.wait_for(_fetch(domain, chain), timeout=TOTAL_TIMEOUT_S)
    except FetchRefused as exc:
        outcome = exc.reason
    except asyncio.TimeoutError:
        outcome = "timeout"
    except Exception as exc:  # noqa: BLE001 - orice eroare de rețea înseamnă „fără pagină”
        outcome = f"error_{type(exc).__name__}"
    if snapshot is None:
        snapshot = _chain_only(domain, chain)
    log.info(
        "shield.fetch n=%d dom=%s outcome=%s hops=%d text_chars=%d ms=%d",
        number,
        log_tag(domain),
        outcome,
        len(snapshot.redirects) if snapshot else 0,
        len(snapshot.text) if snapshot else 0,
        (time.perf_counter() - started) * 1000,
    )
    return snapshot
