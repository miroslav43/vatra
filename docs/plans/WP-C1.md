# WP-C1 · Onboarding, ecranul bunicii, ecranul omului de sprijin, coada

- **Etapa:** Etapa 1 · Familia și cererea de ajutor, fără AI (H2–H6)
- **Val:** 1
- **Banda:** C · Android-core
- **Planul complet:** `docs/plans/00-MASTER.md` (convenții în §2, contracte în §3, promptul în §6)

## Fișiere deținute de bandă

| Bandă | Om | Deține |
| --- | --- | --- |
| **C · Android-core** | Interfețe | `android/` fără `sensors/`: `app`, `core`, `ui/*`, `shield` |

## Pași

(banda C, branch `wp-c1-ui`):


1. `app/onboarding/OnboardingScreen.kt`: codul de invitație → `accept` → `Session` (token, membru, oameni de sprijin). Cere permisiunea de notificări. Salvează local numerele de telefon ale contactelor de încredere.
2. `core/push/VatraMessagingService.kt`: un token nou → `POST /devices/push-token`; un mesaj primit → notificarea generică.
3. `core/queue/HelpQueue.kt` și `HelpSendWorker.kt`: un `OutboxItem` în Room, cu `request_id` UUID; WorkManager trimite când există rețea. Stările se citesc prin `GET /incidents/{id}`: în așteptare, trimisă, primită, preluată.
4. `ui/elder/ElderHome.kt` și `ui/elder/HelpNowScreen.kt`: „Ajutor acum” arată imediat contactele cu apel direct (`ACTION_DIAL`), apoi pune cererea în coadă.
5. `ui/helper/InboxScreen.kt` (polling la 3 s cât ecranul e deschis, plus reîmprospătare la notificare) și `ui/helper/RequestScreen.kt`: „Sun-o acum” face `accept` și `ACTION_DIAL`; „E în siguranță” face `close`.

## Verificare de mână (a etapei)

(criteriul: cererea ajunge în sub 3 s, merge cu modelul oprit, aceeași cerere nu se dublează):

```bash
B=http://localhost:8000/v1; J='content-type: application/json'
TM=$(curl -s -XPOST $B/invites/MARIA1/accept -H "$J" -d '{}' | jq -r .device_token)
TA=$(curl -s -XPOST $B/invites/ANDREI1/accept -H "$J" -d '{}' | jq -r .device_token)
TI=$(curl -s -XPOST $B/invites/IOANA1/accept -H "$J" -d '{}' | jq -r .device_token)
R=$(uuidgen)
curl -s -XPOST $B/companion/help -H "authorization: Bearer $TM" -H "$J" -d "{\"request_id\":\"$R\",\"kind\":\"HELP_NOW\"}"
curl -s -XPOST $B/companion/help -H "authorization: Bearer $TM" -H "$J" -d "{\"request_id\":\"$R\",\"kind\":\"HELP_NOW\"}"   # același incident_id
curl -s $B/inbox -H "authorization: Bearer $TA"          # cererea apare, fără conținut
# escaladarea: un HELP_REQUEST pe care nimeni nu îl preia 60 s apare în inbox-ul Ioanei
curl -s -XPOST $B/companion/help -H "authorization: Bearer $TM" -H "$J" -d "{\"request_id\":\"$(uuidgen)\",\"kind\":\"HELP_REQUEST\",\"situation\":\"URGENT\"}"
sleep 65; curl -s $B/inbox -H "authorization: Bearer $TI"
```

Pe telefoane:

1. Conectezi ambele telefoane la laptop prin USB și rulezi `adb -s <serial> reverse tcp:8000 tcp:8000` pentru fiecare. Altfel, faci build cu `-Pvatra.baseUrl=https://cluj.solemtrix.ro`.
2. Pe telefonul bunicii introduci `MARIA1`, pe al nepotului `ANDREI1`, iar pe emulator `IOANA1`.
3. Bunica apasă „Ajutor acum”. Contactele apar imediat, iar notificarea ajunge la nepot în sub 3 s (cronometrat).
4. Nepotul apasă „Sun-o acum” și se deschide formarea numărului bunicii. Apoi apasă „E în siguranță”, iar la bunica starea trece prin „preluată” și apoi „închisă”.
5. Repeți cu `LLM_ENABLED=false`: fluxul merge identic, fiindcă nu folosește AI.
6. Pui telefonul bunicii în mod avion și apeși „Ajutor acum”: cererea apare „în așteptare”. Oprești modul avion: cererea pleacă o singură dată (`select count(*) from incidents` crește cu 1).

Aici trec punctele 3 și 8 din lista de verificare.

## Ce trebuie de la echipă

`google-services.json`, contul de serviciu FCM pus pe VM și numerele de telefon ale telefoanelor de demo, pentru contactele locale.

## Ce se taie primul

FCM, înlocuit cu polling cât aplicația e deschisă; escaladarea o arătăm din curl; starea „primită”.

## Estimare

4 h. WP-A1 durează 3 h, WP-C1 4 h.

---

## Note de la agent

_Aici agentul notează ce lipsește din contracte, ce a rămas de verificat pe telefon și orice abatere._

**Ce s-a făcut.** Pornirea fără token duce la onboarding. RolePicker rămâne doar intrare de dezvoltare: un link „Dezvoltare” sub onboarding, numai în debug, sau `adb shell am start -n ro.vatra/.app.MainActivity --es ro.vatra.route rolePicker`, tot numai în debug. Onboarding-ul are pașii: cod → `accept` → `Session.save` → `POST_NOTIFICATIONS` → token FCM (dacă `Push.isAvailable`) → numerele oamenilor de sprijin → „Pornește protecția la apeluri” (doar ELDER, 2 pași, fiecare cu „Mai târziu”) → numerele celor sprijiniți → `onDone`. Mai sunt făcute coada (Room + WorkManager), FCM, ecranele bunicii și cele ale omului de sprijin. Semnăturile din INTERFACES §3 au rămas neschimbate, inclusiv `HelpQueue.enqueue`.

**Semnături noi:**
- `ro.vatra.app`: `const val EXTRA_ROUTE = "ro.vatra.route"` și `MainActivity.intentFor(context, route): Intent` (flags NEW_TASK|CLEAR_TOP|SINGLE_TOP; ruta se tratează și în `onNewIntent`). **Rutele acceptate prin extra** sunt `helperInbox`, `elderHome`, `minorHome`, `journal`, `consents`, `request/{id}` și `block/{domain}/{category}`; `rolePicker` doar în debug. `helpNow` și `onboarding` se refuză, ca o aplicație străină să nu poată trimite o cerere de ajutor. Ruta se aplică doar dacă există sesiune. WP-C3 folosește `MainActivity.intentFor(ctx, Routes.block(domain, category.wire))` pentru notificarea de blocare.
- `ro.vatra.core.queue`: `HelpQueue.observe(context, requestId): Flow<OutboxItem?>`, `HelpQueue.resumePending(context)` (chemată la pornire, cu sesiune), `HelpQueue.schedule(context, requestId)` și `class HelpSendWorker`. Lucrul e unic pe `help-send-<requestId>` (KEEP), cu constrângere CONNECTED, backoff exponențial de 10 s și expedited cu fallback la lucru obișnuit; pe API 29–30 arată notificarea „Trimit cererea de ajutor…”. 2xx → SENT + incidentId; 4xx în afară de 408/429 → FAILED; altfel retry, cel mult 30 de încercări, apoi FAILED.
- `ro.vatra.core.push`: `object InboxEvents { val refresh: SharedFlow<Unit>; fun requestRefresh() }`, `object PushRegistration { suspend registerCurrentToken(context); suspend register(token); registerInBackground(context, token?) }`, `object HelpNotifications { show(context, kind) }` și `VatraMessagingService.KEY_KIND = "kind"`. Tokenul FCM se retrimite la fiecare pornire cu sesiune.
- `ro.vatra.app.onboarding`: `ProtectionSetup(onFinished)` (refolosit pe ecranul bunicii, unde apare „Pornește protecția la apeluri” cât timp nu e pornită), `isAccessibilityEnabled`, `isCallScreeningHeld` și `isCallProtectionReady`.
- `ro.vatra.ui.theme` (adăugiri): `VatraScreen`, `BigButton`, `SecondaryButton`, `SmallLink`, `HelpNowButton`, `MessageBox`/`MessageKind`, `InfoCard`, `LoadingBlock`, `BackLink`; `Texts.kt` (`signalTypeLabel`, `situationText`, `helpHeadline`, `urgencyText`, `incidentStateText`, `formatLocalTime`); `Phone.kt` (`openDialer` cu ACTION_DIAL, `PhoneDialog`, `PhoneField`, `savePhone`); `PollWhileVisible` (rulează doar cât ecranul e STARTED); `UiResult`/`uiCall` (erori → `NetErrors.userMessage`).

**Ce lipsește din contract și abateri:**
1. **`IncidentOut` nu are `subject_id`**, doar `subject_name`. `RequestScreen` află persoana în ordinea: nume unic în `Session.supported()` → `subject_id` din `GET /inbox` pentru incident → singura persoană sprijinită. Propun `subject_id` în `IncidentOut` (PR A+C). Până atunci rămâne `TODO(contract)` în `ui/helper/RequestSubject.kt`.
2. **Un 2xx cu `decision=REJECT`** la `/companion/help` (poarta nu a găsit destinatar) trece în coadă ca **FAILED**, nu ca SENT. Altfel bunica ar vedea „Trimisă” pentru o cerere pe care nu o primește nimeni.
3. **FCM în fundal:** un mesaj cu `notification` îl afișează sistemul pe canalul `help`. La atingere, MainActivity primește extra-ul `kind` și deschide inbox-ul. Un mesaj doar cu date, sau primit cu aplicația în prim-plan, trece prin `onMessageReceived`, care afișează notificarea generică și emite `InboxEvents`.
4. Pentru orice `SHIELD_STATUS`, notificarea spune „O protecție s-a oprit”, chiar dacă `active=true`, cum cere §3.
5. Bunica are și butonul „Sunt bine, închide cererea” (`close`), fiindcă ARCHITECTURE permite închiderea și celui sprijinit. Dacă serverul răspunde 403, apare mesajul de eroare.
6. Pasul cu numerele oamenilor de sprijin apare pentru oricine are `helpers`, nu doar pentru ELDER, deci și „Ajutor acum” al minorului are numere. „Ajutor acum” arată mereu și „Sună la 112” (tot ACTION_DIAL).
7. Textul `URGENT`/`HELP_NOW` devine „<nume> a apăsat Ajutor acum”, chiar și pentru un `HELP_REQUEST` cu situația `URGENT`, cum e cerut.
8. **Pentru WP-C3:** Andrei (MINOR, start `minorHome`) ajunge la inbox din notificare. `MinorHomeScreen` are nevoie de o intrare „Cereri de ajutor” (`nav.navigate(Routes.helperInbox)`) când `Session.supported()` nu e gol, plus „Jurnal” și „Ce se trimite despre mine”.
9. La un `accept` reușit se golește copia locală a jurnalului, care ar putea fi a altui om de pe același telefon.

**Verificat efectiv:** `./gradlew assembleDebug lintDebug` → BUILD SUCCESSFUL, lint „No issues found”, compilarea Kotlin fără avertismente. `aapt2 dump permissions` arată aceleași permisiuni ca în INTERFACES §4, niciuna nouă. `adb devices` nu a arătat niciun dispozitiv, deci nu s-a instalat nimic.

**De verificat pe telefon** (pe lângă pașii 1–6 de mai sus):
- MARIA1: dialogul de notificări → numerele lui Andrei și ale Ioanei → protecția, pasul 1: setările de accesibilitate se deschid, iar la revenire scrie „Este pornit” → pasul 2: dialogul de sistem pentru filtrarea apelurilor → ecranul „Ești protejată”.
- ANDREI1 și IOANA1: numărul Mariei → `minorHome` (stub C3) sau `helperInbox`.
- „Ajutor acum”: contactele apar înainte de orice răspuns de la server. Starea trece prin În așteptare → Trimisă → Primită (după ce un om de sprijin deschide inbox-ul) → Preluată → Închisă. La rotirea ecranului nu apare un al doilea incident.
- Atingerea notificării deschide inbox-ul, atât cu aplicația deschisă, cât și închisă. `adb shell am start -n ro.vatra/.app.MainActivity --es ro.vatra.route helpNow` NU trimite nicio cerere.
- „Sun-o acum” fără număr salvat: dialogul cere numărul, apoi se deschide formarea lui. Un 409 la `accept` arată „Altcineva a preluat deja cererea.”
- „Ascultă apelul” cere microfonul, apoi cheamă `CallListenService.start`, care e stub D și arată notificarea „Vatra ascultă apelul”.
