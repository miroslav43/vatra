"""Rezerva „al doilea dispozitiv”: microfonul laptopului ascultă apelul ținut pe difuzor
și trimite sunetul la `/v1/companion/call`; avertizarea ajunge pe telefonul bunicii.

Pași:
1. Un al doilea token pentru bunica (codurile de invitație din seed se pot refolosi):
       TL=$(curl -s -XPOST $B/invites/MARIA1/accept -H 'content-type: application/json' \
            -d '{}' | jq -r .device_token)
   Cu `seed --codes random` folosești codul nou al Mariei; rularea seed-ului cu coduri noi
   deconectează toate dispozitivele vechi ale familiei (și laptopul): ia un token nou după ea.
2. Telefonul bunicii rămâne conectat cu {"type":"listen"} (aplicația, sau de test:
       python -m scripts.fake_call --token $TM --listen).
3. Pe laptop (doar cu scripts/requirements-laptop.txt, fără restul backend-ului):
       python scripts/laptop_listener.py --url wss://cluj.solemtrix.ro/v1/companion/call --token $TL
   Ctrl+C trimite `call_ended` și închide.

Sunetul pleacă în cadre de 100 ms, PCM s16le, 16 kHz, mono; nu se salvează nimic pe laptop.
Dacă microfonul nu merge la 16 kHz, se înregistrează la frecvența lui și se reeșantionează.
Pe ecran apare doar nivelul sunetului (o dată pe secundă) și mesajele primite de la server.
"""

from __future__ import annotations

import argparse
import asyncio
import json
import sys
from typing import Any

import numpy as np
import sounddevice as sd
from websockets.asyncio.client import ClientConnection, connect
from websockets.exceptions import ConnectionClosed, InvalidHandshake

TARGET_RATE = 16_000
FRAME_S = 0.1
FRAME_SAMPLES = int(TARGET_RATE * FRAME_S)  # 1600 eșantioane = 3200 octeți
MAX_QUEUED_FRAMES = 50  # 5 s; dacă rețeaua rămâne în urmă, cadrele vechi se aruncă


def _args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Microfonul laptopului → apelul Vatra (rezerva).")
    parser.add_argument("--url", default="ws://localhost:8000/v1/companion/call")
    parser.add_argument("--token", help="tokenul celui de-al doilea dispozitiv al bunicii")
    parser.add_argument("--device", default=None, help="numele sau indexul microfonului")
    parser.add_argument("--list-devices", action="store_true", help="afișează microfoanele și iese")
    parser.add_argument("--scenario", default=None,
                        help="doar cu STT_PROVIDER=fake pe server: scenariul redat la pornire")
    args = parser.parse_args(argv)
    if not args.list_devices and not args.token:
        parser.error("--token este obligatoriu")
    return args


def to_pcm16k(block: np.ndarray, rate: int) -> bytes:
    """Mono int16 la `rate` → PCM s16le la 16 kHz (interpolare liniară dacă trebuie)."""
    mono = block.reshape(-1).astype(np.float32)
    if rate != TARGET_RATE and mono.size:
        positions = np.arange(0, mono.size, rate / TARGET_RATE, dtype=np.float64)
        mono = np.interp(positions, np.arange(mono.size), mono).astype(np.float32)
    return np.clip(mono, -32768, 32767).astype("<i2").tobytes()


def _pick_rate(device: Any) -> int:
    try:
        sd.check_input_settings(device=device, samplerate=TARGET_RATE, channels=1, dtype="int16")
        return TARGET_RATE
    except Exception:  # noqa: BLE001 - microfonul nu are 16 kHz: folosim frecvența lui
        return int(sd.query_devices(device, "input")["default_samplerate"])


class Microphone:
    """Citește microfonul pe firul PortAudio și pune cadrele în coada din bucla asyncio."""

    def __init__(self, device: Any) -> None:
        self.rate = _pick_rate(device)
        self.queue: asyncio.Queue[bytes] = asyncio.Queue(maxsize=MAX_QUEUED_FRAMES)
        self.dropped = 0
        self.level = 0.0
        self._loop = asyncio.get_running_loop()
        self._stream = sd.InputStream(
            samplerate=self.rate, channels=1, dtype="int16", device=device,
            blocksize=int(self.rate * FRAME_S), callback=self._callback,
        )

    def _callback(self, indata: np.ndarray, _frames: int, _time: Any, status: Any) -> None:
        pcm = to_pcm16k(indata.copy(), self.rate)
        rms = float(np.sqrt(np.mean(indata.astype(np.float32) ** 2))) if indata.size else 0.0
        self._loop.call_soon_threadsafe(self._offer, pcm, rms)

    def _offer(self, pcm: bytes, rms: float) -> None:
        self.level = rms
        if self.queue.full():
            self.queue.get_nowait()
            self.dropped += 1
        self.queue.put_nowait(pcm)

    def __enter__(self) -> Microphone:
        self._stream.start()
        return self

    def __exit__(self, *_exc: object) -> None:
        self._stream.stop()
        self._stream.close()


async def receive(ws: ClientConnection, loop_start: float) -> None:
    loop = asyncio.get_running_loop()
    try:
        async for raw in ws:
            if isinstance(raw, str):
                print(f"\n[{loop.time() - loop_start:6.1f}s] ← {raw}", flush=True)
    except ConnectionClosed:
        pass


async def stream(ws: ClientConnection, mic: Microphone) -> None:
    sent = 0
    while True:
        await ws.send(await mic.queue.get())
        sent += 1
        if sent % 10 == 0:  # o dată pe secundă: nivelul, nu sunetul
            bar = "#" * min(40, int(mic.level / 250))
            print(f"\rnivel {mic.level:7.0f} {bar:<40} cadre={sent} aruncate={mic.dropped}",
                  end="", flush=True)


async def main_async(args: argparse.Namespace) -> int:
    headers = {"Authorization": f"Bearer {args.token}"}
    try:
        async with connect(args.url, additional_headers=headers, open_timeout=10) as ws:
            start: dict[str, Any] = {"type": "call_started", "unknown_number": True}
            if args.scenario:
                start["scenario"] = args.scenario
            await ws.send(json.dumps(start))
            loop_start = asyncio.get_running_loop().time()
            receiver = asyncio.create_task(receive(ws, loop_start))
            with Microphone(args.device) as mic:
                print(f"Ascult microfonul la {mic.rate} Hz (trimit la {TARGET_RATE} Hz). Ctrl+C oprește.")
                sender = asyncio.create_task(stream(ws, mic))
                try:
                    await asyncio.wait([receiver, sender], return_when=asyncio.FIRST_COMPLETED)
                finally:
                    sender.cancel()
                    if not receiver.done():
                        await ws.send(json.dumps({"type": "call_ended"}))
                        await ws.close()
            code = ws.close_code
    except (TimeoutError, OSError, InvalidHandshake) as exc:
        print(f"Nu m-am putut conecta la {args.url}: {type(exc).__name__}: {exc}", file=sys.stderr)
        return 2
    print(f"\nConexiunea s-a închis (cod {code}).")
    return 0 if code in (1000, 1001, None) else 1


def main(argv: list[str] | None = None) -> int:
    args = _args(argv)
    if args.list_devices:
        print(sd.query_devices())
        return 0
    try:
        return asyncio.run(main_async(args))
    except KeyboardInterrupt:
        print("\nOprit.")
        return 0


if __name__ == "__main__":
    raise SystemExit(main())
