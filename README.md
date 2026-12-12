# Vatra

Agentul AI al familiei, construit pe sprijin, nu pe control. Fiecare om are propriul însoțitor pe telefon, iar familia primește doar semnale („bunica are nevoie de ajutor: posibilă fraudă bancară”), niciodată conținut: nici transcrieri, nici mesaje, nici site-uri vizitate. Proiect pentru Hackathonul Digital Wellbeing, Cluj.

- Specificația: [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)
- Planul de implementare și pachetele de lucru: [`docs/plans/00-MASTER.md`](docs/plans/00-MASTER.md)
- Demo-ul și verificările pe telefoane: [`docs/DEMO.md`](docs/DEMO.md)

## Problema

Fraudele telefonice („sunt de la bancă, mutați banii într-un cont sigur”, „mamă, am număr nou, trimite-mi 2.000 de lei”) îi lovesc mai ales pe vârstnici, iar copiii ajung ușor pe site-uri de pariuri. Aplicațiile de control parental sau de monitorizare rezolvă asta citind tot ce face omul. Vatra pornește invers: însoțitorul lucrează pentru omul de pe telefon, iar familia află doar că cineva are nevoie de ajutor, după reguli pe care omul le vede și le poate opri.

## Ce face, în patru fluxuri

| Flux | Pe scurt |
| --- | --- |
| **F1. Apelul de fraudă** | Apelul pus pe difuzor e ascultat în timpul convorbirii, transcris în flux și analizat de agenți. La „cont sigur”, „codul primit prin SMS” sau „rudă la necaz”, apare peste ecranul de apel: „Nu muta banii. Îl sun pe Andrei.” La risc mare, cererea de ajutor pleacă automat, dacă bunica a ales asta. |
| **F2. Mesajul suspect** | Omul partajează un SMS sau o captură către Vatra. Textul se extrage pe telefon (imaginea nu pleacă), agenții răspund în sub 5 s, iar „Cere părerea lui Andrei” trimite doar semnalul. |
| **F3. Scutul dinamic** | Pe telefonul minorului, un VPN local care vede doar DNS-ul blochează domeniile din lista ONJN și din listele de test. Domeniile necunoscute suspecte sunt clasificate în fundal de un agent. Familia vede doar dacă scutul e pornit. |
| **F4. Ajutor urgent** | „Ajutor acum” arată imediat contactele de încredere și pune cererea într-o coadă locală. Merge fără AI și fără rețea; pleacă o singură dată când revine semnalul. |

Plus **jurnalul de transparență**: fiecare vede ce semnal a plecat despre el, către cine, când și cu ce câmpuri, și poate opri oricând un tip de semnal.

Și restul logicii din specificație:

- **Familia se configurează din aplicație:** „Creez o familie nouă”, invitații cu cod (le face un adult), iar fiecare om își alege singur oamenii de sprijin, ordinea lor și dacă cererea pleacă automat la risc mare (`GET /me/family`, `PUT /me/helpers`, `POST /me/consents`). Scoaterea cuiva din listă îi revocă acordul și accesul la cererile vechi.
- **Vatra Coordonator** alege omul de sprijin pentru o cerere de ajutor (și la escaladare) dintre candidații permiși de reguli, după cine a fost activ recent și cine are deja cereri deschise; modelul vede doar câmpurile semnalului și date despre candidați, fără conținut. Rezerva: primul după prioritate. „Ajutor acum” nu cheamă niciodată modelul.
- **Corecția:** pe avertizarea din apel, „Îl cunosc, nu e fraudă” anulează constatările de până atunci; ce se spune după corecție e analizat din nou, normal.
- **Agentul Conținut** trebuie să citeze din pagină; un verdict fără citat verificat nu blochează, ci dă avertizare și intră la verificare.
- **Pagina web pentru omul de sprijin** (mai jos).

## Arhitectura

```text
 Telefonul bunicii (Android)                Backend (FastAPI + PostgreSQL, cluj.solemtrix.ro)
 ┌───────────────────────────┐   WSS      ┌──────────────────────────────────────────────────┐
 │ sensors.call  ── sunet ───┼──────────▶ │ zona privată: companions/                         │
 │ sensors.share ── text ────┼──REST────▶ │   Triaj → Apeluri/Mesaje ∥ Verificator → Judecător │
 │ ui.elder  „Ajutor acum”   │            │   → praguri (cod) → Explicator; memorie 10 min     │
 └───────────────────────────┘            │                     │                              │
 Telefonul lui Andrei (minor)             │          gate.submit()  ← singurul drum            │
 ┌───────────────────────────┐            │                     ▼                              │
 │ shield: VPN doar pe DNS,  │──REST────▶ │ zona familiei: family/, poarta deterministă,      │
 │ liste + clasificare AI    │            │   incidente, livrări, jurnal, worker (FCM, escaladare) │
 └───────────────────────────┘            └──────────────────────────────────────────────────┘
```

- **Poarta de consimțământ** (`backend/app/gate/`) e cod determinist, fără model: semnalul are o listă închisă de câmpuri, iar un câmp în plus îl respinge întreg. Fiecare decizie, trimis sau respins, intră în jurnalul titularului.
- **Agenții** (`backend/app/companions/`, `backend/app/shield/content_agent.py`) folosesc `claude-haiku-5-5`, cu răspuns JSON pe schemă. Textul din afară intră delimitat ca dată, nu ca instrucțiune. Dovezile modelului trebuie să apară cuvânt cu cuvânt în text, iar regulile deterministe sunt un prag minim: modelul poate adăuga constatări, dar nu le poate șterge. Riscul final îl decid pragurile din cod.
- **Fără model sau fără rețea**, totul cade pe reguli: verificarea mesajelor și a apelului merge cu regulile de rezervă, iar „Ajutor acum” nu depinde deloc de AI.
- **Cheile** stau doar în `infra/.env` pe server (în `.gitignore`); aplicația Android nu conține nicio cheie.

Structura repo-ului:

| Director | Ce conține |
| --- | --- |
| `android/` | Aplicația (un singur modul `app`, package `ro.vatra`): `core`, `ui.*`, `sensors.share`, `sensors.call`, `sensors.context`, `shield` |
| `backend/app/` | `api/` (rute), `gate/`, `family/`, `companions/`, `stt/`, `shield/`, `worker/`, `llm.py`, `contracts.py` |
| `backend/app/web/` | Pagina web pentru omul de sprijin (`/v1/web/`): HTML, CSS și module JS fără biblioteci, servite de `api/routes_web.py` cu CSP strict |
| `backend/seed/` | Familia de demo, listele scutului, scenariile de apel și mesaj, alertele DNSC parafrazate |
| `backend/scripts/` | `fake_call.py` (apel simulat), `stream_wav.py` (un fișier de sunet prin transcrierea reală), `laptop_listener.py` (rezerva cu microfonul laptopului), `check_message.py`, `haiku_smoke.py` |
| `backend/eval/` | `run_scenarios.py`: măsurile de mai jos |
| `infra/` | Docker Compose, Dockerfile, nginx, `DEPLOY.md` |
| `docs/` | Specificația, planurile pe pachete de lucru, interfețele, cercetarea |

## Cum rulează

**Backend local** (Docker):

```bash
cd infra && cp .env.example .env     # POSTGRES_PASSWORD, DEVICE_TOKEN_SECRET; ANTHROPIC_API_KEY sau LLM_ENABLED=false
docker compose up -d --build         # postgres, api pe 127.0.0.1:8000, worker
curl -s localhost:8000/v1/health     # {"status":"ok"}
docker compose exec api python -m seed.seed --reset      # familia Pop, codurile MARIA1 / ANDREI1 / IOANA1
docker compose exec api python -m seed.gate_probe        # poarta respinge semnalele greșite
docker compose exec api python -m eval.run_scenarios     # măsurile pe scenariile de demo
docker compose exec api python -m scripts.fake_call --url ws://localhost:8000/v1/companion/call --token <token Maria> --scenario bank_fraud
```

**Pagina web pentru omul de sprijin** (de exemplu Ioana, de pe laptop): `http://localhost:8000/v1/web/`, pe server `https://cluj.solemtrix.ro/v1/web/`. Intră cu codul de invitație, ca pe telefon (`IOANA1` sau `ANDREI1` local); arată cererile și starea scutului, cu „Preiau cererea” și „E în siguranță”. Numărul de telefon stă doar pe telefoane, deci apelul pleacă de pe telefon. Fără notificări în browser; lista se reîmprospătează la 5 s doar cât fila e vizibilă.

Pe serverul public (`cluj.solemtrix.ro`) seed-ul se rulează cu `--codes random`, care generează coduri de invitație greu de ghicit; pașii compleți sunt în [`infra/DEPLOY.md`](infra/DEPLOY.md).

**Aplicația Android:**

```bash
cd android
./gradlew assembleDebug                                    # cu adb reverse spre backend-ul de pe laptop
adb reverse tcp:8000 tcp:8000 && ./gradlew installDebug
./gradlew assembleDebug -Pvatra.baseUrl=https://cluj.solemtrix.ro   # APK-ul de demo, spre VM
```

`app/google-services.json` (Firebase) nu e în repo: fără el aplicația merge, iar inbox-ul se reîmprospătează cât e deschis. Detaliile sunt în [`docs/plans/INTERFACES-android.md`](docs/plans/INTERFACES-android.md).

## Ce este simulat, spus deschis

- **Transcrierea apelului:** în modul `STT_PROVIDER=fake`, serverul redă un scenariu scris (`backend/seed/scenarios/calls/`) cu timpii reali. Transcrierea reală locală, fără cheie (`STT_PROVIDER=whisper_local`, faster-whisper), a rulat pe scenariile citite de o voce sintetizată: frauda bancară e prinsă la ~2 s după „cont sigur”, apelul legitim nu dă nimic. Speechmatics și AssemblyAI (în flux) sunt scrise în spatele aceleiași interfețe, dar fără cheie n-au rulat. Pe un apel adevărat, pus pe difuzor, nimic n-a rulat încă.
- **Datele de demo:** familia Pop, alertele DNSC (parafrazate, marcate ca atare) și numerele raportate (`+40 700 000 1xx`, fictive) sunt în `backend/seed/`.
- **Lista pentru adulți** e o listă scurtă de test; lista de jocuri de noroc e o copie a listei ONJN.
- **Pagina `casino-test.solemtrix.ro`** e o pagină de test, marcată ca atare, pentru clasificarea unui domeniu necunoscut.
- **Fără teste automate:** verificarea se face de mână, pe lista de 12 puncte din specificație ([`docs/DEMO.md`](docs/DEMO.md)).

## Măsuri

Rulate cu `python -m eval.run_scenarios`, pe calea fără model (`LLM_ENABLED=false`, doar regulile de rezervă), pe scenariile din `backend/seed/scenarios/`:

| Măsură | Rezultat |
| --- | --- |
| Fraude prinse (mesaje) | 9 din 9 |
| Alarme false (mesaje legitime) | 0 din 8 |
| Risc exact (mesaje) | 17 din 17 |
| Timp până la verdict (mesaj, reguli) | sub 5 ms (ținta: sub 5 s) |
| Apel `bank_fraud` | avertizare medie la 0 s, fermă la 19 s (replica „cont sigur”), cerere către Andrei |
| Apel `bank_legit` | nicio avertizare |
| Apel `relative_in_trouble` | avertizare fermă la 8 s |

Cu modelul pornit, aceleași scenarii se rulează cu `python -m eval.run_scenarios --verbose`; latența și costul pe eveniment se completează după prima rulare cu cheia.
