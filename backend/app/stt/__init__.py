"""Transcrierea apelului (STT): o sesiune pe apel, aleasă de `STT_PROVIDER`.

Furnizorii: `fake` (replici regizate din seed/scenarios/calls), `speechmatics` (principal),
`assemblyai` (rezervă), `whisper_local` (fără rețea, planul C). Vezi `client.py`.
"""

from app.stt.client import (
    PROVIDERS,
    Segment,
    Speaker,
    SttEngine,
    SttError,
    SttOptions,
    SttSession,
    make_stt,
    stt_options,
)

__all__ = [
    "PROVIDERS",
    "Segment",
    "Speaker",
    "SttEngine",
    "SttError",
    "SttOptions",
    "SttSession",
    "make_stt",
    "stt_options",
]
