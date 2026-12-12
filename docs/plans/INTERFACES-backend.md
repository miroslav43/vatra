# Interfețele backend-ului (WP-00a, WP-A1, WP-A2)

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

## `app/gate` (WP-A1, WP-A2)

Poarta de consimțământ, cod determinist fără model; singurul drum zonă privată → familie. `app/gate/__init__.py` reexportă tot ce urmează. **Apelantul face commit**, și la `REJECT`, ca respingerea să rămână în jurnal.

```python
@dataclass(frozen=True)
class GateResult:                              # gate/result.py
    decision: GateDecision
    reason: str | None                         # valorile din Reason
    signal_id: str
    incident_id: str | None = None             # doar HELP_*
    recipients: tuple[str, ...] = ()           # id-urile destinatarilor, după prioritate
    recipient_names: tuple[str, ...] = ()      # numele lor afișate („Am anunțat-o pe …”)
    allowed: bool                              # proprietate: decision is ALLOW

class Reason(StrEnum): NO_CONSENT, EXPIRED, REVOKED, EXTRA_FIELD, MISSING_FIELD, BAD_SITUATION,
                       NOT_AUTO_SEND, UNKNOWN_TYPE, NO_RECIPIENT, BAD_VALUE, DUPLICATE_SIGNAL

def submit(db, signal: Mapping[str, Any], *, auto: bool = False) -> GateResult
def request_help(db, subject_id: str, situation: Situation, *, auto: bool, request_id: str) -> GateResult
def help_now(db, subject_id: str, *, request_id: str) -> GateResult
def escalate(db, incident_id: str, now: datetime | None = None) -> GateResult | None   # worker-ul
def evaluate(signal, ctx: GateContext, now: datetime, *, auto: bool = False) -> Evaluation  # pură
def load_context(db, subject_id: str | None) -> GateContext   # consimțăminte, legături, roluri (imuabil)
```

- **`submit`** face, în ordine:
  1. **retrimitere**: dacă `signal_id` există deja pentru același titular, întoarce rezultatul inițial fără o nouă evaluare și fără jurnal; pentru alt titular dă `DUPLICATE_SIGNAL`;
  2. `evaluate`;
  3. jurnal: o intrare pe destinatar la `ALLOW` și una la `REJECT`;
  4. la `ALLOW`: pentru `HELP_*` cheamă `family.incidents.open_incident`; pentru `SHIELD_STATUS` face livrări către membrii `ADULT` ai familiei, cu notificare doar la `active=false`, fără incident și fără consimțământ.

  Semnalul are exact câmpurile din `SIGNAL_FIELDS`; `created_at` poate fi `datetime` sau text ISO.
- **`request_help`**: o folosește WebSocket-ul apelului (`auto=True`) și ruta `/companion/help` (`auto=False`).
  - `signal_id = "sig_" + request_id`, unde `request_id` respectă `[A-Za-z0-9_-]{1,76}`; `urgency` e mereu `"high"`.
  - `grant_id` și `grant_version` vin din consimțământul valid al primului om de sprijin, după prioritate.
  - Cu `auto=True` trece doar dacă acel consimțământ are `auto_send`; altfel dă `NOT_AUTO_SEND`, fără să încerce alt om de sprijin.
  - Al doilea apel cu același `request_id` întoarce același incident.
- **`help_now`**: `HELP_NOW` către toți oamenii de sprijin activi, `auto=False`.
- **Ordinea regulilor în `evaluate`** (detaliată în docstring-ul din `gate/evaluate.py`):
  - 0: `type` lipsă sau necunoscut → `MISSING_FIELD` / `UNKNOWN_TYPE`;
  - 1: consimțământul (`HELP_REQUEST`) → `NO_CONSENT` / `REVOKED` / `EXPIRED`; o versiune veche a consimțământului dă `NO_CONSENT`;
  - 2: lista închisă → `EXTRA_FIELD` / `MISSING_FIELD` / `BAD_VALUE`;
  - 3: `situation` → `BAD_SITUATION`;
  - 4–5: destinatarii → `NO_RECIPIENT`; `SHIELD_STATUS` despre cineva care nu e minor → `NO_CONSENT`;
  - 6–7: `auto` → `NOT_AUTO_SEND`.
- **Jurnalul** (`fields`) ține doar numele câmpurilor cunoscute, în ordinea `signal_id, type, subject_id, situation, urgency, grant_id, grant_version, active, created_at`. Numele necunoscute nu se salvează. Fără titular sau tip cunoscut nu se scrie nicio intrare, doar logul.
- **Logul**: `gate.decision signal_id=… type=… subject_id=… auto=… decision=… reason=… recipients=N replay=… ms=…`.

## `app/family` (WP-A1, WP-A2)

Nu importă nimic din `app.companions` și nici din `app.gate`. Erorile sunt `family.errors.FamilyError(kind, message)`, cu `http_status` (404/403/409/422) și mesaj în română; rutele le transformă în `HTTPException`. Funcțiile nu fac commit.

| Modul | Ce oferă |
| --- | --- |
| `records.py` | `SignalRecord` (forma curată a semnalului permis), `DeliveredSignal(signal_id, created, recipients, incident_id)`, `signal_id_for(request_id)`, `request_id_of(signal_id)` |
| `helpers.py` | `active_helpers(db, supported_id) -> tuple[HelperRef(id, display_name, priority)]`, `member_names`, `names_in_order`, `order_by_priority` |
| `incidents.py` | `open_incident(db, record, *, recipients, request_id, now) -> DeliveredSignal`, într-o singură tranzacție: `signals` cu `ON CONFLICT DO NOTHING`; `incidents` în `HELP_REQUESTED`, atribuit lui `choose_helper(recipients)`; `deliveries` `PENDING`; în `outbox`, un `PUSH` pe livrare și, pentru `HELP_REQUEST`, un `ESCALATE` la `now + ESCALATION_SECONDS`. Tot aici: `accept_incident`, `close_incident`, `incident_view`, `incident_summary`, `cancel_escalations` |
| `deliveries.py` | `insert_signal`, `add_deliveries(..., push)`, `record_status_signal` (`SHIELD_STATUS`), `most_advanced(statuses)` (`FAILED < PENDING < SENT < DELIVERED < ACKNOWLEDGED`), `signal_delivery_status`, `mark_delivered` |
| `access.py` | Regula 9: `signal_access(db, signal, member, now) -> Access` (`OWNER`, `RECIPIENT`, `LOST`, `NONE`), `may_receive`, `valid_grant`, `owners_granting`, `grant_is_valid` |
| `inbox.py` | `build_inbox(db, member, now) -> list[InboxItem]` |
| `consents.py` | `list_consents`, `update_consent`: orice schimbare crește `version`; revocarea trece livrările `PENDING`/`SENT` pe `FAILED` și `PUSH` pe `CANCELLED`; un consimțământ revocat nu se mai poate schimba |
| `journal.py` | `add_entries(...)`, `list_entries(db, owner_id) -> list[JournalEntryOut]` (cele mai noi primele, cel mult 200) |
| `membership.py` | `create_family(db, body, token_hash, now)`, `create_invite(db, family_id, member, body, now) -> InviteOut` |
| `coordinator.py` | Vatra Coordonator, varianta pe reguli: `choose_helper(candidates) -> str` (primul după prioritate); `validate_choice(candidates, chosen)` pentru o variantă viitoare cu model |

## `app/worker` (WP-A1)

- **`outbox.process_next() -> bool`**: ia un rând scadent pe tranzacție, cu `FOR UPDATE SKIP LOCKED`, și îl procesează într-un savepoint, ca un rând stricat să nu oprească bucla.
  - `PUSH` (payload `{delivery_id, kind}`): se sare peste rând dacă livrarea nu mai e `PENDING` sau dacă cererea e `CLOSED`. Altfel pleacă notificarea generică. Dacă trimiterea reușește, dacă FCM nu are credențiale sau dacă destinatarul nu are token, livrarea trece în `SENT` și rândul în `DONE`. La eroare se reîncearcă de 3 ori (după 2, 4 și 8 s), apoi rândul trece pe `FAILED`, iar livrarea rămâne `PENDING` pentru polling.
  - `ESCALATE` (payload `{incident_id}`): `gate.escalate()`, apoi `DONE`.
- **`fcm.send_generic(tokens, kind) -> PushResult`**: `outcome` este `SENT`, `NO_CREDENTIALS`, `NO_TOKENS` sau `FAILED`, plus `invalid_tokens`. Notificarea: `{title:"Vatra", body:"Ai o cerere de ajutor" | "O protecție s-a oprit"}` și `data{kind}`. Dacă `FCM_CREDENTIALS` lipsește sau fișierul nu există ori e invalid, se loghează o singură dată `worker.fcm_disabled fără credențiale`.
- **`main._tick()`**: cel mult 50 de rânduri pe pas, la fiecare secundă.

## Procese

- `app/main.py`: `app` (FastAPI). Lifespan: `settings.require_api()`, apoi `init_db()`. Toate routerele sub `/v1`, plus `GET /v1/health`. O eroare neprinsă întoarce 500 cu mesaj în română și se loghează fără mesajul excepției (doar ruta, tipul și cadrele). Loggerele `httpx`/`httpcore` sunt pe `WARNING`, ca URL-urile cerute să nu ajungă în log.
- `app/worker/main.py`: `python -m app.worker.main`. `require_api()` (codul 2 la eroare), `init_db()`, buclă la 1 s cu `_tick()` (outbox, vezi mai sus) și heartbeat la 60 s; se oprește curat la SIGTERM.
- `seed/gate_probe.py`: `python -m seed.gate_probe`. Trimite prin `gate.submit` 6 semnale greșite (`EXTRA_FIELD`, `BAD_SITUATION`, `MISSING_FIELD`, `NO_CONSENT`, `UNKNOWN_TYPE`, `NOT_AUTO_SEND`) și afișează decizia fiecăruia. Iese cu codul 0 dacă toate deciziile sunt cele așteptate. Rămân în urmă doar intrările `REJECT` din jurnal.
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
| `POST /families` | `AcceptResponse` (201), fără Bearer | gata | WP-A1 |
| `POST /families/{family_id}/invites` | `InviteOut` (201) | gata | WP-A1 |
| `POST /companion/help` | `HelpResponse` | gata | WP-A1 |
| `GET /inbox` | `list[InboxItem]` | gata | WP-A1 |
| `GET /incidents/{incident_id}` | `IncidentOut` (cu `subject_id`) | gata | WP-A1, WP-A2 |
| `POST /incidents/{incident_id}/accept` | `StateResponse` | gata | WP-A1 |
| `POST /incidents/{incident_id}/close` | `StateResponse` | gata | WP-A1 |
| `GET /me/consents` | `list[ConsentOut]` | gata | WP-A2 |
| `PUT /me/consents` | `ConsentOut` | gata | WP-A2 |
| `GET /me/journal` | `list[JournalEntryOut]` | gata | WP-A2 |
| `GET /shield/lists?since=N` | `ShieldListsResponse` | 501 | WP-A3 |
| `POST /shield/classify` | `ClassifyResponse` | 501 | WP-A3 |
| `POST /shield/appeals` | `AppealResponse` | 501 | WP-A3 |
| `POST /shield/status` | `DecisionResponse` | 501 | WP-A3 |

Stub-urile au deja dependențele (`current_member`, `get_db`) și corpul validat cu modelul din contract: o cerere fără token primește 401, una cu corp greșit 422, abia apoi 501.

**Comportamentul rutelor din WP-A1 și WP-A2** (codurile HTTP; mesajele sunt în română):

- `POST /families`: 422 dacă fusul orar e greșit.
- `POST /families/{id}/invites`: 403 dacă cel care cere nu e `ADULT` în acea familie. Codul are 10 caractere, merge o singură dată și e valabil 7 zile. Membrul se creează la `accept`, fără legături de sprijin și fără consimțăminte.
- `POST /companion/help`:
  - `HELP_NOW` cu `situation` → 422; `HELP_REQUEST` fără `situation` → 422.
  - La `REJECT`, respingerea rămâne în jurnal, iar răspunsul este 403 pentru `NO_CONSENT`/`REVOKED`/`EXPIRED`/`NOT_AUTO_SEND`, 409 pentru `NO_RECIPIENT`/`DUPLICATE_SIGNAL` și 422 în rest.
  - Același `request_id` întoarce același `incident_id`.
- `GET /inbox`:
  - cererile `HELP_*` ale membrului: doar din livrările care nu sunt `FAILED` și doar cele la care are încă acces; deschise sau închise în ultimele 24 h; cel mult 50;
  - pentru un `ADULT`, încă un element `SHIELD_STATUS`, cel mai recent, pentru fiecare minor;
  - livrările întoarse trec din `PENDING`/`SENT` în `DELIVERED`.
- `GET /incidents/{id}`:
  - o pot citi titularul și destinatarii care au încă acces;
  - 403 pentru un destinatar care a pierdut accesul (consimțământ revocat sau expirat), 404 pentru cine n-a primit cererea;
  - `delivery_status` este cea mai avansată dintre livrări, iar `helper_name` este omul de sprijin asignat.
- `accept`: doar destinatarii cu acces (titularul primește 403). Trece cererea în `ACCEPTED` și anulează `ESCALATE`; pe o cerere deja `ACCEPTED` întoarce tot `ACCEPTED`, pe una `CLOSED` dă 409.
- `close`: titularul sau un destinatar cu acces; repetat, întoarce tot `CLOSED`.
- `PUT /me/consents`: 422 dacă nu cere nicio schimbare, 404 pentru consimțământul altcuiva, 409 pentru o schimbare pe un consimțământ revocat.

**`accept`**: codul se normalizează la majuscule; 404 dacă nu există, 410 dacă a expirat sau și-a atins `max_uses`. Dacă invitația are `member_id`, dispozitivul nou se leagă de acel membru (invitațiile din seed sunt reutilizabile, deci fiecare accept creează încă un dispozitiv, fără să le revoce pe cele vechi); altfel se creează un membru nou din invitație. `helpers` și `supported` vin din `support_links` active, ordonate după `priority`.

## Seed (00-MASTER §3)

`fam_pop` „Familia Pop” (`Europe/Bucharest`); `mem_maria` ELDER „Bunica Maria”, `mem_andrei` MINOR „Andrei” (`is_minor`), `mem_ioana` ADULT „Ioana”; legături Maria ← Andrei (1), Maria ← Ioana (2); consimțăminte `grt_maria_andrei`, `grt_maria_ioana` (`HELP_REQUEST`, `auto_send`, versiunea 1); invitații `MARIA1`, `ANDREI1`, `IOANA1`, reutilizabile, cu `member_id` completat.

## De știut pentru WP-urile următoare

- **FCM**: `FCM_CREDENTIALS=/run/secrets/fcm.json` este setat în exemplu chiar dacă fișierul lipsește. `worker/fcm.py` tratează fișierul lipsă ca „fără credențiale”: scrie un log, livrarea trece în `SENT` și se citește prin polling. Trimiterea reală prin FCM nu a fost verificată.
- **Scutul** (WP-A3) cheamă `gate.submit(db, {"signal_id", "type": "SHIELD_STATUS", "subject_id", "active", "created_at"})` și face commit. `GateResult.recipients` conține adulții familiei. `signal_id` trebuie să respecte `[A-Za-z0-9_-]{1,80}` (de exemplu `new_id("sig")`).
- **Infra**: `infra/secrets/` este montat read-only în `api` și `worker` și este în `.gitignore`. Containerele rulează ca uid 10001.
- **Loguri**: doar identificatori și durate; `hide_parameters=True` scoate valorile SQL din erori.
