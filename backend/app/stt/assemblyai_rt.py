"""AssemblyAI streaming v3 (`STT_PROVIDER=assemblyai`), rezerva, pe WebSocket brut.

După docs/research/stt-ro.md: `wss://streaming.assemblyai.com/v3/ws`, cheia în antetul
`Authorization`, sunet binar PCM s16le la 16 kHz, mesajele `Begin`, `Turn`, `Termination`.
- Modelul se dă explicit (`speech_model`), fiindcă implicitul serverului nu are româna.
- `Turn` cu `end_of_turn: true` este textul final al replicii; celelalte `Turn` sunt parțiale
  și se ignoră.
- Sesiunea se închide explicit cu `{"type": "Terminate"}`: se facturează timpul în care
  conexiunea stă deschisă, nu sunetul trimis.
- Cadrele trimise au între 100 ms și 1 s (AssemblyAI cere 50–1000 ms).
"""

from __future__ import annotations

import asyncio
import contextlib
import json
import logging
from typing import Any
from urllib.parse import urlencode

from app.stt.client import (
    BYTES_PER_SECOND,
    SAMPLE_RATE,
    QueuedSession,
    Segment,
    SttError,
    SttOptions,
    missing_sdk,
    require_key,
)

logger = logging.getLogger("vatra.stt.assemblyai")
# Loggerul conexiunii: la DEBUG, `websockets` ar scrie cadrele (cu transcrierea) în log.
_WS_LOGGER = logging.getLogger("vatra.stt.assemblyai.ws")
_WS_LOGGER.setLevel(logging.WARNING)

DEFAULT_URL = "wss://streaming.assemblyai.com/v3/ws"
DEFAULT_MODEL = "assemblyai-stt-3-7-realtime-agent"  # are `ro` în lista de streaming
MIN_CHUNK_BYTES = BYTES_PER_SECOND // 10  # 100 ms
MAX_CHUNK_BYTES = BYTES_PER_SECOND  # 1 s
START_TIMEOUT_S = 8.0
TERMINATE_TIMEOUT_S = 2.0


def _session_url(options: SttOptions) -> str:
    query = urlencode({
        "sample_rate": SAMPLE_RATE,
        "encoding": "pcm_s16le",
        "speech_model": options.model or DEFAULT_MODEL,
    })
    return f"{options.url or DEFAULT_URL}?{query}"


def _parse(raw: str | bytes) -> dict[str, Any] | None:
    if isinstance(raw, bytes):
        return None
    try:
        message = json.loads(raw)
    except ValueError:
        return None
    return message if isinstance(message, dict) else None


class AssemblyAiSession(QueuedSession):
    def __init__(self, connect: Any, closed_error: type[Exception], url: str, api_key: str) -> None:
        super().__init__()
        self._connect = connect
        self._closed_error = closed_error
        self._url = url
        self._api_key = api_key
        self._ws: Any = None
        self._reader: asyncio.Task[None] | None = None
        self._pending = bytearray()
        self._terminating = False

    async def start(self) -> None:
        try:
            self._ws = await self._connect(
                self._url,
                additional_headers={"Authorization": self._api_key},
                open_timeout=START_TIMEOUT_S,
                logger=_WS_LOGGER,
            )
            begin = _parse(await asyncio.wait_for(self._ws.recv(), timeout=START_TIMEOUT_S))
            if not begin or begin.get("type") != "Begin":
                # ex. {"type":"Error","error_code":1008,...} la o cheie greșită; logăm doar codul
                code = begin.get("error_code") if begin else None
                logger.warning("stt.refused provider=assemblyai error_code=%s", code)
                raise SttError("connect_failed", "AssemblyAI nu a pornit sesiunea.")
        except Exception as exc:  # noqa: BLE001 - orice eșec la pornire devine SttError
            await self._drop_connection()
            logger.warning("stt.start_failed provider=assemblyai error=%s", type(exc).__name__)
            raise SttError("connect_failed", "Nu m-am putut conecta la AssemblyAI.") from exc
        self._reader = asyncio.create_task(self._read(), name="assemblyai-reader")

    async def _read(self) -> None:
        try:
            async for raw in self._ws:
                message = _parse(raw)
                if message is None:
                    continue
                kind = message.get("type")
                if kind == "Turn" and message.get("end_of_turn") is True:
                    text = message.get("transcript")
                    if isinstance(text, str) and text.strip():
                        self._emit(Segment(speaker="unknown", text=text.strip(), is_final=True))
                elif kind == "Termination":
                    return
                elif kind == "Error":
                    logger.warning("stt.provider_error provider=assemblyai error_code=%s",
                                   message.get("error_code"))
                    break
        except self._closed_error:
            pass
        except Exception as exc:  # noqa: BLE001 - o eroare de citire oprește transcrierea
            logger.warning("stt.read_failed provider=assemblyai error=%s", type(exc).__name__)
        if not self._terminating:
            self._fail(SttError("provider_closed", "AssemblyAI a închis conexiunea."))

    async def _send(self, chunk: bytes) -> None:
        try:
            await self._ws.send(chunk)
        except Exception as exc:  # noqa: BLE001 - conexiunea căzută oprește transcrierea
            raise SttError("provider_closed", "Conexiunea cu AssemblyAI s-a întrerupt.") from exc

    async def feed(self, pcm: bytes) -> None:
        if self.closed or self._terminating or not pcm:
            return
        self._pending.extend(pcm)
        while len(self._pending) >= MIN_CHUNK_BYTES:
            size = min(len(self._pending), MAX_CHUNK_BYTES)
            chunk = bytes(self._pending[:size])
            del self._pending[:size]
            await self._send(chunk)

    async def _drop_connection(self) -> None:
        if self._ws is not None:
            with contextlib.suppress(Exception):
                await self._ws.close()

    async def close(self) -> None:
        if self.closed:
            return
        self._terminating = True
        self._pending.clear()
        if self._ws is not None:
            with contextlib.suppress(Exception):
                await self._ws.send(json.dumps({"type": "Terminate"}))
        if self._reader is not None:
            with contextlib.suppress(Exception, asyncio.CancelledError):
                await asyncio.wait_for(self._reader, timeout=TERMINATE_TIMEOUT_S)
        await self._drop_connection()
        await super().close()


class AssemblyAiEngine:
    name = "assemblyai"

    def __init__(self, options: SttOptions) -> None:
        self._options = options

    async def start_session(self, *, scenario: str | None = None) -> AssemblyAiSession:
        api_key = require_key(self._options, "AssemblyAI")
        try:  # import leneș: clientul WebSocket nu e cerut de imaginea de bază
            from websockets.asyncio.client import connect
            from websockets.exceptions import ConnectionClosed
        except ImportError as exc:
            raise missing_sdk("websockets>=13") from exc
        session = AssemblyAiSession(connect, ConnectionClosed, _session_url(self._options), api_key)
        await session.start()
        return session
