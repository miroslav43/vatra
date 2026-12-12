"""Trimiterea unei cereri DNS permise la rezolvatorul real (`DNS_UPSTREAM`, implicit 9.9.9.9).

UDP 53 cu timeout 2 s (în aceeași fereastră, pachetul se retrimite o dată după 0,7 s, ca la orice
rezolvator: un datagram pierdut nu costă tot timeout-ul); dacă răspunsul vine trunchiat (TC), aceeași
cerere pe TCP 53, tot 2 s.
ID-ul clientului se înlocuiește cu unul aleator pe drum (clienții DoH trimit de obicei ID 0, care
ar ușura un răspuns falsificat) și se pune la loc în răspuns. Socketul UDP e conectat, deci kernelul
primește doar pachete de la upstream. Nimic nu se loghează aici: apelantul numără eșecurile.
"""

from __future__ import annotations

import asyncio
import secrets
import struct
from contextlib import suppress

from app.config_dns import dns_settings
from app.shield.dns_message import is_response_to, is_truncated, with_id

UPSTREAM_PORT = 53
UPSTREAM_TIMEOUT_S = 2.0
UDP_RETRANSMIT_S = 0.7
_LENGTH = struct.Struct("!H")


class UpstreamError(Exception):
    """Upstream-ul nu a răspuns la timp sau a răspuns greșit; mesajul e doar tipul erorii."""


class _UdpExchange(asyncio.DatagramProtocol):
    def __init__(self, future: asyncio.Future[bytes], query_id: int) -> None:
        self._future = future
        self._query_id = query_id

    def datagram_received(self, data: bytes, addr: tuple[str, int]) -> None:
        if not self._future.done() and is_response_to(data, self._query_id):
            self._future.set_result(data)

    def error_received(self, exc: Exception) -> None:
        if not self._future.done():
            self._future.set_exception(UpstreamError(type(exc).__name__))

    def connection_lost(self, exc: Exception | None) -> None:
        if not self._future.done():
            self._future.set_exception(UpstreamError("connection_lost"))


async def _udp(message: bytes, query_id: int, host: str) -> bytes:
    loop = asyncio.get_running_loop()
    future: asyncio.Future[bytes] = loop.create_future()
    transport, _ = await loop.create_datagram_endpoint(
        lambda: _UdpExchange(future, query_id), remote_addr=(host, UPSTREAM_PORT)
    )
    try:
        transport.sendto(message)
        try:
            return await asyncio.wait_for(asyncio.shield(future), UDP_RETRANSMIT_S)
        except TimeoutError:
            transport.sendto(message)
        return await asyncio.wait_for(future, UPSTREAM_TIMEOUT_S - UDP_RETRANSMIT_S)
    finally:
        transport.close()


async def _tcp_exchange(message: bytes, query_id: int, host: str) -> bytes:
    reader, writer = await asyncio.open_connection(host, UPSTREAM_PORT)
    try:
        writer.write(_LENGTH.pack(len(message)) + message)
        await writer.drain()
        (length,) = _LENGTH.unpack(await reader.readexactly(_LENGTH.size))
        data = await reader.readexactly(length)
    finally:
        writer.close()
        with suppress(OSError):
            await writer.wait_closed()
    if not is_response_to(data, query_id):
        raise UpstreamError("wrong_response")
    return data


async def resolve(message: bytes) -> bytes:
    """Cererea brută a clientului → răspunsul upstream, cu ID-ul clientului. `UpstreamError` la eșec."""
    client_id = int.from_bytes(message[:2], "big")
    query_id = secrets.randbelow(0x10000)
    outgoing = with_id(message, query_id)
    host = dns_settings.upstream
    try:
        response = await _udp(outgoing, query_id, host)
        if is_truncated(response):
            response = await asyncio.wait_for(_tcp_exchange(outgoing, query_id, host), UPSTREAM_TIMEOUT_S)
    except (OSError, TimeoutError, asyncio.IncompleteReadError) as exc:
        raise UpstreamError(type(exc).__name__) from None
    return with_id(response, client_id)
