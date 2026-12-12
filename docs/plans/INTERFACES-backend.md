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
class AppealStatus(StrEnum): OPEN, RESOLVED, ACCEPTED, REJECTED   # RESOLVED nefolosit; ACCEPTED/REJECTED de la recenzent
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
| `ShieldListMembership` (`app/db_shield_lists.py`) | `shield_list_entries` | `list_name` (`onjn`, `gambling_test`, `adult_test`), `domain`, `origin` (`SEED`/`SYNC`), `added_at` | PK (`list_name`, `domain`), index `domain`; fără membri |
| `Invite` | `invites` | `code`, `family_id`, `role`, `display_name`, `member_id?`, `expires_at?`, `max_uses?`, `uses` | PK `code` |
| `Availability` (`app/db_availability.py`) | `availability` | `member_id`, `time_zone`, `quiet_from?`, `quiet_to?` (`HH:MM`), `updated_at` | PK + FK `members` (CASCADE); vezi „Disponibilitatea” mai jos |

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
| `deliveries.py` | `insert_signal`, `add_deliveries(..., push)`, `record_status_signal` (`SHIELD_STATUS`), `most_advanced(statuses)` (`FAILED < PENDING < SENT < DELIVERED < ACKNOWLEDGED`), `signal_delivery_status`, `mark_delivered`, `cancel_unseen(db, *, subject_id, signal_type, recipient_ids, now)` (livrările PENDING/SENT → FAILED, PUSH PENDING → CANCELLED; întâi Outbox, apoi Delivery) |
| `access.py` | Regula 9: `signal_access(db, signal, member, now) -> Access` (`OWNER`, `RECIPIENT`, `LOST`, `NONE`), `recipient_rights(db, recipient_id, signals, now) -> RecipientRights`, `may_receive(signal, subject, recipient, rights)`, `valid_grant`, `grant_is_valid`. `HELP_NOW` se citește doar cât destinatarul e om de sprijin activ al titularului; `HELP_REQUEST` doar cu acordul sub care a plecat (`Signal.grant_id`, încă valid) sau, la escaladare, cu un acord valid creat înainte de intrarea ALLOW din jurnal pentru acel destinatar |
| `inbox.py` | `build_inbox(db, member, now) -> list[InboxItem]` |
| `consents.py` | `list_consents`, `create_consent` (titular = eu, doar către un om de sprijin activ al meu, 409 dacă există deja unul activ pentru pereche și tip), `update_consent`: orice schimbare crește `version`; revocarea trece livrările `PENDING`/`SENT` pe `FAILED` și `PUSH` pe `CANCELLED` (`cancel_unseen`); un consimțământ revocat nu se mai poate schimba (se face altul nou). `revoke_grants_to(db, owner_id, recipient_ids, now)` |
| `support.py` | `my_family(db, member) -> MyFamilyResponse`, `set_helpers(db, member, helper_ids, now) -> list[PersonRef]`: scrie doar legăturile cu `supported_id = eu` (activează, dezactivează, reordonează, fără ștergeri); cine iese din listă își pierde acordurile active și livrările `HELP_NOW` încă nevăzute. Blocări: Member (FOR NO KEY UPDATE) → SupportLink → ConsentGrant → Outbox → Delivery |
| `journal.py` | `add_entries(...)`, `list_entries(db, owner_id) -> list[JournalEntryOut]` (cele mai noi primele, cel mult 200) |
| `membership.py` | `create_family(db, body, token_hash, now) -> CreatedFamily`, `create_invite(db, family_id, member, body, now) -> InviteOut` |
| `coordinator.py` | Vatra Coordonator, varianta pe reguli: `choose_helper(candidates) -> str` (primul după prioritate); `validate_choice(candidates, chosen)` pentru o variantă viitoare cu model |

## `app/worker` (WP-A1)

- **`outbox.process_next() -> bool`**: ia un rând scadent pe tranzacție, cu `FOR UPDATE SKIP LOCKED`, și îl procesează într-un savepoint, ca un rând stricat să nu oprească bucla.
  - `PUSH` (payload `{delivery_id, kind}`): se sare peste rând dacă livrarea nu mai e `PENDING` sau dacă cererea e `CLOSED`. Altfel pleacă notificarea generică. Dacă trimiterea reușește, dacă FCM nu are credențiale sau dacă destinatarul nu are token, livrarea trece în `SENT` și rândul în `DONE`. La eroare se reîncearcă de 3 ori (după 2, 4 și 8 s), apoi rândul trece pe `FAILED`, iar livrarea rămâne `PENDING` pentru polling.
  - `ESCALATE` (payload `{incident_id}`): `gate.escalate()`, apoi `DONE`.
- **`fcm.send_generic(tokens, kind) -> PushResult`**: `outcome` este `SENT`, `NO_CREDENTIALS`, `NO_TOKENS` sau `FAILED`, plus `invalid_tokens`. Notificarea: `{title:"Vatra", body:"Ai o cerere de ajutor" | "O protecție s-a oprit"}` și `data{kind}`. Dacă `FCM_CREDENTIALS` lipsește sau fișierul nu există ori e invalid, se loghează o singură dată `worker.fcm_disabled fără credențiale`.
- **`main._tick()`**: cel mult 50 de rânduri pe pas, la fiecare secundă.

## Procese

- `app/main.py`: `app` (FastAPI). Lifespan: `settings.require_api()`, apoi `init_db()`. Toate routerele sub `/v1`, plus `GET /v1/health`. O eroare neprinsă întoarce 500 cu mesaj în română și se loghează fără mesajul excepției (doar ruta, tipul și cadrele). Loggerele `httpx`/`httpcore` sunt pe `WARNING`, ca URL-urile cerute să nu ajungă în log.
- `app/api/routes_web.py`: pagina web a omului de sprijin, `GET /v1/web/` și fișierele din `app/web/` (listă fixă, citite la pornire), cu CSP doar 'self', `nosniff`, `no-referrer` și `no-store` pe `index.html`.
- `app/worker/main.py`: `python -m app.worker.main`. `require_api()` (codul 2 la eroare), `init_db()`, buclă la 1 s cu `_tick()` (outbox, vezi mai sus) și heartbeat la 60 s; se oprește curat la SIGTERM. Pe un fir separat (`worker/onjn_job.py`), sincronizarea ONJN la fiecare `ONJN_SYNC_HOURS` (0 = oprit).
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
| `POST /devices/logout` | `OkResponse` | gata | pagina web |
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
| `POST /me/consents` | `ConsentOut` (201) | gata | configurarea familiei |
| `GET /me/family` | `MyFamilyResponse` | gata | configurarea familiei |
| `PUT /me/helpers` | `list[PersonRef]` | gata | configurarea familiei |
| `GET /me/journal` | `list[JournalEntryOut]` | gata | WP-A2 |
| `GET /me/journal/export` | CSV (`text/csv`, atașament) | gata | Țintă: jurnalul cu export |
| `GET` și `PUT /me/availability` | `AvailabilityOut` | gata | Țintă: disponibilitatea |
| `GET /shield/lists?since=N` | `ShieldListsResponse` | gata (doar `is_minor`) | WP-A3 |
| `POST /shield/classify` | `ClassifyResponse` | gata | WP-A3 |
| `POST /shield/appeals` | `AppealResponse` | gata | WP-A3 |
| `POST /shield/status` | `DecisionResponse` | gata (doar `is_minor`) | WP-A3 |
| `GET /me/plans` | `list[PlanOut]` | gata | „Țintă”: planul comun |
| `POST /me/plans` | `PlanOut` (201) | gata | „Țintă”: planul comun |
| `POST /me/plans/{id}/accept` | `PlanOut` | gata | „Țintă”: planul comun |
| `POST /me/plans/{id}/decline` | `OkResponse` | gata | „Țintă”: planul comun |
| `POST /me/plans/{id}/end` | `OkResponse` | gata | „Țintă”: planul comun |
| `POST /me/plans/{id}/answer` | `PlanOut` | gata | „Țintă”: planul comun |
| `POST /shield/dns-token` | `DnsTokenCreated` (201) | gata (doar minor, pentru sine; alt rol → 403) | DNS de familie |
| `GET /shield/dns-token` | `DnsTokenStatus` | gata | DNS de familie |
| `DELETE /shield/dns-token` | `DnsTokenStatus` (`active: false`) | gata | DNS de familie |
| `GET\|POST /dns/{token}/dns-query` | `application/dns-message`, fără Bearer (tokenul e în cale) | gata | DNS de familie |
| `GET /review/appeals?status=OPEN\|ALL` | `ReviewAppealsResponse` | gata (`REVIEW_TOKEN`) | Țintă C |
| `POST /review/domains/{domain}` | `ReviewDecisionResponse` | gata (`REVIEW_TOKEN`) | Țintă C |
| `GET /review/stats` | `ReviewStatsResponse` | gata (`REVIEW_TOKEN`) | Țintă C |

Stub-urile au deja dependențele (`current_member`, `get_db`) și corpul validat cu modelul din contract: o cerere fără token primește 401, una cu corp greșit 422, abia apoi 501.

**Comportamentul rutelor din WP-A1 și WP-A2** (codurile HTTP; mesajele sunt în română):

- `POST /families`: 422 dacă fusul orar e greșit.
- `POST /families/{id}/invites`: 403 dacă cel care cere nu e `ADULT` în acea familie. Codul are 10 caractere, merge o singură dată și e valabil 7 zile. Membrul se creează la `accept`, fără legături de sprijin și fără consimțăminte; și le alege singur, după aceea, cu rutele de mai jos.
- `GET /me/family`: doar familia celui care cere; `helpers`/`supported` ca la `accept` (legăturile lui active).
- `PUT /me/helpers` (`HelpersUpdate`, `extra="forbid"`, cel mult 5): 422 pentru duplicat sau „eu însumi”, 404 pentru un id din altă familie sau inexistent (același mesaj). Scrie doar legăturile cu `supported_id` = cel care cere; cine iese din listă își pierde acordurile active (revocare ca la `PUT /me/consents`) și livrările `HELP_NOW` încă nevăzute.
- `POST /me/consents` (`ConsentCreate`: `recipient_id`, `signal_type` doar `HELP_REQUEST`, `auto_send`): 201 cu acordul (versiunea 1); 409 dacă destinatarul nu e om de sprijin activ al celui care cere (inclusiv alt membru al familiei sau altă familie) sau dacă există deja un acord activ pentru pereche și tip. Nu scrie în jurnal (jurnalul e doar pentru semnale).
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
- `POST /devices/logout` (corp `{}`): revocă doar dispozitivul curent, cel din spatele tokenului (`revoked_at` = acum, `push_token` = null), apoi întoarce `{ok: true}`. Același token primește apoi 401 (și la un al doilea `logout`); celelalte dispozitive ale membrului rămân valide. Pe telefonul unui copil cu zona pornită răspunde 403: de acolo se iese cu `POST /me/kid/logout` și PIN-ul părintelui.
- `PUT /me/consents`: 422 dacă nu cere nicio schimbare, 404 pentru consimțământul altcuiva, 409 pentru o schimbare pe un consimțământ revocat.
- Citirea (`/inbox`, `/incidents/{id}`, `accept`, `close`) după `family.access`: un om scos din listă pierde și cererile `HELP_NOW` deja văzute (403); o cerere `HELP_REQUEST` trimisă sub un acord revocat rămâne 403 chiar dacă titularul face apoi un acord nou.

**`accept`**: codul se normalizează la majuscule; 404 dacă nu există, 410 dacă a expirat sau și-a atins `max_uses`. Dacă invitația are `member_id`, dispozitivul nou se leagă de acel membru (invitațiile din seed sunt reutilizabile, deci fiecare accept creează încă un dispozitiv, fără să le revoce pe cele vechi); altfel se creează un membru nou din invitație. `helpers` și `supported` vin din `support_links` active, ordonate după `priority`. La un membru nou, ceilalți adulți primesc `FAMILY_JOINED`.

**Conturile și „Familia mea”** (`api/routes_account.py`, `routes_family_manage.py`, `routes_kid_account.py`): regulile în `WP-K3-conturi.md`, formele în `contracts_accounts.py` și `contracts_family.py`. Fără token: `POST /account/login`, `POST /account/recover`. Contul meu: `GET|POST /me/account`, `POST /me/account/password`, `POST /me/account/recovery-code`, `GET /me/devices`, `DELETE /me/devices/{id}`. Familia: `GET /families/{id}/invites`, `DELETE /families/{id}/invites/{code}`, `PATCH /me`, `POST /me/leave`, `POST /families/{id}/members/{mid}/adult`, `DELETE /families/{id}/members/{mid}`. Copilul: `PUT /kids/{id}/account`, `POST /kids/{id}/devices/preview`, `POST|DELETE /kids/{id}/guardian-offer`, `POST /me/kid/logout`.

**Erorile 422** au `detail` în română și `fields` cu locul greșelii, fără valoarea trimisă.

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

## Scutul, coloana „Țintă”: lista ONJN la zi și verificarea umană a contestațiilor

**Apartenența la liste** (`app/db_shield_lists.py`, tabel nou `shield_list_entries`): `domain_verdicts` are un rând pe domeniu și nu spune din ce listă vine; aici stă (listă, domeniu). Seed-ul completează intrările pentru fiecare fișier din `seed/shield/` cu `origin=SEED` (aceleași fișiere ca `assets/shield/` de pe telefon); sincronizarea ONJN adaugă `origin=SYNC`. Un domeniu scos din ONJN de sincronizare (rând LIST cu categoria `none`) nu primește înapoi intrarea la un `seed` fără `--reset`.

```python
# shield/memberships.py
ONJN_LIST = "onjn"
def list_name(file_name) -> str                            # "onjn.txt" → "onjn"
def domains_in_list(db, name) -> frozenset[str]
def lists_by_domain(db, domains) -> dict[str, tuple[str, ...]]   # potrivire exactă
def onjn_match(db, key) -> str | None                      # el sau un părinte în ONJN (sufix)
def insert_memberships(db, name, domains, origin, now) -> int
def delete_memberships(db, name, domains) -> None
def in_any_list(db, domains) -> frozenset[str]

# shield/lists.py (în plus)
def parse_domain_text(text) -> tuple[tuple[str, ...], int] # ca read_domain_file, din text
def phone_relevant() -> ColumnElement[bool]                # rândurile pe care telefonul nu le are în assets
def lists_version(db) -> int

# shield/onjn_fetch.py, shield/onjn_sync.py
def download_list(url) -> str                              # ListDownloadError(reason)
def apply_list(new: frozenset[str], now=None) -> SyncResult  # o tranzacție, pg_advisory_xact_lock
def run_once(source_file: Path | None = None) -> SyncResult  # nu ridică; scrie logul

# shield/review.py
def appeal_queue(db, status_filter) -> ReviewAppealsResponse
def decide(db, key, decision, category) -> ReviewDecisionResponse   # ReviewConflict (409), ReviewInvalid (422)
def review_stats(db) -> ReviewStatsResponse
```

- **`GET /shield/lists` (schimbat, compatibil):** trimite tot ce diferă de assets-urile telefonului (`phone_relevant`): verdictele AI/REVIEW ca înainte, plus rândurile LIST schimbate de sincronizare. `add` primește și domeniile noi din ONJN (intrare SYNC fără intrare SEED); `remove` primește și domeniile scoase din ONJN (LIST cu categoria `none`), pe lângă cele deblocate de recenzent (REVIEW `none`). `version` = floor(max(`decided_at`)) peste aceleași rânduri; după `seed --reset` scade tot la 0. Rândurile LIST din fișierele livrate nu se trimit niciodată. Forma răspunsului nu se schimbă.
- **Sincronizarea ONJN** (`python -m app.shield.onjn_sync --once [--file cale]`; worker-ul, pe un fir separat, la fiecare `ONJN_SYNC_HOURS`, prima dată după un minut):
  - descarcă `ONJN_LIST_URL` (implicit URL-ul oficial) cu httpx: doar https, cel mult 15 s și 2 MB, redirecționări cel mult 3 și doar pe același host, `trust_env=False`, User-Agent `Mozilla/5.0 (compatible; ListSync/1.0)`; citește liniile cu `normalize_list_line`;
  - domeniile noi → intrare `onjn` SYNC și verdict LIST `gambling`, încredere 1, fără expirare (înlocuiește AI, REVIEW și LIST `none`; un LIST care blochează deja din altă listă rămâne);
  - domeniile scoase → intrarea `onjn` dispare; dacă nu mai sunt în nicio listă și verdictul e LIST (nu REVIEW), verdictul devine `none` (încredere 0): `classify` dă ALLOW din LIST, telefonul îl primește în `remove`;
  - refuză și nu schimbă nimic dacă descărcarea eșuează (`download_failed`), dacă baza nu are încă intrări `onjn` (`no_baseline`, seed nerulat) sau dacă lista nouă are sub 50% din cea curentă (`too_small`);
  - log, doar numere și coduri: `shield.onjn_sync outcome=applied|unchanged added removed unblocked total previous rejected_lines ms`, respectiv `shield.onjn_sync_refused reason=… new current` (WARNING).
- **Recenzia** (`api/routes_review.py`, `api/review_auth.py`, `contracts_review.py`):
  - `REVIEW_TOKEN` gol → toate rutele `/v1/review/*` și pagina răspund 404. Setat, trebuie să aibă 32–256 de caractere ASCII vizibile (altfel `ConfigError` la pornire);
  - API-ul cere `Authorization: Bearer <REVIEW_TOKEN>`, comparat în timp constant (SHA-256 + `hmac.compare_digest`); greșit sau lipsă → 401; 10 încercări greșite în 15 minute pe adresă (30 pe IPv6 /48, `ratelimit.ClientLimit`) → 429, chiar și cu tokenul bun, până iese fereastra. Răspunsurile au `Cache-Control: no-store` și antetele de securitate ale paginii web;
  - `GET /review/appeals?status=OPEN|ALL` (implicit OPEN): pe domeniu `domain`, `appeals`, `open`, `first_at`, `last_at`, `reasons` (cel mult 10 distincte, cele mai noi întâi), `verdict` (cel care se aplică acum, poate de la un părinte: `domain`, `category`, `source`, `confidence`, `decided_at`, `expires_at`, `action`, `lists`), `onjn`; cele mai vechi întâi, cel mult 200 (`truncated`);
  - `POST /review/domains/{domain}` `{decision: "ALLOW"|"BLOCK", category?}` (`extra="forbid"`; la ALLOW categoria lipsește sau e `none`, la BLOCK e `gambling`/`adult` sau lipsește și se ia din verdictul care blochează acum, altfel 422): scrie REVIEW fără expirare (ALLOW → `none`, încredere 1; BLOCK → categoria, încredere 1), trece contestațiile OPEN pe `ACCEPTED`/`REJECTED`, întoarce `lists_version`. ALLOW pe un domeniu din ONJN (el sau un părinte) → 409 „E în lista oficială ONJN; nu se poate debloca aici.”;
  - `GET /review/stats`: `appeals` (contestațiile minorilor) și `auto_reviews` (motivul „verificare automată”), fiecare cu `total`, `accepted`, `rejected`, `open`, `accepted_pct` (acceptate din total, `null` la 0);
  - log: `review.decision dom=<hmac8> decision action appeals_closed`, `review.auth_failed`; în logul de acces uvicorn (filtru în `routes_review.py`) și în nginx calea apare `/v1/review/domains/***`.
- **Pagina recenzentului** `/v1/review/` (`app/web/review/`: `index.html`, `review.css`, `review.js`, `review-api.js`, `review-view.js`; folosește `../web/app.css`, `../web/dom.js`, `../web/favicon.svg`): CSP doar 'self', `nosniff`, `no-referrer`, `no-store` pe `index.html`. Tokenul se scrie o dată, se verifică cu `GET /review/stats` și stă doar în `sessionStorage`; „Ieși” îl șterge. Coada (deschise / toate), „Deblochează” (dezactivat pentru ONJN) și „Rămâne blocat” cu categoria aleasă, plus statisticile.
- **`scripts/metrics.py`** (`python -m scripts.metrics [--json]`): timpul de răspuns al omului de sprijin (de la rândul PUSH al livrării către cel care a preluat, altfel `opened_at`, până la `accepted_at`; mediana și p90 pe rangul cel mai apropiat, total și pe tip), contestațiile (`review_stats`) și numerele scutului. Doar citește; fără domenii, nume sau id-uri.

## De știut pentru WP-urile următoare

- **FCM**: `FCM_CREDENTIALS=/run/secrets/fcm.json` este setat în exemplu chiar dacă fișierul lipsește. `worker/fcm.py` tratează fișierul lipsă ca „fără credențiale”: scrie un log, livrarea trece în `SENT` și se citește prin polling. Trimiterea reală prin FCM nu a fost verificată.
- **Scutul** (WP-A3) cheamă `gate.submit(db, {"signal_id", "type": "SHIELD_STATUS", "subject_id", "active", "created_at"})` și face commit. `GateResult.recipients` conține adulții familiei. `signal_id` trebuie să respecte `[A-Za-z0-9_-]{1,80}` (de exemplu `new_id("sig")`).
- **Infra**: `infra/secrets/` este montat read-only în `api` și `worker` și este în `.gitignore`. Containerele rulează ca uid 10001.
- **Loguri**: doar identificatori și durate; `hide_parameters=True` scoate valorile SQL din erori.

## Planul comun și „a ajutat?” (coloana „Țintă”)

Angajamente între doi membri ai aceleiași familii, dintr-un catalog fix, cu o singură întrebare „A ajutat planul?” după `PLAN_QUESTION_DAYS` zile (env, implicit 7; în demo 0; în afara intervalului 0–365, procesul nu pornește). Codul: `app/db_plans.py`, `app/contracts_plans.py`, `app/config_plans.py`, `app/family/plans.py`, `plans_view.py`, `plan_quota.py`, `app/api/routes_plans.py`.

- **Contracte.** În `contracts.py`: `PlanKind` (`CALL_BEFORE_PAYING`, `WEEKLY_CALL`, `CHECK_TOGETHER`, `SHIELD_TALK`), `PlanState` (`PROPOSED`, `ACTIVE`, `ENDED`), `PlanAnswer` (`HELPED`, `NOT_REALLY`, `SKIPPED`). În `contracts_plans.py`: `PlanCreate {partner_id, kind}`, `PlanAnswerRequest {answer}`, `PlanOut {id, kind, state, proposed_by_me, partner{id,display_name}, created_at, accepted_at?, ended_at?, ended_by_me?, question_due, my_answer?, partner_answer?}` (toate cu `extra="forbid"`), plus `MAX_ACTIVE_PLANS = 5`, `ENDED_PLANS_VISIBLE_DAYS = 30`, `MAX_ENDED_PLANS_LISTED = 50`, `MAX_PROPOSALS_PER_DAY = 10`, `MAX_PROPOSALS_PER_PARTNER_PER_DAY = 6`. Fără text liber: frazele planurilor sunt doar pe telefon și pe pagina web.
- **Tabele noi.** `plans` (`id`, `family_id`, `proposer_id`, `partner_id`, `kind`, `state`, `created_at`, `accepted_at?`, `ended_at?`, `ended_by?`; index unic parțial pe (`least`, `greatest` din pereche, `kind`) cât `state <> 'ENDED'`); `plan_answers` (PK `plan_id`, `member_id`; `answer`, `answered_at`); `plan_proposal_quota` (PK `member_id`, `partner_id`, `day` UTC; `count`).
- **`GET /me/plans`.** Doar planurile în care sunt participant: toate cele deschise (`PROPOSED` trimise sau primite, `ACTIVE`), apoi cel mult 50 de `ENDED` din ultimele 30 de zile. Istoricul nu poate împinge afară un plan deschis. `partner` este celălalt om; `question_due` e doar pentru mine.
- **`POST /me/plans`.** 422 pentru mine însumi, pentru `SHIELD_TALK` fără niciun minor în pereche sau pentru câmpuri în plus/tip necunoscut; 404 pentru un id din altă familie sau inexistent (același mesaj, ca la `PUT /me/helpers`); 409 dacă perechea are deja un plan nefinalizat de același tip (în orice sens; indexul unic prinde și cererile simultane) sau dacă eu am deja 5 planuri `ACTIVE`; 429 peste 10 propuneri noi pe zi de la mine sau peste 6 către același om.
- **`accept`.** Doar partenerul (cel care a propus primește 403), doar din `PROPOSED`; un plan deja `ACTIVE` se întoarce neschimbat, unul `ENDED` dă 409. 409 dacă unul dintre cei doi are deja 5 planuri `ACTIVE`. Blochează rândurile Member ale ambilor (FOR NO KEY UPDATE, în ordinea id-urilor), apoi planul.
- **`decline`.** Doar partenerul, doar din `PROPOSED`. **Șterge** rândul: nicio stare de „refuzat” și nicio urmă (testul 11). La cel care a propus, planul doar dispare.
- **`end`.** Oricare participant. Un plan `ACTIVE` devine `ENDED` (`ended_at`, `ended_by`), văzut de amândoi. O propunere (`PROPOSED`) se **șterge**, fie că o retrage cel care a propus, fie că o „încheie” partenerul. Deci `ENDED` există doar pentru planurile care au fost `ACTIVE`.
- **`answer`.** Doar participanții, doar pe un plan `ACTIVE`, doar după `accepted_at + PLAN_QUESTION_DAYS` (altfel 409), o singură dată (al doilea răspuns: 409). Întrebarea nu se repetă și nu formează serii (principiul 9).
- **Vizibilitatea răspunsurilor.** `HELPED` și `NOT_REALLY` apar la ambii (`my_answer`, `partner_answer`). `SKIPPED` nu se întoarce nimănui, nici celui care a sărit, deci `partner_answer: null` nu spune dacă celălalt a sărit sau încă nu a răspuns. După ce au răspuns amândoi, planul rămâne `ACTIVE`: cei doi decid singuri dacă îl încheie.
- **Decizie de design: planurile nu trec prin poartă și nu intră în jurnal.** Jurnalul arată semnalele trimise automat *despre* cineva (principiul 10). Un plan nu e un astfel de semnal: fiecare acțiune (propun, accept, „Nu acum”, închei, răspund) e făcută direct și vizibil de omul respectiv, iar celălalt participant vede doar ce i-a fost arătat explicit. De aceea `family/plans.py` nu cheamă `gate.submit` și nu scrie `journal_entries`.
- **Fără notificări push** pentru planuri (principiul 9): propunerile și întrebarea apar doar când omul deschide aplicația sau pagina web.
- **Logurile** au doar id-uri și tipul planului: `plans.proposed plan_id kind proposer_id partner_id`, `plans.accepted`, `plans.ended … ended_by`, `plans.answered plan_id kind` (fără răspuns), `plans.proposal_removed plan_id kind` (fără cine și fără de ce, pentru refuz și retragere deopotrivă).
- **Limita de propuneri.** Propunerile șterse nu mai sunt în `plans`, deci se numără separat în `plan_proposal_quota`: doar câte propuneri a făcut cel care propune, pe partener și pe zi (UTC), nu ce s-a întâmplat cu ele. Zilele trecute se șterg la următoarea propunere.

## Limite de încercări (429)

- `POST /v1/invites/{code}/accept`: 10 coduri greșite (404/410) în 15 minute pe adresă → 429 cu mesaj românesc, până iese fereastra.
- `POST /v1/families`: 5 familii noi pe oră pe adresă → 429.
- Adresa: `X-Real-IP`, suprascris de nginx (portul API e legat la 127.0.0.1, deci doar nginx ajunge la el); fără antet, adresa conexiunii. IPv6 → rețeaua /64 și, separat, /48 (30 de coduri greșite / 15 min, 15 familii / oră). Fără blocare globală; peste 50 de familii noi pe oră, în total, doar un avertisment în log. Limitele stau în memoria procesului (un singur proces uvicorn) și nu apar în loguri.
- `GET|POST /v1/dns/{token}/dns-query` (DNS de familie): 10 tokenuri greșite (404) în 15 minute pe adresă → 429 la tokenurile greșite (30 pe /48). Un token valid nu e oprit de eșecurile altora (un browser uitat cu o adresă revocată nu blochează celelalte dispozitive din aceeași rețea); are propria limită de volum, 1200 de cereri pe minut, apoi 429. Clasificările noi din fundal: cel mult 30 la 10 minute pe token (plus coada comună de 64); un nume suspect necunoscut care nu mai încape în coadă primește SERVFAIL, nu trece. Tokenul e valid doar cât omul mai are un dispozitiv neieșit; „Ieși” de pe ultimul dispozitiv îl revocă. Adresa o face doar un minor (ca restul rutelor scutului): verdictele AI sunt comune, iar un adult nu trebuie să poată afla prin DNS ce domenii au fost încercate.

## DNS-ul de familie (DoH, RFC 8484; coloana „Țintă”)

Aceleași reguli ca scutul de pe telefon, în browserul de pe laptop sau tabletă (Chrome, Edge, Firefox → DNS securizat, personalizat). Browserele nu trimit antete de autentificare către un server DoH, deci tokenul stă în URL: `https://<PUBLIC_BASE_URL>/v1/dns/<token>/dns-query`.

```python
# app/config_dns.py: din mediu, separat de config.py
dns_settings.public_base_url   # PUBLIC_BASE_URL, implicit https://cluj.solemtrix.ro (fără "/" final; http doar local)
dns_settings.upstream          # DNS_UPSTREAM, o adresă IP, implicit 9.9.9.9; altfel ConfigError la pornire

# app/db_dns.py: tabel nou, importat la finalul app/db.py
class DnsToken: id ("dnt_…"), member_id (FK members, CASCADE), token_hash (HMAC, unic), created_at, revoked_at?
#   index unic parțial (member_id) WHERE revoked_at IS NULL: un singur token activ pe om, apărat de bază

# app/contracts_dns.py
class DnsTokenCreated(Model): url: str; created_at: datetime
class DnsTokenStatus(Model): active: bool; created_at: datetime | None = None

# app/api/dns_tokens.py
def issue(db, member_id) -> tuple[str, DnsToken]    # lock consultativ pe om, revocă tot ce e activ, emite token_urlsafe(32)
def active_token(db, member_id) -> DnsToken | None
def revoke(db, member_id) -> int
def token_key(token: str) -> str | None             # id-ul rândului activ (doar pentru limita de volum), fără membru
def doh_url(token: str) -> str

# app/shield/dns_message.py: cititorul strict (fără dnspython; motivele în docstring)
def parse_query(message: bytes) -> DnsQuery         # DnsFormatError → 400
def nxdomain(query) / servfail(query) -> bytes       # același ID, întrebarea copiată, QR + RD/CD din cerere + RA
def clamp_ttl(message, max_ttl) -> bytes             # ca DnsPacket.clampTtl

# app/shield/dns_decide.py: primește doar etichetele numelui
def decide(labels: tuple[str, ...]) -> DnsAction    # BLOCK | REFUSE | CLASSIFY | ALLOW

# app/shield/dns_upstream.py
async def resolve(message: bytes) -> bytes          # UpstreamError → SERVFAIL

# app/shield/dns_background.py
def schedule(domain: str) -> bool                    # classify.classify în fundal, 4 deodată, 64 în coadă
```

- **Rutele cu tokenul de dispozitiv** (`api/routes_dns_token.py`), orice rol, fiecare doar pentru sine (principiul 8):
  - `POST /shield/dns-token` (corp `{}` sau gol) → 201 `{url, created_at}`. Tokenul vechi se revocă în aceeași tranzacție; URL-ul complet se arată doar acum (serverul păstrează HMAC-ul, cu `DEVICE_TOKEN_SECRET`, ca la dispozitive). Zece cereri simultane lasă exact un token activ.
  - `GET /shield/dns-token` → `{active, created_at}`.
  - `DELETE /shield/dns-token` → `{active: false}`, idempotentă. După revocare, tokenul primește 404.
- **Endpoint-ul DoH** (`api/routes_doh.py`), fără Bearer:
  - `GET ?dns=<base64url fără completare>` (se acceptă și `=` la final) sau `POST` cu `Content-Type: application/dns-message` (altfel 415), corp de cel mult 4096 de octeți (citirea se oprește la depășire). Răspunsul: `application/dns-message`, `Cache-Control: no-store`.
  - Ordinea: tokenul (404/429), apoi cererea (400), apoi decizia. Tokenul se verifică separat (`token_key`) și nu ajunge în decizie.
  - 400 pentru: mesaj scurt sau stricat, QR=1, opcode ≠ QUERY, QDCOUNT ≠ 1, ANCOUNT/NSCOUNT ≠ 0, pointer de compresie sau etichetă extinsă în întrebare, etichetă trunchiată, nume de peste 255 de octeți, lipsa QTYPE/QCLASS, `dns=` lipsă/gol/în afara alfabetului base64url/prea lung, corp prea mare. Nicio excepție în log.
- **Decizia** (`dns_decide.decide`), aceeași ordine ca `verdicts.find_verdict`:
  - cheia = etichetele de nume de gazdă de la final (`[a-z0-9-_]`, ca pe telefon), fără `www.`; un verdict care blochează pe nume sau pe un părinte (LIST, AI ≥ 0,85, REVIEW cu categorie) → **NXDOMAIN** construit de noi (fără SOA, deci fără cache negativ: o ridicare se vede imediat);
  - nume care nu e nume de gazdă (octeți ciudați, „.” într-o etichetă, spațiu) și nu e blocat → NXDOMAIN, fără upstream (ca tunelul de pe telefon);
  - fără niciun verdict, nume suspect (`names.suspicious_category`, forma `DOMAIN_PATTERN`, fără `.arpa/.local/.lan/.home/.internal`) → trece acum, cu TTL tăiat la 5 s (`clamp_ttl`), iar `classify.classify(domain)` pornește în fundal; același domeniu nu se pune iar în coadă 10 minute (rezerva fără model nu se salvează în bază);
  - altfel → cererea brută (cu un ID aleator pe drum, pus la loc în răspuns) la `DNS_UPSTREAM`, UDP 53, timeout 2 s (o retrimitere după 0,7 s în aceeași fereastră), apoi TCP 53 dacă răspunsul are TC; eroare → **SERVFAIL**. O eroare de bază la decizie → SERVFAIL (nu trece neverificat).
- **Confidențialitatea:** nimic despre cereri nu se scrie în bază; upstream-ul vede adresa serverului, nu pe a omului. Logul are doar `dns.stats s=… blocked= refused= forwarded= pending= servfail= bad_request= token_invalid= client_limited= token_limited= classify_queued= classify_skipped= avg_ms= max_ms=`, cel mult o dată pe minut, plus `dns.token_created` / `dns.token_revoked n=` (fără membru). Logul de acces uvicorn scrie `/v1/dns/***/dns-query` (fără token și fără `?dns=`); nginx la fel, iar în `location /v1/dns/` `error_log` e pe `crit`, ca o eroare de upstream să nu scrie linia cererii.
- **Abateri și limite:**
  - rutele de token sunt deschise oricărui rol (minorul pentru laptopul lui, adultul pentru al lui); `/shield/classify` rămâne doar pentru minori, dar DoH pornește aceeași clasificare și pentru un adult. Un om cu token poate afla dacă un domeniu are deja un verdict (blocat la prima întrebare), adică dacă cineva l-a încercat înainte; același lucru îl poate face un minor cu `/shield/classify`;
  - pe laptop, familia nu primește `SHIELD_STATUS`: oprirea DoH din browser nu se vede;
  - `curl --doh-url` cere https (curl 8.5 refuză http), deci s-a verificat prin nginx cu un certificat de test;
  - pe VM: certbot adaugă TLS; HTTP/2 nu e pornit în config; curl a mers pe HTTP/1.1, iar Chrome, Edge și Firefox reale rămân de verificat.

## Disponibilitatea pe fus orar și program (Țintă, „Cerere de ajutor”)

Fiecare om își alege singur fusul orar și, opțional, orele de liniște (principiul 5). Fără rând în
`availability`: fusul familiei și nicio oră de liniște. Contractele sunt în `app/contracts_availability.py`.

```python
# family/availability.py: regula, pură și deterministă (fără bază, fără model)
@dataclass(frozen=True) class Availability: time_zone: str; quiet_from: time | None; quiet_to: time | None
def is_available(av, now) -> bool             # nu e în [quiet_from, quiet_to), în ora lui locală
def local_time(av, now) -> str                # "HH:MM", la el
def quiet_ends_at(av, now) -> datetime | None # sfârșitul liniștii în care e acum (UTC), altfel None
def parse_setting(time_zone, quiet_from, quiet_to) -> Availability   # AvailabilityError (mesaj în română)
def order_available_first(ids, settings, now) -> tuple[str, ...]
DEFERRABLE_PUSH_SIGNALS = {"SHIELD_STATUS"}   # semnalele care nu sunt urgente

# family/availability_store.py: baza (funcțiile nu fac commit)
def load_settings(db, member_ids) -> dict[str, Availability]
def get_availability(db, member, now) / set_availability(db, member, body, now) -> AvailabilityOut
def order_by_availability(db, candidate_ids, now) -> tuple[str, ...]
def quiet_push_times(db, member_ids, now) -> dict[str, datetime]
def helper_times(db, member_ids, now) -> dict[str, HelperTime(local_time, quiet_now)]
def member_time_zone(db, member_id) -> str
```

- **Intervalul**: `quiet_from` inclus, `quiet_to` exclus, în ora locală a fusului ales; dacă `quiet_from` >
  `quiet_to`, trece peste miezul nopții (22:00–08:00). Schimbarea orei (DST) se face pe data locală, nu
  pe +24 h.
- **`PUT /me/availability`** `{time_zone, quiet_from?, quiet_to?}` (`extra="forbid"`) → `AvailabilityOut`
  `{time_zone, quiet_from, quiet_to, configured, local_time, quiet_now, updated_at}`. 422 cu mesaj în
  română pentru: fus inexistent sau nume invalid (`zoneinfo`, `[A-Za-z0-9_+-/]`, cel mult 64), o singură
  oră din două, oră care nu e `HH:MM`, aceeași oră la început și la sfârșit. `GET` fără setare:
  `configured=false` și fusul familiei.
- **`HELP_REQUEST`** (cerere nouă în `gate/help.py` și escaladare în `gate/escalate.py`): candidații permiși
  de poartă se ordonează cu `order_by_availability` înainte de Coordonator: întâi cei disponibili acum,
  apoi cei în ore de liniște, fiecare grup după prioritate. Nimeni nu e exclus. Regula de rezervă
  (`choose_helper`) e primul din această ordine. `confirm_choice` (TOCTOU) e neschimbat: dacă alesul își
  pierde acordul în timpul modelului, rezerva lui e primul după prioritate dintre cei rămași.
- **`HELP_NOW`**: neschimbat, la toți, imediat, indiferent de program.
- **Notificările**: `add_deliveries` dă rândului PUSH `run_after = quiet_ends_at` și payload-ul
  `{"delivery_id", "kind", "deferred": "quiet_hours"}` pentru destinatarii aflați în ore de liniște, doar
  pentru `DEFERRABLE_PUSH_SIGNALS` (acum `SHIELD_STATUS`, care trimite PUSH doar la oprire). Livrarea apare
  imediat în inbox; dacă omul o vede înainte, worker-ul sare peste PUSH (livrarea nu mai e `PENDING`).
  Un „oprit” nou trece pe `CANCELLED` doar PUSH-ul „oprit” mai vechi, încă amânat (marcat `deferred`), al
  aceluiași minor către același om (`replace_deferred_off_pushes`): o singură notificare la sfârșitul
  liniștii. O repornire (`active=true`) nu anulează nimic (principiul 6: familia află că scutul a fost
  oprit), iar rândurile în reîncercare după o eroare FCM (fără marcaj) nu sunt atinse. PUSH-urile `HELP_*`
  nu se amână niciodată.
- **`GET /me/family`**: fiecare element din `helpers` are în plus `local_time` („HH:MM”, la el) și
  `quiet_now` (`HelperRef`, răspunsul `MyFamilyWithTimes`). Adăugare compatibilă: `id` și `display_name`
  rămân, clienții vechi ignoră câmpurile noi. Fusul exact și orele alese nu pleacă la nimeni.
- **Loguri**: `availability.set member_id=… quiet_hours=True|False`, `availability.reordered candidates=N
  first=<id>`; niciodată fusul sau orele.

## Exportul jurnalului (Țintă, „Jurnal de transparență … cu export”)

- **`GET /me/journal/export`** (`api/routes_journal_export.py`, `family/journal_export.py`): tot jurnalul celui
  care cere, cele mai vechi intrări primele, fără limita de 200 a lui `GET /me/journal`.
- Răspuns: `text/csv; charset=utf-8`, `Content-Disposition: attachment; filename="jurnal-vatra-AAAA-LL-ZZ.csv"`
  (data locală de azi), `Cache-Control: no-store`.
- Format: UTF-8 cu BOM, separator `;` (Excel cu setări românești deschide direct coloanele), rânduri CRLF.
- Coloane: `Data și ora (<fus>)` (fusul lui din `availability`, altfel al familiei, `AAAA-LL-ZZ HH:MM`),
  `Semnalul` („Cerere de ajutor”, „Ajutor acum”, „Starea scutului”), `Destinatarul` („nimeni” la o respingere
  fără destinatar), `Câmpurile trimise` (etichetele românești ale numelor, niciodată valori), `Versiunea
  acordului`, `Decizia` („Trimis”/„Respins”), `Motivul` (pe înțeles, doar la respingere).
- Injecția de formule: fiecare celulă stă între ghilimele (`csv.QUOTE_ALL`); caracterele de control devin
  spații, ghilimelele drepte din conținut devin `”` (conținutul nu poate închide ghilimelele celulei), iar
  un `= + - @` de la începutul celulei sau de după orice `,`, `;`, spațiu, `"`, `'`, `”`, `“` din ea primește
  un `'` în față (`safe_cell`, granița `(^|[,;\s\u00a0"'”“])` cu `re.ASCII`, identică în Kotlin). Un program care deschide fișierul cu alt separator nu găsește nicio bucată care
  să înceapă cu o formulă. Aceeași regulă pe telefon (`JournalCsv.safe`).
- Numele (`family_name`, `display_name` la familie nouă și la invitație) cu caractere de control (tab, rând
  nou, …) primesc 422: „Numele nu poate conține tab, rând nou sau alte caractere ascunse. Scrie-l din nou.”
  (`membership._clean_name`; contractele rămân neschimbate).
- Log: `journal.export member_id=… rows=N ms=…`.

### Abateri (disponibilitate și export)

- Legătura cu disponibilitatea (după merge): notificarea unei propuneri `PROPOSAL` se amână, ca la `SHIELD_STATUS`, până la sfârșitul orelor de liniște ale destinatarului (`DEFERRABLE_PUSH_SIGNALS`); cardul apare imediat. Agentul Legătură alege doar dintre cei treji acum, dacă există (`preferred_candidates`).

- Separatorul CSV e `;`, nu `,`: Excel cu setări regionale românești deschide direct coloanele.
- Coordonatorul alege doar dintre candidații disponibili acum, dacă există cel puțin unul
  (`availability_store.preferred_candidates`, cum cere specificația: „candidații dați de reguli … disponibilitate”);
  dacă toți sunt în ore de liniște, alege dintre toți, ca cererea să ajungă la cineva. Escaladarea, la fel.
- `confirm_choice`: dacă alesul își pierde acordul cât lucrează modelul, rezerva e primul disponibil acum
  dintre cei rămași (apoi după prioritate).
- Erorile 422 structurale de la Pydantic (câmp în plus, tip greșit) rămân în engleză; cele de domeniu
  (fus, ore) sunt în română.


## Coloana „Țintă”: PROPOSAL, ALL_GOOD și agentul Legătură

Totul e aditiv: valori noi în `contracts.py`, modele noi în `contracts_signals.py` și `contracts_connection.py`, tabele noi în `db_connection.py` (importat la finalul `db.py`), rute noi în `api/routes_signals.py` și `api/routes_suggestion.py`.

**Contracte.**
- `SignalType` are în plus `PROPOSAL` și `ALL_GOOD`. `ProposalKind` are o singură valoare, `CALL_ME` („aș vrea să vorbim”).
- `SIGNAL_FIELDS`:
  - `PROPOSAL`: `signal_id, type, subject_id, kind, created_at`;
  - `ALL_GOOD`: `signal_id, type, subject_id, period_days, messages_checked, warnings, help_requests, created_at`.
- În ALL_GOOD sunt doar numere întregi: `period_days` între 1 și 31, restul între 0 și 10000.
- `ConsentCreate.signal_type` acceptă `HELP_REQUEST` sau `ALL_GOOD`.
- `InboxItem` are câmpuri noi, opționale: `signal_id`, `proposal_kind`, `period_days`, `messages_checked`, `warnings`, `help_requests`.

**Tabele noi.**
- `signal_details(signal_id PK→signals, kind, period_days, messages_checked, warnings, help_requests)`: câmpurile semnalelor noi. `signals` nu se poate extinde, fiindcă `create_all` nu adaugă coloane.
- `family_contacts(member_a, member_b, last_at)`: perechea e în ordine canonică (`member_a < member_b`, cu CHECK) și ține doar ora ultimei interacțiuni.
- `suggestions(id, member_id, candidate_id, state OPEN|DONE|DISMISSED, created_at, closed_at)`: cel mult una `OPEN` pe om (index unic parțial).

**Poarta.**
- Semnături noi: `submit(db, signal, *, auto=False, to=None)` și `evaluate(..., auto=False, to=None)`.
- **Abatere de la specificație:** destinatarul semnalelor PROPOSAL și ALL_GOOD nu e câmp al semnalului, fiindcă listele închise nu au destinatar. Îl dă apelantul (`to`), iar poarta îl verifică. În jurnal, la REJECT apare destinatarul vizat, dacă e din familia titularului.
- `Reason` are trei valori noi:
  - `MANUAL_ONLY`: PROPOSAL pornit automat;
  - `NOT_LINKED`: PROPOSAL către cineva fără `support_links` activ cu titularul, în niciun sens;
  - `MINOR_SUBJECT`: ALL_GOOD despre un minor (principiul 6).
- `GateContext` are în plus `supported` (pe cine sprijină titularul), `family` și metoda `linked(member_id)`.
- **Regulile PROPOSAL**, în ordine:
  - `kind` din catalog, altfel `BAD_VALUE`;
  - `to` lipsă, altfel `NO_RECIPIENT`;
  - `to` legat de titular prin `support_links` activ, în oricare sens, din aceeași familie, altfel `NOT_LINKED`;
  - semnal pornit de om, `auto=True` dă `MANUAL_ONLY`.

  **PROPOSAL nu cere consimțământ**, ca HELP_NOW: e o acțiune explicită a titularului, de fiecare dată, iar apăsarea butonului e chiar regula aleasă de el (principiile 5 și 7). Tocmai de aceea un PROPOSAL automat se respinge.
- **Regulile ALL_GOOD**, în ordine:
  - titularul e minor → `MINOR_SUBJECT`, verificat înaintea acordului;
  - acord ALL_GOOD titular → `to` valid → altfel `NO_CONSENT` / `REVOKED` / `EXPIRED`;
  - acordul are `auto_send` → altfel `NOT_AUTO_SEND`;
  - lista închisă și limitele → `EXTRA_FIELD` / `MISSING_FIELD` / `BAD_VALUE`;
  - `to` e om de sprijin activ → altfel `NO_RECIPIENT`.
- `FIELD_ORDER` (jurnalul) are în plus `kind, period_days, messages_checked, warnings, help_requests`, înainte de `created_at`.
- `gate/connection.py`:
  - `propose_call(db, subject_id, to, *, signal_id, kind=CALL_ME)` trimite cu `auto=False`;
  - `send_all_good(db, subject_id, request_id, AllGoodCounts) -> AllGoodOutcome(sent, rejected)` trimite câte un semnal, cu `auto=True`, pentru fiecare destinatar cu acord ALL_GOOD valid. `signal_id = "sig_ag_" + sha256(titular:request_id:destinatar)[:32]`, deci o retrimitere întoarce rezultatul inițial.

**Zona familiei.** Nu importă din `gate/` sau `companions/`.

| Modul | Ce oferă |
| --- | --- |
| `connection_signals.py` | `record_connection_signal`: `signals` + `signal_details` + livrări PENDING. Doar PROPOSAL are notificare; ALL_GOOD nu are deloc (principiul 9). Tot aici: `signal_card`, `confirm_talked` („Am vorbit” → ACKNOWLEDGED + `touch_contact`), `cancel_on_unlink`, `push_still_allowed` |
| `inbox_connection.py` | Cardurile PROPOSAL din `/inbox`: nici FAILED, nici ACKNOWLEDGED, din ultimele 7 zile, cel mai recent pe titular. Cardurile ALL_GOOD: cel mai recent pe titular, din ultimele 31 de zile |
| `access.py` | PROPOSAL se citește doar cât există o legătură activă **acum**, în oricare sens, în aceeași familie. ALL_GOOD se citește doar cu un acord ALL_GOOD valid acum, creat înainte de intrarea ALLOW din jurnal; un acord nou nu redeschide rezumatele vechi |
| `consents.py` | ALL_GOOD: un minor primește 409 („Rezumatul săptămânal nu se trimite despre copii…”). `auto_send=false` dă 422, atât la `POST`, cât și la `PUT`. Revocarea anulează livrările nevăzute prin `cancel_unseen` (funcția comună) |
| `support.py` | Cine iese din listă pierde și livrările PROPOSAL/ALL_GOOD ale titularului către el, inclusiv cele văzute (`cancel_on_unlink`, `include_seen=True`). Propunerile lui către titular cad doar dacă nu mai rămâne nicio legătură în celălalt sens. Readăugat, nu redeschide nimic |
| `contacts.py` | `touch_contact(db, a, b, now)` (upsert, nu coboară ora), `last_contacts(db, member_id, others)` |
| `connection.py` | Agentul Legătură, detaliat în INTERFACES-agents |
| `suggestions.py` | `current_suggestion`, `own_suggestion`, `mark_done`, `dismiss`, `close`, `linked_candidates` |
| `incidents.py` | `accept_incident` cheamă `touch_contact(helper, titular)` la trecerea în ACCEPTED |

**Worker.**
- `fcm.BODIES[PROPOSAL] = "Cineva din familie vrea să vorbiți"`, fără nume, cu `data.kind = "PROPOSAL"`. ALL_GOOD nu are corp, fiindcă nu are push.
- Înainte de push-ul unei propuneri, `push_still_allowed` reverifică dreptul. Fără drept, livrarea trece pe FAILED, iar rândul pe CANCELLED. Ordinea blocărilor rămâne Outbox, apoi Delivery.

**Rute noi.**

| Rută | Răspuns | Note |
| --- | --- | --- |
| `POST /companion/all-good` | `AllGoodResponse{sent, rejected}` | `AllGoodRequest{request_id, period_days, messages_checked, warnings, help_requests}`, doar numere. Fără acord ALL_GOOD: 200 cu `sent=0`. Idempotent pe `request_id`. Câmp în plus sau valoare în afara limitelor: 422 |
| `GET /signals` | `list[InboxItem]` | Doar cardurile PROPOSAL/ALL_GOOD ale celui care cere, aceleași ca în `/inbox`, pentru ecranele bunicii și ale minorului. Marchează DELIVERED doar aceste livrări; cererile de ajutor rămân nevăzute până la `/inbox`, ca notificarea lor să plece |
| `GET /signals/{signal_id}` | `SignalCardOut` | Doar PROPOSAL/ALL_GOOD. Titularul sau un destinatar cu acces. 403 dacă accesul s-a pierdut, 404 pentru cine nu l-a primit |
| `POST /signals/{signal_id}/talked` | `TalkedResponse{delivery_status}` | „Am vorbit”, doar pentru destinatarul unei propuneri (titularul: 403; ALL_GOOD: 422). Repetat, întoarce tot ACKNOWLEDGED |
| `GET /me/suggestion` | `SuggestionResponse{suggestion: null \| SuggestionOut}` | Doar pentru cel care întreabă |
| `POST /me/suggestion/{id}/done` | `SuggestionActionResponse{state}` | „Am sunat”: DONE + contactul. O sugestie sărită dă 409 |
| `POST /me/suggestion/{id}/notify` | `SuggestionActionResponse{state, decision}` | PROPOSAL CALL_ME prin poartă, `signal_id = "sig_" + id`, idempotent. 409 dacă poarta respinge (de exemplu legătura scoasă) sau dacă sugestia a fost sărită |
| `POST /me/suggestion/{id}/dismiss` | `SuggestionActionResponse{state}` | „Sar peste”: DISMISSED și atât |

**Principiul 5 pentru sugestie.** Sugestia o vede doar omul însuși:
- toate rutele sunt sub `/me/` și caută sugestia după `id` **și** `member_id = cel care cere`; pentru oricine altcineva dau 404, același răspuns ca pentru o sugestie inexistentă;
- nicio altă rută nu citește tabelul `suggestions`;
- nu există notificare pentru sugestii;
- „Sar peste” nu lasă nimic vizibil altcuiva: nu scrie semnal, livrare, jurnal sau contact, doar starea sugestiei și un log cu id-uri.

**Config.**
- `ISOLATION_DAYS`: întreg ≥ 0, implicit 7, iar în demo 0. Sugestia apare când ultimul contact cu **toți** cei legați e mai vechi de atâtea zile. Fără contact înregistrat, se numără de la `max(created_at)` al celor doi membri, fiindcă legătura nu are dată. Tot `ISOLATION_DAYS` e și pauza după o sugestie închisă.
- `CONNECTION_TIMEOUT_S`: implicit 3,0.
- Ambele sunt în `infra/.env.example`.

**`seed/gate_probe.py`.**
- Are acum 11 sonde. Cele 5 noi: ALL_GOOD cu câmp text → `EXTRA_FIELD`; ALL_GOOD fără acord → `NO_CONSENT`; ALL_GOOD despre Andrei → `MINOR_SUBJECT`; PROPOSAL automat → `MANUAL_ONLY`; PROPOSAL Andrei → Ioana → `NOT_LINKED`.
- **Abatere:** sonda „tip necunoscut” folosea `ALL_GOOD`, iar acum folosește `LOCATION`, fiindcă ALL_GOOD a devenit tip cunoscut.
- Acordul de test și ștergerea lui stau doar într-un savepoint anulat.
