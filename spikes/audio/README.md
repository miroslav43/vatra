# Spike S1: sunetul apelului, filtrarea apelurilor, modul audio

Aplicație Android separată, de aruncat după test (pachet `ro.vatra.spike`, nu face parte din aplicația Vatra). Răspunde pe telefonul de demo la trei întrebări din specificație:

1. **Sunetul apelului.** Primește o aplicație cu serviciu de accesibilitate pornit sunet real (nu liniște) prin `AudioRecord` în timpul unui apel ținut pe difuzor? Cu ce sursă (`VOICE_RECOGNITION`, `MIC`, `VOICE_COMMUNICATION`, `UNPROCESSED`, `CAMCORDER`)? Înregistrarea se încearcă din două locuri: (a) un serviciu în prim-plan de tip microfon, pornit din ecran, și (b) direct din serviciul de accesibilitate.
2. **Filtrarea apelurilor.** După ce aplicația primește rolul `ROLE_CALL_SCREENING`, este legat `CallScreeningService` pentru un apel de la un număr care nu e în agendă?
3. **Începutul și sfârșitul apelului fără permisiuni.** Se văd din schimbarea modului `AudioManager` (`addOnModeChangedListener` pe Android 12+, altfel citire la fiecare secundă)?

Rezultatul decide drumul din E4: fie o sursă care dă sunet real, fie „nu merge” și trecem la varianta de rezervă.

## Ce face și ce nu face

- Sunetul nu se salvează nicăieri. Din fiecare fereastră de 100 ms rămâne doar nivelul RMS în dBFS (`AudioRecord` 16 kHz, mono, PCM16).
- Din numărul apelantului se afișează doar ultimele 2 cifre. Serviciul de filtrare lasă mereu apelul să treacă.
- Serviciul de accesibilitate nu citește conținutul ecranului.
- Permisiuni: `RECORD_AUDIO`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `POST_NOTIFICATIONS`. Fără permisiuni de telefon, contacte sau SMS.
- Tot ce apare pe ecran apare și în logcat cu tag-ul `VatraSpike`, plus o linie pe secundă cu nivelul fiecărei înregistrări active.

## Construire și instalare

Ai nevoie de JDK 17 sau mai nou (testat cu 21) și de Android SDK cu platforma 36. Calea SDK-ului stă în `local.properties` (`sdk.dir=...`, fișierul nu intră în git) sau în `ANDROID_HOME`.

```bash
cd spikes/audio
./gradlew assembleDebug    # APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug     # cu telefonul conectat prin USB și depanarea USB pornită
# sau, cu APK-ul gata construit:
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Instalează prin `adb` sau `installDebug`. Pe Android 13+ o aplicație instalată dintr-un fișier (browser, manager de fișiere, Drive) are „setări restricționate”, iar serviciul ei de accesibilitate apare gri. Dacă s-a întâmplat: Setări → Aplicații → Vatra spike S1 → meniul ⋮ → „Permite setările restricționate”, apoi pornești din nou accesibilitatea.

Jurnalul, cu telefonul conectat:

```bash
adb logcat -s VatraSpike            # pe ecran
adb logcat -s VatraSpike > s1.log   # într-un fișier, de atașat la rezultat
```

La final: `adb uninstall ro.vatra.spike` (se eliberează și rolul, și accesibilitatea).

## Pregătire pe telefonul de demo (o singură dată)

1. Deschide „Vatra spike S1” și acordă Microfon și Notificări.
2. Apasă „Deschide setările de accesibilitate” → „Aplicații instalate” (sau „Servicii descărcate”) → „Vatra spike S1 (sunet apel)” → pornește. Înapoi în aplicație, la Stare trebuie să scrie `activată în setări=da, serviciu conectat=da`.
3. Apasă „Cere rolul de filtrare apeluri” și alege Vatra spike S1 ca aplicație de identificare a apelanților și de spam. La Stare: `Rol filtrare apeluri: DEȚINUT`. Dacă scrie „rolul NU e disponibil”, notează asta: telefonul nu oferă rolul.
4. Pregătește un al doilea telefon al cărui număr NU este în agenda telefonului de demo.

## Testul pas cu pas

Cât măsori, tu, cel de lângă telefonul de demo, taci: vrem vocea apelantului din difuzor, nu pe a ta. Pornește câte o singură înregistrare odată și apasă „Oprește” înainte de următoarea, fiindcă Android poate reduce la tăcere una din două înregistrări simultane.

### A. Control, fără apel (2 minute)

1. Alege `VOICE_RECOGNITION` și apasă „Pornește înregistrarea (serviciu)”. Vorbește: nivelul urcă (de obicei între -50 și -25 dBFS). Taci: coboară (de obicei între -75 și -55 dBFS), dar nu la -120. Așa arată „microfon care merge”. Apasă „Oprește”.
2. Repetă cu „Pornește înregistrarea (accesibilitate)”.

### B. Apelul de la numărul necunoscut

1. De pe al doilea telefon, sună telefonul de demo.
2. Cât sună, în „Ultimele evenimente” (și în logcat) trebuie să apară:
   - `onScreenCall: apel de intrare, număr prezent=da, ultimele cifre=…NN` (întrebarea 2);
   - `mod audio: NORMAL → RINGTONE (sună)` (întrebarea 3).
3. Răspunde și pune apelul pe difuzor. Eveniment așteptat: `mod audio: RINGTONE → IN_CALL (ÎNCEPUT DE APEL); difuzor=da`.
4. Deschide Vatra spike S1; apelul rămâne pe difuzor. Pentru fiecare sursă, în ordinea `VOICE_RECOGNITION`, `MIC`, `VOICE_COMMUNICATION`, `UNPROCESSED`, `CAMCORDER`:
   1. alege sursa și apasă „Pornește înregistrarea (serviciu)”;
   2. apelantul vorbește continuu 5 secunde (de exemplu numără rar până la zece); notează `max 3 s` și verdictul;
   3. apelantul tace 5 secunde; notează `acum` și `max 3 s`;
   4. apasă „Oprește”, apoi repetă pașii 1–3 cu „Pornește înregistrarea (accesibilitate)”.
5. Pentru sursa care a dat sunet: pornește din nou înregistrarea, apasă Home ca să revină aplicația Telefon în față și urmărește logcat-ul 10 secunde (`UI în față=nu`). Așa aflăm dacă merge și când aplicația noastră nu e pe ecran, cum va fi în demo.
6. Închide apelul. Eveniment așteptat: `mod audio: IN_CALL → NORMAL (SFÂRȘIT DE APEL)`.

### C. Verificări scurte, dacă e timp

- **Înregistrare pornită înainte de apel.** Pornește o sursă, apoi primește apelul. Urmărește dacă trece pe `LINIȘTE` și `silenced (sistem) = da` la începutul apelului.
- **Fără accesibilitate.** Oprește serviciul de accesibilitate din setări, sună din nou și încearcă o sursă din serviciu. Ne așteptăm la `LINIȘTE`. Dacă e totuși sunet, telefonul nu aplică restricția: e bine pentru demo, dar notează.
- **Număr din agendă.** Sună de pe un număr salvat în agendă: `onScreenCall` nu ar trebui să apară.

## Cum se citește rezultatul

Fiecare înregistrare are pe ecran un bloc de felul acesta:

```
[accesibilitate] VOICE_RECOGNITION  ACTIV
  acum -41.3 dBFS · max 3 s -28.9 · verdict: SUNET
  silenced (sistem): nu · ferestre 212 (zero: 0) · pornit la 14:02:11
```

- **`verdict`**: `LINIȘTE` dacă toate ferestrele de 100 ms din ultimele 3 secunde sunt sub -80 dBFS, altfel `SUNET`. Liniștea impusă de sistem arată de obicei ca -120 dBFS (eșantioane zero): `zero` crește aproape cât `ferestre`.
- **`silenced (sistem)`** vine din `AudioRecordingConfiguration.isClientSilenced()`: `da` înseamnă că Android a hotărât să ne dea liniște.
- **Sunet real** înseamnă că nivelul urcă clar, cu cel puțin 10–15 dB, când vorbește apelantul față de când tace. Un zgomot de fond care nu se mișcă (de exemplu -65 dBFS tot timpul) arată că microfonul merge, dar vocea apelantului nu ajunge: notează „zgomot, fără voce”.
- La pornire, evenimentul arată și `sursă cerută` / `sursă efectivă` și dispozitivul: unele telefoane schimbă sursa pe ascuns.
- **Întrebarea 2**: DA dacă `onScreenCall` apare pentru numărul necunoscut cu rolul `DEȚINUT`; NU dacă nu apare nimic. Notează și `la N ms de la crearea apelului`.
- **Întrebarea 3**: DA dacă apar `ÎNCEPUT DE APEL` și `SFÂRȘIT DE APEL`. Pe Android 12+ evenimentele vin din `listener`; dacă apare `polling (listenerul nu a anunțat)`, ascultătorul a ratat schimbarea și ne bazăm pe citirea la secundă.

O precizare pentru interpretare: Android decide cine primește sunet după aplicație (uid), nu după componentă. Cât timp serviciul de accesibilitate e pornit, ambele căi, (a) și (b), vin de la „o aplicație cu accesibilitate”; diferența dintre ele e dacă e nevoie și de serviciul în prim-plan. Ipoteza de lucru, din codul AOSP al politicii audio și de confirmat aici: aplicația cu accesibilitate primește sunet în apel mai ales când e pe ecran și folosește `VOICE_RECOGNITION`. De aceea pasul B.5 testează și cazul cu aplicația în fundal.

## Rezultate de completat

Telefon: ____________ · Android: ______ (API ___) · Data: ______ · Cine: ______

### Întrebarea 1: sunetul apelului pe difuzor

| Telefon | Versiune Android | Sursă | Din | Nivel cu apelantul vorbind (max 3 s, dBFS) | Nivel cu apelantul tăcând (dBFS) | silenced (sistem) | Verdict |
| --- | --- | --- | --- | --- | --- | --- | --- |
| | | VOICE_RECOGNITION | serviciu | | | | |
| | | VOICE_RECOGNITION | accesibilitate | | | | |
| | | MIC | serviciu | | | | |
| | | MIC | accesibilitate | | | | |
| | | VOICE_COMMUNICATION | serviciu | | | | |
| | | VOICE_COMMUNICATION | accesibilitate | | | | |
| | | UNPROCESSED | serviciu | | | | |
| | | UNPROCESSED | accesibilitate | | | | |
| | | CAMCORDER | serviciu | | | | |
| | | CAMCORDER | accesibilitate | | | | |

Cu aplicația în fundal (pasul B.5), sursa ______, din ______: nivel vorbind ______, verdict ______.

### Întrebările 2 și 3

| Verificare | Rezultat (DA / NU) | Observații |
| --- | --- | --- |
| Rolul `ROLE_CALL_SCREENING` disponibil și acordat | | |
| `onScreenCall` pentru număr necunoscut | | |
| `onScreenCall` pentru număr din agendă (nu ar trebui) | | |
| Mod audio: sună (`RINGTONE`) | | |
| Mod audio: început de apel | | |
| Mod audio: sfârșit de apel | | |
| Detectat prin listener sau prin polling | | |

**Verdict S1** (de trecut și în `docs/plans/S-spikes.md`, rândul S1): sursa ______ din ______ dă sunet real / nu merge, deci în E4 ______.
