"""Conexiunile WebSocket-ului `/companion/call` și registrul lor în proces.

O conexiune ține WebSocket-ul, membrul, tokenul (doar în memorie, pentru reverificare) și,
dacă e cazul, apelul pornit pe ea. Registrul ține conexiunile pe membru: `warning`,
`help_offer` și `help_sent` pleacă la toate (telefonul în `listen` + laptopul cu sunetul).
Un singur proces API (uvicorn fără `--workers`), altfel registrul nu vede celelalte procese.
"""

from __future__ import annotations

import asyncio
import logging
import uuid
from dataclasses import dataclass

from fastapi import WebSocket
from pydantic import BaseModel

from app.companions.call_session import CallSession
from app.stt import SttSession

logger = logging.getLogger("vatra.companion")


@dataclass(frozen=True)
class ActiveCall:
    session: CallSession
    stt: SttSession
    pump: asyncio.Task[None]
    started: float


class Connection:
    """O conexiune WebSocket a unui membru; trimiterile sunt serializate."""

    def __init__(self, websocket: WebSocket, member_id: str, token: str) -> None:
        self.ws = websocket
        self.member_id = member_id
        self.token = token  # doar în memorie, ca tokenul să poată fi reverificat (revocare)
        self.conn_id = uuid.uuid4().hex[:12]
        self.alive = True
        self.listen_only = False
        self.call: ActiveCall | None = None
        self.audio_bytes = 0
        self.ignored_frames = 0
        self._send_lock = asyncio.Lock()

    async def send(self, payload: dict[str, object]) -> None:
        if not self.alive:
            return
        async with self._send_lock:
            await self.ws.send_json(payload)


class ConnectionRegistry:
    """Conexiunile vii, pe membru (copy-on-write: trimiterea nu vede o listă pe jumătate)."""

    def __init__(self) -> None:
        self._by_member: dict[str, frozenset[Connection]] = {}

    def connections(self, member_id: str) -> frozenset[Connection]:
        return self._by_member.get(member_id, frozenset())

    def add(self, conn: Connection) -> int:
        updated = self.connections(conn.member_id) | {conn}
        self._by_member = {**self._by_member, conn.member_id: updated}
        return len(updated)

    def remove(self, conn: Connection) -> int:
        remaining = self.connections(conn.member_id) - {conn}
        others = {k: v for k, v in self._by_member.items() if k != conn.member_id}
        self._by_member = {**others, conn.member_id: remaining} if remaining else others
        return len(remaining)

    async def broadcast(self, member_id: str, message: BaseModel) -> int:
        payload = message.model_dump(mode="json")
        targets = list(self.connections(member_id))
        results = await asyncio.gather(*(c.send(payload) for c in targets), return_exceptions=True)
        delivered = sum(not isinstance(r, BaseException) for r in results)
        logger.info("call_ws.broadcast member=%s kind=%s connections=%d delivered=%d",
                    member_id, payload.get("type"), len(targets), delivered)
        return delivered


registry = ConnectionRegistry()
