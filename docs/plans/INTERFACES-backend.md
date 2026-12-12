# Interfețele backend-ului după WP-00a

Ce poate importa fiecare WP, cu semnăturile exacte. Contractele API (modelele Pydantic, enumerările, `SIGNAL_FIELDS`) sunt în `backend/app/contracts.py`, iar variabilele de mediu în `backend/app/config.py`; ambele sunt înghețate.

## Cum se rulează local

```bash
cd infra && cp .env.example .env     # parolă, DEVICE_TOKEN_SECRET; LLM_ENABLED=false dacă nu ai cheie
docker compose up -d --build         # postgres:16, api pe 127.0.0.1:8000, worker
curl -s localhost:8000/v1/health     # {"status":"ok"}
docker compose exec api python -m seed.seed --reset
docker compose exec api python -m scripts.haiku_smoke   # cere ANTHROPIC_API_KEY; fără ea iese cu codul 2
docker compose logs -f api worker
docker compose down -v               # oprește și șterge volumul bazei
```

Documentația OpenAPI: `http://localhost:8000/v1/docs`. Deploy-ul pe VM: `infra/DEPLOY.md`.

Comenzile `python -m ...` rulează din `backend/` (în container, `WORKDIR /app` este `backend/`): pachetele de top sunt `app`, `seed`, `scripts`.

## `app/db.py`

SQLAlchemy 2.0, sincron, psycopg 3, stil `Mapped`/`mapped_column`.

```python
engine: Engine                        # create_engine(DATABASE_URL, pool_pre_ping=True, hide_parameters=True)
SessionLocal: sessionmaker[Session]   # autoflush=False, expire_on_commit=False
class Base(DeclarativeBase)           # datetime -> DateTime(timezone=True)

def get_db() -> Iterator[Session]                 # dependență FastAPI; ruta face singură db.commit()
@contextmanager
def session_scope() -> Iterator[Session]          # worker, scripturi: commit la final, rollback la eroare
def init_db() -> None                             # create_all sub pg_advisory_xact_lock (api, worker, seed)
def new_id(prefix: str) -> str                    # f"{prefix}_{uuid4().hex[:12]}"
def utcnow() -> datetime                          # datetime.now(timezone.utc)

class OutboxKind(StrEnum):   PUSH, ESCALATE
class OutboxStatus(StrEnum): PENDING, DONE, FAILED, CANCELLED
class AppealStatus(StrEnum): OPEN, RESOLVED
```

`app.db` ridică `ConfigError` la import dacă lipsește `DATABASE_URL`; acceptă și `postgresql://`, pe care îl trece pe `postgresql+psycopg://`.

**Tabele** (toate coloanele de enumerare sunt `String`; scrie mereu `.value` sau text simplu, nu instanța enumerării, de exemplu `Urgency.HIGH.value == "high"`):

| Clasă | Tabel | Coloane (`?` = nullable) | Chei și indexuri |
| --- | --- | --- | --- |
| `Family` | `families` | `id`, `name`, `time_zone` (implicit `Europe/Bucharest`) | PK `id` |
| `Member` | `members` | `id`, `family_id`, `display_name`, `role`, `is_minor`, `created_at` | FK `families` |
| `Device` | `devices` | `id`, `member_id`, `token_hash`, `push_token?`, `last_seen_at?`, `created_at`, `revoked_at?` | `token_hash` unic |
| `SupportLink` | `support_links` | `supported_id`, `helper_id`, `priority` (1 = primul), `active` | PK (`supported_id`, `helper_id`) |
| `ConsentGrant` | `consent_grants` | `id`, `owner_id`, `recipient_id`, `signal_type`, `auto_send`, `version`, `expires_at?`, `revoked_at?`, `created_at` | |
| `Signal` | `signals` | `signal_id`, `type`, `subject_id`, `situation?`, `urgency?`, `grant_id?`, `grant_version?`, `active?`, `created_at` | PK `signal_id`; exact câmpurile semnalului |
| `Incident` | `incidents` | `id`, `signal_id`, `state`, `assigned_helper_id`, `opened_at`, `accepted_at?`, `closed_at?` | `signal_id` unic |
| `Delivery` | `deliveries` | `id`, `signal_id`, `recipient_id`, `status` (implicit `PENDING`), `request_id`, `updated_at` | unic (`request_id`, `recipient_id`) |
| `Outbox` | `outbox` | `id`, `kind`, `payload` (JSONB), `status` (implicit `PENDING`), `attempts`, `run_after`, `created_at` | index (`status`, `run_after`) |
| `JournalEntry` | `journal_entries` | `id`, `owner_id`, `signal_id?`, `signal_type`, `recipient_id?`, `fields` (JSONB, listă de nume de câmpuri), `grant_version?`, `decision`, `reason?`, `created_at` | index (`owner_id`, `created_at`); `signal_id` fără FK |
| `DomainVerdict` | `domain_verdicts` | `domain`, `category`, `confidence`, `source`, `decided_at`, `expires_at?` | PK `domain`; fără membri |
| `DomainAppeal` | `domain_appeals` | `id`, `domain`, `reason`, `status` (implicit `OPEN`), `created_at` | fără membri |
| `Invite` | `invites` | `code`, `family_id`, `role`, `display_name`, `member_id?`, `expires_at?`, `max_uses?`, `uses` | PK `code` |

Nu există relații ORM (`relationship`): legăturile se fac prin interogări explicite. Toate cheile străine spre `members` au `ON DELETE CASCADE`. Nu avem migrații: `create_all` creează doar tabelele lipsă, deci o coloană nouă cere `docker compose down -v` (sau `ALTER TABLE`) și `seed --reset`.

## `app/api/auth.py`

```python
def hash_token(token: str) -> str                         # HMAC-SHA256 hex cu DEVICE_TOKEN_SECRET
def issue_device_token() -> tuple[str, str]               # (token_urlsafe(32), hash)
def get_member_from_token(db: Session, token: str) -> Member | None   # fără scriere; pentru WebSocket
def current_member(authorization: str | None = Header(None), db: Session = Depends(get_db)) -> Member
def current_device(authorization: str | None = Header(None), db: Session = Depends(get_db)) -> Device
```

`current_member` și `current_device` cer `Authorization: Bearer <token>`, întorc 401 cu mesaj în română dacă tokenul lipsește, e greșit sau e revocat, și actualizează `Device.last_seen_at` (cel mult o dată pe minut, cu commit). FastAPI refolosește aceeași sesiune `get_db` în dependență și în rută.

## `app/api/__init__.py`

```python
class EmptyRequest(Model)                                  # corpul {} (extra="forbid"); folosit ca `body: EmptyRequest | None = None`
def not_implemented(work_package: str) -> HTTPException    # 501 "Neimplementat încă (WP-xx)"
```

## `app/gate/__init__.py`

```python
@dataclass(frozen=True)
class GateResult:
    decision: GateDecision
    reason: str | None
    signal_id: str
    incident_id: str | None = None
    recipients: tuple[str, ...] = ()

def submit(db: Session, signal: dict[str, Any], *, auto: bool = False) -> GateResult
```

Deocamdată stub: întoarce `REJECT` cu `reason="NOT_IMPLEMENTED"`. WP-A1 îl înlocuiește (poate muta corpul în `gate/submit.py` și reexporta din `__init__`), WP-A2 adaugă regulile complete. Apelantul face commit.

## Procese

- `app/main.py`: `app` (FastAPI). Lifespan: `settings.require_api()`, apoi `init_db()`. Toate routerele sub `/v1`, plus `GET /v1/health`. O eroare neprinsă întoarce 500 cu mesaj în română și se loghează fără mesajul excepției (doar ruta, tipul și cadrele). Loggerele `httpx`/`httpcore` sunt pe `WARNING`, ca URL-urile cerute să nu ajungă în log.
- `app/worker/main.py`: `python -m app.worker.main`. `require_api()` (codul 2 la eroare), `init_db()`, buclă la 1 s cu `_tick()` gol și heartbeat la 60 s; se oprește curat la SIGTERM. WP-A1 completează `_tick()`.
- `seed/seed.py`: `python -m seed.seed [--reset]`, idempotent (inserează doar rândurile lipsă, `ON CONFLICT DO NOTHING`). `--reset` face `TRUNCATE` pe toate tabelele din metadata, inclusiv `domain_verdicts`. Funcții: `reset_all(db)`, `seed_family(db) -> dict[str, int]`. WP-A3 adaugă aici listele scutului.
- `scripts/haiku_smoke.py`: `python -m scripts.haiku_smoke`. Triaj pe un eveniment fix, `output_config={"format": {"type": "json_schema", "schema": ...}, "effort": "low"}`, model din `ANTHROPIC_MODEL`. Ieșire: JSON cu `specialists` și `reason`; codul 2 fără cheie, 1 la eroare de API sau schemă.

## Rutele

Toate sub `/v1`, cu `Authorization: Bearer` în afară de `health` și `accept`.

| Rută | Răspuns | Stare | Cine o implementează |
| --- | --- | --- | --- |
| `GET /health` | `HealthResponse` | gata | — |
| `POST /invites/{code}/accept` | `AcceptResponse` | gata | WP-00a |
| `POST /devices/push-token` | `OkResponse` | gata | WP-00a |
| `POST /companion/check` | `CheckResponse` | răspuns fix (risk high) | WP-B1 |
| `WS /companion/call` | — | acceptă și închide (1000) | WP-B2 |
| `POST /families` | `AcceptResponse` (201), fără Bearer | 501 | WP-A1 |
| `POST /families/{family_id}/invites` | `InviteOut` (201) | 501 | WP-A1 |
| `POST /companion/help` | `HelpResponse` | 501 | WP-A1 |
| `GET /inbox` | `list[InboxItem]` | 501 | WP-A1 |
| `GET /incidents/{incident_id}` | `IncidentOut` | 501 | WP-A1 (accesul: WP-A2) |
| `POST /incidents/{incident_id}/accept` | `StateResponse` | 501 | WP-A1 |
| `POST /incidents/{incident_id}/close` | `StateResponse` | 501 | WP-A1 |
| `GET /me/consents` | `list[ConsentOut]` | 501 | WP-A2 |
| `PUT /me/consents` | `ConsentOut` | 501 | WP-A2 |
| `GET /me/journal` | `list[JournalEntryOut]` | 501 | WP-A2 |
| `GET /shield/lists?since=N` | `ShieldListsResponse` | gata (doar `is_minor`) | WP-A3 |
| `POST /shield/classify` | `ClassifyResponse` | gata | WP-A3 |
| `POST /shield/appeals` | `AppealResponse` | gata | WP-A3 |
| `POST /shield/status` | `DecisionResponse` | gata (doar `is_minor`) | WP-A3 |

Stub-urile au deja dependențele (`current_member`, `get_db`) și corpul validat cu modelul din contract: o cerere fără token primește 401, una cu corp greșit 422, abia apoi 501.

**`accept`**: codul se normalizează la majuscule; 404 dacă nu există, 410 dacă a expirat sau și-a atins `max_uses`. Dacă invitația are `member_id`, dispozitivul nou se leagă de acel membru (invitațiile din seed sunt reutilizabile, deci fiecare accept creează încă un dispozitiv, fără să le revoce pe cele vechi); altfel se creează un membru nou din invitație. `helpers` și `supported` vin din `support_links` active, ordonate după `priority`.

## Seed (00-MASTER §3)

`fam_pop` „Familia Pop” (`Europe/Bucharest`); `mem_maria` ELDER „Bunica Maria”, `mem_andrei` MINOR „Andrei” (`is_minor`), `mem_ioana` ADULT „Ioana”; legături Maria ← Andrei (1), Maria ← Ioana (2); consimțăminte `grt_maria_andrei`, `grt_maria_ioana` (`HELP_REQUEST`, `auto_send`, versiunea 1); invitații `MARIA1`, `ANDREI1`, `IOANA1`, reutilizabile, cu `member_id` completat.

## Scutul (`app/shield/`, WP-A3)

Cele patru rute `/v1/shield/*` sunt implementate. Niciun modul din `shield/` nu primește membrul; în log apar doar `dom=<hmac8>` (HMAC cu o cheie aleasă la pornirea procesului), calea, acțiunea, sursa și durata.

```python
# names.py
def is_valid_domain(domain: str) -> bool                  # DOMAIN_PATTERN + DOMAIN_MAX_LENGTH
def verdict_key(domain: str) -> str                       # litere mici, fără "www." la început
def suffix_candidates(key: str) -> tuple[str, ...]        # a.b.ex.com → (a.b.ex.com, b.ex.com, ex.com)
def log_tag(domain: str) -> str                           # 8 hex, în loc de domeniu în log

# policy.py: regula; CONTENT_BLOCK / CONTENT_WARN din companions/thresholds
@dataclass(frozen=True) class Verdict: action: ShieldAction; category: Category; source: VerdictSource | None
def decide(category, confidence) -> ShieldAction          # gambling/adult: ≥0,85 BLOCK, ≥0,5 WARN; restul ALLOW
def is_blocking(category, confidence) -> bool             # aceeași regulă pentru classify și lists
def verdict(category, confidence, source) -> Verdict      # la ALLOW categoria este mereu none
def default_verdict() -> Verdict                          # ALLOW, none, source None

# fetch.py: protecție SSRF
@dataclass(frozen=True) class PageSnapshot: domain, final_domain, redirects: tuple[str, ...], title, description, text
async def fetch_page(domain: str) -> PageSnapshot | None
def is_public_ip(raw: str) -> bool
async def resolve_public(host: str, port: int) -> str     # FetchRefused("blocked_address" | "dns_error")

# content_agent.py: run_agent("content", ...), timeout thresholds.TIMEOUT_CONTENT (5 s)
class ContentOutput(BaseModel): category: Category; confidence: float (0..1); reason: str (≤300)
@dataclass(frozen=True) class ContentResult: category; confidence; from_model: bool
async def assess(page: PageSnapshot | None) -> ContentResult   # fără pagină/text: none, fără apel

# verdicts.py, appeals.py: sincron, primesc Session; apelantul face commit
def find_verdict(db, key) -> StoredVerdict | None         # REVIEW exact > blocant pe sufix > exact
def find_blocking(db, keys) -> StoredVerdict | None
def save_ai_verdict(db, key, category, confidence) -> None   # 30 de zile, nu suprascrie LIST
def create_appeal(db, domain, reason) -> str              # appeal_id "apl_…"
def queue_auto_review(db, domain) -> str | None           # motiv „verificare automată”, fără dubluri OPEN

# classify.py
async def classify(domain: str) -> ClassifyResponse

# lists.py
LIST_SOURCES = (("onjn.txt", GAMBLING), ("gambling_test.txt", GAMBLING), ("adult_test.txt", ADULT))
def read_domain_file(path) -> tuple[tuple[str, ...], int] # (domenii unice, linii respinse)
def list_changes(db, since: int) -> ShieldListsResponse
```

- **`fetch_page`:**
  - doar http/https, doar porturile 80 și 443, fără `user:parolă@`;
  - DNS la fiecare pas: dacă vreo adresă nu e publică (IPv4/IPv6, inclusiv IPv4 ascuns în IPv6), cererea nu pleacă;
  - conexiunea merge la IP-ul verificat, cu `Host`/SNI pe nume (certificatul se verifică pe nume);
  - redirecționările se urmează de mână, cel mult 3; în total 4 s și cel mult 1 MB citit (și după gzip);
  - User-Agent generic `Mozilla/5.0 (compatible; PageCheck/1.0)`, `trust_env=False`;
  - întâi https, apoi http dacă https nu se conectează;
  - log: `shield.fetch n=<contor> dom=<tag> outcome=<ok|blocked_address|dns_error|bad_port|…> hops ms`.
- **`classify`:**
  1. verdict neexpirat în bază: răspuns imediat (`path=list|db`);
  2. altfel `asyncio.Lock` pe cheie (în proces) și a doua verificare (`path=db|memory`);
  3. fetch; o redirecționare spre un domeniu blocat dă verdictul acelui domeniu (`path=redirect`);
  4. agentul Conținut, apoi `policy.decide`; verdictul modelului se salvează 30 de zile, iar `WARN` intră și în `domain_appeals` (`path=model`);
  5. rezerva (fără pagină sau model) nu se salvează: `ALLOW`/`none`/`source=None`, ținută 10 minute în memorie (`path=fallback`).
- **`list_changes`:**
  - `add` = verdictele AI/REVIEW care blochează, neexpirate, cu `decided_at > since`;
  - `remove` = verdictele REVIEW care nu mai blochează (ridicate prin contestație);
  - rândurile LIST nu se trimit;
  - `version` = floor(max(`decided_at`)) al rândurilor non-LIST, 0 dacă nu există;
  - `since=0` e instantaneul complet (telefonul își înlocuiește lista dinamică); `since` ∈ [0, 4102444800], altfel 422.
- **Rutele:**
  - `lists` cere `is_minor` (altfel 403): verdictele AI vin din domeniile încercate de minori, deci un adult din familie nu le descarcă;
  - `classify` e `async` și închide sesiunea cererii înainte de fetch;
  - `appeals` salvează domeniul (fără `www.`) și motivul, fără membru;
  - `status` cere `is_minor` (altfel 403), construiește `{"signal_id": "sig_shield_<uuid hex>", "type": "SHIELD_STATUS", "subject_id", "active", "created_at"}` și îl trimite prin `gate.submit(db, signal, auto=False)`, apoi face commit și întoarce `DecisionResponse(decision)`.
- **`seed.seed_shield(db) -> int`:** chemat după `seed_family`. Încarcă `seed/shield/*.txt` cu `source=LIST`, încredere 1,0, fără expirare. Este idempotent; un verdict AI/REVIEW pe un domeniu din listă devine LIST. Liniile goale, `#` și `www.` se elimină.

## De știut pentru WP-urile următoare

- **FCM** (WP-A1): `FCM_CREDENTIALS=/run/secrets/fcm.json` este setat în exemplu chiar dacă fișierul lipsește; `worker/fcm.py` trebuie să trateze fișierul lipsă ca „fără credențiale” (doar log, livrarea rămâne pe polling).
- **Infra**: `infra/secrets/` este montat read-only în `api` și `worker` și este în `.gitignore`. Containerele rulează ca uid 10001.
- **Loguri**: doar identificatori și durate; `hide_parameters=True` scoate valorile SQL din erori.
