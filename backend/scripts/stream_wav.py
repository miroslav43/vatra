"""Trimite un fișier WAV pe `/v1/companion/call`, în timp real: verifici transcrierea reală fără telefon.

Rulare (din backend/, cu serverul pornit cu un furnizor real, de ex. STT_PROVIDER=whisper_local):
    python -m scripts.stream_wav --token $TM --wav bank_fraud.wav
    python -m scripts.stream_wav --url wss://cluj.solemtrix.ro/v1/companion/call --token $TM --wav x.wav

Fișierul trebuie să fie PCM16, 16 kHz, mono (formatul telefonului). Pe macOS îl faci din scenariu:
    python -m scripts.stream_wav --make-wav bank_fraud      # scrie bank_fraud.wav cu vocea „Ioana”
Afișează mesajele primite (warning, help_offer, help_sent) cu ora relativă față de pornire.
Dependență: `websockets>=13` (scripts/requirements-laptop.txt).
"""

from __future__ import annotations

import argparse
import asyncio
import json
import os
import shutil
import subprocess
import sys
import tempfile
import time
import wave
from pathlib import Path

from websockets.asyncio.client import connect
from websockets.exceptions import ConnectionClosed, InvalidHandshake

DEFAULT_URL = "ws://localhost:8000/v1/companion/call"
SCENARIOS = Path(__file__).resolve().parent.parent / "seed" / "scenarios" / "calls"
SAMPLE_RATE = 16_000
FRAME_BYTES = 3_200  # 100 ms de PCM16 mono la 16 kHz
FRAME_S = 0.1
PAUSE_MS = 900  # pauza dintre replici în vocea sintetizată


def read_pcm(path: Path) -> bytes:
    with wave.open(str(path), "rb") as w:
        if (w.getframerate(), w.getnchannels(), w.getsampwidth()) != (SAMPLE_RATE, 1, 2):
            raise SystemExit(f"{path}: trebuie PCM16, {SAMPLE_RATE} Hz, mono.")
        return w.readframes(w.getnframes())


def make_wav(scenario: str, voice: str) -> Path:
    """Sintetizează replicile scenariului cu `say` (macOS) și le convertește cu `afconvert`."""
    if not (shutil.which("say") and shutil.which("afconvert")):
        raise SystemExit("--make-wav merge doar pe macOS (say + afconvert).")
    lines = json.loads((SCENARIOS / f"{scenario}.json").read_text(encoding="utf-8"))
    text = f" [[slnc {PAUSE_MS}]] ".join(line["text"] for line in lines)
    out = Path(f"{scenario}.wav").resolve()
    with tempfile.TemporaryDirectory() as tmp:
        aiff = Path(tmp) / "voice.aiff"
        subprocess.run(["say", "-v", voice, "-r", "165", "-o", str(aiff), text], check=True)
        subprocess.run(
            ["afconvert", "-f", "WAVE", "-d", f"LEI16@{SAMPLE_RATE}", "-c", "1", str(aiff), str(out)],
            check=True,
        )
    return out


async def stream(url: str, token: str, pcm: bytes, grace: float) -> int:
    started = time.monotonic()

    def stamp() -> str:
        return f"[{time.monotonic() - started:6.1f}s]"

    async with connect(url, additional_headers={"Authorization": f"Bearer {token}"}) as ws:
        await ws.send(json.dumps({"type": "call_started", "unknown_number": True}))

        async def reader() -> None:
            async for message in ws:
                print(stamp(), message, flush=True)

        task = asyncio.create_task(reader())
        try:
            for i in range(0, len(pcm), FRAME_BYTES):
                await ws.send(pcm[i : i + FRAME_BYTES])
                await asyncio.sleep(FRAME_S)
            print(stamp(), "sunetul s-a terminat", flush=True)
            await asyncio.sleep(grace)
            await ws.send(json.dumps({"type": "call_ended"}))
            await asyncio.sleep(1)
        finally:
            task.cancel()
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawTextHelpFormatter)
    parser.add_argument("--url", default=os.environ.get("VATRA_WS_URL", DEFAULT_URL))
    parser.add_argument("--token", default=os.environ.get("VATRA_TOKEN"))
    parser.add_argument("--wav", type=Path)
    parser.add_argument("--make-wav", metavar="SCENARIU", help="bank_fraud, bank_legit, relative_in_trouble")
    parser.add_argument("--voice", default="Ioana", help="vocea `say` (implicit Ioana, ro_RO)")
    parser.add_argument("--grace", type=float, default=12.0, help="secunde de așteptat după sunet")
    args = parser.parse_args()

    if args.make_wav:
        print(make_wav(args.make_wav, args.voice))
        return 0
    if not (args.token and args.wav):
        parser.error("trebuie --token și --wav (sau --make-wav)")
    try:
        return asyncio.run(stream(args.url, args.token, read_pcm(args.wav), args.grace))
    except InvalidHandshake as exc:
        print(f"Serverul a refuzat conexiunea: {exc}", file=sys.stderr)
        return 2
    except ConnectionClosed as exc:
        print(f"Conexiunea s-a închis: cod {exc.rcvd.code if exc.rcvd else '?'}", file=sys.stderr)
        return 1
    except OSError as exc:
        print(f"Nu mă pot conecta la {args.url}: {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
