"""Notificările FCM, prin firebase-admin. Doar notificarea generică (00-MASTER §3):

    {title: "Vatra", body: "Ai o cerere de ajutor" | "O protecție s-a oprit" | …}, data: {kind}

Fără nume, situație sau conținut; detaliile se citesc din aplicație, după autentificare.
Fără credențiale (FCM_CREDENTIALS lipsă sau fișier inexistent/invalid) se loghează o singură
dată „fără credențiale”, iar livrarea rămâne pe polling.
"""

from __future__ import annotations

import logging
import threading
from collections.abc import Sequence
from dataclasses import dataclass
from enum import StrEnum
from pathlib import Path
from typing import Any

from app.config import settings
from app.contracts import SignalType
from app.family.push import FamilyPush
from app.kids.push import KidPush

log = logging.getLogger("vatra.worker.fcm")

TITLE = "Vatra"
HELP_BODY = "Ai o cerere de ajutor"
SHIELD_BODY = "O protecție s-a oprit"
PROPOSAL_BODY = "Cineva din familie vrea să vorbiți"  # fără nume: numele se vede doar în aplicație
BODIES: dict[str, str] = {
    SignalType.HELP_REQUEST.value: HELP_BODY,
    SignalType.HELP_NOW.value: HELP_BODY,
    SignalType.SHIELD_STATUS.value: SHIELD_BODY,
    SignalType.PROPOSAL.value: PROPOSAL_BODY,
    # zona copilului, către tutori: nici numele copilului, nici motivul
    KidPush.KID_REQUEST.value: "Cineva din familie îți cere voie",
    KidPush.KID_ALERT.value: "Ai ceva important de citit în Vatra",
    KidPush.KID_REMOVED.value: SHIELD_BODY,
    KidPush.KID_DEVICE.value: "Un dispozitiv nou a intrat în familie",
    KidPush.KID_TIER.value: "Vatra are o propunere pentru un copil",
    KidPush.KID_AGENT.value: "Vezi ce a hotărât Vatra azi",
    KidPush.KID_THEMES.value: "Profilul săptămânii are ceva de discutat",
    # schimbări în familie
    FamilyPush.FAMILY_JOINED.value: "Cineva a intrat în familie",
    FamilyPush.FAMILY_LEFT.value: "Cineva nu mai e în familie",
    FamilyPush.FAMILY_ROLE.value: "S-a schimbat un rol în familie",
    FamilyPush.KID_OFFER.value: "Cineva te roagă să ai grijă de un copil",
    FamilyPush.KID_GUARDIANS.value: "S-au schimbat tutorii unui copil",
    FamilyPush.KID_GONE.value: "Zona unui copil a fost ștearsă",
    # ALL_GOOD nu are notificare (principiul 9): rezumatul se vede doar în inbox.
}
# Cu aplicația în fundal, canalul îl alege sistemul: fără asta, „Cer voie” ar suna ca o cerere de ajutor.
CHANNELS: dict[str, str] = {
    kind.value: "kids" for kind in (*KidPush, *FamilyPush) if kind is not KidPush.KID_ALERT
}
_APP_NAME = "vatra"


class PushOutcome(StrEnum):
    SENT = "SENT"                      # cel puțin un dispozitiv a primit notificarea
    NO_CREDENTIALS = "NO_CREDENTIALS"  # FCM neconfigurat: rămâne polling-ul
    NO_TOKENS = "NO_TOKENS"            # destinatarul nu are niciun token valid: rămâne polling-ul
    FAILED = "FAILED"                  # eroare trecătoare: se reîncearcă


@dataclass(frozen=True)
class PushResult:
    outcome: PushOutcome
    invalid_tokens: tuple[str, ...] = ()


_lock = threading.Lock()
_state: dict[str, Any] = {"app": None, "disabled": False}


def _firebase_app() -> Any | None:
    with _lock:
        if _state["app"] is not None:
            return _state["app"]
        if _state["disabled"]:
            return None
        path = settings.fcm_credentials
        if not path or not Path(path).is_file():
            _state["disabled"] = True
            log.warning("worker.fcm_disabled fără credențiale; livrările rămân pe polling")
            return None
        try:
            import firebase_admin
            from firebase_admin import credentials

            _state["app"] = firebase_admin.initialize_app(credentials.Certificate(path), name=_APP_NAME)
        except (ValueError, OSError) as exc:
            _state["disabled"] = True
            log.error("worker.fcm_disabled credențiale invalide type=%s", type(exc).__name__)
            return None
        log.info("worker.fcm_ready")
        return _state["app"]


def send_generic(tokens: Sequence[str], kind: str) -> PushResult:
    """Trimite notificarea generică pe toate dispozitivele destinatarului."""
    app = _firebase_app()
    if app is None:
        return PushResult(PushOutcome.NO_CREDENTIALS)
    if not tokens:
        return PushResult(PushOutcome.NO_TOKENS)

    from firebase_admin import messaging

    message = messaging.MulticastMessage(
        tokens=list(tokens),
        notification=messaging.Notification(title=TITLE, body=BODIES.get(kind, HELP_BODY)),
        data={"kind": kind},
        android=messaging.AndroidConfig(
            priority="high", notification=messaging.AndroidNotification(channel_id=CHANNELS.get(kind))
        ),
    )
    try:
        response = messaging.send_each_for_multicast(message, app=app)
    except Exception as exc:  # noqa: BLE001 - rețea, autentificare Google: doar tipul în log
        log.warning("worker.fcm_error type=%s", type(exc).__name__)
        return PushResult(PushOutcome.FAILED)

    invalid = tuple(
        token
        for token, item in zip(tokens, response.responses, strict=False)
        if not item.success
        and isinstance(item.exception, (messaging.UnregisteredError, messaging.SenderIdMismatchError))
    )
    if response.success_count > 0:
        return PushResult(PushOutcome.SENT, invalid)
    if len(invalid) == len(tokens):
        return PushResult(PushOutcome.NO_TOKENS, invalid)
    return PushResult(PushOutcome.FAILED, invalid)
