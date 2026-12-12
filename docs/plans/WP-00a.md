# WP-00a · Backend și infrastructură

- **Etapa:** Etapa 0 · Fundație (H0–H2)
- **Val:** 0
- **Banda:** A · Backend-core
- **Planul complet:** `docs/plans/00-MASTER.md` (convenții în §2, contracte în §3, promptul în §6)

## Fișiere deținute de bandă

| Bandă | Om | Deține |
| --- | --- | --- |
| **A · Backend-core** | Reguli și date | `backend/app/{api (fără routes_companion.py), family, gate, worker, shield, main.py, db.py, contracts.py, config.py}`, `backend/seed/seed.py`, `backend/seed/shield/`, `infra/` |

## Pași

(banda A, branch `wp-00a-backend`). Fișierele, în ordinea în care se scriu:


1. `.gitignore` (`.env`, `**/google-services.json`, `*.jks`, directoarele de build), `README.md` schelet, `docs/ARCHITECTURE.md` (exportul tabului „Specificație”), `docs/plans/*.md` (din acest plan).
2. `infra/.env.example`, `infra/Dockerfile`, `infra/docker-compose.yml` (`postgres:16`, `api`, `worker`; api pe `127.0.0.1:8000`), `infra/nginx/cluj.solemtrix.ro.conf` (proxy spre 8000, antetele `Upgrade`/`Connection`, `proxy_read_timeout 3600s`).
3. `backend/requirements.txt`: fastapi, uvicorn[standard], sqlalchemy 2, psycopg[binary], pydantic 2, anthropic, httpx, beautifulsoup4, firebase-admin.
4. `backend/app/config.py` (citește env și se oprește cu mesaj clar dacă lipsește ceva), `contracts.py` (§3), `db.py` (SQLAlchemy, toate tabelele din specificație plus `invites`, `create_all` la pornire).
5. `backend/app/main.py` cu `/v1/health` și toate routerele incluse; `api/routes_{family,help,incidents,me,companion,shield}.py` ca stub-uri care întorc 501. Excepție: `/companion/check` întoarce un răspuns fix, din contract, ca Android să poată lucra pe el.
6. `api/auth.py` (token de dispozitiv `secrets.token_urlsafe`, păstrat pe server ca HMAC-SHA256 cu `DEVICE_TOKEN_SECRET`), `llm.py` stub, directoarele `gate/`, `family/`, `companions/`, `stt/`, `shield/`, `worker/main.py` (o buclă goală).
7. `backend/seed/seed.py`: familia de demo din §3; se poate rula de mai multe ori și acceptă `--reset`.
8. `backend/scripts/haiku_smoke.py`: exemplul Triaj din tabul de arhitectură, cu modelul luat din `ANTHROPIC_MODEL`.

## Verificare de mână (a etapei)

(criteriul din specificație: `/health` răspunde, aplicația se instalează, apelul de probă întoarce JSON valid):

```bash
cd infra && cp .env.example .env            # completezi cheile
docker compose up -d --build
curl -s localhost:8000/v1/health            # {"status":"ok"}
docker compose exec api python -m seed.seed --reset
docker compose exec api python -m scripts.haiku_smoke   # JSON valid, cu "specialists"
cd ../android && ./gradlew installDebug     # aplicația pornește cu alegerea rolului
git status --ignored | grep .env            # .env apare doar ca ignorat
curl -s https://cluj.solemtrix.ro/v1/health # certificat valid (S2)
```

Tot aici se raportează rezultatul S1: ce sursă audio a mers pe care telefon.

## Ce trebuie de la echipă

- `ANTHROPIC_API_KEY`;
- acces SSH la VM și la DNS-ul pentru `solemtrix.ro`;
- proiectul Firebase, sau acces ca să îl creez;
- modelele și versiunile Android ale celor 2 telefoane;
- Android Studio și adb pe laptopuri;
- URL-ul repo-ului GitHub;
- răspunsul la întrebarea despre regulament.

## Ce se taie primul

alegerea rolului rămâne un ecran cu 3 butoane; testul de model rămâne un curl; S5 se mută după G1.

## Estimare

2 h. WP-00a și WP-00b durează câte 1,5 h; spike-urile, între 0,5 și 1,5 h, în paralel.

---

## Note de la agent

_Aici agentul notează ce lipsește din contracte, ce a rămas de verificat pe telefon și orice abatere._

Interfețele exacte (semnături, tabele, rute 501 și cine le implementează) sunt în `docs/plans/INTERFACES-backend.md`.

**Abateri și decizii luate de agent:**

1. `current_member` primește `authorization: str | None = Header(default=None)`, nu `Header(...)`: altfel un antet lipsă ar da 422 de la FastAPI, nu 401 cu mesaj în română.
2. Am adăugat `current_device` în `api/auth.py`, fiindcă `POST /devices/push-token` scrie pe dispozitiv, nu pe membru.
3. `POST /families` nu cere Bearer (primul membru nu are încă token) și întoarce `AcceptResponse` (201); contractul nu definește un răspuns pentru ea, iar §3 spune că toate rutele în afară de `health` și `accept` cer Bearer. Decide WP-A1.
4. Valori care nu sunt în `contracts.py`, puse în `db.py`: `OutboxKind` (`PUSH`, `ESCALATE`), `OutboxStatus` (`PENDING`, `DONE`, `FAILED`, `CANCELLED`), `AppealStatus` (`OPEN`, `RESOLVED`).
5. Coloanele de enumerare sunt `String`; în baza de date se scrie `.value` (de exemplu `Urgency.HIGH.value == "high"`), nu instanța enumerării.
6. Și worker-ul cheamă `init_db()`; `create_all` rulează sub `pg_advisory_xact_lock`, ca api, worker și seed să poată porni deodată.
7. `haiku_smoke.py` folosește cheile din „Contractele agenților” (`specialists`, `reason`; valorile `calls`, `messages`, `verifier`), nu cheile românești din exemplul din `CONTEXT-ARHITECTURA.md`, ca să se potrivească cu verificarea E0 („JSON valid, cu "specialists"”). Forma confirmată prin skill-ul `claude-api`: `messages.create(output_config={"format": {"type": "json_schema", "schema": ...}, "effort": "low"})` (`output_format` este depreciat pe `create`). Pentru `claude-haiku-5-5` gândirea adaptivă e pornită implicit, iar efortul implicit este `medium`.
8. Uvicorn rulează cu `--forwarded-allow-ips *` pe lângă `--proxy-headers`: nginx de pe gazdă intră prin rețeaua Docker, nu de pe 127.0.0.1, iar portul e publicat doar pe `127.0.0.1:8000`.
9. Loggerele `httpx` și `httpcore` sunt ridicate la `WARNING` (la INFO ar loga URL-urile, deci domeniile din scut). O eroare neprinsă se loghează fără mesajul ei; `hide_parameters=True` scoate valorile SQL din erori.
10. Containerele rulează ca uid 10001, nu ca root; `infra/secrets/fcm.json` trebuie să fie lizibil pentru acest uid (pașii sunt în `infra/DEPLOY.md`).

**Lipsesc sau sunt de făcut de proprietari:**

- Un `.dockerignore` în rădăcina repo-ului (contextul de build este `..`, deci se trimite și `android/` la daemon; de exclus `android/`, `.git`, `**/.env`, `infra/secrets/`). Nu era în lista mea de fișiere; imaginea copiază oricum doar `backend/`.
- Configurarea logurilor este duplicată în `main.py` și `worker/main.py` (câte 3 linii); un `app/logs.py` comun ar fi mai curat.
- `worker/fcm.py` (WP-A1) trebuie să trateze `FCM_CREDENTIALS` care arată spre un fișier inexistent ca „fără credențiale”.
- Nu există migrații: o coloană nouă cere `docker compose down -v` (sau `ALTER TABLE`) și `seed --reset`.

**Verificat local** (Docker Desktop, `docker compose -p vatra00a`, `LLM_ENABLED=false`, fără cheie Anthropic):

- `up -d --build`: postgres și api `healthy`, worker pornit; `GET /v1/health` → `{"status":"ok"}`.
- `seed --reset` → `families +1, members +3, support_links +2, consent_grants +2, invites +3`; rulat din nou fără `--reset` → toate `+0`; `select id, role from members` → `mem_maria ELDER`, `mem_andrei MINOR`, `mem_ioana ADULT`.
- `POST /invites/MARIA1/accept` cu `{}` → `AcceptResponse` cu `helpers` Andrei, apoi Ioana, și `supported` gol; `ANDREI1` fără corp → `supported` Maria; cod inexistent → 404 în română; câmp în plus → 422.
- Fără token / token greșit → 401 în română; `POST /companion/check` cu token → răspunsul fix; `POST /devices/push-token` → `{"ok":true}` (în `devices`: hash de 64 de caractere, push token salvat, `last_seen_at` completat).
- Toate cele 14 rute stub → 501 „Neimplementat încă (WP-xx)”; corp greșit → 422; `WS /v1/companion/call` → `101 Switching Protocols`; `/v1/docs` → 200.
- `scripts.haiku_smoke` fără cheie → mesaj clar și codul 2; SDK-ul `anthropic` 2.20.0 din imagine are parametrul `output_config` pe `messages.create`.
- Cu postgres oprit, o cerere → 500 cu mesaj în română; în log doar ruta, `type=OperationalError` și cadrele. Logurile nu conțin textul verificat, domeniul sau push tokenul.
- Worker: heartbeat la 60 s; la SIGTERM se oprește curat. `nginx -t` (în `nginx:alpine`) trece pe `infra/nginx/cluj.solemtrix.ro.conf`.
- `git status --ignored`: `infra/.env` apare doar ca ignorat. La final, `down -v`.

**Neverificat:** apelul real la `claude-haiku-5-5` (nu am cheie), deploy-ul S2 pe VM (DNS, certbot, WSS prin nginx), FCM, `./gradlew installDebug` (WP-00b), rezultatul S1.

**Problemă de mediu întâlnită:** pe laptop, `docker-credential-desktop get` rămânea agățat (probabil așteaptă Keychain-ul macOS), iar `docker compose up --build` nu descărca nicio imagine. Am ocolit-o cu un `DOCKER_CONFIG` temporar fără `credsStore`; `~/.docker/config.json` a rămas neatins.
