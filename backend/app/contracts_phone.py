"""Contractul telefonului copilului (docs/plans/WP-K2-telefon.md): aplicațiile, minutele lor și mesajele periculoase.

Oglinda Android: `core/model/KidPhoneContracts.kt`, cu rutele în `core/net/KidPhoneApi.kt`. Numele aplicațiilor și
textele mesajelor circulă doar în corp, niciodată în cale.
"""

from __future__ import annotations

from datetime import date, datetime
from enum import StrEnum
from typing import Annotated, Literal

from pydantic import Field

from app.contracts import Model
from app.contracts_kids import HelpCard, ItemOut

MESSAGES_CONSENT_VERSION = 1
MAX_APPS = 300
MAX_USAGE_DAYS = 3
MAX_MESSAGES = 6              # mesajul suspect și cel mult cinci dinaintea lui
PHONE_POLL_SECONDS = 60       # cât de des citește telefonul regulile, cât e ecranul aprins
DAY_SECONDS = 24 * 60 * 60

PackageName = Annotated[str, Field(pattern=r"^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$", max_length=200)]


class AppCategory(StrEnum):
    GAME = "GAME"
    SOCIAL = "SOCIAL"                  # rețele sociale, întâlniri
    COMMUNICATION = "COMMUNICATION"    # mesaje și apeluri
    VIDEO = "VIDEO"                    # video, muzică, divertisment
    LEARNING = "LEARNING"
    TOOLS = "TOOLS"
    OTHER = "OTHER"                    # fără pagină în Google Play sau fel necunoscut


class AppState(StrEnum):
    NEW = "NEW"            # încă neverificată (sau agentul e oprit); e deschisă
    OK = "OK"              # verificată, în regulă
    CHECK = "CHECK"        # nu e sigur: hotărăște un părinte; până atunci e deschisă
    BLOCKED = "BLOCKED"    # oprită, de agent sau de un tutore
    ALLOWED = "ALLOWED"    # lăsată deschisă de un tutore


# ------------------------------------------------------------- telefonul copilului


class InstalledApp(Model):
    package: PackageName
    title: str = Field(min_length=1, max_length=100)
    system: bool = False               # a venit cu telefonul


class AppUsage(Model):
    package: PackageName
    seconds: int = Field(ge=0, le=DAY_SECONDS)
    late_seconds: int = Field(default=0, ge=0, le=DAY_SECONDS)     # între 22:00 și 05:00, pe ora telefonului


class AppUsageDay(Model):
    day: date                          # ziua de pe telefon
    apps: list[AppUsage] = Field(max_length=MAX_APPS)


class PhonePermissions(Model):
    """Ce e pornit acum pe telefon. `messages`: accesul la notificări."""

    usage: bool
    overlay: bool
    messages: bool
    shield: bool


class PhoneReport(Model):
    """`PUT /me/kid/phone`: tot ce știe telefonul acum. Trimis din nou, înlocuiește; nu se adună.

    409 până la informare. O aplicație care lipsește din listă a fost dezinstalată.
    """

    permissions: PhonePermissions
    apps: list[InstalledApp] = Field(max_length=MAX_APPS)
    usage: list[AppUsageDay] = Field(default_factory=list, max_length=MAX_USAGE_DAYS)


class BlockedApp(Model):
    package: PackageName
    title: str


class PhonePolicy(Model):
    """`GET /me/kid/phone` (și răspunsul la `PUT`): ce e oprit. Ce nu e în listă e deschis."""

    blocked: list[BlockedApp]
    pending: list[str]                 # pachetele cu o cerere „Cer voie” fără răspuns
    messages_enabled: bool             # un tutore a pornit verificarea mesajelor
    search_enabled: bool = False       # telefonul citește căutările din Chrome (KIDS_CHROME_SEARCH)
    poll_seconds: int = PHONE_POLL_SECONDS


class MessageSign(StrEnum):
    """Ce a recunoscut regula de pe telefon."""

    PHOTOS = "PHOTOS"          # cere poze sau video-uri
    SECRET = "SECRET"          # „nu spune nimănui”
    MEETING = "MEETING"        # vrea să se vadă, cere adresa
    MONEY = "MONEY"            # bani, carduri, cadouri
    BLACKMAIL = "BLACKMAIL"    # „dacă nu…, le arăt tuturor”
    THREAT = "THREAT"          # amenințări, îndemn să-și facă rău
    ADULT = "ADULT"            # conținut sexual, întrebări despre corp sau vârstă


class MessageCheck(Model):
    """`POST /me/kid/messages`: doar ce a recunoscut o regulă de pe telefon. Mesajele copilului nu se trimit.

    409 dacă verificarea nu e pornită sau informarea nu e citită; 503 dacă modelul nu răspunde: nu s-a salvat
    nimic, telefonul mai încearcă.
    """

    app: PackageName
    sender: str = Field(min_length=1, max_length=100)
    group: bool = False
    signs: list[MessageSign] = Field(min_length=1, max_length=len(MessageSign))
    messages: list[Annotated[str, Field(min_length=1, max_length=500)]] = Field(min_length=1, max_length=MAX_MESSAGES)


class MessageCheckOut(Model):
    """`help` gol = nu e nimic periculos. Cardul se arată imediat, pe tot ecranul."""

    help: HelpCard | None = None


# ------------------------------------------------------------- tutorele


class KidAppOut(Model):
    item: ItemOut                      # kind APP, target = pachetul
    category: AppCategory
    pegi: int | None                   # 3, 7, 12, 16, 18
    state: AppState
    by_agent: bool = False             # la BLOCKED: hotărât de agent
    reason: str | None = None          # de ce e oprită sau de verificat, pentru părinte
    minutes_today: int
    minutes_week: int                  # ultimele 7 zile
    late_minutes_week: int


class PhoneOut(Model):
    """Un telefon al copilului pe care rulează Vatra."""

    label: str
    reported_at: datetime
    permissions: PhonePermissions


class KidPhoneOut(Model):
    """`GET /kids/{kid_id}/phone`. O aplicație se oprește sau se lasă cu `POST /kids/{kid_id}/approvals`, kind APP."""

    phones: list[PhoneOut]             # gol: niciun telefon conectat încă sau informarea necitită
    apps: list[KidAppOut]              # cele de verificat întâi, apoi oprite, apoi după minute
    messages_enabled: bool


class PhoneMessagesUpdate(Model):
    """`PUT /kids/{kid_id}/phone/messages`, răspuns `KidPhoneOut`."""

    enabled: bool
    consent_version: Literal[1]
