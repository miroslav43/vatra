"""Transcrierea apelului în flux, în spatele unei singure funcții: `make_stt()`.

`STT_PROVIDER` alege implementarea: `fake` | `speechmatics` | `assemblyai` | `whisper_local`.
Fiecare apel are o sesiune proprie (`SttSession`): `feed(pcm)` primește sunetul (PCM s16le,
16 kHz, mono), `segments()` dă replicile transcrise, `close()` închide tot.

Reguli:
- sunetul stă doar în memorie, cât se transcrie; nu se scrie nicăieri;
- textul nu apare niciodată în loguri sau în mesaje de eroare (`Segment` are un repr fără text);
- SDK-urile furnizorilor se importă leneș, la pornirea sesiunii: imaginea fără ele pornește
  cu `fake`, iar furnizorul cerut fără cheie sau fără SDK dă `SttError` la pornirea sesiunii;
- doar segmentele finale (`is_final=True`) intră în lanțul agenților.

Variabile de mediu în afara `config.py` (înghețat), toate opționale și fără secrete:
`STT_URL` (adresa furnizorului ales), `STT_LANGUAGE` (implicit `ro`), `STT_MODEL`
(Speechmatics: `enhanced`; AssemblyAI: modelul de streaming; whisper_local: `small`).
"""

from __future__ import annotations

import asyncio
import os
import re
from collections.abc import AsyncIterator
from dataclasses import dataclass, field
from typing import Literal, Protocol

from app.config import settings

Speaker = Literal["other", "elder", "unknown"]

SAMPLE_RATE = 16_000
BYTES_PER_SECOND = SAMPLE_RATE * 2  # s16le, mono
PROVIDERS: tuple[str, ...] = ("fake", "speechmatics", "assemblyai", "whisper_local")

# Capătul unei propoziții: . ! ? … urmat de spațiu sau de final („2.000” nu închide propoziția).
_SENTENCE_END = re.compile(r"[.!?…]+[\"”»)]*(?=\s|$)")
_SPACES = re.compile(r"\s+")
MAX_PENDING_CHARS = 400  # un text fără punctuație nu așteaptă la nesfârșit


class SttError(RuntimeError):
    """Transcrierea nu poate porni sau s-a oprit. `code` se poate loga; mesajul e pentru om."""

    def __init__(self, code: str, message: str) -> None:
        super().__init__(message)
        self.code = code


@dataclass(frozen=True)
class Segment:
    speaker: Speaker
    text: str = field(repr=False)
    is_final: bool

    def __repr__(self) -> str:
        return f"Segment(speaker={self.speaker}, chars={len(self.text)}, is_final={self.is_final})"


class SttSession(Protocol):
    async def feed(self, pcm: bytes) -> None: ...

    def segments(self) -> AsyncIterator[Segment]: ...

    async def close(self) -> None: ...


class SttEngine(Protocol):
    name: str

    async def start_session(self, *, scenario: str | None = None) -> SttSession:
        """Pornește o sesiune pentru un apel; `scenario` contează doar pentru `fake`."""
        ...


@dataclass(frozen=True)
class SttOptions:
    provider: str
    api_key: str | None = field(repr=False)
    url: str | None
    language: str
    model: str | None


def stt_options() -> SttOptions:
    return SttOptions(
        provider=settings.stt_provider,
        api_key=settings.stt_api_key,
        url=os.environ.get("STT_URL") or None,
        language=(os.environ.get("STT_LANGUAGE") or "ro").strip(),
        model=os.environ.get("STT_MODEL") or None,
    )


def make_stt(options: SttOptions | None = None) -> SttEngine:
    """Implementarea aleasă de STT_PROVIDER. Nu importă niciun SDK de furnizor."""
    opts = options or stt_options()
    if opts.provider == "fake":
        from app.stt.fake import FakeSttEngine

        return FakeSttEngine()
    if opts.provider == "speechmatics":
        from app.stt.speechmatics_rt import SpeechmaticsEngine

        return SpeechmaticsEngine(opts)
    if opts.provider == "assemblyai":
        from app.stt.assemblyai_rt import AssemblyAiEngine

        return AssemblyAiEngine(opts)
    if opts.provider == "whisper_local":
        from app.stt.whisper_local import WhisperLocalEngine

        return WhisperLocalEngine(opts)
    raise SttError(
        "unknown_provider",
        f"STT_PROVIDER necunoscut: {opts.provider!r}. Valori permise: {', '.join(PROVIDERS)}.",
    )


def warm_up(options: SttOptions | None = None) -> None:
    """Pregătește furnizorul la pornirea serverului. Doar whisper_local are ceva de pregătit
    (modelul local); furnizorii din cloud se conectează la fiecare apel."""
    opts = options or stt_options()
    if opts.provider == "whisper_local":
        from app.stt.whisper_local import preload

        preload(opts)


def require_key(options: SttOptions, provider_label: str) -> str:
    if not options.api_key:
        raise SttError(
            "missing_key",
            f"STT_PROVIDER={options.provider}, dar STT_API_KEY lipsește. Pune cheia {provider_label} "
            "în infra/.env sau pornește cu STT_PROVIDER=fake.",
        )
    return options.api_key


def missing_sdk(package: str) -> SttError:
    return SttError(
        "missing_sdk",
        f"Pachetul {package} lipsește. Instalează-l cu: pip install -r requirements-stt.txt "
        "(sau pornește cu STT_PROVIDER=fake).",
    )


def split_sentences(pending: str, fragment: str) -> tuple[list[str], str]:
    """Lipește fragmentul la textul în așteptare; întoarce propozițiile complete și restul.

    Furnizorii în flux dau textul final pe bucăți de câteva cuvinte; o replică întreagă
    („mutați banii într-un cont sigur”) ajunge astfel într-un singur segment.
    """
    text = _SPACES.sub(" ", f"{pending} {fragment}").strip()
    complete: list[str] = []
    start = 0
    for match in _SENTENCE_END.finditer(text):
        sentence = text[start : match.end()].strip()
        if sentence:
            complete.append(sentence)
        start = match.end()
    rest = text[start:].strip()
    if len(rest) > MAX_PENDING_CHARS:
        return [*complete, rest], ""
    return complete, rest


_END = object()


class QueuedSession:
    """Baza sesiunilor: segmentele trec printr-o coadă internă, citită de `segments()`.

    O eroare a furnizorului (`_fail`) ajunge la cititor ca `SttError`; `close()` termină
    iterația. Coada ține doar replici scurte, cât timp lanțul nu le-a preluat.
    """

    def __init__(self) -> None:
        self._queue: asyncio.Queue[object] = asyncio.Queue()
        self._closed = False

    @property
    def closed(self) -> bool:
        return self._closed

    def _emit(self, segment: Segment) -> None:
        if not self._closed and segment.text.strip():
            self._queue.put_nowait(segment)

    def _fail(self, error: SttError) -> None:
        if not self._closed:
            self._queue.put_nowait(error)

    async def segments(self) -> AsyncIterator[Segment]:
        while True:
            item = await self._queue.get()
            if item is _END:
                return
            if isinstance(item, SttError):
                raise item
            if isinstance(item, Segment):
                yield item

    async def close(self) -> None:
        if self._closed:
            return
        self._closed = True
        self._queue.put_nowait(_END)
