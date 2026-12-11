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
