"""Client WebSocket de terminal pentru `/v1/companion/call`: verifici F1 fără telefon.

Rulare (din backend/, cu serverul pornit cu STT_PROVIDER=fake):
    python -m scripts.fake_call --token $TM --scenario bank_fraud     # warning, apoi help_sent
    python -m scripts.fake_call --token $TM --scenario bank_legit     # nimic (punctul 7)
    python -m scripts.fake_call --token $TM --scenario bank_fraud --segments
        # replicile le trimite scriptul, ca cadre `segment`, cu timpii lor (serverul nu redă nimic)
    python -m scripts.fake_call --token $TM --scenario bank_fraud --app-foreground-at 3
        # trimite și {"type":"app_foreground","category":"banking"} la secunda 3
    python -m scripts.fake_call --token $TM --listen --duration 120   # ca telefonul în modul listen
    python -m scripts.fake_call --token $TM --scenario relative_in_trouble --correction-at 10
        # trimite {"type":"correction"} („Îl cunosc, nu e fraudă”) la secunda 10
    python -m scripts.fake_call --token $TM --lines-file replici.json --correction-at 5
        # replici proprii (același format ca seed/scenarios/calls), trimise ca cadre `segment`

Afișează mesajele primite cu ora relativă față de pornirea apelului, apoi un rezumat.
Închide cu `call_ended` după ultima replică plus `--grace` secunde. Cod de ieșire: 0 dacă
serverul a închis normal, 1 la închidere cu cod de eroare (4401, 4503, 1011), 2 fără conexiune.
Dependență: `websockets>=13` (scripts/requirements-laptop.txt).
"""

from __future__ import annotations

import argparse
import asyncio
import json
import os
import sys
from collections import Counter
from pathlib import Path
from typing import Any

from websockets.asyncio.client import ClientConnection, connect
from websockets.exceptions import ConnectionClosed, InvalidHandshake

SCENARIOS_DIR = Path(__file__).resolve().parents[1] / "seed" / "scenarios" / "calls"
DEFAULT_URL = "ws://localhost:8000/v1/companion/call"
NORMAL_CLOSE = {1000, 1001}


def _args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Apel simulat pe WebSocket-ul Vatra.")
    parser.add_argument("--url", default=DEFAULT_URL, help=f"adresa WebSocket (implicit {DEFAULT_URL})")
    parser.add_argument("--token", required=True, help="tokenul dispozitivului (Bearer)")
    parser.add_argument("--scenario", default=None,
                        help="scenariul din seed/scenarios/calls (implicit DEMO_CALL_SCENARIO pe server)")
    parser.add_argument("--segments", action="store_true",
                        help="scriptul trimite replicile ca cadre `segment` (serverul nu redă nimic)")
    parser.add_argument("--app-foreground-at", type=float, default=None, metavar="SEC",
                        help="trimite app_foreground (aplicația bancară) la această secundă")
    parser.add_argument("--correction-at", type=float, default=None, metavar="SEC",
                        help="trimite correction („Îl cunosc, nu e fraudă”) la această secundă")
    parser.add_argument("--lines-file", type=Path, default=None, metavar="PATH",
                        help="replici proprii, listă JSON [{t, speaker, text}]; implică --segments")
    parser.add_argument("--known-number", action="store_true",
                        help="call_started cu unknown_number=false")
    parser.add_argument("--grace", type=float, default=8.0,
                        help="câte secunde așteaptă după ultima replică (implicit 8)")
    parser.add_argument("--listen", action="store_true", help="doar primește, ca telefonul în modul listen")
    parser.add_argument("--duration", type=float, default=0.0,
                        help="cu --listen: câte secunde ascultă (0 = până la Ctrl+C)")
    return parser.parse_args(argv)


def load_lines(name: str, path: Path | None = None) -> list[dict[str, Any]]:
    path = path or SCENARIOS_DIR / f"{name}.json"
    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as exc:
        raise SystemExit(f"Scenariul {name!r} nu se poate citi din {path}: {exc}") from exc
    if not isinstance(raw, list):
        raise SystemExit(f"Scenariul {name!r} trebuie să fie o listă de replici.")
    return sorted(raw, key=lambda line: float(line.get("t", 0)))


class Clock:
    def __init__(self) -> None:
        self._start = asyncio.get_running_loop().time()

    def now(self) -> float:
        return asyncio.get_running_loop().time() - self._start

    async def until(self, t: float) -> None:
        delay = t - self.now()
        if delay > 0:
            await asyncio.sleep(delay)

    def say(self, text: str) -> None:
        print(f"[{self.now():6.1f}s] {text}", flush=True)


async def receive(ws: ClientConnection, clock: Clock, counts: Counter[str]) -> None:
    try:
        async for raw in ws:
            if isinstance(raw, bytes):
                continue
            try:
                message = json.loads(raw)
            except ValueError:
                clock.say("← (mesaj care nu e JSON)")
                continue
            counts[str(message.get("type"))] += 1
            clock.say(f"← {json.dumps(message, ensure_ascii=False)}")
    except ConnectionClosed:
        pass


async def send_json(ws: ClientConnection, clock: Clock, message: dict[str, Any], label: str) -> None:
    await ws.send(json.dumps(message, ensure_ascii=False))
    clock.say(f"→ {label}")


async def send_segments(ws: ClientConnection, clock: Clock, lines: list[dict[str, Any]]) -> None:
    for line in lines:
        await clock.until(float(line["t"]))
        frame = {"type": "segment", "speaker": line.get("speaker", "other"), "text": line["text"]}
        await send_json(ws, clock, frame, f"segment {frame['speaker']} ({len(frame['text'])} caractere)")


async def send_app_foreground(ws: ClientConnection, clock: Clock, at: float) -> None:
    await clock.until(at)
    await send_json(ws, clock, {"type": "app_foreground", "category": "banking"}, "app_foreground banking")


async def send_correction(ws: ClientConnection, clock: Clock, at: float) -> None:
    await clock.until(at)
    await send_json(ws, clock, {"type": "correction"}, "correction („Îl cunosc, nu e fraudă”)")


async def run_call(ws: ClientConnection, args: argparse.Namespace, counts: Counter[str]) -> None:
    clock = Clock()
    if args.lines_file is not None:
        args.segments = True
        name = args.lines_file.stem
    else:
        name = args.scenario or os.environ.get("DEMO_CALL_SCENARIO", "bank_fraud")
    lines = load_lines(name, args.lines_file)
    receiver = asyncio.create_task(receive(ws, clock, counts))
    start: dict[str, Any] = {"type": "call_started", "unknown_number": not args.known_number}
    if args.segments:
        start["scenario"] = "none"
    elif args.scenario:
        start["scenario"] = args.scenario
    await send_json(ws, clock, start, f"call_started (scenariu {name}, {len(lines)} replici)")
    senders = []
    if args.segments:
        senders.append(asyncio.create_task(send_segments(ws, clock, lines)))
    if args.app_foreground_at is not None:
        senders.append(asyncio.create_task(send_app_foreground(ws, clock, args.app_foreground_at)))
    if args.correction_at is not None:
        senders.append(asyncio.create_task(send_correction(ws, clock, args.correction_at)))
    last_line = float(lines[-1]["t"]) if lines else 0.0
    end_at = max(last_line, args.app_foreground_at or 0.0, args.correction_at or 0.0) + args.grace
    await asyncio.wait([receiver], timeout=max(0.0, end_at - clock.now()))
    for task in senders:
        task.cancel()
    if not receiver.done():
        await send_json(ws, clock, {"type": "call_ended"}, "call_ended")
        await asyncio.wait([receiver], timeout=1.0)
        await ws.close()
    await asyncio.wait([receiver], timeout=2.0)


async def run_listen(ws: ClientConnection, args: argparse.Namespace, counts: Counter[str]) -> None:
    clock = Clock()
    receiver = asyncio.create_task(receive(ws, clock, counts))
    await send_json(ws, clock, {"type": "listen"}, "listen")
    await asyncio.wait([receiver], timeout=args.duration or None)
    if not receiver.done():
        await ws.close()
    await asyncio.wait([receiver], timeout=2.0)


async def main_async(args: argparse.Namespace) -> int:
    counts: Counter[str] = Counter()
    headers = {"Authorization": f"Bearer {args.token}"}
    try:
        async with connect(args.url, additional_headers=headers, open_timeout=10) as ws:
            await (run_listen if args.listen else run_call)(ws, args, counts)
            code = ws.close_code
    except (TimeoutError, OSError, InvalidHandshake) as exc:
        print(f"Nu m-am putut conecta la {args.url}: {type(exc).__name__}: {exc}", file=sys.stderr)
        return 2
    summary = ", ".join(f"{kind}={n}" for kind, n in sorted(counts.items())) or "niciun mesaj"
    print(f"Rezumat: {summary}; închidere cod {code}")
    return 0 if code in NORMAL_CLOSE or code is None else 1


def main(argv: list[str] | None = None) -> int:
    try:
        return asyncio.run(main_async(_args(argv)))
    except KeyboardInterrupt:
        return 130


if __name__ == "__main__":
    raise SystemExit(main())
