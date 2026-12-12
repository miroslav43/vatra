"""Însoțitorul (zona privată): verificarea unui mesaj (F2) și apelul în timp real (F1).

- `POST /companion/check` → `companions.pipeline.check_message` (Triaj → Mesaje ∥ Verificator
  → Judecător → praguri → Explicator), sub 5 s.
- `WS /companion/call` (autentificare din antetul `Authorization: Bearer <token>`):
  cadre binare = sunet (PCM s16le, 16 kHz, mono) → transcrierea (`app.stt`); cadre text
  validate cu modelele din `contracts.py`; replicile finale → `CallSession`. Avertizările,
  oferta de ajutor și `help_sent` ajung la TOATE conexiunile membrului (telefonul în modul
  `listen` + laptopul care trimite sunetul), printr-un registru în proces.

Coduri de închidere: 4401 fără token valid; 4503 transcrierea nu pornește sau cade;
1011 eroare de server. Închiderea nu are text. În loguri: doar identificatori, numere și
durate, niciodată textul mesajului, transcrierea sau conținutul cadrelor.
"""

from __future__ import annotations

import asyncio
import contextlib
import json
import logging
import time
import uuid
from dataclasses import dataclass
from functools import lru_cache

from fastapi import APIRouter, Depends, HTTPException, WebSocket, status
from pydantic import BaseModel, ValidationError
from starlette.concurrency import run_in_threadpool

from app.api.auth import current_member, get_member_from_token
from app.companions.call_session import CallSession
from app.companions.pipeline import check_message
from app.config import settings
from app.contracts import (
    CheckRequest,
    CheckResponse,
    WsAppForeground,
    WsCallEnded,
    WsCallStarted,
    WsListen,
    WsSegment,
)
from app.db import Member, session_scope
from app.stt import SttEngine, SttError, SttSession, make_stt
from app.stt.fake import FakeSttSession

router = APIRouter(tags=["companion"])
logger = logging.getLogger("vatra.companion")

CLOSE_UNAUTHORIZED = 4401
CLOSE_STT_UNAVAILABLE = 4503
CLOSE_SERVER_ERROR = 1011
MAX_AUDIO_FRAME_BYTES = 64 * 1024  # 1 s de sunet are 32 KB; telefonul trimite ~100 ms
MAX_TEXT_FRAME_CHARS = 4096
_CHECK_UNAVAILABLE = "Verificarea nu este disponibilă acum. Încearcă din nou peste câteva secunde."
_FRAMES: dict[str, type[BaseModel]] = {
    "call_started": WsCallStarted,
    "app_foreground": WsAppForeground,
    "call_ended": WsCallEnded,
    "listen": WsListen,
    "segment": WsSegment,
}


# ------------------------------------------------------------ verificarea (F2)


@router.post("/companion/check", response_model=CheckResponse)
async def companion_check(
    body: CheckRequest, member: Member = Depends(current_member)
) -> CheckResponse:
    member_id = member.id
    try:
        return await check_message(subject_id=member_id, text=body.text, sender=body.sender)
    except ValueError as exc:  # mesajele noastre, fără textul primit
        raise HTTPException(status_code=status.HTTP_422_UNPROCESSABLE_ENTITY, detail=str(exc)) from exc
    except Exception as exc:  # noqa: BLE001 - orice altă eroare: 503, fără text în log
        logger.error("check.failed member=%s error=%s", member_id, type(exc).__name__)
        raise HTTPException(status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                            detail=_CHECK_UNAVAILABLE) from exc


# ------------------------------------------------------- registrul de conexiuni


@dataclass(frozen=True)
class _ActiveCall:
    session: CallSession
    stt: SttSession
    pump: asyncio.Task[None]
    started: float


class _Connection:
    """O conexiune WebSocket a unui membru; trimiterile sunt serializate."""

    def __init__(self, websocket: WebSocket, member_id: str, token: str) -> None:
        self.ws = websocket
        self.member_id = member_id
        self.token = token  # doar în memorie, ca tokenul să poată fi reverificat (revocare)
        self.conn_id = uuid.uuid4().hex[:12]
        self.alive = True
        self.listen_only = False
        self.call: _ActiveCall | None = None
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
        self._by_member: dict[str, frozenset[_Connection]] = {}

    def connections(self, member_id: str) -> frozenset[_Connection]:
        return self._by_member.get(member_id, frozenset())

    def add(self, conn: _Connection) -> int:
        updated = self.connections(conn.member_id) | {conn}
        self._by_member = {**self._by_member, conn.member_id: updated}
        return len(updated)

    def remove(self, conn: _Connection) -> int:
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


@lru_cache(maxsize=1)
def _engine() -> SttEngine:
    return make_stt()


# ------------------------------------------------------------ autentificarea


def _bearer(header: str | None) -> str | None:
    if not header:
        return None
    scheme, _, token = header.strip().partition(" ")
    return token.strip() if scheme.lower() == "bearer" and token.strip() else None


def _member_id_for(token: str) -> str | None:
    with session_scope() as db:
        member = get_member_from_token(db, token)
        return member.id if member is not None else None


# Un dispozitiv revocat (de ex. la coduri noi de invitație) nu rămâne conectat: tokenul se
# reverifică la fiecare apel nou și periodic; nicio conexiune nu trăiește mai mult de 4 ore.
REVALIDATE_EVERY_S = 60
MAX_CONNECTION_S = 4 * 3600


async def _token_still_valid(conn: _Connection) -> bool:
    return await run_in_threadpool(_member_id_for, conn.token) == conn.member_id


async def _watch(conn: _Connection) -> None:
    started = time.monotonic()
    while conn.alive:
        await asyncio.sleep(REVALIDATE_EVERY_S)
        expired = time.monotonic() - started > MAX_CONNECTION_S
        try:
            valid = not expired and await _token_still_valid(conn)
        except Exception as exc:  # noqa: BLE001 - baza indisponibilă o clipă: nu tăiem apelul
            logger.warning("call_ws.revalidate_failed conn=%s error=%s", conn.conn_id,
                           type(exc).__name__)
            continue
        if not valid:
            logger.info("call_ws.revoked member=%s conn=%s reason=%s", conn.member_id,
                        conn.conn_id, "max_lifetime" if expired else "token")
            await _close(conn, CLOSE_UNAUTHORIZED)  # bucla de citire se oprește și curăță
            return


# ------------------------------------------------------------- apelul (F1)


async def _close(conn: _Connection, code: int) -> None:
    conn.alive = False
    with contextlib.suppress(Exception):
        await conn.ws.close(code=code)


async def _end_call(conn: _Connection, reason: str) -> None:
    call, conn.call = conn.call, None
    if call is None:
        return
    if call.pump is not asyncio.current_task() and not call.pump.done():
        call.pump.cancel()
        with contextlib.suppress(asyncio.CancelledError, Exception):
            await call.pump
    try:
        await call.stt.close()
    except Exception as exc:  # noqa: BLE001 - închiderea continuă cu memoria
        logger.warning("call_ws.stt_close_failed call=%s error=%s", call.session.session_id,
                       type(exc).__name__)
    await call.session.close(reason)
    logger.info("call_ws.call_ended member=%s conn=%s call=%s reason=%s duration_ms=%d "
                "audio_bytes=%d", conn.member_id, conn.conn_id, call.session.session_id, reason,
                int((time.monotonic() - call.started) * 1000), conn.audio_bytes)


async def _pump(conn: _Connection, stt: SttSession, session: CallSession) -> None:
    """Replicile finale de la transcriere → lanțul. O eroare a furnizorului închide cu 4503."""
    try:
        async for segment in stt.segments():
            if segment.is_final:
                await session.on_segment(segment.speaker, segment.text)
    except SttError as exc:
        logger.warning("call_ws.stt_failed call=%s code=%s", session.session_id, exc.code)
        await _close(conn, CLOSE_STT_UNAVAILABLE)  # bucla de citire se oprește și curăță


async def _start_call(conn: _Connection, frame: WsCallStarted, scenario: str | None) -> bool:
    if not await _token_still_valid(conn):
        logger.info("call_ws.revoked member=%s conn=%s reason=token", conn.member_id, conn.conn_id)
        await _close(conn, CLOSE_UNAUTHORIZED)
        return False
    if conn.call is not None:
        await _end_call(conn, "restarted")
    fake = settings.stt_provider == "fake"
    try:
        stt = await _engine().start_session(scenario=scenario if fake else None)
    except SttError as exc:
        logger.warning("call_ws.stt_unavailable member=%s conn=%s provider=%s code=%s",
                       conn.member_id, conn.conn_id, settings.stt_provider, exc.code)
        await _close(conn, CLOSE_STT_UNAVAILABLE)
        return False
    member_id = conn.member_id

    async def send(message: BaseModel) -> None:
        await registry.broadcast(member_id, message)

    session = CallSession(member_id, send, unknown_number=frame.unknown_number)
    pump = asyncio.create_task(_pump(conn, stt, session), name=f"stt-{session.session_id[:8]}")
    conn.audio_bytes = 0
    conn.call = _ActiveCall(session=session, stt=stt, pump=pump, started=time.monotonic())
    logger.info("call_ws.call_started member=%s conn=%s call=%s provider=%s unknown_number=%s "
                "scripted_lines=%d", member_id, conn.conn_id, session.session_id,
                settings.stt_provider, frame.unknown_number,
                stt.scripted_lines if isinstance(stt, FakeSttSession) else 0)
    return True


def _call_owners(conn: _Connection) -> list[_Connection]:
    """Apelul acestei conexiuni; altfel apelurile celorlalte conexiuni ale membrului
    (telefonul în `listen` poate trimite `app_foreground`/`call_ended` pentru apelul
    ascultat de laptop)."""
    if conn.call is not None:
        return [conn]
    return [c for c in registry.connections(conn.member_id) if c.call is not None]


def _ignored(conn: _Connection, reason: str) -> None:
    conn.ignored_frames += 1
    logger.info("call_ws.frame_ignored conn=%s reason=%s", conn.conn_id, reason)


def _load_json(raw: str) -> dict[str, object] | None:
    if len(raw) > MAX_TEXT_FRAME_CHARS:
        return None
    try:
        data = json.loads(raw)
    except ValueError:
        return None
    return data if isinstance(data, dict) else None


def _parse_frame(conn: _Connection, raw: str) -> tuple[BaseModel, str | None] | None:
    """Cadrul validat și, doar la `call_started`, scenariul cerut.

    `scenario` nu e în contract (WsCallStarted interzice câmpuri în plus): se scoate înainte
    de validare și contează doar cu STT_PROVIDER=fake (scripts/fake_call.py, laptopul).
    """
    data = _load_json(raw)
    if data is None:
        _ignored(conn, "json")
        return None
    kind = data.get("type")
    model = _FRAMES.get(kind) if isinstance(kind, str) else None
    if model is None:
        _ignored(conn, "unknown_type")
        return None
    scenario: str | None = None
    if kind == "call_started":
        requested = data.get("scenario")
        scenario = requested if isinstance(requested, str) else None
        data = {k: v for k, v in data.items() if k != "scenario"}
    try:
        return model.model_validate(data), scenario
    except ValidationError:
        _ignored(conn, "schema")
        return None


async def _on_text(conn: _Connection, raw: str) -> bool:
    parsed = _parse_frame(conn, raw)
    if parsed is None:
        return True
    frame, scenario = parsed
    if isinstance(frame, WsCallStarted):
        return await _start_call(conn, frame, scenario)
    if isinstance(frame, WsAppForeground):
        for owner in _call_owners(conn):
            if owner.call is not None:
                await owner.call.session.on_app_foreground(frame.category)
    elif isinstance(frame, WsCallEnded):
        for owner in _call_owners(conn):
            await _end_call(owner, "call_ended")
    elif isinstance(frame, WsListen):
        conn.listen_only = True
        logger.info("call_ws.listen member=%s conn=%s", conn.member_id, conn.conn_id)
    elif isinstance(frame, WsSegment):
        call = conn.call
        if settings.stt_provider != "fake" or call is None or not isinstance(call.stt, FakeSttSession):
            conn.ignored_frames += 1
            logger.info("call_ws.frame_ignored conn=%s reason=segment_not_accepted", conn.conn_id)
        else:
            call.stt.inject(frame.speaker, frame.text)
    return True


async def _on_audio(conn: _Connection, data: bytes) -> bool:
    call = conn.call
    if call is None or len(data) > MAX_AUDIO_FRAME_BYTES:
        conn.ignored_frames += 1
        return True
    try:
        await call.stt.feed(data)
    except SttError as exc:
        logger.warning("call_ws.stt_failed call=%s code=%s", call.session.session_id, exc.code)
        await _end_call(conn, "stt_failed")
        await _close(conn, CLOSE_STT_UNAVAILABLE)
        return False
    conn.audio_bytes += len(data)
    return True


async def _receive_loop(conn: _Connection) -> None:
    while True:
        message = await conn.ws.receive()
        if message.get("type") == "websocket.disconnect":
            return
        data, text = message.get("bytes"), message.get("text")
        keep_going = True
        if data is not None:
            keep_going = await _on_audio(conn, data)
        elif text is not None:
            keep_going = await _on_text(conn, text)
        if not keep_going:
            return


@router.websocket("/companion/call")
async def companion_call(websocket: WebSocket) -> None:
    token = _bearer(websocket.headers.get("authorization"))
    try:
        member_id = await run_in_threadpool(_member_id_for, token) if token else None
    except Exception as exc:  # noqa: BLE001 - baza de date indisponibilă
        logger.error("call_ws.auth_failed error=%s", type(exc).__name__)
        await websocket.accept()
        await websocket.close(code=CLOSE_SERVER_ERROR)
        return
    await websocket.accept()  # acceptăm întâi, ca telefonul să primească exact codul 4401
    if member_id is None:
        logger.info("call_ws.rejected reason=unauthorized")
        await websocket.close(code=CLOSE_UNAUTHORIZED)
        return
    conn = _Connection(websocket, member_id, token or "")
    logger.info("call_ws.connected member=%s conn=%s connections=%d", member_id, conn.conn_id,
                registry.add(conn))
    watchdog = asyncio.create_task(_watch(conn), name=f"ws-watch-{conn.conn_id}")
    try:
        await _receive_loop(conn)
    except Exception as exc:  # noqa: BLE001 - granița conexiunii: curățăm oricum
        logger.error("call_ws.failed member=%s conn=%s error=%s", member_id, conn.conn_id,
                     type(exc).__name__)
    finally:
        conn.alive = False
        watchdog.cancel()
        await _end_call(conn, "disconnect")
        remaining = registry.remove(conn)
        logger.info("call_ws.disconnected member=%s conn=%s listen_only=%s ignored_frames=%d "
                    "connections=%d", member_id, conn.conn_id, conn.listen_only,
                    conn.ignored_frames, remaining)
