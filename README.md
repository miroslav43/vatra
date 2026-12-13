# Vatra

Agentul AI al familiei, construit pe sprijin, nu pe control. Fiecare om are propriul însoțitor pe telefon, iar familia primește doar semnale („bunica are nevoie de ajutor: posibilă fraudă bancară”), niciodată conținut: nici transcrieri, nici mesaje, nici site-uri vizitate. Singura excepție, declarată, e „Zona copilului”, doar pentru minori și doar după ce copilul a citit ce se vede. Proiect pentru Hackathonul Digital Wellbeing, Cluj.

- Specificația: [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)
- Planul de implementare și pachetele de lucru: [`docs/plans/00-MASTER.md`](docs/plans/00-MASTER.md)
- Demo-ul și verificările pe telefoane: [`docs/DEMO.md`](docs/DEMO.md)
- Pitch-ul: problema în cifre, cu surse, ce ne deosebește, demo-ul de 5 minute și întrebările grele: [`docs/PITCH.md`](docs/PITCH.md)
- Prezentarea pentru juriu (PDF, 14 slide-uri): [`Vatra pitch de 10 minute.pdf`](Vatra%20pitch%20de%2010%20minute.pdf)

## Tehnologii folosite

**Limbaje:** Kotlin (Android și Android TV), Python 3.12 (server), TypeScript (iPhone), JavaScript, HTML și CSS (extensia și paginile web), SQL, Bash.

| Parte | Framework-uri și biblioteci |
| --- | --- |
| **Android și Android TV** (`android/`) | Jetpack Compose, Material 3, Navigation, Room, DataStore, WorkManager, Retrofit, OkHttp, kotlinx.serialization, coroutines, ZXing (codul QR); focul animat e un shader AGSL |
| **Server** (`backend/`) | FastAPI, Uvicorn, Pydantic, SQLAlchemy 2, psycopg 3, httpx, WebSocket, Beautiful Soup; baza de date e PostgreSQL 16 |
| **Extensia Chrome și Edge** (`extension/`) | Manifest V3, JavaScript fără framework, `declarativeNetRequest`, `webNavigation` |
| **Paginile web** (`backend/app/web/`) | HTML, CSS și module JavaScript fără framework, WebGL |
| **iPhone, pentru demo** (`expo-ios/`) | React Native, Expo, React, Skia |
| **Infrastructură** (`infra/`) | Docker, Docker Compose, nginx |

| API sau serviciu extern | La ce îl folosim |
| --- | --- |
| **Claude API (Anthropic)**, modelul `claude-haiku-5-5` | agenții: analiza apelurilor și a mesajelor, clasificarea site-urilor, coordonarea ajutorului, agentul familiei; răspuns JSON pe schemă |
| **YouTube Data API v3**, oEmbed, feed-ul RSS al canalelor și IFrame Player API | căutarea, datele și redarea video-urilor în zona copilului |
| **Firebase Cloud Messaging** | notificările pe Android |
| **Google ML Kit** (Text Recognition) și **Google Code Scanner** | textul din capturi, extras pe telefon, și scanarea codului QR |
| **faster-whisper** (local), **Speechmatics** și **AssemblyAI** | transcrierea apelului; ce a rulat și ce nu e la [„Ce este simulat”](#ce-este-simulat-spus-deschis) |
| **Lista neagră ONJN** | site-urile de jocuri de noroc fără licență |

**API-uri Android:** `VpnService` (scutul DNS), `AccessibilityService`, `CallScreeningService`, `AudioRecord`, `NotificationListenerService`, `UsageStatsManager`.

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

## Zona copilului

Părintele o pornește pentru un minor, iar copilul citește întâi, pe fiecare dispozitiv, ce se vede despre el. Regulile sunt în [`docs/plans/WP-K0-copii.md`](docs/plans/WP-K0-copii.md).

- **Televizorul și browserul:** o aplicație pentru Android TV / Google TV și o extensie pentru Chrome și Edge ([`extension/`](extension/README.md)). YouTube merge după treapta copilului, cu „Cer voie”, minute pe zi, istoric și un profil făcut din cifre, fără diagnostice sau note.
- **Agentul familiei** ([`WP-K1`](docs/plans/WP-K1-agent.md)): răspunde singur la cazurile clare, după profilul scris de părinte. Îndoiala ajunge la părinte, totul e într-un jurnal cu „Întoarce”, iar decizia unui om nu se suprascrie.
- **Aplicațiile de pe telefonul copilului** ([`WP-K2`](docs/plans/WP-K2-telefon.md)): părintele vede ce aplicații sunt și câte minute se folosesc. Agentul oprește doar ce e clar nepotrivit; telefonul, SMS-urile și setările nu se opresc niciodată, iar rețelele sociale rămân la hotărârea părintelui, în afară de cele marcate PEGI 18.
- **Mesajele periculoase:** oprite la început, le pornește un părinte. Se citesc doar notificările aplicațiilor de mesaje, pe telefon, și pleacă la verificat doar ce recunoaște o regulă. Dacă pericolul se confirmă, părintele vede acel mesaj și cine l-a scris, iar copilul vede 116 111. Dacă cel care scrie pare din familie, ajutorul îl vede doar copilul.
- **Ghidul pentru Instagram, WhatsApp, TikTok și Roblox:** ce protecții au chiar ele și cum se pornesc, cu legături spre paginile oficiale.

Ce nu poate: nu vede ce scrie copilul, pozele, conversația deja deschisă pe ecran sau notificările cu textul ascuns. O permisiune oprită din setările telefonului oprește și partea ei; părintele vede ce lipsește.

## Restul logicii din specificație

- **Familia se configurează din aplicație:** „Creez o familie nouă”, invitații cu cod (le face un adult), iar fiecare om își alege singur oamenii de sprijin, ordinea lor și dacă cererea pleacă automat la risc mare (`GET /me/family`, `PUT /me/helpers`, `POST /me/consents`). Scoaterea cuiva din listă îi revocă acordul și accesul la cererile vechi.
- **Vatra Coordonator** alege omul de sprijin pentru o cerere de ajutor (și la escaladare) dintre candidații permiși de reguli, după cine a fost activ recent și cine are deja cereri deschise; modelul vede doar câmpurile semnalului și date despre candidați, fără conținut. Rezerva: primul după prioritate. „Ajutor acum” nu cheamă niciodată modelul.
- **Corecția:** pe avertizarea din apel, „Îl cunosc, nu e fraudă” anulează constatările de până atunci; ce se spune după corecție e analizat din nou, normal.
- **Agentul Conținut** trebuie să citeze din pagină; un verdict fără citat verificat nu blochează, ci dă avertizare și intră la verificare.
- **Lista ONJN ținută la zi:** worker-ul descarcă lista neagră oficială la fiecare `ONJN_SYNC_HOURS` (implicit 24 h) și aplică doar diferența: domeniile noi blochează, cele scoase din listă nu mai blochează, iar telefoanele le primesc la următoarea sincronizare. Dacă descărcarea eșuează sau lista nouă e sub jumătate din cea curentă, nu se schimbă nimic. De mână: `python -m app.shield.onjn_sync --once [--file cale]`.
- **Verificarea umană a contestațiilor:** „Cred că e o greșeală” ajunge într-o coadă pe domenii, fără să se știe cine a întrebat. Un om din echipă o rezolvă pe pagina `/v1/review/` (tokenul `REVIEW_TOKEN`): „Deblochează” sau „Rămâne blocat”, cu categoria aleasă. Un domeniu din lista oficială ONJN nu se poate debloca.
- **Disponibilitate pe fus orar și program** („Ore de liniște”): fiecare om își alege fusul și, dacă vrea, ore de liniște. O cerere de ajutor merge întâi la cine e treaz (Coordonatorul alege doar dintre ei, dacă există), „Ajutor acum” anunță oricând, iar notificările care nu sunt urgente („protecția s-a oprit”, o propunere de apel) așteaptă sfârșitul orelor de liniște.
- **Jurnalul, cu export:** „Exportă jurnalul” salvează un CSV (tot istoricul, ora locală, celule neutralizate împotriva formulelor), de pe server sau, fără rețea, din copia de pe telefon.
- **Planul comun și „a ajutat?”:** doi oameni din familie își aleg un angajament dintr-un catalog fix („Înainte să trimit bani, îl sun pe Andrei”); după o săptămână, fiecare e întrebat o singură dată dacă a ajutat. „Nu acum” și „Sar peste” nu lasă nicio urmă; fără notificări.
- **Agentul Legătură:** când cineva n-a mai avut de mult un contact cu familia în aplicație, îi propune lui (și numai lui) să sune pe cineva treaz acum; „Anunță-l că vrei să vorbiți” trimite prin poartă semnalul `PROPOSAL`, fără conținut. Modelul alege doar dintre candidații dați de reguli; rezerva e o regulă.
- **Rezumatul săptămânal (`ALL_GOOD`):** cu acordul omului, telefonul trimite o dată pe săptămână doar patru numere (zile, mesaje verificate, avertizări, cereri de ajutor) celor aleși; niciodată despre un minor.
- **Verificarea mesajelor doar pe telefon:** cu setarea pornită, textul nu pleacă deloc; telefonul aplică exact regulile serverului, exportate în `assets/rules/rules.json` (`python -m scripts.export_rules --check`). Aceleași reguli sunt rezerva fără rețea.
- **Căutarea sigură impusă:** scutul de pe telefon și TV răspunde la Google cu `forcesafesearch.google.com` și la YouTube cu „Modul restricționat” (strict la treptele 1–2, moderat altfel), în orice browser sau aplicație; DNS-ul de familie face la fel pentru Google, iar extensia pune parametrul sigur pe Google, Bing, DuckDuckGo, Yahoo și Brave. Nu se aplică în „Pauză pentru adulți”.
- **Temele grele din profilul copilului:** căutările (și, cu `KIDS_TITLE_ANALYSIS`, video-urile) se numără pe violență, arme, extremism, droguri, pariuri și sex; istoricul arată tema lângă fiecare căutare, iar tutorele poate cere o notificare săptămânală când o temă crește mult (oprită implicit). Intenția de a se alătura unei grupări extremiste dă alertă imediată.
- **DNS de familie:** minorul își face o adresă DNS-over-HTTPS pentru laptop („Scutul și pe laptop”), cu aceleași liste și verdicte ca scutul de pe telefon; serverul nu păstrează nimic despre cereri.
- **Pagina web pentru omul de sprijin** (mai jos), cu planurile, propunerile, rezumatele și „Când pot fi anunțat”.

Din coloana „Țintă” a specificației nu există doar puntea de telefonie (cere un operator) și scalarea separată a infrastructurii (nu e nevoie la volumul demo-ului). Teste unitare sau de integrare nu există, la cererea echipei; setul de evaluare e `eval.run_scenarios`, iar ecranele Android au capturi automate (`android/app/src/test`).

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
| `android/` | Aplicația (un singur modul `app`, package `ro.vatra`): `core`, `ui.*`, `sensors.share`, `sensors.call`, `sensors.context`, `shield`, `guard` (telefonul copilului); varianta pentru televizor e în `src/tv` |
| `extension/` | Extensia pentru browserul copilului (Chrome și Edge) |
| `expo-ios/` | Clientul pentru iPhone, pentru demo (Expo Go) |
| `backend/app/` | `api/` (rute), `gate/`, `family/`, `companions/`, `stt/`, `shield/`, `kids/` (zona copilului), `worker/`, `llm.py`, `contracts.py` |
| `backend/app/web/` | Pagina web pentru omul de sprijin (`/v1/web/`) și, în `review/`, pagina recenzentului de contestații (`/v1/review/`): HTML, CSS și module JS fără biblioteci, cu CSP strict |
| `backend/seed/` | Familia de demo, listele scutului, scenariile de apel și mesaj, alertele DNSC parafrazate, sondele (`*_probe.py`) |
| `backend/scripts/` | `fake_call.py` (apel simulat), `stream_wav.py` (un fișier de sunet prin transcrierea reală), `laptop_listener.py` (rezerva cu microfonul laptopului), `check_message.py`, `haiku_smoke.py`, `metrics.py` (măsurile citite din bază) |
| `backend/eval/` | `run_scenarios.py`: măsurile pe scenarii (mai jos); `run_agent_cases.py` și `run_message_cases.py`: modelul pe cazurile din zona copilului |
| `infra/` | Docker Compose, Dockerfile, nginx, `DEPLOY.md` |
| `docs/` | Specificația, planurile pe pachete de lucru, interfețele, cercetarea |
| `design/`, `spikes/` | Sursa focului 3D și aplicația de probă pentru sunetul apelului; nu intră în aplicație |

## Cum rulează

**Backend local** (Docker):

```bash
cd infra && cp .env.example .env     # POSTGRES_PASSWORD, DEVICE_TOKEN_SECRET; ANTHROPIC_API_KEY sau LLM_ENABLED=false
docker compose up -d --build         # postgres, api pe 127.0.0.1:8000, worker
curl -s localhost:8000/v1/health     # {"status":"ok"}
docker compose exec api python -m seed.seed --reset      # familia Pop, codurile MARIA1 / ANDREI1 / IOANA1
docker compose exec api python -m seed.gate_probe        # poarta respinge semnalele greșite
docker compose exec api python -m eval.run_scenarios     # măsurile pe scenariile de demo
docker compose exec api python -m eval.run_kid_searches  # filtrul de pericol pe căutările de copil (--verbose)
docker compose exec api python -m scripts.metrics        # timpul de răspuns al omului de sprijin, contestațiile
docker compose exec worker python -m app.shield.onjn_sync --once   # lista ONJN acum (altfel la 24 h)
docker compose exec api python -m scripts.fake_call --url ws://localhost:8000/v1/companion/call --token <token Maria> --scenario bank_fraud
```

**Sondele zonei copilului.** Primele patru verifică regulile din cod: își fac singure familiile și le șterg la final, dar tot pe serverul de dezvoltare se rulează, niciodată pe cel live. Ultimele două nu ating baza și cheamă modelul adevărat, deci cer `LLM_ENABLED=true` și `ANTHROPIC_API_KEY`:

```bash
docker compose exec api python -m seed.kids_probe          # tutori, informare, pericol, păstrarea datelor
docker compose exec api python -m seed.agent_probe         # regulile agentului familiei
docker compose exec api python -m seed.phone_probe         # aplicațiile de pe telefonul copilului și minutele
docker compose exec api python -m seed.message_probe       # mesajele periculoase: cine află și ce se salvează
docker compose exec api python -m eval.run_agent_cases     # agentul, pe eval/agent_cases.json
docker compose exec api python -m eval.run_message_cases   # mesajele periculoase, pe eval/message_cases.json
```

**Pagina web pentru omul de sprijin** (de exemplu Ioana, de pe laptop): `http://localhost:8000/v1/web/`, pe server `https://cluj.solemtrix.ro/v1/web/`. Intră cu codul de invitație, ca pe telefon (`IOANA1` sau `ANDREI1` local); arată cererile și starea scutului, cu „Preiau cererea” și „E în siguranță”. Numărul de telefon stă doar pe telefoane, deci apelul pleacă de pe telefon. Fără notificări în browser; lista se reîmprospătează la 5 s doar cât fila e vizibilă.

**„Verifică un mesaj”, fără cont** (pentru oricine, de exemplu un jurat): `http://localhost:8000/v1/try/`, pe server `https://cluj.solemtrix.ro/` (adresa goală duce acolo). Lipești un SMS și primești în câteva secunde același verdict ca în aplicație, cu tiparele găsite și focul care arde mai tare la o țeapă. Nu se salvează nimic și nu pleacă nimic spre vreo familie; 10 verificări la 10 minute pe adresă și 300 pe oră în total. `PUBLIC_TRY=false` o oprește.

**Pagina recenzentului de contestații** (pentru echipă, nu pentru familie): `http://localhost:8000/v1/review/`, cu `REVIEW_TOKEN` din `infra/.env` (gol = pagina nu există). Arată domeniile contestate, fără cine a întrebat, cu verdictul curent și lista din care vine; „Deblochează” sau „Rămâne blocat”, plus statisticile.

Pe serverul public (`cluj.solemtrix.ro`) seed-ul se rulează cu `--codes random`, care generează coduri de invitație greu de ghicit; pașii compleți sunt în [`infra/DEPLOY.md`](infra/DEPLOY.md).

**Aplicația Android:**

```bash
cd android
./gradlew assemblePhoneDebug                               # telefonul, cu adb reverse spre backend-ul de pe laptop
adb reverse tcp:8000 tcp:8000 && ./gradlew installPhoneDebug
./gradlew assemblePhoneDebug assembleTvDebug -Pvatra.baseUrl=https://cluj.solemtrix.ro   # telefonul și televizorul, spre VM
```

Instalarea, pas cu pas (telefon, televizor, extensie, pagina pentru juriu): [`docs/INSTALARE.md`](docs/INSTALARE.md); detalii [pe televizor](docs/INSTALARE-TV.md) și [în Chrome sau Edge](extension/README.md).

`app/google-services.json` (Firebase) nu e în repo: fără el aplicația merge, iar inbox-ul se reîmprospătează cât e deschis. Detaliile sunt în [`docs/plans/INTERFACES-android.md`](docs/plans/INTERFACES-android.md).

**iPhone, pentru demo** ([`expo-ios/`](expo-ios/README.md)): un client Expo care rulează în aplicația Expo Go, fără cont Apple plătit și fără Mac, pe serverul `cluj.solemtrix.ro`.

- Cu un cod de om de sprijin vede cererile, cu notificare locală și vibrație, și le preia sau le închide.
- Cu codul bunicii are „Ajutor acum” (cu coadă fără rețea și SMS), „Verifică un mesaj” (pe server sau doar pe telefon, cu aceleași reguli) și jurnalul.

```bash
cd expo-ios && npm install && npx expo start   # pe iPhone: Expo Go, în același cont Expo
```

Fără push, cererile vin doar cât aplicația e deschisă, iar laptopul cu `npx expo start` rămâne pornit.

## Ce este simulat, spus deschis

- **Transcrierea apelului:** în modul `STT_PROVIDER=fake`, serverul redă un scenariu scris (`backend/seed/scenarios/calls/`) cu timpii reali. Transcrierea reală locală, fără cheie (`STT_PROVIDER=whisper_local`, faster-whisper), a rulat pe scenariile citite de o voce sintetizată: frauda bancară e prinsă la ~2 s după „cont sigur”, apelul legitim nu dă nimic. Speechmatics și AssemblyAI (în flux) sunt scrise în spatele aceleiași interfețe, dar fără cheie n-au rulat. Pe un apel adevărat, pus pe difuzor, nimic n-a rulat încă.
- **Datele de demo:** familia Pop, alertele DNSC (parafrazate, marcate ca atare) și numerele raportate (`+40 700 000 1xx`, fictive) sunt în `backend/seed/`.
- **Lista pentru adulți** e o listă scurtă de test; lista de jocuri de noroc e lista ONJN oficială (copia din repo, extrasă pe 12.12.2026, e și în aplicație; pe server o ține la zi worker-ul).
- **Pagina `casino-test.solemtrix.ro`** e o pagină de test, marcată ca atare, pentru clasificarea unui domeniu necunoscut.
- **Fără teste unitare sau de integrare:** în afara capturilor de ecran automate, verificarea se face de mână, pe lista de 12 puncte din specificație ([`docs/DEMO.md`](docs/DEMO.md)).

## Măsuri

Măsurile din specificație, pe datele de demo, cu `LLM_ENABLED=false` (doar regulile de rezervă). Primele vin din `python -m eval.run_scenarios` (scenariile din `backend/seed/scenarios/`), ultimele două din `python -m scripts.metrics`, care citește baza, agregat și fără nume:

| Măsură | Cum se calculează | Rezultat |
| --- | --- | --- |
| Fraude prinse (mesaje) | scenarii de fraudă cu avertizare / toate scenariile de fraudă | 9 din 9 |
| Alarme false (mesaje legitime) | scenarii legitime cu avertizare / toate scenariile legitime | 0 din 8 |
| Risc exact (mesaje) | nivelul de risc așteptat, pe toate scenariile | 17 din 17 |
| Timp până la avertizare (mesaj, reguli) | de la trimiterea textului la verdict | sub 10 ms (ținta: sub 5 s) |
| Timp până la avertizare (apel) | de la replica-cheie la avertizare, apelul simulat replică cu replică | `bank_fraud`: medie la 0 s, fermă la 19 s (chiar la replica „cont sigur”), cerere către Andrei; `relative_in_trouble`: fermă la 8 s; `bank_legit`: nicio avertizare |
| Cost pe eveniment | tokeni de intrare și de ieșire × prețul de listă | 0 pe calea de rezervă; cu modelul, de măsurat după prima rulare cu cheia (`llm.py` scrie tokenii fiecărui apel în log) |
| Timp de răspuns al omului de sprijin | de la crearea livrării către omul care a preluat, la `accept`; mediana și p90 | 5,9 s și 12,1 s (5 cereri) |
| Contestații acceptate | blocări anulate de recenzent / toate contestațiile minorilor | 1 din 2 (50%) |

Ultimele două rânduri vin dintr-o rulare locală: după `seed --reset`, 5 cereri de ajutor (2 „Ajutor acum”, 3 cereri cu situație, una escaladată la Ioana) create cu `curl` și preluate după 2–12 s, plus 2 contestații ale lui Andrei, rezolvate prin rutele `/v1/review/` (una deblocată, una lăsată blocată). Întârzierile le-am ales noi, deci numerele arată că măsura se calculează corect, nu cât de repede răspunde un om; după demo-ul cu telefoanele se citesc la fel, cu `python -m scripts.metrics` (`--json` pentru JSON). Verificările automate (avertizările agentului Conținut puse în coadă) se numără separat de contestații.

Cu modelul pornit, scenariile se rulează cu `python -m eval.run_scenarios --verbose`; latența și costul pe eveniment se completează după prima rulare cu cheia.
