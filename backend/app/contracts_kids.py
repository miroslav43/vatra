"""Contractele zonei copilului (docs/plans/WP-K0-copii.md). Oglinda: android/.../core/model/KidsContracts.kt.

Trei feluri de apelanți: dispozitivul neconectat (`/pair/*`), tutorele (`/kids/*`) și copilul, de pe
TV, extensie sau telefon (`/me/kid/*`). Codurile, căutările, linkurile și ID-urile YouTube circulă doar
în corp (POST), niciodată în cale sau în query: calea ajunge în logul de acces.
"""

from __future__ import annotations

from datetime import date, datetime
from enum import StrEnum
from typing import Annotated, Literal

from pydantic import Field

from app.contracts import AcceptResponse, Model, PersonRef

GUARDIAN_CONSENT_VERSION = 1   # textul acordului dat de tutore
NOTICE_VERSION = 4             # textul informării copilului; o versiune nouă cere din nou „Am înțeles”
                               # 2: agentul familiei; 3: căutările de pe Google, Bing… și temele grele;
                               # 4: aplicațiile și mesajele de pe telefonul copilului
PAIR_CODE_LENGTH = 6
PAIR_TTL_MINUTES = 10
PAIR_POLL_SECONDS = 3
POLICY_POLL_SECONDS = 10       # cât de des întreabă dispozitivul `GET /me/kid/policy` cât e pornit
WATCH_CHUNK_SECONDS = 60       # playerul trimite câte un WATCH la cel mult atâtea secunde văzute
EVENTS_PER_BATCH = 50
HISTORY_DAYS = 30
ADULT_PAUSE_MINUTES = 120
MAX_DAILY_MINUTES = 24 * 60

VideoId = Annotated[str, Field(pattern=r"^[A-Za-z0-9_-]{11}$")]
ChannelId = Annotated[str, Field(pattern=r"^UC[A-Za-z0-9_-]{22}$")]
Tier = Annotated[int, Field(ge=1, le=3)]
Minutes = Annotated[int, Field(ge=5, le=MAX_DAILY_MINUTES)]


class KidDeviceKind(StrEnum):
    TV = "TV"
    BROWSER = "BROWSER"
    PHONE = "PHONE"


class TargetKind(StrEnum):
    VIDEO = "VIDEO"
    CHANNEL = "CHANNEL"
    SITE = "SITE"
    APP = "APP"          # o aplicație de pe telefonul copilului, după numele pachetului


class Decision(StrEnum):
    ALLOW = "ALLOW"
    DENY = "DENY"


class KidTopic(StrEnum):
    """Tema o alege părintele la aprobare; nu o deducem din datele YouTube."""

    LEARNING = "LEARNING"
    SCIENCE = "SCIENCE"
    STORIES = "STORIES"
    CARTOONS = "CARTOONS"
    MUSIC = "MUSIC"
    CRAFTS = "CRAFTS"
    GAMES = "GAMES"
    SPORT = "SPORT"
    NATURE = "NATURE"
    OTHER = "OTHER"


class KidRequestState(StrEnum):
    OPEN = "OPEN"
    APPROVED = "APPROVED"
    DENIED = "DENIED"


class KidEventKind(StrEnum):
    WATCH = "WATCH"      # video_id + seconds
    SEARCH = "SEARCH"    # query
    SITE = "SITE"        # domain (doar extensia)
    BLOCKED = "BLOCKED"  # video_id sau domain


class KidAlertCategory(StrEnum):
    """Abuzul în familie NU e aici: copilul vede ajutorul, părintele nu primește nimic."""

    SELF_HARM = "SELF_HARM"
    EATING = "EATING"
    DRUGS = "DRUGS"
    BULLYING = "BULLYING"
    GROOMING = "GROOMING"
    VIOLENCE = "VIOLENCE"
    EXTREMISM = "EXTREMISM"   # vrea să se alăture unei grupări extremiste sau să facă un atentat; nu curiozitatea


class SearchTheme(StrEnum):
    """Tema grea a unei căutări verificate de model, chiar dacă e doar curiozitate. Nu e o alertă: ajunge la
    tutore ca număr în profilul săptămânal („Căutări despre violență: 7, față de 2”) și ca semn lângă căutare în
    istoric (`HistoryItem.theme`). Stă în `kid_events.topic` al rândului SEARCH."""

    VIOLENCE = "VIOLENCE"
    WEAPONS = "WEAPONS"
    EXTREMISM = "EXTREMISM"
    DRUGS = "DRUGS"
    GAMBLING = "GAMBLING"
    ADULT = "ADULT"


class Trait(StrEnum):
    """Cele șase trăsături, aceleași în profilul părintelui și în cel AI. Alte scale nu există (WP-K1)."""

    CURIOSITY = "CURIOSITY"          # Curiozitate
    CREATIVITY = "CREATIVITY"        # Creativitate
    SOCIAL = "SOCIAL"                # Sociabilitate
    ROUTINE = "ROUTINE"              # Nevoie de rutină
    PATIENCE = "PATIENCE"            # Răbdare
    SELF_CONTROL = "SELF_CONTROL"    # Autocontrol la ecran


class PortraitKind(StrEnum):
    ATTRACTS = "ATTRACTS"    # Ce îl atrage
    LEARNS = "LEARNS"        # Cum învață
    ROUTINE = "ROUTINE"      # Rutina
    LIMITS = "LIMITS"        # Cum reacționează la limite
    MOOD = "MOOD"            # Semne din ultima vreme
    HELPS = "HELPS"          # Ce ar ajuta


class ProfileSource(StrEnum):
    AI = "AI"
    RULES = "RULES"


# ------------------------------------------------------------- conectarea


class PairStartRequest(Model):
    """`POST /pair/start`, fără token."""

    kind: Literal[KidDeviceKind.TV, KidDeviceKind.BROWSER]
    label: str = Field(min_length=1, max_length=60)   # „Televizorul din sufragerie”, „Chrome pe laptop”


class PairStartResponse(Model):
    code: str                  # se arată mare, ex. „K7M4QX”
    poll_secret: str           # rămâne pe dispozitiv
    expires_at: datetime
    poll_seconds: int = PAIR_POLL_SECONDS


class PairPollRequest(Model):
    """`POST /pair/poll`, fără token."""

    poll_secret: str = Field(min_length=20, max_length=100)


class PairPollResponse(Model):
    """`READY` vine o singură dată, cu `session`; apoi 410. Expirat: 410. Necunoscut: 404."""

    state: Literal["PENDING", "READY"]
    session: AcceptResponse | None = None


class PairClaimRequest(Model):
    """`POST /kids/{kid_id}/devices`: părintele scrie codul de pe ecran."""

    code: str = Field(min_length=4, max_length=12)


# ------------------------------------------------------------- tutorele


class KidDeviceOut(Model):
    id: str
    kind: KidDeviceKind
    label: str
    last_seen_at: datetime | None = None
    removed: bool = False      # extensia a fost dezinstalată
    silent: bool = False       # n-a mai răspuns de 2 zile


class TierAdviceOut(Model):
    id: str
    from_tier: int
    to_tier: int
    reason: str
    created_at: datetime


class KidOut(Model):
    id: str
    display_name: str
    tier: int
    daily_minutes: int | None
    minutes_today: int
    has_pin: bool
    notice_seen: bool
    open_requests: int
    unseen_alerts: int
    guardians: list[PersonRef]
    devices: list[KidDeviceOut]
    tier_advice: TierAdviceOut | None = None
    account_username: str | None = None                      # cu ce intră copilul pe dispozitivele lui
    has_helpers: bool = True           # False: „Ajutor acum” nu ajunge încă la nimeni
    pending_guardians: list[PersonRef] = Field(default_factory=list)   # propuși, n-au acceptat încă
    agent_enabled: bool = False        # agentul hotărăște singur cazurile clare (WP-K1)
    unseen_actions: int = 0            # ce a hotărât el și niciun tutore n-a văzut încă


class GuardianOfferOut(Model):
    """Cineva îmi propune să fiu tutorele unui copil; accept cu `POST /kids/{kid_id}/guardian-offer`."""

    kid: PersonRef
    offered_by: str            # numele celui care propune
    created_at: datetime


class KidsResponse(Model):
    """`GET /kids`: copiii cărora le sunt tutore; `claimable`, minorii fără tutore pe care îi pot prelua.

    `unclaimed`: minorii fără tutore pe care îi poate prelua doar `claims_by` (cel mai vechi adult).
    """

    kids: list[KidOut]
    claimable: list[PersonRef]
    unclaimed: list[PersonRef] = Field(default_factory=list)
    claims_by: str | None = None
    offers: list[GuardianOfferOut] = Field(default_factory=list)


class KidCreate(Model):
    """`POST /kids`: un copil nou, cu zona pornită. Cine îl adaugă îi devine tutore."""

    display_name: str = Field(min_length=1, max_length=100)
    tier: Tier
    consent_version: Literal[1]


class KidClaim(Model):
    """`POST /kids/{kid_id}/claim`: preiau un minor fără tutore (doar adultul care a creat familia)."""

    tier: Tier
    consent_version: Literal[1]


class GuardianAdd(Model):
    """`POST /kids/{kid_id}/guardians`: propun alt adult al familiei; devine tutore abia când acceptă."""

    member_id: str = Field(min_length=1, max_length=80)


class KidSettingsUpdate(Model):
    """`PUT /kids/{kid_id}/settings`: doar câmpurile trimise se schimbă. `no_limit=true` scoate limita."""

    tier: Tier | None = None
    daily_minutes: Minutes | None = None
    no_limit: bool = False
    pin: str | None = Field(default=None, pattern=r"^\d{4,8}$")
    clear_pin: bool = False            # scoate PIN-ul, chiar dacă vine și unul
    display_name: str | None = Field(default=None, min_length=1, max_length=100)


class ItemOut(Model):
    """O țintă, gata de afișat. La SITE `title` e domeniul."""

    kind: TargetKind
    target: str                        # id de video, id de canal, domeniu sau numele pachetului
    title: str
    channel_id: str | None = None
    channel_title: str | None = None
    image_url: str | None = None
    duration_s: int | None = None
    embeddable: bool | None = None


class LookupRequest(Model):
    """`POST /kids/lookup`: ce e la linkul acesta? Acceptă linkuri YouTube, ID-uri și site-uri."""

    url: str = Field(min_length=3, max_length=2000)


class LookupResponse(Model):
    item: ItemOut
    channel: ItemOut | None = None     # canalul video-ului, ca să poată fi aprobat tot


class ApprovalCreate(Model):
    """`POST /kids/{kid_id}/approvals`: adaugă sau înlocuiește decizia pentru aceeași țintă."""

    kind: TargetKind
    target: str = Field(min_length=3, max_length=253)
    decision: Decision = Decision.ALLOW
    topic: KidTopic | None = None


class ApprovalOut(Model):
    id: str
    item: ItemOut
    decision: Decision
    topic: KidTopic | None = None
    updated_at: datetime
    by_agent: bool = False             # hotărât de agent, nu de un tutore


class KidRequestOut(Model):
    id: str
    item: ItemOut
    channel: ItemOut | None = None
    state: KidRequestState
    created_at: datetime
    answer_text: str | None = None     # pentru copil, din lista fixă, când agentul a răspuns pe loc


class RequestAnswer(Model):
    """`POST /kids/{kid_id}/requests/{id}/answer`. `whole_channel`: aprobă canalul, nu doar video-ul."""

    approve: bool
    whole_channel: bool = False
    topic: KidTopic | None = None


class HistoryItem(Model):
    """Un rând din istoric. WATCH e adunat pe video și zi; fără `item` = „YouTube”, doar minutele."""

    kind: KidEventKind
    at: datetime
    minutes: int = 0
    item: ItemOut | None = None
    query: str | None = None
    device_label: str | None = None
    theme: SearchTheme | None = None   # doar la SEARCH: tema grea, ca părintele să vadă din ce vin cifrele profilului


class HistoryDay(Model):
    day: date
    watch_minutes: int
    items: list[HistoryItem]


class HistoryResponse(Model):
    """`GET /kids/{kid_id}/history?days=7`, cele mai noi zile întâi."""

    days: list[HistoryDay]


class MessageAlertOut(Model):
    """La o alertă dintr-un mesaj: aplicația, cine a scris și fragmentul (WP-K2)."""

    app_title: str
    sender: str
    fragment: str


class KidAlertOut(Model):
    id: str
    category: KidAlertCategory
    created_at: datetime
    seen: bool
    advice: list[str]                  # cum deschizi discuția, texte fixe
    message: MessageAlertOut | None = None


# ------------------------------------------------------------- copilul


class PolicyTarget(Model):
    id: str
    topic: KidTopic | None = None


class KidPolicy(Model):
    """`GET /me/kid/policy`: tot ce îi trebuie dispozitivului ca să hotărască singur, și fără rețea.

    Treapta 1: doar ce e aprobat, fără căutare. Treapta 2: la fel, plus căutare cu „Cer voie”.
    Treapta 3: tot, cu filtru strict, minus ce e blocat. Hotărârea pe video bate hotărârea pe canal, iar pe
    aceeași țintă e una singură (ordinea completă: WP-K0). Listele de site-uri le aplică doar extensia din browser.
    """

    kid_id: str
    display_name: str
    tier: int
    notice_version: int                # versiunea cerută acum
    notice_seen: bool                  # false: arată informarea; serverul refuză evenimentele (409)
    daily_minutes: int | None
    minutes_today: int                 # pe toate dispozitivele
    day_start: datetime                # când a început „azi”, în fusul familiei: clientul nu calculează ziua
    has_pin: bool
    paused_until: datetime | None      # „Pauză pentru adulți” pe dispozitivul acesta
    videos: list[ItemOut]              # aprobate, cele mai noi întâi
    channels: list[ItemOut]            # aprobate
    denied_videos: list[str]
    denied_channels: list[str]
    sites_allowed: list[str]
    sites_denied: list[str]
    pending: list[str]                 # țintele cu cerere OPEN
    guardians: list[str] = Field(default_factory=list)       # numele tutorilor: copilul știe cine îi vede zona
    uninstall_url: str | None = None   # doar BROWSER: pentru chrome.runtime.setUninstallURL
    poll_seconds: int = POLICY_POLL_SECONDS


class NoticeSeen(Model):
    """`POST /me/kid/notice`: copilul a apăsat „Am înțeles”.

    `version` venea din regulile serverului, deci un client vechi o confirma și pe cea al cărei text nu îl avea.
    `text_version` e cea scrisă lângă textul arătat; lipsă = un client dinainte de versiunea 2.
    """

    version: int = Field(ge=1)
    text_version: int = Field(default=1, ge=1)


class KidEventIn(Model):
    event_id: str = Field(pattern=r"^[A-Za-z0-9_-]{8,64}$")
    kind: KidEventKind
    at: datetime
    seconds: int = Field(default=0, ge=0, le=600)
    video_id: VideoId | None = None
    channel_id: ChannelId | None = None
    query: str | None = Field(default=None, min_length=1, max_length=200)
    domain: str | None = Field(default=None, min_length=3, max_length=253)


class KidEventsRequest(Model):
    """`POST /me/kid/events`; 409 până la informare. Un `event_id` retrimis nu se dublează."""

    events: list[KidEventIn] = Field(min_length=1, max_length=EVENTS_PER_BATCH)


class HelpLine(Model):
    name: str
    number: str


class HelpCard(Model):
    """Se arată copilului imediat, pe tot ecranul. Nu spune că familia a fost anunțată decât dacă e așa."""

    title: str
    text: str
    lines: list[HelpLine]
    guardian_told: bool


class KidEventsResponse(Model):
    accepted: int
    minutes_today: int
    help: HelpCard | None = None


class KidRequestCreate(Model):
    """`POST /me/kid/requests`: „Cer voie”. A doua cerere pe aceeași țintă o întoarce pe prima."""

    kind: TargetKind
    target: str = Field(min_length=3, max_length=253)


class KidSearchRequest(Model):
    """`POST /me/kid/search`; 403 la treapta 1, 503 fără YOUTUBE_API_KEY."""

    query: str = Field(min_length=1, max_length=200)


class KidSearchItem(Model):
    item: ItemOut
    allowed: bool                      # se poate porni acum
    pending: bool = False              # cerere deja trimisă


class KidSearchResponse(Model):
    """Serverul înregistrează singur căutarea (după filtrul de pericol): clientul nu mai trimite SEARCH."""

    items: list[KidSearchItem]
    help: HelpCard | None = None


class ChannelVideosRequest(Model):
    """`POST /me/kid/channel`: ultimele video-uri ale unui canal; 403 dacă nu e aprobat (treptele 1–2)."""

    channel_id: ChannelId


class ChannelVideosResponse(Model):
    items: list[ItemOut]


class AdultPauseRequest(Model):
    """`POST /me/kid/pause` și `/me/kid/pin`: 403 la PIN greșit (cu limită de încercări), 409 fără PIN setat."""

    pin: str = Field(pattern=r"^\d{4,8}$")


class AdultPauseResponse(Model):
    paused_until: datetime


# ------------------------------------------------------------- profilul


class ProfileFact(Model):
    """O cifră calculată din istoric, ex. id=`topic:MUSIC`, text=„Muzică: 140 de minute, față de 35”."""

    id: str = Field(max_length=80)
    text: str = Field(max_length=200)


class ProfileNote(Model):
    text: str = Field(min_length=1, max_length=300)
    facts: list[str] = Field(min_length=1, max_length=6)   # id-uri din `KidProfileContent.facts`


class PortraitNote(Model):
    kind: PortraitKind
    text: str = Field(min_length=1, max_length=300)
    facts: list[str] = Field(min_length=1, max_length=6)


class TraitNote(Model):
    """`level` None = „Nu știu încă”: prea puține zile sau nicio cifră care să susțină ceva."""

    trait: Trait
    level: int | None = Field(default=None, ge=1, le=5)      # 1 = puțin, 5 = mult
    text: str = Field(default="", max_length=300)
    facts: list[str] = Field(default_factory=list, max_length=6)


class KidProfileContent(Model):
    summary: str = Field(max_length=500)
    interests: list[ProfileNote] = Field(max_length=5)
    changes: list[ProfileNote] = Field(max_length=5)
    talk_about: list[ProfileNote] = Field(max_length=5)
    facts: list[ProfileFact]
    portrait: list[PortraitNote] = Field(default_factory=list, max_length=6)   # gol la profilurile vechi și RULES
    traits: list[TraitNote] = Field(default_factory=list, max_length=6)


class ThemeNotify(Model):
    """`GET/PUT /kids/{kid_id}/theme-notify`: notificarea săptămânală a tutorelui care întreabă, oprită implicit."""

    on: bool


class ChannelSuggestion(Model):
    """Din lista fixă aleasă de echipă, potrivită pe teme; părintele aprobă."""

    item: ItemOut
    topic: KidTopic
    why: str


class KidProfileOut(Model):
    """`GET /kids/{kid_id}/profile`; 404 cât nu există încă unul."""

    week_start: date
    created_at: datetime
    source: ProfileSource
    content: KidProfileContent
    suggestions: list[ChannelSuggestion]
    kid_reply: str | None = None


class MyProfileResponse(Model):
    """`GET /me/kid/profile`: treptele 1–2 primesc doar `explanation`; treapta 3, și profilul întreg."""

    tier: int
    explanation: list[str]
    profile: KidProfileOut | None = None


class ProfileReply(Model):
    """`POST /me/kid/profile/reply`, doar la treapta 3."""

    text: str = Field(min_length=1, max_length=300)


class TierAdviceAnswer(Model):
    """`POST /kids/{kid_id}/tier-advice/{id}/answer`."""

    accept: bool
