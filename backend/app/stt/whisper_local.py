"""faster-whisper local (`STT_PROVIDER=whisper_local`), planul C: fără rețea și fără cont.

Whisper nu face streaming: sunetul se adună în ferestre de ~4 s, fiecare fereastră se
transcrie într-un fir separat (`asyncio.to_thread`), iar textul ei devine un segment final.
Modelul (`STT_MODEL`, implicit `small`, CPU, int8) se încarcă o singură dată pe proces;
prima pornire îl descarcă. Dacă transcrierea rămâne în urmă, se păstrează doar ultimele
`MAX_QUEUED_WINDOWS` ferestre (cele vechi se aruncă, cu un contor în log).
Sunetul stă în memorie doar cât se transcrie fereastra.
"""

from __future__ import annotations

import asyncio
import logging
from functools import lru_cache
from types import ModuleType
from typing import Any

from app.stt.client import (
    BYTES_PER_SECOND,
    QueuedSession,
    Segment,
    SttError,
    SttOptions,
    missing_sdk,
)

logger = logging.getLogger("vatra.stt.whisper")

DEFAULT_MODEL = "small"
WINDOW_S = 4.0
WINDOW_BYTES = int(WINDOW_S * BYTES_PER_SECOND)
MIN_TAIL_BYTES = BYTES_PER_SECOND  # sub 1 s, restul de la final nu se mai transcrie
MAX_QUEUED_WINDOWS = 3


@lru_cache(maxsize=2)
def _load_model(size: str) -> Any:
    from faster_whisper import WhisperModel

    return WhisperModel(size, device="cpu", compute_type="int8")


def _transcribe(model: Any, np: ModuleType, pcm: bytes, language: str) -> str:
    audio = np.frombuffer(pcm, dtype=np.int16).astype(np.float32) / 32768.0
    parts, _info = model.transcribe(
        audio, language=language, beam_size=1, vad_filter=True, condition_on_previous_text=False
    )
    return " ".join(part.text.strip() for part in parts).strip()


class WhisperLocalSession(QueuedSession):
    def __init__(self, model: Any, np: ModuleType, language: str) -> None:
        super().__init__()
        self._model = model
        self._np = np
        self._language = language
        self._buffer = bytearray()
        self._windows: asyncio.Queue[bytes] = asyncio.Queue(maxsize=MAX_QUEUED_WINDOWS)
        self._worker: asyncio.Task[None] | None = None
        self._dropped = 0

    def start(self) -> None:
        self._worker = asyncio.create_task(self._run(), name="whisper-worker")

    async def _run(self) -> None:
        while not self.closed:
            window = await self._windows.get()
            try:
                text = await asyncio.to_thread(
                    _transcribe, self._model, self._np, window, self._language
                )
            except Exception as exc:  # noqa: BLE001 - modelul local a eșuat: oprim transcrierea
                logger.warning("stt.transcribe_failed provider=whisper_local error=%s",
                               type(exc).__name__)
                self._fail(SttError("transcribe_failed", "Transcrierea locală a eșuat."))
                return
            if text:
                self._emit(Segment(speaker="unknown", text=text, is_final=True))

    def _enqueue(self, window: bytes) -> None:
        if self._windows.full():
            self._windows.get_nowait()  # rămânem în urmă: fereastra cea mai veche se aruncă
            self._dropped += 1
        self._windows.put_nowait(window)

    async def feed(self, pcm: bytes) -> None:
        if self.closed or not pcm:
            return
        self._buffer.extend(pcm)
        while len(self._buffer) >= WINDOW_BYTES:
            window = bytes(self._buffer[:WINDOW_BYTES])
            del self._buffer[:WINDOW_BYTES]
            self._enqueue(window)

    async def close(self) -> None:
        if self.closed:
            return
        self._buffer.clear()
        if self._worker is not None and not self._worker.done():
            self._worker.cancel()
            try:
                await self._worker
            except asyncio.CancelledError:
                pass
        if self._dropped:
            logger.info("stt.windows_dropped provider=whisper_local count=%d", self._dropped)
        await super().close()


def preload(options: SttOptions) -> None:
    """Încarcă (și la prima pornire descarcă) modelul înainte ca serverul să primească apeluri.

    Fără asta, primul apel ar aștepta descărcarea (~0,5 GB) și conexiunea ar cădea.
    O eroare aici nu oprește serverul: sesiunile de apel vor închide atunci cu 4503.
    """
    try:
        import faster_whisper  # noqa: F401
    except ImportError:
        logger.warning("stt.preload_skipped provider=whisper_local reason=missing_sdk")
        return
    size = options.model or DEFAULT_MODEL
    try:
        _load_model(size)
    except Exception as exc:  # noqa: BLE001 - descărcarea sau încărcarea a eșuat
        logger.warning("stt.preload_failed provider=whisper_local error=%s", type(exc).__name__)
        return
    logger.info("stt.preloaded provider=whisper_local model=%s", size)


class WhisperLocalEngine:
    name = "whisper_local"

    def __init__(self, options: SttOptions) -> None:
        self._options = options

    async def start_session(self, *, scenario: str | None = None) -> WhisperLocalSession:
        try:  # import leneș: faster-whisper și numpy sunt opționale
            import numpy as np
            import faster_whisper  # noqa: F401
        except ImportError as exc:
            raise missing_sdk("faster-whisper") from exc
        size = self._options.model or DEFAULT_MODEL
        try:
            model = await asyncio.to_thread(_load_model, size)
        except Exception as exc:  # noqa: BLE001 - modelul lipsă sau descărcarea eșuată
            logger.warning("stt.model_failed provider=whisper_local error=%s", type(exc).__name__)
            raise SttError("model_failed", f"Modelul Whisper {size!r} nu s-a putut încărca.") from exc
        session = WhisperLocalSession(model, np, self._options.language)
        session.start()
        return session
