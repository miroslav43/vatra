"""Reguli deterministe pe tipare: rezerva pentru Triaj, Mesaje, Apeluri și Judecător.

- Textul se compară fără diacritice și cu litere mici, dar `evidence` este mereu
  fragmentul exact din textul original (păstrăm o hartă de poziții).
- Negația se păstrează: „nu vreau”, „nu vă cerem codul”, „nu vă vom cere niciodată
  codul” nu declanșează nimic; „dacă nu …” (amenințare) nu contează ca negație.
- Tot aici: analiza locală a linkurilor și mesajele fixe ale Explicatorului.
- Telefonul aplică aceleași reguli, din `rules.json` generat de `scripts/export_rules.py`
  (tiparele, constantele de mai jos și mesajele fixe): după o schimbare aici, rulează exportul.
"""

from __future__ import annotations

import hashlib
import ipaddress
import re
import unicodedata
from dataclasses import dataclass
from typing import Literal
from urllib.parse import SplitResult, urlsplit

from app.contracts import Finding, Pattern, Risk

Direction = Literal["received", "sent"]

# ------------------------------------------------------------ normalizare

# apostrofuri tipografice → ', cratime și liniuțe → -, spațiu neîntrerupt (U+00A0) → spațiu
_CHAR_MAP = {chr(c): "'" for c in (0x2018, 0x2019, 0x201B)} | {
    chr(c): "-" for c in (0x2010, 0x2011, 0x2012, 0x2013, 0x2014)} | {chr(0x00A0): " "}


def _fold_with_index(text: str) -> tuple[str, tuple[int, ...]]:
    """Text fără diacritice, cu litere mici și spații comprimate + poziția originală."""
    chars: list[str] = []
    index: list[int] = []
    space_at = -1
    for i, raw in enumerate(text):
        ch = _CHAR_MAP.get(raw, raw)
        if ch.isspace():
            space_at = i if space_at < 0 else space_at
            continue
        if space_at >= 0 and chars:
            chars.append(" ")
            index.append(space_at)
        space_at = -1
        for part in unicodedata.normalize("NFKD", ch):
            for low in part.lower():
                if not unicodedata.combining(low):
                    chars.append(low)
                    index.append(i)
    return "".join(chars), tuple(index)


def fold(text: str) -> str:
    return _fold_with_index(text)[0]


def _original(text: str, index: tuple[int, ...], start: int, end: int) -> str:
    return text[index[start] : index[end - 1] + 1]


_NEGATION = re.compile(r"\b(?:nu|n-|niciodata|nicicand|nimanui|nici)\b")
_CONDITIONAL = re.compile(r"\bdaca nu\b|\baltfel\b")
_CLAUSE_BREAKS = ".;:!?,"
_NEGATION_WINDOW_WORDS = 5


def _clause_start(folded: str, pos: int) -> int:
    for i in range(pos - 1, -1, -1):
        inside_number = 0 < i < len(folded) - 1 and (folded[i - 1] + folded[i + 1]).isdigit()
        # „2.000”, „4,99” nu închid propoziția
        if folded[i] in _CLAUSE_BREAKS and not inside_number:
            return i + 1
    return 0


def _negated(folded: str, start: int) -> bool:
    """Negație în aceeași propoziție, în ultimele 5 cuvinte dinaintea potrivirii."""
    prefix = _CONDITIONAL.sub(" ", folded[_clause_start(folded, start) : start])
    return bool(_NEGATION.search(" ".join(prefix.split()[-_NEGATION_WINDOW_WORDS:])))


# ------------------------------------------------------------------ regulile


@dataclass(frozen=True)
class _Rule:
    pattern: Pattern
    confidence: float
    regex: re.Pattern[str]
    context: re.Pattern[str] | None = None  # trebuie să apară undeva în context
    boost: re.Pattern[str] | None = None  # aproape de potrivire: încrederea crește
    boosted: float = 0.0


def _r(source: str) -> re.Pattern[str]:
    return re.compile(source)


_BANK_CONTEXT = _r(
    r"securi\w*|suspect\w*|fraud\w*|\bblocat\w*|\bblocar\w*|deblocar\w*|compromis\w*"
    r"|\bfur(?:t|a|at|ate|ati)\b|\batac\w*|hacker\w*|neautorizat\w*"
)
_COURIER_CONTEXT = _r(r"\b(?:colet\w*|curier\w*|livrar\w*|awb|expeditie\w*|posta)\b")
_URGENCY = _r(
    r"\b(?:urgent\w*|repede|imediat|acum|azi|astazi|in seara asta|cat mai curand|nu e timp)\b"
)
_MONEY = r"(?:\d[\d.,]*\s*(?:de\s+)?(?:lei|ron|euro|eur|€|dolari)|\bbanii?\b)"
_FILL = r"(?:\s+\S+){0,3}?\s+"

_RULES: tuple[_Rule, ...] = (
    # număr schimbat / telefon nou
    _Rule(Pattern.CHANGED_NUMBER, 0.85, _r(
        r"\b(?:mi-?am|am|si-?a)\s+schimbat\s+(?:numarul|nr\b|telefonul)"
        r"|\b(?:am|e|este)\s+(?:un\s+)?numar\s+nou\b|\bnoul\s+(?:meu\s+)?numar\b"
        r"|\bnumarul\s+(?:meu\s+)?nou\b")),
    _Rule(Pattern.CHANGED_NUMBER, 0.7, _r(
        r"\bmi s-?a (?:stricat|furat) (?:telefonul|mobilul)\b"
        r"|\b(?:am|mi-?am) (?:pierdut|spart|stricat) (?:telefonul|mobilul)\b")),
    # cerere de bani; cu urgență aproape, încrederea urcă
    _Rule(Pattern.URGENT_MONEY, 0.6, _r(
        r"\b(?:am nevoie|imi trebuie|trebuie sa dau|trimite(?:-mi|ti(?:-mi)?)?|da-?mi|dati-?mi"
        r"|imprumuta(?:-mi)?|imprumutati-?mi|vireaza|virati|transfera(?:ti)?|depune(?:ti)?"
        r"|plateste|platiti|achita(?:ti)?)\b[^.!?]{0,40}?" + _MONEY),
        boost=_URGENCY, boosted=0.8),
    # cerere de cod, PIN, parolă, date de card
    _Rule(Pattern.CODE_REQUEST, 0.9, _r(
        r"\b(?:spune(?:ti)?|comunica(?:ti)?|dati|da-?mi|dicteaza|dictati|citeste|cititi"
        r"|trimite(?:ti)?|cerem|cere|cerut|solicitam|furnizati|transmite(?:ti)?)"
        r"(?:-mi|-ne|-l)?\b" + _FILL +
        r"(?:codul|codurile|coduri|cod|pin(?:-ul|ul)?|parola|cvv|datele (?:cardului|de card))\b")),
    _Rule(Pattern.CODE_REQUEST, 0.85, _r(
        r"\b(?:introdu(?:ceti)?|completati|completeaza|actualizati|confirmati|verificati)\b"
        + _FILL + r"(?:datele (?:cardului|de card|bancare)|cvv|pin-ul|pinul)\b")),
    # „cont sigur”
    _Rule(Pattern.SAFE_ACCOUNT, 0.9, _r(
        r"\bcont(?:ul)?\s+(?:sigur|de siguranta|securizat|protejat|special|de protectie)\b"
        r"|\b(?:mutati|muta|mutam|transferati|transferam|virati|retrageti|scoateti)\s+"
        r"(?:\S+\s+){0,2}?banii\b")),
    # acces la distanță
    _Rule(Pattern.REMOTE_ACCESS, 0.9, _r(
        r"\b(?:anydesk|any desk|teamviewer|team viewer|rustdesk|quick ?support|ultraviewer"
        r"|acces la distanta|control de la distanta)\b")),
    # sub WARN_SOFT: doar indiciu („descarcă aplicația băncii din magazinul oficial” e legitim)
    _Rule(Pattern.REMOTE_ACCESS, 0.45, _r(
        r"\b(?:instalati|instaleaza|descarcati|descarca)\s+(?:\S+\s+){0,2}?"
        r"(?:aplicatia|aplicatie|programul|un program)\b")),
    # se dă drept bancă
    _Rule(Pattern.BANK_IMPERSONATION, 0.7, _r(
        r"\b(?:sunt|suntem|va sun|va sunam|va contactam|va scriem|te sun|te sunam)\s+"
        r"(?:\S+\s+){0,4}?banc\w*"), context=_BANK_CONTEXT),
    _Rule(Pattern.BANK_IMPERSONATION, 0.7, _r(
        r"\b(?:departamentul|serviciul|echipa)\s+(?:de\s+)?(?:securitate|antifrauda|fraude)\b"
        r"|\b(?:contul|cardul)\s+(?:dvs\.?|dumneavoastra|tau)\s+(?:a fost|este|va fi)\s+"
        r"(?:blocat|suspendat|restrictionat|compromis)\w*")),
    # rudă la necaz
    _Rule(Pattern.RELATIVE_IN_TROUBLE, 0.8, _r(
        r"\bam (?:facut|avut|produs) (?:un )?accident\b"
        r"|\bsunt (?:la politie|arestat|retinut|in arest|la spital|in spital)\b"
        r"|\b(?:nepotul|fiul|fiica|nepoata) (?:dumneavoastra|dvs\.?|tau|ta) (?:a facut|a avut"
        r"|este|e) (?:un accident|la politie|retinut|arestat|in spital)\b"
        r"|\bcautiune\b|\bsa nu (?:intru|ajung) la inchisoare\b"
        r"|\b(?:avocatul|politistul|procurorul)\b[^.!?]{0,50}\b(?:banii?|lei|euro)\b")),
    # taxă de curier
    _Rule(Pattern.COURIER_FEE, 0.8, _r(
        r"\b(?:taxa|taxe|taxei)\b[^.!?]{0,40}?(?:vamal\w*|suplimentar\w*|de livrare"
        r"|de reexpediere|de depozitare|de procesare|neachitat\w*)"), context=_COURIER_CONTEXT),
    _Rule(Pattern.COURIER_FEE, 0.7, _r(
        r"\b(?:coletul|expeditia|livrarea)\s+(?:dvs\.?\s+|dumneavoastra\s+|tau\s+)?"
        r"(?:este\s+|a fost\s+)?(?:retinut|blocat|suspendat|oprit|in asteptare)\w*")),
    # premiu
    _Rule(Pattern.PRIZE, 0.75, _r(
        r"\b(?:ati|ai|esti|sunteti) (?:castigat|fost (?:selectat|ales|desemnat|extras))\w*"
        r"|\bcastigatorul\b")),
    _Rule(Pattern.PRIZE, 0.6, _r(
        r"\b(?:premiu|premiul|premiile|voucher(?:ul)?|tombola|extragerea?)\b")),
)

_BOOST_WINDOW_CHARS = 60  # urgența contează la cel mult atâtea caractere de potrivire
_CALL_TO_ACTION = _r(
    r"\b(?:accesati|acceseaza|click|apasati|apasa|intrati|intra pe|completati|deschideti|aici)\b"
)

# ------------------------------------------------------- linkuri și numere

_LINK_RE = re.compile(
    r"(?:https?://|www\.)[^\s<>\"'«»]+"
    r"|\b(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+(?:ro|com|net|org|eu|info|top|xyz|click"
    r"|online|site|live|icu|ly|me|io|biz|link|shop|app)\b(?:/[^\s<>\"'«»]*)?",
    re.IGNORECASE,
)
_LINK_TRAILING = ".,;:!?)»\"'"  # punctuația de după link nu face parte din el
_PHONE_RE = re.compile(
    r"(?<![\d+])(?:(?:\+|00)40[\s.-]?|0)[237]\d{2}[\s.-]?\d{3}[\s.-]?\d{3}(?!\d)"
    r"|(?<![\d+])\+(?!40)\d{1,3}(?:[\s.-]?\d){6,12}(?!\d)"
)
_SHORTENERS = frozenset({"bit.ly", "tinyurl.com", "t.ly", "is.gd", "cutt.ly", "rb.gy", "goo.gl",
                         "ow.ly", "shorturl.at", "tiny.cc", "s.id", "t.co"})
_RISKY_TLDS = frozenset({"top", "xyz", "click", "online", "site", "live", "icu", "buzz", "info",
                         "rest", "cfd", "sbs", "link", "shop", "loan", "win", "bid"})
_BRAND_TOKENS = frozenset({"bcr", "brd", "ing", "cec", "fan", "dpd", "gls", "olx"})
_BRAND_PARTS = (
    "banca", "bank", "raiffeisen", "transilvania", "revolut", "posta", "curier", "courier",
    "colet", "livrare", "sameday", "cargus", "emag", "anaf", "ghiseul", "politia",
)
_OFFICIAL = frozenset({
    "bancatransilvania.ro", "bcr.ro", "brd.ro", "ing.ro", "raiffeisen.ro", "cec.ro",
    "revolut.com", "posta-romana.ro", "fancourier.ro", "sameday.ro", "cargus.ro", "dpd.ro",
    "emag.ro", "olx.ro", "anaf.ro", "ghiseul.ro", "politiaromana.ro", "dnsc.ro", "gov.ro",
})
_SECOND_LEVEL = frozenset({"com", "gov", "org", "co"})  # „x.com.ro”: domeniul are trei părți
# Punctele unui link necunoscut; de la HIGH puncte riscul e mare, de la MEDIUM mediu.
_LINK_POINTS = {"shortener": 2, "risky_tld": 1, "brand": 2, "hyphens": 1}
_LINK_SCORE = {"high": 3, "medium": 2}
_MIN_HYPHENS = 2


@dataclass(frozen=True)
class LinkAssessment:
    domain: str
    risk: Literal["none", "low", "medium", "high"]
    reasons: tuple[str, ...]


def extract_links(text: str) -> list[str]:
    """Linkurile exact cum apar în text (fără punctuația de la final)."""
    found = (m.group(0).rstrip(_LINK_TRAILING) for m in _LINK_RE.finditer(text))
    return list(dict.fromkeys(link for link in found if link))


def extract_numbers(text: str) -> list[str]:
    """Numerele de telefon exact cum apar în text."""
    return list(dict.fromkeys(m.group(0).strip() for m in _PHONE_RE.finditer(text)))


def normalize_number(raw: str) -> str:
    digits = re.sub(r"\D", "", raw)
    if raw.strip().startswith("+"):
        return "+" + digits
    if digits.startswith("00"):
        return "+" + digits[2:]
    if digits.startswith("0"):
        return "+40" + digits[1:]
    return "+" + digits


_CONTROL_CHARS = re.compile(r"[\x00-\x20\x7f]")


def _clean_url(url: str) -> str:
    """Ca un browser: „\\” devine „/”, iar caracterele de control și spațiile dispar."""
    return _CONTROL_CHARS.sub("", url.replace("\\", "/"))


_WEB_SCHEME = re.compile(r"https?://", re.IGNORECASE)


def _split(url: str) -> SplitResult | None:
    """Un singur parser pentru link_host și assess_link; None dacă adresa e stricată."""
    cleaned = _clean_url(url)
    candidate = cleaned if _WEB_SCHEME.match(cleaned) else "http://" + cleaned
    try:
        parts = urlsplit(candidate)
        _ = parts.port  # un port gol sau nenumeric ridică ValueError
    except ValueError:
        return None
    return parts


def link_host(url: str) -> str:
    parts = _split(url)
    host = (parts.hostname or "").lower() if parts else ""
    return host[4:] if host.startswith("www.") else host


def _registered(host: str) -> str:
    labels = host.split(".")
    if len(labels) >= 3 and labels[-2] in _SECOND_LEVEL:
        return ".".join(labels[-3:])
    return ".".join(labels[-2:])


def _looks_like_brand(host: str) -> bool:
    tokens = set(re.split(r"[.-]", host))
    return bool(tokens & _BRAND_TOKENS) or any(part in host for part in _BRAND_PARTS)


def assess_link(url: str) -> LinkAssessment:
    """Analiză locală, fără rețea: scurtătoare, terminații riscante, imitații de branduri."""
    parts = _split(url)
    if parts is None:
        return LinkAssessment("", "high", ("adresă stricată, făcută să încurce",))
    host = link_host(url)
    if not host:
        return LinkAssessment("", "medium", ("adresă neclară",))
    if "@" in parts.netloc or "\\" in url or parts.netloc.endswith(":"):
        # user@host sau „\\”: adresa arată un site și deschide altul; nu contează lista oficială
        return LinkAssessment(host, "high", ("adresă care ascunde site-ul real",))
    registered = _registered(host)
    if registered in _OFFICIAL or host in _OFFICIAL:
        return LinkAssessment(host, "none", ("domeniu oficial cunoscut",))
    try:
        ipaddress.ip_address(host)
        return LinkAssessment(host, "high", ("adresă IP în loc de nume",))
    except ValueError:
        pass
    if "xn--" in host:
        return LinkAssessment(host, "high", ("litere care imită alte litere",))
    checks = (
        (registered in _SHORTENERS, "shortener", "link scurtat; destinația nu se vede"),
        (host.rsplit(".", 1)[-1] in _RISKY_TLDS, "risky_tld", "terminație folosită des în înșelătorii"),
        (_looks_like_brand(host), "brand", "numele unei bănci sau firme, pe alt site"),
        (host.count("-") >= _MIN_HYPHENS, "hyphens", "multe cratime în nume"),
    )
    hits = [(_LINK_POINTS[name], reason) for found, name, reason in checks if found]
    score = sum(points for points, _ in hits)
    risk = ("high" if score >= _LINK_SCORE["high"]
            else "medium" if score >= _LINK_SCORE["medium"] else "low")
    return LinkAssessment(host, risk, tuple(r for _, r in hits) or ("domeniu necunoscut",))


# ------------------------------------------------------------- detecția


def make_finding(
    agent: str, pattern: Pattern, confidence: float, evidence: str,
    direction: Direction = "received", needs_context: bool = False,
) -> Finding:
    """Constatare cu id determinist (același agent, tipar și citat → același id)."""
    digest = hashlib.sha256(f"{agent}|{pattern}|{direction}|{evidence}".encode()).hexdigest()
    return Finding(
        finding_id=f"fnd_{digest[:16]}", source_event_ids=[], agent=agent, pattern=pattern,
        confidence=round(confidence, 2), evidence=evidence, direction=direction,
        needs_context=needs_context,
    )


_LINK_CONFIDENCE = {"high": 0.85, "medium": 0.7}
_LINK_CTA_CONFIDENCE = 0.55


def _link_confidence(text: str, link: str) -> float:
    risk = assess_link(link).risk
    if risk == "low" and _CALL_TO_ACTION.search(fold(text)):
        return _LINK_CTA_CONFIDENCE  # domeniu necunoscut, dar mesajul împinge spre el
    return _LINK_CONFIDENCE.get(risk, 0.0)


def detect(
    text: str, *, context: str | None = None, direction: Direction = "received",
    agent: str = "rules",
) -> list[Finding]:
    """Constatările regulilor pe un text; câte una pe tipar, cea cu încrederea maximă."""
    folded, index = _fold_with_index(text)
    folded_context = fold(context) if context is not None else folded
    best: dict[Pattern, tuple[float, str]] = {}
    for rule in _RULES:
        if rule.context is not None and not rule.context.search(folded_context):
            continue
        for match in rule.regex.finditer(folded):
            if _negated(folded, match.start()):
                continue
            confidence = rule.confidence
            window = (max(0, match.start() - _BOOST_WINDOW_CHARS), match.end() + _BOOST_WINDOW_CHARS)
            if rule.boost is not None and rule.boost.search(folded, *window):
                confidence = rule.boosted
            if confidence > best.get(rule.pattern, (0.0, ""))[0]:
                best[rule.pattern] = (confidence, _original(text, index, *match.span()))
    for link in extract_links(text):
        confidence = _link_confidence(text, link)
        if confidence > best.get(Pattern.PHISHING_LINK, (0.0, ""))[0]:
            best[Pattern.PHISHING_LINK] = (confidence, link)
    return [
        make_finding(agent, pattern, confidence, evidence, direction)
        for pattern, (confidence, evidence) in best.items()
    ]


def detect_segments(segments: list[tuple[str, str]], *, agent: str = "rules") -> list[Finding]:
    """Reguli pe replicile unui apel: vorbitorul „elder” dă direcția „sent”."""
    context = "\n".join(text for _, text in segments)
    best: dict[tuple[Pattern, str], Finding] = {}
    for speaker, text in segments:
        direction: Direction = "sent" if speaker == "elder" else "received"
        for finding in detect(text, context=context, direction=direction, agent=agent):
            key = (finding.pattern, finding.direction)
            if key not in best or finding.confidence > best[key].confidence:
                best[key] = finding
    return list(best.values())


# ------------------------------------------------- mesajele fixe ale Explicatorului

PRIORITY: tuple[Pattern, ...] = (
    Pattern.CODE_REQUEST, Pattern.SAFE_ACCOUNT, Pattern.REMOTE_ACCESS, Pattern.CHANGED_NUMBER,
    Pattern.RELATIVE_IN_TROUBLE, Pattern.PHISHING_LINK, Pattern.URGENT_MONEY,
    Pattern.COURIER_FEE, Pattern.PRIZE, Pattern.BANK_IMPERSONATION,
)

# Pe tipar: (ce am observat, titlu de cel mult 12 cuvinte, detaliu)
_FIXED: dict[Pattern, tuple[str, str, str]] = {
    Pattern.CODE_REQUEST: ("cerere de cod", "Nu da niciun cod. Nici băncii, nici altcuiva.",
                           "Banca nu îți cere niciodată codul primit prin SMS, PIN-ul sau parola."),
    Pattern.SAFE_ACCOUNT: ("„cont sigur”", "Nu muta banii. „Contul sigur” este o înșelătorie.",
                           "Nicio bancă nu îți cere să muți banii ca să-i protejeze."),
    Pattern.REMOTE_ACCESS: ("cerere să instalezi o aplicație", "Nu instala nimic la cererea cuiva de la telefon.",
                            "Aplicațiile de acces la distanță îi lasă pe hoți în telefonul tău."),
    Pattern.CHANGED_NUMBER: ("număr schimbat", "Atenție: cineva spune că are număr nou. Verifică întâi.",
                             "Sună persoana la numărul vechi, pe care îl știi."),
    Pattern.RELATIVE_IN_TROUBLE: ("rudă la necaz", "Nu trimite bani. Sună-ți ruda la numărul știut.",
                                  "Povestea cu accidentul sau poliția este o înșelătorie des întâlnită."),
    Pattern.PHISHING_LINK: ("link suspect", "Nu deschide linkul din mesaj.",
                            "Linkul poate duce pe un site fals, care îți fură datele sau banii."),
    Pattern.URGENT_MONEY: ("cerere de bani", "Cineva îți cere bani. Nu trimite nimic încă.",
                           "Graba este semnul obișnuit al înșelătoriilor."),
    Pattern.COURIER_FEE: ("taxă de curier", "Nu plăti taxa. Curierii nu cer bani prin link.",
                          "Mesajele despre colete reținute și taxe mici sunt o înșelătorie frecventă."),
    Pattern.PRIZE: ("premiu promis", "Nu ai câștigat nimic. Nu da date și nici bani.",
                    "Premiile pentru care plătești sau îți dai datele sunt înșelătorii."),
    Pattern.BANK_IMPERSONATION: ("cineva care se dă drept bancă", "S-ar putea să nu fie banca. Închide și sună tu.",
                                 "Sună la numărul de pe spatele cardului ca să verifici."),
}
OBSERVED_LABEL: dict[Pattern, str] = {p: label for p, (label, _, _) in _FIXED.items()}
FIXED_MESSAGES: dict[Pattern, tuple[str, str]] = {p: (h, d) for p, (_, h, d) in _FIXED.items()}

NONE_MESSAGE = (
    "Nu am observat nimic suspect",
    "Mesajul nu seamănă cu înșelătoriile cunoscute. Dacă ai totuși o îndoială, "
    "întreabă pe cineva apropiat.",
    "Am înțeles",
)


BUTTON_LABEL: dict[Risk, str] = {Risk.HIGH: "Cere ajutor", Risk.MEDIUM: "Sun pe cineva cunoscut"}
# Detaliul pentru omul protejat: detaliul fix al tiparului principal + ce am observat
OBSERVED_TEMPLATE = "{detail} Am observat: {observed}."
OBSERVED_SEPARATOR = ", "

# Pentru omul de sprijin: (început de titlu, final de detaliu, buton)
HELPER_MESSAGE = ("Posibilă înșelătorie:", "Sună persoana și verificați împreună.", "Sun acum")


def ordered(patterns: list[Pattern]) -> list[Pattern]:
    """Tiparele unice, în ordinea priorității pentru mesaj (cel mai grav primul)."""
    unique = [p for p in dict.fromkeys(patterns) if p != Pattern.NONE]
    return sorted(unique, key=lambda p: PRIORITY.index(p) if p in PRIORITY else len(PRIORITY))
