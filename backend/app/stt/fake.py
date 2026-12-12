"""Transcrierea simulată (`STT_PROVIDER=fake`): replici regizate, cu timpii lor reali.

La pornirea apelului redă `seed/scenarios/calls/<scenariu>.json` (`[{t, speaker, text}]`),
respectând `t` (secunde de la pornire). Scenariul vine din `DEMO_CALL_SCENARIO` sau, doar
în acest mod, din cadrul de pornire; `"none"` înseamnă fără redare (replicile vin ca
cadre text `segment`, de la `scripts/fake_call.py --segments` sau de la laptop).

Sunetul primit se numără și se aruncă: nu se păstrează nimic din el.
"""

from __future__ import annotations

import asyncio
import json
import re
from pathlib import Path

from pydantic import BaseModel, ConfigDict, Field, TypeAdapter, ValidationError

from app.config import settings
from app.stt.client import QueuedSession, Segment, Speaker, SttError

SCENARIOS_DIR = Path(__file__).resolve().parents[2] / "seed" / "scenarios" / "calls"
NO_REPLAY = "none"
_NAME_RE = re.compile(r"^[a-z0-9_]{1,64}$")
MAX_LINE_T = 600.0  # un apel regizat nu durează mai mult de 10 minute


class ScenarioLine(BaseModel):
    model_config = ConfigDict(extra="forbid")
    t: float = Field(ge=0.0, le=MAX_LINE_T)
    speaker: Speaker
    text: str = Field(min_length=1, max_length=1000)


_LINES = TypeAdapter(list[ScenarioLine])


def load_scenario(name: str) -> tuple[ScenarioLine, ...]:
    """Replicile scenariului, ordonate după `t`. Numele e validat (fără căi)."""
    if not _NAME_RE.match(name):
        raise SttError("bad_scenario", "Numele scenariului are doar litere mici, cifre și „_”.")
    path = SCENARIOS_DIR / f"{name}.json"
    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
    except FileNotFoundError as exc:
        raise SttError("unknown_scenario", f"Scenariul de apel {name!r} nu există.") from exc
    except (OSError, ValueError) as exc:
        raise SttError("bad_scenario", f"Scenariul de apel {name!r} nu se poate citi.") from exc
    try:
        lines = _LINES.validate_python(raw)
    except ValidationError as exc:
        raise SttError("bad_scenario", f"Scenariul de apel {name!r} nu are forma așteptată.") from exc
    return tuple(sorted(lines, key=lambda line: line.t))


class FakeSttSession(QueuedSession):
    def __init__(self, lines: tuple[ScenarioLine, ...]) -> None:
        super().__init__()
        self._lines = lines
        self._audio_bytes = 0
        self._replay: asyncio.Task[None] | None = None

    @property
    def audio_bytes(self) -> int:
        return self._audio_bytes

    @property
    def scripted_lines(self) -> int:
        return len(self._lines)

    def start(self) -> None:
        if self._lines and self._replay is None:
            self._replay = asyncio.create_task(self._play(), name="fake-stt-replay")

    async def _play(self) -> None:
        loop = asyncio.get_running_loop()
        started = loop.time()
        for line in self._lines:
            delay = started + line.t - loop.time()
            if delay > 0:
                await asyncio.sleep(delay)
            self._emit(Segment(speaker=line.speaker, text=line.text, is_final=True))

    async def feed(self, pcm: bytes) -> None:
        """Sunetul se primește (ca pe drumul real), se numără și nu se păstrează."""
        self._audio_bytes += len(pcm)

    def inject(self, speaker: Speaker, text: str) -> None:
        """Un cadru text `segment` (doar cu STT_PROVIDER=fake) devine replică finală."""
        self._emit(Segment(speaker=speaker, text=text.strip(), is_final=True))

    async def close(self) -> None:
        if self._replay is not None and not self._replay.done():
            self._replay.cancel()
            try:
                await self._replay
            except asyncio.CancelledError:
                pass
        await super().close()


class FakeSttEngine:
    name = "fake"

    def __init__(self, default_scenario: str | None = None) -> None:
        self._default = default_scenario or settings.demo_call_scenario

    async def start_session(self, *, scenario: str | None = None) -> FakeSttSession:
        name = (scenario or self._default).strip().lower()
        lines = () if name == NO_REPLAY else load_scenario(name)
        session = FakeSttSession(lines)
        session.start()
        return session
