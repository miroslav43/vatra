"""Configurarea zonei copilului, din variabile de mediu."""

from __future__ import annotations

from dataclasses import dataclass

from app.config import _bool, _int, _str


@dataclass(frozen=True)
class KidsSettings:
    youtube_api_key: str | None    # fără ea: titluri prin oEmbed, fără căutare și fără canale după @nume
    title_analysis: bool           # titlurile YouTube NU intră în analiza AI cât e false (WP-K0)
    public_base_url: str           # pentru linkul de dezinstalare al extensiei
    chrome_search: bool            # telefonul citește căutările din Chrome (WP-K2); doar pentru demo, implicit oprit
    agent: bool                    # agentul familiei (WP-K1); false îl oprește pentru toți, din server
    profile_hours: int             # la câte ore verifică worker-ul dacă e de făcut un profil (0 = oprit)


def load() -> KidsSettings:
    return KidsSettings(
        youtube_api_key=_str("YOUTUBE_API_KEY"),
        title_analysis=_bool("KIDS_TITLE_ANALYSIS", False),
        public_base_url=(_str("PUBLIC_BASE_URL", "https://cluj.solemtrix.ro") or "").rstrip("/"),
        chrome_search=_bool("KIDS_CHROME_SEARCH", False),
        agent=_bool("KIDS_AGENT", True),
        profile_hours=_int("KIDS_PROFILE_HOURS", 6),
    )


kids_settings = load()
