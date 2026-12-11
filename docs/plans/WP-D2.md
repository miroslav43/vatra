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
