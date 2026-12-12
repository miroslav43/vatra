"""Contractul conturilor (docs/plans/WP-K3-conturi.md). Forma exactă a numelui și a parolei o verifică
`app/accounts/rules.py`, ca mesajul să fie în română; aici sunt doar limitele largi."""

from __future__ import annotations

from datetime import datetime
from enum import StrEnum

from pydantic import Field

from app.contracts import AcceptResponse, Model
from app.contracts_kids import KidDeviceKind

LABEL_MAX_LENGTH = 60
_USERNAME_MAX = 64
_PASSWORD_MAX = 128


class LoginKind(StrEnum):
    """Pe ce se intră. TV și BROWSER sunt ale copilului; WEB e pagina omului de sprijin."""

    PHONE = "PHONE"
    TV = "TV"
    BROWSER = "BROWSER"
    WEB = "WEB"


class LoginRequest(Model):
    """`POST /account/login`, fără token: un dispozitiv nou pe același membru. Răspuns: `AcceptResponse`."""

    username: str = Field(min_length=1, max_length=_USERNAME_MAX)
    password: str = Field(min_length=1, max_length=_PASSWORD_MAX)
    kind: LoginKind = LoginKind.PHONE
    label: str | None = Field(default=None, max_length=LABEL_MAX_LENGTH)   # „Samsung A54”, „Chrome pe Windows”


class RecoverRequest(Model):
    """`POST /account/recover`, fără token: codul notat la crearea contului și o parolă nouă."""

    username: str = Field(min_length=1, max_length=_USERNAME_MAX)
    recovery_code: str = Field(min_length=1, max_length=40)
    new_password: str = Field(min_length=1, max_length=_PASSWORD_MAX)
    logout_others: bool = False
    kind: LoginKind = LoginKind.PHONE
    label: str | None = Field(default=None, max_length=LABEL_MAX_LENGTH)


class RecoverResponse(Model):
    session: AcceptResponse
    recovery_code: str           # altul; cel folosit nu mai merge


class AccountCreate(Model):
    """`POST /me/account`: contul meu. Al copilului îl face tutorele."""

    username: str = Field(min_length=1, max_length=_USERNAME_MAX)
    password: str = Field(min_length=1, max_length=_PASSWORD_MAX)


class AccountCreated(Model):
    username: str
    recovery_code: str           # se arată o singură dată


class AccountOut(Model):
    """`GET /me/account`. `username` None = încă nu are cont."""

    username: str | None = None
    managed_by_guardian: bool = False     # la copii: parola o schimbă părintele


class PasswordChange(Model):
    current_password: str = Field(min_length=1, max_length=_PASSWORD_MAX)
    new_password: str = Field(min_length=1, max_length=_PASSWORD_MAX)
    logout_others: bool = False


class PasswordConfirm(Model):
    """`POST /me/account/recovery-code`: un cod nou cere parola."""

    current_password: str = Field(min_length=1, max_length=_PASSWORD_MAX)


class RecoveryCodeOut(Model):
    recovery_code: str


class MyDeviceOut(Model):
    id: str
    kind: LoginKind
    label: str
    current: bool                # dispozitivul care întreabă
    last_seen_at: datetime | None = None
    created_at: datetime


# ------------------------------------------------------------- contul copilului


class KidAccountUpdate(Model):
    """`PUT /kids/{kid_id}/account`: tutorele pune sau schimbă contul copilului. Fără `username`, rămâne cel vechi."""

    username: str | None = Field(default=None, min_length=1, max_length=_USERNAME_MAX)
    password: str = Field(min_length=1, max_length=_PASSWORD_MAX)
    logout_devices: bool = False          # telefonul, TV-ul și browserul copilului cer din nou să intre


class KidLogoutRequest(Model):
    """`POST /me/kid/logout`: de pe telefonul copilului se iese doar cu PIN-ul părintelui."""

    pin: str = Field(pattern=r"^\d{4,8}$")


class PairPreview(Model):
    """`POST /kids/{kid_id}/devices/preview`: ce dispozitiv arată codul, înainte să fie conectat."""

    kind: KidDeviceKind
    label: str


class GuardianAccept(Model):
    """`POST /kids/{kid_id}/guardian-offer`: am citit acordul și vreau să fiu tutore."""

    consent_version: int = Field(ge=1)
