"""Verifică un mesaj din terminal, prin același lanț ca POST /v1/companion/check.

Rulare (din backend/):
    LLM_ENABLED=false python -m scripts.check_message "Mamă, mi-am schimbat numărul..."
    python -m scripts.check_message --sender "+40 700 000 101" "text"

Afișează CheckResponse ca JSON pe stdout și latența pe stderr. Logurile agenților
(stderr) conțin doar numele agentului, latența, tokenii și dacă s-a folosit rezerva.
"""

from __future__ import annotations

import argparse
import asyncio
import logging
import sys
import time

from app.companions.pipeline import check_message
from app.config import ConfigError


def _args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Verifică un mesaj cu agenții Vatra.")
    parser.add_argument("text", help="textul mesajului de verificat")
    parser.add_argument("--sender", default=None, help="expeditorul (număr sau nume), opțional")
    parser.add_argument("--subject", default="mem_maria", help="cine cere verificarea")
    parser.add_argument("--quiet", action="store_true", help="fără logurile agenților")
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = _args(argv)
    logging.basicConfig(
        level=logging.WARNING if args.quiet else logging.INFO,
        format="%(levelname)s %(name)s %(message)s",
        stream=sys.stderr,
    )
    started = time.perf_counter()
    try:
        response = asyncio.run(check_message(args.subject, args.text, args.sender))
    except (ValueError, ConfigError) as exc:
        print(f"Eroare: {exc}", file=sys.stderr)
        return 2
    latency_ms = int((time.perf_counter() - started) * 1000)
    print(response.model_dump_json(indent=2))
    print(f"latency_ms={latency_ms}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
