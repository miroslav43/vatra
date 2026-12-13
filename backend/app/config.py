"""Configurarea din variabile de mediu. Cheile stau doar aici, niciodată în cod."""

from __future__ import annotations

import os
from dataclasses import dataclass


class ConfigError(RuntimeError):
    """O variabilă de mediu lipsește sau are o valoare greșită."""


def _bool(name: str, default: bool) -> bool:
    raw = os.environ.get(name)
    if raw is None or raw == "":
        return default
    value = raw.strip().lower()
    if value in {"1", "true", "yes", "on"}:
        return True
    if value in {"0", "false", "no", "off"}:
        return False
    raise ConfigError(f"{name} trebuie să fie true sau false, nu {raw!r}")


def _int(name: str, default: int) -> int:
    raw = os.environ.get(name)
    if raw is None or raw == "":
        return default
    try:
        return int(raw)
    except ValueError as exc:
        raise ConfigError(f"{name} trebuie să fie un număr întreg, nu {raw!r}") from exc


def _non_negative_int(name: str, default: int) -> int:
    value = _int(name, default)
    if value < 0:
        raise ConfigError(f"{name} trebuie să fie 0 sau mai mare, nu {value}")
    return value


def _float(name: str, default: float) -> float:
    raw = os.environ.get(name)
    if raw is None or raw == "":
        return default
    try:
        value = float(raw)
    except ValueError as exc:
        raise ConfigError(f"{name} trebuie să fie un număr, nu {raw!r}") from exc
    if value <= 0:
        raise ConfigError(f"{name} trebuie să fie mai mare decât 0, nu {raw!r}")
    return value


def _str(name: str, default: str | None = None) -> str | None:
    raw = os.environ.get(name)
    return raw if raw not in (None, "") else default


@dataclass(frozen=True)
class Settings:
    anthropic_api_key: str | None
    anthropic_model: str
    llm_enabled: bool
    stt_provider: str
    stt_api_key: str | None
    fcm_credentials: str | None
    database_url: str | None
    device_token_secret: str | None
    escalation_seconds: int
    demo_call_scenario: str
    coordinator_timeout_s: float  # Vatra Coordonator: timpul maxim al modelului, apoi regula
    connection_timeout_s: float   # agentul Legătură: timpul maxim al modelului, apoi regula
    isolation_days: int           # Legătură: după câte zile fără contact apare sugestia (0 în demo)
    public_try: bool = True       # /v1/try/: oricine verifică un mesaj fără cont (limitat, nu salvează nimic)

    def require_api(self) -> None:
        """Pornirea API-ului și a worker-ului: oprește procesul cu un mesaj clar."""
        missing = [
            name
            for name, value in (
                ("DATABASE_URL", self.database_url),
                ("DEVICE_TOKEN_SECRET", self.device_token_secret),
            )
            if not value
        ]
        if missing:
            raise ConfigError("Lipsesc variabilele de mediu: " + ", ".join(missing))
        self.require_llm()

    def require_llm(self) -> None:
        if self.llm_enabled and not self.anthropic_api_key:
            raise ConfigError(
                "LLM_ENABLED=true, dar ANTHROPIC_API_KEY lipsește. "
                "Pune cheia în infra/.env sau pornește cu LLM_ENABLED=false (doar regulile de rezervă)."
            )


def load_settings() -> Settings:
    return Settings(
        anthropic_api_key=_str("ANTHROPIC_API_KEY"),
        anthropic_model=_str("ANTHROPIC_MODEL", "claude-haiku-5-5") or "claude-haiku-5-5",
        llm_enabled=_bool("LLM_ENABLED", True),
        stt_provider=(_str("STT_PROVIDER", "fake") or "fake").lower(),
        stt_api_key=_str("STT_API_KEY"),
        fcm_credentials=_str("FCM_CREDENTIALS"),
        database_url=_str("DATABASE_URL"),
        device_token_secret=_str("DEVICE_TOKEN_SECRET"),
        escalation_seconds=_int("ESCALATION_SECONDS", 60),
        demo_call_scenario=_str("DEMO_CALL_SCENARIO", "bank_fraud") or "bank_fraud",
        coordinator_timeout_s=_float("COORDINATOR_TIMEOUT_S", 3.0),
        connection_timeout_s=_float("CONNECTION_TIMEOUT_S", 3.0),
        isolation_days=_non_negative_int("ISOLATION_DAYS", 7),
        public_try=_bool("PUBLIC_TRY", True),
    )


settings = load_settings()
