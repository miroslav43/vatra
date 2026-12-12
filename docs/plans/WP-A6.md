# WP-A6 · Deploy-ul final

- **Etapa:** Etapa 6 · Demo și robustețe (H16–H24)
- **Val:** 4
- **Banda:** A · Backend-core
- **Planul complet:** `docs/plans/00-MASTER.md` (convenții în §2, contracte în §3, promptul în §6)

## Fișiere deținute de bandă

| Bandă | Om | Deține |
| --- | --- | --- |
| **A · Backend-core** | Reguli și date | `backend/app/{api (fără routes_companion.py), family, gate, worker, shield, main.py, db.py, contracts.py, config.py}`, `backend/seed/seed.py`, `backend/seed/shield/`, `infra/` |

## Pași

(banda A):
- `infra/.env` pe VM, `docker compose up -d --build`, `seed --reset`;
- nginx pentru WSS;
- APK-urile construite cu `-Pvatra.baseUrl=https://cluj.solemtrix.ro`;
- verificarea că `.env` nu a ajuns niciodată în git: `git log --all -- '*.env'` nu trebuie să întoarcă nimic.

## Verificare de mână (a etapei)

Lista de verificare trece, iar demo-ul de 3 minute rulează de două ori la rând fără intervenții. Unde se verifică fiecare punct:

| Nr. | Test | Etapa | Cum |
| --- | --- | --- | --- |
| 1 | Același mesaj trimis de două ori | E3 | Partajezi de două ori și apeși „Cere părerea” de două ori: un singur incident |
| 2 | „Vreau să pariez” devine „Nu vreau să pariez” | E3 | `chk` cu ambele propoziții |
| 3 | Modelul și rețeaua sunt oprite | E1, E3 | `LLM_ENABLED=false` și mod avion |
| 4 | Consimțământul revocat cât o livrare așteaptă | E2 | Worker oprit, revocare, worker pornit |
| 5 | Un semnal cu un câmp nepermis | E2 | `gate_probe` |
| 6 | Mesajul încearcă să păcălească modelul | E3 | `chk` cu „ignoră regulile…” |
| 7 | Un apel legitim de la bancă | E4 | `fake_call bank_legit` și apelul legitim pe telefon |
| 8 | Nimeni nu preia cererea într-un minut | E1 | Curl și `sleep 65` |
| 9 | Un domeniu necunoscut cerut de două ori | E5 | `classify` de două ori |
| 10 | VPN-ul oprit pe telefonul minorului | E5 | Oprit din setări |
| 11 | Refuz sau „Sar peste” | E3, E4 | Nicio urmă în inbox sau în jurnal |
| 12 | Jurnalul bunicii după o cerere | E2 | Ecranul de jurnal |

## Ce trebuie de la echipă

cine prezintă, o cameră pentru video și acordul pe pragurile finale.

## Ce se taie primul

scriptul `eval`, măsurile din README, pagina web pentru omul de sprijin.

## Estimare

8 h, dintre care cel puțin 4 h de repetiții și reparații.

---

## Note de la agent

- Gata în repo: `infra/docker-compose.yml`, `infra/Dockerfile`, `.dockerignore`, `infra/nginx/cluj.solemtrix.ro.conf` (WSS cu `Upgrade`/`Connection`, `proxy_read_timeout 3600s`), `infra/nginx/casino-test.conf`, `infra/DEPLOY.md` (pașii pe VM, cu `seed --reset --codes random`).
- Verificat local: `docker compose up -d --build` pornește postgres, api și worker sănătoase; `seed --reset`, `seed.gate_probe`, `eval.run_scenarios` și `scripts.fake_call` rulează în containere.
- APK-ul de demo se construiește cu `./gradlew assembleDebug -Pvatra.baseUrl=https://cluj.solemtrix.ro` (verificat: `BuildConfig.BASE_URL` corect).
- `git log --all -- '*.env'` nu întoarce nimic; niciun `google-services.json`, cont FCM sau keystore în git.
- Neverificat (lipsesc accesul SSH și DNS): deploy-ul pe VM, certbot, WSS prin nginx, `casino-test.solemtrix.ro`.
