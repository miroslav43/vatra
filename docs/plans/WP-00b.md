# WP-00b · Scheletul Android

- **Etapa:** Etapa 0 · Fundație (H0–H2)
- **Val:** 0
- **Banda:** C · Android-core
- **Planul complet:** `docs/plans/00-MASTER.md` (convenții în §2, contracte în §3, promptul în §6)

## Fișiere deținute de bandă

| Bandă | Om | Deține |
| --- | --- | --- |
| **C · Android-core** | Interfețe | `android/` fără `sensors/`: `app`, `core`, `ui/*`, `shield` |

## Pași

(banda C, branch `wp-00b-android`):


1. `android/settings.gradle.kts`, `gradle/libs.versions.toml`, `app/build.gradle.kts` cu toate dependențele: Compose BOM, Material3, Navigation, Room + KSP, DataStore, Retrofit + OkHttp + kotlinx.serialization, WorkManager, Firebase Messaging și ML Kit pentru text. Pluginul google-services se aplică doar dacă fișierul există, ca build-ul să meargă și fără el. `BuildConfig.BASE_URL` vine din `-Pvatra.baseUrl`; implicit este `http://localhost:8000`, folosit în debug cu `adb reverse`. `minSdk 29`.
2. `AndroidManifest.xml` cu doar permisiunile din specificație:
   - `INTERNET`, `POST_NOTIFICATIONS`, `RECORD_AUDIO`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `ACCESS_NETWORK_STATE`;
   - fără SMS, jurnal de apeluri, contacte sau `CALL_PHONE`; pentru apeluri folosim `ACTION_DIAL`.
   - Componentele declarate: `ShareActivity`, `VatraAccessibilityService`, `CallListenService`, `VatraCallScreeningService`, `ShieldVpnService`, `VatraMessagingService`.
   - Fișierele `res/xml/accessibility_config.xml` și `network_security_config.xml` (cleartext doar spre `localhost` și `10.0.2.2`, doar în debug).
3. `core/model/Contracts.kt` (§3), `core/net/Api.kt` (toate rutele), `core/net/Http.kt` (OkHttp cu tokenul), `core/Session.kt` (DataStore), `core/db/VatraDb.kt` (entitățile `OutboxItem`, `JournalEntry`, `ShieldDomain`, `ShieldMeta`).
4. `app/MainActivity.kt`, `app/Nav.kt` (toate rutele: onboarding, elder, helper, minor, journal, consents, checkResult), `app/RolePicker.kt`.
5. Câte un stub pentru fiecare pachet, din care pornește fiecare bandă: `ui/elder`, `ui/helper`, `ui/minor`, `ui/journal`, `ui/consents`, `sensors/share`, `sensors/call`, `sensors/context`, `shield`, `core/push`.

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

**Ce s-a făcut.** Scheletul este în `android/`, iar semnăturile exacte, build-ul, instalarea, `BASE_URL` și proprietarul fiecărui stub sunt în [`INTERFACES-android.md`](INTERFACES-android.md). Versiunile: Gradle 8.14.3 (wrapper), AGP 8.13.0 (era deja în cache), Kotlin 2.2.21, KSP 2.2.21-2.0.4, compileSdk și targetSdk 36, minSdk 29. Bibliotecile sunt din a doua jumătate a lui 2025, compatibile cu AGP 8.x și compileSdk 36. Versiunile din decembrie 2026 nu le-am folosit, fiindcă probabil cer AGP 9.

**Verificat efectiv** (pe laptop, fără telefon):

- `./gradlew assembleDebug` trece, iar APK-ul `app/build/outputs/apk/debug/app-debug.apk` are ~69 MB, mare din cauza ML Kit inclus în APK și a dex-ului de debug.
- `./gradlew lintDebug` nu găsește nicio problemă.
- `./gradlew assembleRelease -Pvatra.baseUrl=https://cluj.solemtrix.ro` trece și produce un APK nesemnat.
- `-Pvatra.baseUrl=ftp://x` și `…/v1` opresc build-ul cu mesaj clar.
- `aapt2 dump badging` arată permisiunile și componentele așteptate.

**Neverificat.**

- Nu era conectat niciun telefon sau emulator (`adb devices` era gol), așa că nu am rulat `installDebug` și nu am văzut pornirea. Rămâne de verificat de om:
  1. aplicația se instalează și deschide alegerea rolului;
  2. cele 3 butoane duc la ecranele stub;
  3. „Am un cod de invitație” deschide onboarding-ul.
- Nu am testat build-ul cu `google-services.json`: fișierul nu există încă (S3).

**Abateri și decizii, de știut:**

1. **`/v1`.** `BuildConfig.BASE_URL` este gazda fără `/v1`. `Net` adaugă `/v1/` pentru REST și pentru WebSocket, iar căile din `VatraApi` sunt relative.
2. **Oglinda contractelor** e împărțită în trei fișiere din același pachet, `ro.vatra.core.model`, ca fiecare să rămână sub 400 de linii: `Contracts.kt` (enumerări, constante, zona privată, semnale), `ContractsApi.kt` (REST) și `ContractsWs.kt` (WebSocket).
3. **Datele calendaristice** circulă ca `String` ISO-8601 (fără kotlinx-datetime).
4. **Serviciul VPN în prim-plan** are tipul `systemExempted`, cu permisiunea `FOREGROUND_SERVICE_SYSTEM_EXEMPTED`, singura adăugată față de listă. Android îl permite aplicațiilor VPN cu app-op-ul `ACTIVATE_VPN`, iar lint-ul l-am suprimat cu motivul scris în manifest. WP-C3 cheamă `startForeground` doar după `establish()`, în `try/catch`, și are rezervă o notificare permanentă simplă. Rămâne de verificat pe telefonul lui Andrei.
5. **Permisiuni aduse de biblioteci la merge.** Sunt toate normale: `WAKE_LOCK` și `RECEIVE_BOOT_COMPLETED` (WorkManager), `c2dm.permission.RECEIVE` (FCM) și `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` (androidx.core). Nu apare nicio permisiune sensibilă.
6. **Ruta `checkResult`** din 00-MASTER nu e în `Routes`: `CheckResultScreen` stă în `ShareActivity` (WP-D1), după lista primită pentru WP-00b. Dacă WP-D1 vrea ecranul în graful principal, se adaugă printr-un PR al benzii C.
7. **`POST /families`** întoarce `JsonObject` în `VatraApi`, fiindcă forma răspunsului nu e în §3. Ruta nu se folosește în demo. TODO: de confirmat cu banda A.
8. **`RolePickerScreen(nav: NavController)`** primește `nav`, ca restul ecranelor; cerința dădea doar numele.
9. **Mai mult decât s-a cerut**, mic:
   - `Session.family()`, `Push.isAvailable()`, `NetErrors.userMessage()`, `WsCodec`;
   - `StubScreen` în `ui.theme`, pentru stub-uri;
   - `HelpQueue.enqueue` scrie deja `OutboxItem` în Room; doar worker-ul rămâne pentru WP-C1.
10. **Securitate.** `allowBackup=false` și reguli de extragere care exclud tot, ca tokenul și numerele să nu plece în backup. Logurile HTTP sunt doar în debug, la nivel `BASIC`, fără corpuri și fără antete.
11. **ABI.** APK-ul păstrează `arm64-v8a`, `armeabi-v7a` și `x86_64`; `x86` pe 32 de biți a fost scos, fiindcă economisește ~11 MB din ML Kit.
