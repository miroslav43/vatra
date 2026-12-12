"""Contul unui membru: crearea, intrarea, recuperarea și parola. Apelantul face commit.

La intrare, un nume inexistent și o parolă greșită dau același răspuns, după aceeași muncă: altfel s-ar afla
ce nume există. Ordinea blocărilor: Member → Account → Device.
"""

from __future__ import annotations

import hmac
import logging
import threading
from datetime import datetime

from sqlalchemy import select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.accounts import rules
from app.api.auth import hash_token
from app.api.ratelimit import TOO_MANY, ClientKeys, ClientLimit, SlidingWindowLimiter
from app.db import Member
from app.db_accounts import Account
from app.family import errors
from app.secret_hash import hash_secret, verify_secret

log = logging.getLogger("vatra.accounts")

_PASSWORD_P = 5                  # parola apără tot profilul, deci costă de 5 ori cât un PIN
_RECOVERY_LABEL = "recovery:"
_QUARTER_HOUR_S, _HOUR_S = 15 * 60, 60 * 60

_WRONG_LOGIN = "Numele de utilizator sau parola nu sunt corecte."
_WRONG_RECOVERY = "Numele de utilizator sau codul de recuperare nu sunt corecte."
_WRONG_PASSWORD = "Parola de acum nu este corectă."
_TAKEN = "Numele acesta de utilizator e deja luat. Alege altul."
_HAS_ACCOUNT = "Ai deja un cont. Intră cu el sau schimbă-i parola din Setări."
_NO_ACCOUNT = "Încă nu ai un cont."
_NEEDS_USERNAME = "Alege și un nume de utilizator pentru copil."

# Greșelile se numără pe client și pe nume: nici un loc nu încearcă multe parole, nici mai multe locuri același nume.
_client_failures = ClientLimit(
    SlidingWindowLimiter(limit=10, window_s=_QUARTER_HOUR_S), SlidingWindowLimiter(limit=30, window_s=_QUARTER_HOUR_S)
)
_name_failures = SlidingWindowLimiter(limit=20, window_s=_QUARTER_HOUR_S)
# Și intrările reușite fac câte un dispozitiv, deci au și ele o limită.
_client_logins = ClientLimit(
    SlidingWindowLimiter(limit=60, window_s=_HOUR_S), SlidingWindowLimiter(limit=180, window_s=_HOUR_S)
)
_password_checks = SlidingWindowLimiter(limit=10, window_s=_QUARTER_HOUR_S)
_username_tries = SlidingWindowLimiter(limit=30, window_s=_HOUR_S)
# scrypt ia 16 MB și ~200 ms: cel mult patru deodată, ca un val de încercări să nu umple memoria.
_hash_slots = threading.BoundedSemaphore(4)
_decoy_hash = hash_secret("un hash pentru numele care nu există", p=_PASSWORD_P)


def of_member(db: Session, member_id: str) -> Account | None:
    return db.get(Account, member_id)


def create(db: Session, member: Member, username: str, password: str, now: datetime) -> tuple[Account, str]:
    """Contul unui adult sau al bunicii și codul lui de recuperare, arătat o singură dată."""
    if of_member(db, member.id) is not None:
        raise errors.conflict(_HAS_ACCOUNT)
    code = rules.new_recovery_code()
    account = _save(db, member.id, username, password, now)
    account.recovery_hash = _recovery_hash(code)
    db.flush()
    log.info("accounts.created member_id=%s", member.id)
    return account, code


def set_for_kid(db: Session, kid: Member, username: str | None, password: str, by: str, now: datetime) -> Account:
    """Contul copilului, pus sau schimbat de tutore. Fără cod de recuperare: parola uitată o schimbă tot el."""
    existing = _locked(db, kid.id)
    if username is None and existing is None:
        raise errors.invalid(_NEEDS_USERNAME)
    account = _save(db, kid.id, username or existing.username, password, now)
    log.info("accounts.kid_account_set kid_id=%s by=%s", kid.id, by)
    return account


def login(db: Session, client: ClientKeys, username: str, password: str) -> Account:
    """Contul, dacă numele și parola se potrivesc; 429 după prea multe greșeli."""
    name = _open_attempt(client, username)
    with _hash_slots:
        _refuse_if_blocked(client, name)      # cine a așteptat la rând poate fi blocat între timp
        account = _by_username(db, name)
        stored = account.password_hash if account is not None else _decoy_hash
        matches = verify_secret(rules.normalize_password(password), stored)
        if account is None or not matches:
            _failed(client, name)
            raise errors.invalid(_WRONG_LOGIN)
    # Parola s-a putut schimba cât o verificam pe cea veche: fără asta, dispozitivul nou ar scăpa de deconectare.
    current = _locked(db, account.member_id)
    if current is None or current.password_hash != stored:
        raise errors.invalid(_WRONG_LOGIN)
    return current


def recover(
    db: Session, client: ClientKeys, username: str, code: str, new_password: str, now: datetime
) -> tuple[Account, str]:
    """Parolă nouă cu ajutorul codului; codul folosit nu mai merge, primește altul."""
    name = _open_attempt(client, username)
    given = _recovery_hash(rules.normalize_recovery_code(code))
    member_id = db.scalar(select(Account.member_id).where(Account.username == name))
    account = _locked(db, member_id) if member_id is not None else None
    stored = (account.recovery_hash if account is not None else None) or ""
    if account is None or not hmac.compare_digest(stored, given):
        _failed(client, name)
        raise errors.invalid(_WRONG_RECOVERY)
    _set_password(account, new_password, now)
    fresh = rules.new_recovery_code()
    account.recovery_hash = _recovery_hash(fresh)
    db.flush()
    log.info("accounts.recovered member_id=%s", account.member_id)
    return account, fresh


def change_password(db: Session, member_id: str, current: str, new: str, now: datetime) -> str:
    """Vine cu un cod de recuperare nou: cine știa parola veche și-ar fi putut face unul al lui."""
    account = _confirmed(db, member_id, current)
    _set_password(account, new, now)
    code = rules.new_recovery_code()
    account.recovery_hash = _recovery_hash(code)
    db.flush()
    log.info("accounts.password_changed member_id=%s", member_id)
    return code


def renew_recovery_code(db: Session, member_id: str, current: str) -> str:
    account = _confirmed(db, member_id, current)
    code = rules.new_recovery_code()
    account.recovery_hash = _recovery_hash(code)
    db.flush()
    log.info("accounts.recovery_renewed member_id=%s", member_id)
    return code


# ----------------------------------------------------------------- ajutoare


def _recovery_hash(code: str) -> str:
    return hash_token(_RECOVERY_LABEL + rules.normalize_recovery_code(code))


def _locked(db: Session, member_id: str) -> Account | None:
    """Contul, recitit și blocat până la commit. Membrul întâi, ca la ștergerea lui sau a zonei copilului."""
    db.execute(select(Member.id).where(Member.id == member_id).with_for_update(read=True))
    return db.scalar(
        select(Account)
        .where(Account.member_id == member_id)
        .with_for_update()
        .execution_options(populate_existing=True)
    )


def _by_username(db: Session, username: str) -> Account | None:
    return db.scalar(select(Account).where(Account.username == username))


def _save(db: Session, member_id: str, raw_username: str, raw_password: str, now: datetime) -> Account:
    if _username_tries.blocked(member_id):    # „e deja luat” spune că un nume există: nu se întreabă la nesfârșit
        raise errors.too_many(TOO_MANY)
    _username_tries.hit(member_id)
    username = rules.checked_username(raw_username)
    password = rules.checked_password(raw_password, username)
    owner = db.scalar(select(Account.member_id).where(Account.username == username))
    if owner is not None and owner != member_id:
        raise errors.conflict(_TAKEN)
    account = of_member(db, member_id)
    if account is None:
        account = Account(member_id=member_id, created_at=now)
    account.username = username
    with _hash_slots:
        account.password_hash = hash_secret(password, p=_PASSWORD_P)
    account.password_changed_at = now
    db.add(account)
    try:
        db.flush()
    except IntegrityError as exc:             # alt om a luat același nume în aceeași clipă
        db.rollback()
        raise errors.conflict(_TAKEN) from exc
    return account


def _set_password(account: Account, raw: str, now: datetime) -> None:
    password = rules.checked_password(raw, account.username)
    with _hash_slots:
        account.password_hash = hash_secret(password, p=_PASSWORD_P)
    account.password_changed_at = now


def _confirmed(db: Session, member_id: str, current: str) -> Account:
    """Contul meu, după ce am scris parola de acum."""
    account = _locked(db, member_id)
    if account is None:
        raise errors.not_found(_NO_ACCOUNT)
    with _hash_slots:
        if _password_checks.blocked(member_id):
            raise errors.too_many(TOO_MANY)
        if not verify_secret(rules.normalize_password(current), account.password_hash):
            _password_checks.hit(member_id)
            raise errors.forbidden(_WRONG_PASSWORD)
    return account


def _open_attempt(client: ClientKeys, raw_username: str) -> str:
    _client_logins.refuse_if_blocked(client)
    _client_logins.record(client)
    name = rules.normalize_username(raw_username)
    _refuse_if_blocked(client, name)
    return name


def _refuse_if_blocked(client: ClientKeys, name: str) -> None:
    _client_failures.refuse_if_blocked(client)
    if _name_failures.blocked(name):
        raise errors.too_many(TOO_MANY)


def _failed(client: ClientKeys, name: str) -> None:
    _client_failures.record(client)
    _name_failures.hit(name)
    log.info("accounts.refused")
