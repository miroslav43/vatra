# WP-D2 · Ascultarea apelului pe telefon

- **Etapa:** Etapa 4 · Apelul în timp real, F1 (H8–H16)
- **Val:** 2–3
- **Banda:** D · Android-senzori
- **Planul complet:** `docs/plans/00-MASTER.md` (convenții în §2, contracte în §3, promptul în §6)

## Fișiere deținute de bandă

| Bandă | Om | Deține |
| --- | --- | --- |
| **D · Android-senzori** | Voce | `android/app/src/main/java/ro/vatra/sensors/{share,call,context}` |

## Pași

(banda D, branch `wp-d2-call`):


1. `sensors/call/VatraAccessibilityService.kt`: urmărește evenimentele de fereastră, ca să trimită `APP_FOREGROUND` când se deschide o aplicație bancară dintr-o listă locală, și afișează avertizarea peste ecranul de apel (overlay de accesibilitate).
2. `sensors/call/CallListenService.kt`: un serviciu în prim-plan, de tip microfon, cu notificare vizibilă. Citește sunetul cu `AudioRecord`, la 16 kHz, mono, PCM16, din sursa găsită în S1, și îl trimite prin OkHttp WebSocket. Primește `warning`, `help_offer` și `help_sent`.
3. `sensors/call/WarningOverlay.kt`: un mesaj mare și un singur buton, cu `button_label` (de exemplu, apel către Andrei), plus „Sar peste”.
4. `sensors/context/VatraCallScreeningService.kt`: lasă mereu apelul să treacă, fiindcă niciun agent nu blochează apeluri. Pentru un număr necunoscut pornește ascultarea. Rolul se cere în onboarding. **De verificat** pe telefonul de demo.
5. Sfârșitul apelului îl detectăm din schimbarea modului `AudioManager`, care nu cere permisiuni, și trimitem `call_ended`.
6. Rezerva fără permisiuni: butonul „Ascultă apelul” pe ecranul bunicii.

## Verificare de mână (a etapei)

(criteriul: apelul regizat produce avertizarea în sub 15 s și cererea la nepot; un apel obișnuit nu produce nimic):

```bash
python -m scripts.fake_call --token $TM --scenario bank_fraud   # warning, apoi help_sent
python -m scripts.fake_call --token $TM --scenario bank_legit   # nimic (punctul 7)
```

Pe telefoane:

1. Un coleg o sună pe bunica de pe un număr care nu este în agendă. Bunica răspunde și pune apelul pe difuzor.
2. Colegul citește scenariul `seed/scenarios/calls/bank_fraud.md`.
3. În sub 15 s de la replica „mutați banii într-un cont sigur”, pe ecranul bunicii apare „Nu da niciun cod. Îl sun pe Andrei.”, iar Andrei primește notificarea (cronometrat).
4. Colegul citește scenariul legitim: nu apare nimic.
5. După ce închideți, logul serverului arată că memoria incidentului s-a șters, fără să conțină conținut.

## Ce trebuie de la echipă

rezultatul S1, decizia STT și cheia până la H8, scenariul apelului de pe scenă și cine îl joacă.

## Ce se taie primul

- `sensor-context` (`CallScreening` și `APP_FOREGROUND`); rămâne butonul „Ascultă apelul”.
- STT-ul real; rămâne `FakeSTT` la sunetul real, spus deschis juriului.
- Overlay-ul; rămâne ecranul bunicii, deschis din notificare.

## Estimare

WP-B2 durează 4 h, plus 2 h pentru WP-B2b; WP-D2 durează 6 h. La H12, fără sunet stabil, trecem pe planul de rezervă (§7).

---

## Note de la agent

_Aici agentul notează ce lipsește din contracte, ce a rămas de verificat pe telefon și orice abatere._

**Semnături noi (`ro.vatra.sensors.call.CallListenService.Companion`)**
- `fun start(context: Context)`: pornire manuală (butonul „Ascultă apelul”). Microfonul pornește imediat; mesajul e `call_started` cu `unknown_number = false`.
- `fun startForUnknownCall(context: Context)`: apelată de `VatraCallScreeningService`. Microfonul pornește abia când modul audio devine apel; mesajul e `call_started` cu `unknown_number = true`.
- `fun startListenOnly(context: Context)`: fără microfon, trimite `listen`. Dacă vine apoi o cerere cu microfon, sesiunea trece pe microfon.
- `fun stop(context: Context)`, `val isRunning: Boolean`.
- `internal fun reportBankingAppForeground(): Boolean`, folosită de serviciul de accesibilitate.
- Toate verifică întâi `RECORD_AUDIO`. Dacă pornirea din fundal e refuzată, apare o notificare „Apel de la un număr necunoscut — Atinge aici…”, care pornește serviciul la atingere.
- Avertizările: `CallAlerts` (`current: StateFlow<CallAlert?>`, `show`, `dismiss`, `perform`) și `VatraAccessibilityService.showAlert(alert)` / `hideAlert()`.

**Ce s-a făcut**
- `AudioStreamer`: 16 kHz, mono, PCM16, cadre de 100 ms (3200 B). Încearcă sursele VOICE_RECOGNITION, MIC, VOICE_COMMUNICATION, UNPROCESSED, CAMCORDER. Sunetul nu se scrie nicăieri.
- `CallSocket`: OkHttp WS cu ping la 15 s. La fiecare deschidere trimite mesajul de salut. Reconectare de 4 ori (1/2/4/8 s). La 401/403/1008 renunță și afișează `NetErrors.userMessage`.
- `CallModeWatcher`: `addOnModeChangedListener` pe API 31+, plus verificare la 1 s. Când modul revine la NORMAL după un apel văzut, se trimite `call_ended` și serviciul se oprește.
- `WarningOverlay`: `TYPE_ACCESSIBILITY_OVERLAY` în jumătatea de sus, cu un singur buton principal (`button_label` face `ACTION_DIAL` către helper) și „Sar peste”.
- `help_offer` arată butonul „Cere ajutor”, care face `HelpQueue.enqueue(HELP_REQUEST, situation, req_…)`. Ecranul confirmă: „Am cerut ajutor pentru tine. X află imediat…”.
- `help_sent` arată „L-am anunțat pe X. / Am anunțat-o pe X.” și „Nu da niciun cod. Nu muta bani.”
- Rezervă fără accesibilitate: notificare pe canalul HELP (prioritate maximă, `CATEGORY_ALARM`). Atinsă, deschide `ShareActivity` cu `CallAlerts.ACTION_SHOW` (ecran întreg, `setShowWhenLocked`).
- `VatraAccessibilityService`: la `TYPE_WINDOW_STATE_CHANGED`, dacă o aplicație de bancă din RO (`BankingApps`) vine în față în timpul apelului, trimite `app_foreground` fără numele pachetului, o dată pe apel.
- `VatraCallScreeningService` lasă MEREU apelul să treacă și răspunde imediat. Pentru apelurile primite cheamă `startForUnknownCall`. Numărul nu e citit și nu e logat.

**Abateri și modificări în afara codului Kotlin**
- Manifest: `CallListenService` are `foregroundServiceType="microphone|shortService"`. Pe Android 14+, dacă `startForeground(MICROPHONE)` e refuzat, serviciul intră scurt în `shortService` și se oprește curat, ca aplicația să nu cadă. Nu am adăugat nicio permisiune nouă (am verificat cu aapt2).
- Fără `USE_FULL_SCREEN_INTENT` (ar fi permisiune nouă), deci rezerva e o notificare heads-up, nu un ecran care se deschide singur.
- `accessibility_config.xml`: `canRetrieveWindowContent="false"`; descrierea nouă e în `res/values/strings_sensors.xml` (`accessibility_description_call`). Vechiul `accessibility_description` din `strings.xml` (banda C) a rămas nefolosit; banda C îl poate șterge.
- `app_foreground` se trimite doar în modul cu microfon. Modul doar-ascultare se oprește la finalul apelului fără `call_ended`.
- Modurile cu microfon se opresc singure dacă în 120 s nu apare niciun apel.
- Avertizarea rămâne pe ecran până la „Sar peste”/„Bine”, chiar și după apel.
- Pachetele de bancă sunt luate din Similarweb/AppGoblin. `ro.btrl.pay` e neconfirmat; de verificat pe un telefon cu aplicațiile instalate.

**Verificat pe emulator (API 36, backend fals local, apel simulat cu `emu gsm`)**
- Apel de la un număr necunoscut, cu accesibilitatea pornită:
  - screening-ul pornește serviciul din fundal;
  - pe WS pleacă `call_started {unknown_number: true}`;
  - microfonul stă închis cât sună și se deschide la răspuns (VOICE_RECOGNITION, `isClientSilenced = false`);
  - cadrele de 3200 B ajung la server.
- `warning` apare ca overlay deasupra ecranului de apel din Telefon.
- `help_offer`, apoi „Cere ajutor”: un rând `POSSIBLE_BANK_FRAUD` în outbox și confirmarea pe ecran.
- `help_sent` afișează „L-am anunțat pe Andrei.”
- La închiderea apelului: `call_ended`, WS închis cu 1000, microfonul eliberat, nicio notificare rămasă.
- Fără serviciul de accesibilitate:
  - Android 16 refuză pornirea din fundal și apare notificarea „Atinge aici”;
  - atinsă, notificarea pornește ascultarea, dar sistemul dă `isClientSilenced = true`, adică liniște (confirmă android-facts C1);
  - avertizarea vine ca notificare, iar atinsă deschide ecranul întreg.
- `assembleDebug lintDebug`: 0 erori, 1 avertisment (resursa băncii C de mai sus).

**De verificat pe telefon**
- Sursa audio reală (spike S1): dacă VOICE_RECOGNITION aude ambele voci pe difuzor.
- Overlay-ul peste ecranul de apel al producătorului (Samsung/Xiaomi).
- Pornirea serviciului din fundal din screening, cu accesibilitatea activă.
- Dacă ascultătorul de mod (API 31+) vine la timp sau ajunge doar verificarea la 1 s.
- Rolul CALL_SCREENING pe telefonul de demo. Atenție: fără `READ_CONTACTS`, screening-ul vede doar numerele care nu sunt în agendă (C2).
- `app_foreground` cu o aplicație de bancă reală.
- Capăt la capăt cu backendul real.

**Pentru banda C**
- Onboarding-ul trebuie să ceară rolul CALL_SCREENING și să ducă omul la Setări > Accesibilitate. Fără accesibilitate, ascultarea primește doar liniște.
- Butonul „Ascultă apelul” din ElderHome trebuie să cheme `CallListenService.start(context)`.
- Workerul HelpQueue (WP-C1) trebuie să golească outbox-ul.
- `POST_NOTIFICATIONS` și `RECORD_AUDIO` trebuie cerute la onboarding.

