"""Speechmatics real-time (`STT_PROVIDER=speechmatics`), furnizorul principal.

După docs/research/stt-ro.md și sursa SDK-ului `speechmatics-rt` 1.3.0: `AsyncClient`,
`TranscriptionConfig(language="ro", model="enhanced", max_delay=2.0)`, sunet
`AudioFormat(PCM_S16LE, sample_rate=16000)` (implicitul SDK este 44,1 kHz, deci se dă explicit).

- Doar textele finale (`AddTranscript`) devin segmente; parțialele sunt oprite.
- Finalele vin pe bucăți de câteva cuvinte: se lipesc până la capătul propoziției,
  la `EndOfUtterance` (după ~0,8 s de liniște) sau după `FLUSH_AFTER_S` fără text nou.
- Vorbitorul este `unknown`: pe difuzor, diarizarea nu spune care voce e a bunicii (de măsurat în S5).
- SDK-ul loghează mesajele primite (cu tot cu transcriere) la DEBUG: loggerul lui stă pe WARNING.
"""

from __future__ import annotations

import asyncio
import contextlib
import logging
from types import ModuleType
from typing import Any

from app.stt.client import (
    BYTES_PER_SECOND,
    SAMPLE_RATE,
    QueuedSession,
    Segment,
    SttError,
    SttOptions,
    missing_sdk,
    require_key,
    split_sentences,
)

logger = logging.getLogger("vatra.stt.speechmatics")

DEFAULT_MODEL = "enhanced"
MAX_DELAY_S = 2.0  # finalele vin la cel mult ~2 s după replică (~1% acuratețe pierdută)
END_OF_UTTERANCE_SILENCE_S = 0.8
FLUSH_AFTER_S = 1.5
START_TIMEOUT_S = 8.0
CLOSE_TIMEOUT_S = 3.0
CHUNK_BYTES = BYTES_PER_SECOND // 10  # 100 ms


def _quiet_sdk_logs() -> None:
    logging.getLogger("speechmatics").setLevel(logging.WARNING)


class SpeechmaticsSession(QueuedSession):
    def __init__(self, sm: ModuleType, options: SttOptions, api_key: str) -> None:
        super().__init__()
        self._client = sm.AsyncClient(api_key=api_key, url=options.url)
        self._config = sm.TranscriptionConfig(
            language=options.language,
            model=options.model or DEFAULT_MODEL,
            enable_partials=False,
            max_delay=MAX_DELAY_S,
            conversation_config=sm.ConversationConfig(
                end_of_utterance_silence_trigger=END_OF_UTTERANCE_SILENCE_S
            ),
        )
        self._format = sm.AudioFormat(
            encoding=sm.AudioEncoding.PCM_S16LE, sample_rate=SAMPLE_RATE, chunk_size=CHUNK_BYTES
        )
        self._pending = ""
        self._flush_task: asyncio.Task[None] | None = None
        self._client.on(sm.ServerMessageType.ADD_TRANSCRIPT, self._on_final)
        self._client.on(sm.ServerMessageType.END_OF_UTTERANCE, self._on_end_of_utterance)
        self._client.on(sm.ServerMessageType.ERROR, self._on_error)

    async def start(self) -> None:
        try:
            await asyncio.wait_for(
                self._client.start_session(
                    transcription_config=self._config, audio_format=self._format
                ),
                timeout=START_TIMEOUT_S,
            )
        except Exception as exc:  # noqa: BLE001 - orice eșec la pornire devine SttError
            with contextlib.suppress(Exception):
                await self._client.close()
            logger.warning("stt.start_failed provider=speechmatics error=%s", type(exc).__name__)
            raise SttError("connect_failed", "Nu m-am putut conecta la Speechmatics.") from exc

    # --- handler-ele SDK-ului sunt sincrone și rulează în bucla asyncio

    def _on_final(self, message: dict[str, Any]) -> None:
        metadata = message.get("metadata") or {}
        fragment = metadata.get("transcript") if isinstance(metadata, dict) else None
        if not isinstance(fragment, str) or not fragment.strip():
            return
        complete, self._pending = split_sentences(self._pending, fragment)
        for sentence in complete:
            self._emit(Segment(speaker="unknown", text=sentence, is_final=True))
        self._arm_flush()

    def _on_end_of_utterance(self, _message: dict[str, Any]) -> None:
        self._flush()

    def _on_error(self, _message: dict[str, Any]) -> None:
        self._fail(SttError("provider_error", "Speechmatics a oprit transcrierea."))

    def _flush(self) -> None:
        pending, self._pending = self._pending, ""
        if pending:
            self._emit(Segment(speaker="unknown", text=pending, is_final=True))

    def _arm_flush(self) -> None:
        if self._flush_task is not None and not self._flush_task.done():
            self._flush_task.cancel()
        if self._pending and not self.closed:
            self._flush_task = asyncio.create_task(self._flush_later(), name="speechmatics-flush")

    async def _flush_later(self) -> None:
        await asyncio.sleep(FLUSH_AFTER_S)
        self._flush()

    # --- interfața SttSession

    async def feed(self, pcm: bytes) -> None:
        if self.closed or not pcm:
            return
        try:
            await self._client.send_audio(bytes(pcm))
        except Exception as exc:  # noqa: BLE001 - conexiunea căzută oprește transcrierea
            raise SttError("provider_closed", "Conexiunea cu Speechmatics s-a întrerupt.") from exc

    async def close(self) -> None:
        if self.closed:
            return
        if self._flush_task is not None and not self._flush_task.done():
            self._flush_task.cancel()
        self._pending = ""
        # close() (nu stop_session()): după call_ended nu mai așteptăm restul transcrierii
        with contextlib.suppress(Exception):
            await asyncio.wait_for(self._client.close(), timeout=CLOSE_TIMEOUT_S)
        await super().close()


class SpeechmaticsEngine:
    name = "speechmatics"

    def __init__(self, options: SttOptions) -> None:
        self._options = options

    async def start_session(self, *, scenario: str | None = None) -> SpeechmaticsSession:
        api_key = require_key(self._options, "Speechmatics")
        try:
            from speechmatics import rt as sm  # import leneș: SDK-ul e opțional
        except ImportError as exc:
            raise missing_sdk("speechmatics-rt") from exc
        _quiet_sdk_logs()
        session = SpeechmaticsSession(sm, self._options, api_key)
        await session.start()
        return session
