"""Exportă regulile deterministe pentru telefon: `android/.../assets/rules/rules.json`.

O singură sursă: `app/companions/rules.py` și `app/companions/thresholds.py`. Analizorul de pe
telefon (`sensors/share/ondevice`) citește fișierul și aplică aceeași logică: normalizarea,
negația, tiparele, analiza linkurilor, pragurile și mesajele fixe ale Explicatorului.

Rulare (din backend/):
    python -m scripts.export_rules            # scrie fișierul
    python -m scripts.export_rules --check    # cod 1 dacă fișierul din assets e învechit

Pragurile se exportă cu valorile din cod: variabilele VATRA_WARN_SOFT / VATRA_WARN_FIRM sunt
ignorate aici, ca fișierul comis să nu depindă de mediul în care rulează scriptul.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
from pathlib import Path
from typing import Any

for _name in ("VATRA_WARN_SOFT", "VATRA_WARN_FIRM"):
    os.environ.pop(_name, None)

from app.companions import rules, thresholds  # noqa: E402

FORMAT_VERSION = 1
REPO_DIR = Path(__file__).resolve().parents[2]
TARGET = REPO_DIR / "android" / "app" / "src" / "main" / "assets" / "rules" / "rules.json"


def _source(pattern: Any) -> str | None:
    return None if pattern is None else pattern.pattern


def _fold() -> dict[str, Any]:
    whitespace = [cp for cp in range(sys.maxunicode + 1) if chr(cp).isspace()]
    return {"char_map": dict(rules._CHAR_MAP), "whitespace": whitespace}


def _negation() -> dict[str, Any]:
    return {
        "regex": rules._NEGATION.pattern,
        "conditional": rules._CONDITIONAL.pattern,
        "clause_breaks": rules._CLAUSE_BREAKS,
        "window_words": rules._NEGATION_WINDOW_WORDS,
    }


def _rules() -> list[dict[str, Any]]:
    return [
        {
            "pattern": rule.pattern.value,
            "confidence": rule.confidence,
            "regex": rule.regex.pattern,
            "context": _source(rule.context),
            "boost": _source(rule.boost),
            "boosted": rule.boosted,
        }
        for rule in rules._RULES
    ]


def _links() -> dict[str, Any]:
    return {
        "regex": rules._LINK_RE.pattern,
        "web_scheme": rules._WEB_SCHEME.pattern,
        "strip_trailing": rules._LINK_TRAILING,
        "call_to_action": rules._CALL_TO_ACTION.pattern,
        "confidence": dict(rules._LINK_CONFIDENCE),
        "cta_confidence": rules._LINK_CTA_CONFIDENCE,
        "shorteners": sorted(rules._SHORTENERS),
        "risky_tlds": sorted(rules._RISKY_TLDS),
        "brand_tokens": sorted(rules._BRAND_TOKENS),
        "brand_parts": list(rules._BRAND_PARTS),
        "official": sorted(rules._OFFICIAL),
        "second_level": sorted(rules._SECOND_LEVEL),
        "points": dict(rules._LINK_POINTS),
        "score": dict(rules._LINK_SCORE),
        "min_hyphens": rules._MIN_HYPHENS,
    }


def _explainer() -> dict[str, Any]:
    headline, detail, button = rules.NONE_MESSAGE
    return {
        "priority": [p.value for p in rules.PRIORITY],
        "patterns": {
            p.value: {"observed": label, "headline": rules.FIXED_MESSAGES[p][0],
                      "detail": rules.FIXED_MESSAGES[p][1]}
            for p, label in rules.OBSERVED_LABEL.items()
        },
        "none": {"headline": headline, "detail": detail, "button_label": button},
        "button_label": {risk.value: label for risk, label in rules.BUTTON_LABEL.items()},
        "detail_template": rules.OBSERVED_TEMPLATE,
        "observed_separator": rules.OBSERVED_SEPARATOR,
    }


def build() -> dict[str, Any]:
    return {
        "_nota": "Generat de backend/scripts/export_rules.py din app/companions/rules.py și "
                 "thresholds.py. Nu se editează de mână: se schimbă rules.py și se rulează exportul.",
        "format_version": FORMAT_VERSION,
        "fold": _fold(),
        "negation": _negation(),
        "boost_window_chars": rules._BOOST_WINDOW_CHARS,
        "rules": _rules(),
        "links": _links(),
        "thresholds": {
            "warn_soft": thresholds.WARN_SOFT,
            "warn_firm": thresholds.WARN_FIRM,
            "distinct_patterns_high": thresholds.DISTINCT_PATTERNS_HIGH,
        },
        "explainer": _explainer(),
    }


def render() -> str:
    return json.dumps(build(), ensure_ascii=False, indent=1) + "\n"


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Exportă regulile Vatra pentru telefon.")
    parser.add_argument("--check", action="store_true", help="doar verifică dacă fișierul e la zi")
    args = parser.parse_args(argv)
    content = render()
    if args.check:
        current = TARGET.read_text(encoding="utf-8") if TARGET.exists() else None
        if current == content:
            print(f"La zi: {TARGET.relative_to(REPO_DIR)}")
            return 0
        print(f"Învechit: {TARGET.relative_to(REPO_DIR)}. Rulează: python -m scripts.export_rules",
              file=sys.stderr)
        return 1
    TARGET.parent.mkdir(parents=True, exist_ok=True)
    TARGET.write_text(content, encoding="utf-8")
    print(f"Scris: {TARGET.relative_to(REPO_DIR)} ({len(content.encode('utf-8'))} octeți)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
