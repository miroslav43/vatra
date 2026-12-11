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
