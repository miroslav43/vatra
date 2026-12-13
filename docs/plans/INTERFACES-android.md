# Interfețele aplicației Android (scrise în WP-00b)

Scheletul din `android/`: un singur modul Gradle, `app`, cu package-ul și `applicationId` `ro.vatra`. Fișierul acesta spune ce semnături există deja, pe ce se bazează celelalte WP-uri și cine implementează fiecare stub. O semnătură de aici se schimbă doar printr-un PR al benzii C, anunțat celorlalți.

## 1. Build, instalare, adresa serverului

```bash
cd android
./gradlew assemblePhoneDebug                      # APK: app/build/outputs/apk/phone/debug/app-phone-debug.apk
adb reverse tcp:8000 tcp:8000                # telefonul vede backend-ul laptopului pe localhost:8000
./gradlew installPhoneDebug                       # pe toate dispozitivele din `adb devices`
adb -s <serial> install -r app/build/outputs/apk/phone/debug/app-phone-debug.apk   # pe un singur telefon
```

- `local.properties` (în `.gitignore`) conține `sdk.dir=/cale/către/Android/sdk`. Android Studio îl creează singur; altfel îl scrieți de mână.
- Versiunile: Gradle 8.14.3 (wrapper), AGP 8.13.0, Kotlin 2.2.21, KSP 2.2.21-2.0.4, compileSdk și targetSdk 36, minSdk 29, Java 17 pentru bytecode (Gradle rulează pe JDK 17+). Toate bibliotecile sunt în `android/gradle/libs.versions.toml`. Nu le urcați fără să verificați `minCompileSdk` și versiunea de AGP cerută.
- **BASE_URL.** `BuildConfig.BASE_URL` este gazda backend-ului, **fără `/v1`**. Implicit este `http://localhost:8000`, pentru debug cu `adb reverse`. Se schimbă la build:
  - `./gradlew assemblePhoneDebug -Pvatra.baseUrl=https://cluj.solemtrix.ro` (demo pe VM);
  - `./gradlew assemblePhoneDebug -Pvatra.baseUrl=http://10.0.2.2:8000` (emulator, fără `adb reverse`);
  - sau permanent, cu linia `vatra.baseUrl=…` în `~/.gradle/gradle.properties`.
  - Build-ul se oprește cu mesaj clar dacă adresa nu începe cu `http://` sau `https://` ori dacă se termină cu `/v1`.
- **Cleartext.** Doar în debug și doar spre `localhost` și `10.0.2.2` (`src/debug/res/xml/network_security_config.xml`). Release acceptă doar HTTPS, deci un APK release se face mereu cu `-Pvatra.baseUrl=https://…`.
- **Firebase.** `app/google-services.json` nu intră în git; se dă de la om la om (S3). Dacă fișierul există, build-ul aplică pluginul `com.google.gms.google-services`. Fără el, build-ul merge, Firebase nu se inițializează, iar aplicația rămâne pe polling. Înainte de orice `FirebaseMessaging.getInstance()` verificați `Push.isAvailable(context)`.
- **Capturi fără telefon.** `./gradlew :app:testPhoneDebugUnitTest -Pvatra.baseUrl=http://localhost:1` desenează ecranele principale, cu familia Pop, în `app/build/capturi/` și trece prin aplicația adevărată pe fiecare rol (`src/test`, Roborazzi). Rutele noi: `settings`, `check`, `proposePlan`. Ecranele au aspectul separat de logică (`…Content`), ca să poată fi desenate așa.
- **RolePicker** (doar debug): apăsare lungă pe logo-ul din primul ecran.
- **ABI.** APK-ul conține `arm64-v8a`, `armeabi-v7a` și `x86_64`. ML Kit aduce câte ~11 MB de cod nativ pe fiecare ABI, iar `x86` pe 32 de biți a fost scos.

## 2. Pachete și fișiere

| Pachet | Fișiere | Ce conține |
| --- | --- | --- |
| `ro.vatra.app` | `VatraApp.kt`, `NotificationChannels.kt`, `MainActivity.kt`, `Nav.kt`, `Shell.kt`, `RolePicker.kt` | Aplicația, canalele, activitatea, rutele, meniul de jos (părinte și copil), alegerea rolului |
| `ro.vatra.app.onboarding` | `OnboardingScreen.kt`, `WelcomeStep.kt`, `InviteCodeStep.kt`, `CreateFamilyStep.kt`, … | Onboarding: cod de invitație sau familie nouă, apoi pașii rolului |
| `ro.vatra.core` | `Session.kt`, `KidNotice.kt` | Sesiunea peste DataStore; informarea copilului, aceeași pe telefon și pe TV, cuvânt cu cuvânt ca în `extension/pages/notice.js` |
| `ro.vatra.core.model` | `Contracts.kt`, `ContractsApi.kt`, `ContractsWs.kt` | Oglinda `backend/app/contracts.py` |
| `ro.vatra.core.model`, zona copilului | `KidsContracts.kt`, `KidAgentContracts.kt`, `KidPhoneContracts.kt` | Oglinda `contracts_kids.py`, `contracts_agent.py` și `contracts_phone.py` |
| `ro.vatra.core.net` | `Api.kt`, `Net.kt`, `WsCodec.kt`, `NetErrors.kt`; `DebugInterceptors.kt` în `src/debug` și `src/release` | REST, WebSocket, erori |
| `ro.vatra.core.net`, zona copilului | `KidsApi.kt`, `KidAgentApi.kt`, `KidPhoneApi.kt` | Rutele `/pair/*`, `/kids/*` și `/me/kid/*` |
| `ro.vatra.core.db` | `VatraDb.kt`, `Entities.kt`, `Daos.kt`, `Converters.kt` | Room |
| `ro.vatra.core.queue` | `HelpQueue.kt` | Stub, WP-C1 |
| `ro.vatra.core.push` | `VatraMessagingService.kt`, `Push.kt` | Stub FCM (WP-C1) și verificarea Firebase |
| `ro.vatra.ui.{elder,helper,minor,journal,consents}` | câte un fișier pe ecran | Stub-uri de ecran |
| `ro.vatra.ui.family` | `FamilyScreen.kt`, `InviteSection.kt`, `HelpersScreen.kt`, `HelpersEditor.kt`, `HelperCard.kt`, `FamilyData.kt` | „Familia mea” (membrii, invitațiile) și „Oamenii mei de sprijin” (alegere, ordine, acorduri, numere locale) |
| `ro.vatra.ui.plans` | `PlansScreen.kt`, `PlanCards.kt`, `ProposePlan.kt`, `PlansHomeCard.kt`, `PlanTexts.kt`, `PlansData.kt` | „Planurile noastre” (coloana „Țintă”): lista pe stări, „Propune un plan”, întrebarea „A ajutat?” și cardul discret de pe ecranul principal |
| `ro.vatra.ui.theme` | `Theme.kt`, `Components.kt`, `GroupedList.kt`, `Forms.kt`, `Avatar.kt` | `VatraTheme(role)`: mărimile și accentul după rol (bunica: text 22sp, butoane 72dp, contrast peste 7:1); butoanele, cardurile, listele grupate, câmpurile (`VatraField`), comutatoarele (`SwitchRow`), alegerile (`ChoiceGroup`), confirmările (`ConfirmDialog`) și avatarele folosite de toate ecranele. Ecranele cu date de la server au și o variantă `…Content(stare, acțiuni)`, desenată în `app/src/test/.../capturi` (`:app:testPhoneDebugUnitTest` → `app/build/capturi`) |
| `ro.vatra.ui.settings`, `ro.vatra.ui.check` | `SettingsScreen.kt`, `CheckMessageScreen.kt` | „Setări” (tot ce se schimbă rar) și „Verifică un mesaj” (text lipit sau captură, prin `ShareActivity`) |
| `ro.vatra.sensors.share` | `ShareActivity.kt` | Stub, WP-D1 |
| `ro.vatra.sensors.call` | `CallListenService.kt`, `VatraAccessibilityService.kt` | Stub-uri, WP-D2 |
| `ro.vatra.sensors.context` | `VatraCallScreeningService.kt` | Stub, WP-D2 |
| `ro.vatra.shield` | `ShieldController.kt`, `ShieldVpnService.kt` | Stub-uri, WP-C3 |
| `ro.vatra.ui.kids` | `KidsScreen.kt`, `KidScreen.kt`, … | „Copiii mei”, pentru tutore. Telefonul copilului e în `KidPhone*.kt`, iar `KidSocialGuide.kt` e ghidul pentru Instagram, WhatsApp și celelalte |
| `ro.vatra.guard` | `PhoneZone.kt`, `PhoneSyncWorker.kt`, `GuardPermissions.kt`, `GateActivity.kt`, … | Telefonul copilului (`WP-K2-telefon.md`): aplicațiile, minutele, permisiunile și ecranul „oprit”. Nimic de aici nu pornește pe telefonul unui adult |
| `ro.vatra.guard.messages` | `MessageRules.kt`, `MessageGuardService.kt`, `WarningActivity.kt`, … | Mesajele periculoase din notificări: regulile de pe telefon și avertismentul copilului |

## 3. Semnăturile exacte

### Aplicația și canalele

```kotlin
class VatraApp : Application() { companion object { lateinit var instance: VatraApp; private set } }

object NotificationChannels {
    const val HELP = "help"            // IMPORTANCE_HIGH; și canalul implicit FCM (meta-data în manifest)
    const val SHIELD = "shield"        // IMPORTANCE_LOW, pentru notificarea permanentă a scutului
    const val LISTENING = "listening"  // IMPORTANCE_LOW, cât ascultă CallListenService
    fun createAll(context: Context)    // chemată din VatraApp.onCreate
}
```

### Contractele (`ro.vatra.core.model`)

Sunt aceleași nume JSON (snake_case, prin `@SerialName`) și aceleași valori de enum ca în `contracts.py`. Proprietățile din Kotlin sunt în camelCase (`deviceToken` ↔ `device_token`).

- **Enumerări:** `EventType`, `Pattern`, `Category`, `Risk`, `SignalType`, `Situation`, `Urgency`, `Role`, `IncidentState`, `DeliveryStatus`, `VerdictSource`, `ShieldAction`, `GateDecision`, `HelpKind`, `CheckSource`. Constantele au nume MAJUSCULE (`Pattern.CHANGED_NUMBER`). Fiecare are `val wire: String`, valoarea din JSON (`"changed_number"`); folosiți-o în rute (`Routes.block(domain, category.wire)`) și în texte.
- **Constante:** `MAX_HELPERS = 5`, `MEMBER_ID_MAX_LENGTH`, `SIGNAL_FIELDS`, `MINOR_BLOCKED_CATEGORIES`, `REQUEST_ID_PATTERN`/`REQUEST_ID_REGEX`, `DOMAIN_PATTERN`/`DOMAIN_REGEX`, `DOMAIN_MAX_LENGTH`, limitele câmpurilor (`CHECK_TEXT_MAX_LENGTH = 5000`, `CHECK_SENDER_MAX_LENGTH = 200`, `APPEAL_REASON_MAX_LENGTH = 500`, `PUSH_TOKEN_MAX_LENGTH`, `NAME_MAX_LENGTH`), plus `isValidRequestId()` și `isValidDomain()`.
- **Zona privată și semnalele:** `Event` (cu `payload: JsonObject`), `Finding`, `HelpRequestSignal`, `HelpNowSignal`, `ShieldStatusSignal`.
- **REST:** `EmptyRequest` (corpul `{}`), `HealthResponse`, `PersonRef`, `MemberOut`, `FamilyOut`, `AcceptResponse`, `CreateFamilyRequest`, `CreateInviteRequest`, `InviteOut`, `PushTokenRequest`, `OkResponse`, `ConsentOut`, `ConsentUpdate`, `ConsentCreate`, `FamilyDetail`, `MyFamilyResponse`, `HelpersUpdate`, `JournalEntryOut`, `CheckRequest`, `CheckResponse`, `HelpRequest`, `HelpResponse`, `IncidentOut`, `InboxItem`, `StateResponse`, `ShieldListEntry`, `ShieldListsResponse`, `ClassifyRequest`, `ClassifyResponse`, `AppealRequest`, `AppealResponse`, `ShieldStatusRequest`, `DecisionResponse`.
  - Cererile își verifică limitele în `init`, la fel ca `Field(...)` din Python: o cerere greșită aruncă `IllegalArgumentException` înainte să plece ceva în rețea. Un text partajat se taie înainte: `text.take(CHECK_TEXT_MAX_LENGTH)`.
  - Datele calendaristice (`created_at`, `expires_at`…) sunt `String`, ISO-8601, exact cum le trimite serverul.
- **DNS-ul de familie** (`core/model/DnsContracts.kt`, oglinda `contracts_dns.py`): `DnsTokenCreated(url, createdAt)`, `DnsTokenStatus(active, createdAt?)`.
- **WebSocket:** `sealed interface WsClientMessage` (`WsCallStarted`, `WsAppForeground`, `WsCallEnded`, `WsListen`, `WsSegment`) și `sealed interface WsServerMessage` (`WsWarning`, `WsHelpOffer`, `WsHelpSent`). Valorile pentru `type` sunt în `WsTypes`.

### Rețeaua (`ro.vatra.core.net`)

```kotlin
interface VatraApi {                        // căi RELATIVE, fără „/” la început și fără /v1
    suspend fun health(): HealthResponse
    suspend fun acceptInvite(code: String, body: EmptyRequest = EmptyRequest()): AcceptResponse
    suspend fun createFamily(body: CreateFamilyRequest): AcceptResponse    // fără token; aceeași formă ca accept
    suspend fun createInvite(familyId: String, body: CreateInviteRequest): InviteOut
    suspend fun myFamily(): MyFamilyResponse                               // GET me/family
    suspend fun setHelpers(body: HelpersUpdate): List<PersonRef>           // PUT me/helpers
    suspend fun createConsent(body: ConsentCreate): ConsentOut             // POST me/consents
    suspend fun registerPushToken(body: PushTokenRequest): OkResponse
    suspend fun consents(): List<ConsentOut>
    suspend fun updateConsent(body: ConsentUpdate): ConsentOut
    suspend fun journal(): List<JournalEntryOut>
    suspend fun check(body: CheckRequest): CheckResponse
    suspend fun help(body: HelpRequest): HelpResponse
    suspend fun incident(incidentId: String): IncidentOut
    suspend fun inbox(): List<InboxItem>
    suspend fun acceptIncident(incidentId: String, body: EmptyRequest = EmptyRequest()): StateResponse
    suspend fun closeIncident(incidentId: String, body: EmptyRequest = EmptyRequest()): StateResponse
    suspend fun shieldLists(since: Int): ShieldListsResponse
    suspend fun classify(body: ClassifyRequest): ClassifyResponse
    suspend fun appeal(body: AppealRequest): AppealResponse
    suspend fun shieldStatus(body: ShieldStatusRequest): DecisionResponse
    suspend fun plans(): List<PlanOut>                                     // GET me/plans
    suspend fun proposePlan(body: PlanCreate): PlanOut                     // POST me/plans
    suspend fun acceptPlan(planId: String, body: EmptyRequest = EmptyRequest()): PlanOut
    suspend fun declinePlan(planId: String, body: EmptyRequest = EmptyRequest()): OkResponse
    suspend fun endPlan(planId: String, body: EmptyRequest = EmptyRequest()): OkResponse
    suspend fun answerPlan(planId: String, body: PlanAnswerRequest): PlanOut
    suspend fun createDnsToken(body: EmptyRequest = EmptyRequest()): DnsTokenCreated   // POST shield/dns-token
    suspend fun dnsTokenStatus(): DnsTokenStatus                                         // GET shield/dns-token
    suspend fun deleteDnsToken(): DnsTokenStatus                                         // DELETE shield/dns-token
    @Streaming suspend fun journalExport(): ResponseBody                    // GET me/journal/export (CSV)
    suspend fun availability(): AvailabilityOut                            // GET me/availability
    suspend fun setAvailability(body: AvailabilityUpdate): AvailabilityOut // PUT me/availability
}

object Net {
    val json: Json               // ignoreUnknownKeys, explicitNulls=false, encodeDefaults=true, coerceInputValues
    val apiBaseUrl: String       // BuildConfig.BASE_URL + "/v1/"
    fun okHttp(): OkHttpClient   // client comun; adaugă Authorization: Bearer <token> din Session
    fun api(): VatraApi
    fun wsRequest(path: String): Request   // "companion/call" → ws(s)://gazda/v1/companion/call + Authorization
}

object WsCodec {
    fun encode(message: WsClientMessage): String
    fun decodeServer(text: String): WsServerMessage?    // null pentru type necunoscut sau JSON stricat
}

object NetErrors { fun userMessage(error: Throwable): String }   // mesaje în română pentru UI
```

- **Decizia pentru `/v1`.** `BASE_URL` nu conține `/v1`; `Net` îl adaugă o singură dată, atât pentru REST, cât și pentru WebSocket. Căile din `VatraApi` sunt relative (`"inbox"`, `"companion/help"`), deci o cale cu „/” la început ar sări peste `/v1`.
- **Erori.** Un răspuns non-2xx aruncă `retrofit2.HttpException`, iar lipsa rețelei aruncă `IOException`. Le prindeți și arătați `NetErrors.userMessage(e)`. Rutele care încă întorc 501 pe server dau mesajul „Funcția nu este gata încă pe server.”
- **Logurile HTTP.** Există doar în debug, la nivel `BASIC` (metoda, calea, codul, durata), fără corpuri și fără antete. Nu adăugați nivelul `BODY`, fiindcă ar scrie în logcat textele partajate.
- **WebSocket cu ping:** `Net.okHttp().newBuilder().pingInterval(15, TimeUnit.SECONDS).build().newWebSocket(Net.wsRequest("companion/call"), listener)`.

### Sesiunea (`ro.vatra.core.Session`)

```kotlin
object Session {
    suspend fun save(accept: AcceptResponse)
    suspend fun token(): String?
    val tokenFlow: Flow<String?>
    suspend fun member(): MemberOut?
    suspend fun family(): FamilyOut?                     // în plus față de cerință
    suspend fun helpers(): List<PersonRef>               // în ordinea de prioritate de la server
    suspend fun supported(): List<PersonRef>
    suspend fun setHelpers(helpers: List<PersonRef>)     // după PUT /me/helpers
    suspend fun setLinks(helpers: List<PersonRef>, supported: List<PersonRef>) // după GET /me/family
    suspend fun setPhone(memberId: String, phone: String) // IllegalArgumentException dacă numărul nu e valid
    suspend fun phone(memberId: String): String?
    suspend fun clear()                                  // șterge tot, inclusiv numerele
}
```

Numerele de telefon stau doar în DataStore, pe telefon, și nu pleacă niciodată la server. Datele sesiunii sunt excluse din backup și din transferul pe alt telefon (`res/xml/data_extraction_rules.xml`).

### Room (`ro.vatra.core.db`)

`VatraDb.get(context)` întoarce o instanță unică. La o schimbare de schemă se crește `version`, iar baza se recreează, fără migrații.

| Entitate (tabel) | Câmpuri | DAO |
| --- | --- | --- |
| `OutboxItem` (`outbox`) | `requestId` PK, `kind: HelpKind`, `situation: Situation?`, `status: DeliveryStatus` (PENDING…FAILED), `incidentId?`, `createdAt: Long` (ms) | `outbox()`: `insert` (IGNORE, idempotent), `get`, `observe(requestId): Flow`, `observeAll(): Flow<List>`, `withStatus(status)`, `updateStatus(requestId, status, incidentId?)`, `delete` |
| `JournalEntryEntity` (`journal_entries`) | oglinda `JournalEntryOut`; `fields: List<String>` salvat ca JSON | `journal()`: `observeAll(): Flow<List>`, `upsertAll`, `deleteAll`, `replaceAll` (într-o tranzacție); conversii `JournalEntryOut.toEntity()` și `JournalEntryEntity.toOut()` |
| `ShieldDomain` (`shield_domains`) | `domain` PK, `category: Category`, `source: VerdictSource`, `action: ShieldAction` | `shieldDomains()`: `observeAll(): Flow<List>`, `find`, `all`, `upsertAll`, `deleteAll(domains)`, `count` |
| `ShieldMeta` (`shield_meta`) | `key` PK, `value` | `shieldMeta()`: `get`, `observe(key): Flow`, `put`; cheia `ShieldMetaKeys.LISTS_VERSION` |

Enumerările se salvează prin numele constantei, cu convertorul implicit din Room.

**Lista dinamică a scutului (`ShieldSyncWorker`, `ShieldRules`), coloana „Țintă”:** `add` din `GET /shield/lists` intră ca `ShieldDomain(..., source=AI, action=BLOCK)`; fiecare domeniu din `remove` (deblocat de recenzent sau scos din lista ONJN pe server) intră ca **excepție** `ShieldDomain(domain, Category.NONE, VerdictSource.REVIEW, ShieldAction.ALLOW)`, nu se mai șterge doar rândul: domeniul poate fi încă în `assets/shield/`. În `ShieldRules.decide`: un BLOCK dinamic pe orice sufix blochează primul (de la cel mai specific); apoi listele din assets, sărind peste intrarea care are o excepție cu exact același nume; un domeniu-părinte sau un subdomeniu listat separat blochează în continuare (pe dubiu, telefonul e mai strict decât serverul). Excepția face domeniul „cunoscut”, deci nu se trimite la `classify`. La instantaneul complet (`since=0`) excepțiile (sursa REVIEW) se șterg și se refac din `remove`, ca restul rândurilor venite de la server.

### Navigarea (`ro.vatra.app.Nav.kt`)

```kotlin
object Routes {
    const val rolePicker = "rolePicker";  const val onboarding = "onboarding"
    const val elderHome = "elderHome";    const val helpNow = "helpNow"
    const val helperInbox = "helperInbox"; const val request = "request/{incidentId}"
    const val minorHome = "minorHome";    const val block = "block/{domain}/{category}"
    const val journal = "journal";        const val consents = "consents"
    const val family = "family";          const val helpers = "helpers"
    const val plans = "plans"
    const val familyDns = "familyDns"
    const val availability = "availability"
    fun request(incidentId: String): String
    fun block(domain: String, category: String): String   // category = Category.wire
    fun startFor(role: Role): String      // ELDER→elderHome, MINOR→minorHome, ADULT→helperInbox
}
@Composable fun VatraNavHost(nav: NavHostController, startDestination: String, modifier: Modifier = Modifier)
```

Ecranele au nume exacte și stau fiecare în fișierul pachetului lui:

| Composable | Fișier | WP |
| --- | --- | --- |
| `ro.vatra.app.RolePickerScreen(nav: NavController)` | `app/RolePicker.kt` | WP-00b (gata: 3 butoane și „Am un cod de invitație”) |
| `ro.vatra.app.onboarding.OnboardingScreen(onDone: () -> Unit)` | `app/onboarding/OnboardingScreen.kt` | WP-C1 |
| `ro.vatra.ui.elder.ElderHomeScreen(nav: NavController)` | `ui/elder/ElderHome.kt` | WP-C1 |
| `ro.vatra.ui.elder.HelpNowScreen(nav: NavController)` | `ui/elder/HelpNowScreen.kt` | WP-C1 |
| `ro.vatra.ui.helper.HelperInboxScreen(nav: NavController)` | `ui/helper/InboxScreen.kt` | WP-C1 |
| `ro.vatra.ui.helper.RequestScreen(nav: NavController, incidentId: String)` | `ui/helper/RequestScreen.kt` | WP-C1 |
| `ro.vatra.ui.minor.MinorHomeScreen(nav: NavController)` | `ui/minor/MinorScreens.kt` | WP-C3 |
| `ro.vatra.ui.minor.BlockScreen(nav: NavController, domain: String, category: String)` | `ui/minor/BlockScreen.kt` | WP-C3 |
| `ro.vatra.ui.journal.JournalScreen(nav: NavController)` | `ui/journal/JournalScreen.kt` | WP-C2 |
| `ro.vatra.ui.consents.ConsentsScreen(nav: NavController)` | `ui/consents/ConsentsScreen.kt` | WP-C2 |
| `ro.vatra.ui.family.FamilyScreen(nav: NavController)` | `ui/family/FamilyScreen.kt` | configurarea familiei |
| `ro.vatra.ui.family.HelpersScreen(nav: NavController)` | `ui/family/HelpersScreen.kt` | configurarea familiei |
| `ro.vatra.ui.plans.PlansScreen(nav: NavController)` | `ui/plans/PlansScreen.kt` | „Țintă”: planul comun |

**Planul comun** (`Routes.plans = "plans"`, intrarea „Planurile noastre” în meniul fiecărui rol, lângă „Familia mea”):

- **Contracte.** `PlanKind`, `PlanState`, `PlanAnswer` în `Contracts.kt`; `PlanCreate`, `PlanAnswerRequest`, `PlanOut`, `MAX_ACTIVE_PLANS`, `ENDED_PLANS_VISIBLE_DAYS` în `PlanContracts.kt`. Rutele `plans()`, `proposePlan()`, `acceptPlan()`, `declinePlan()`, `endPlan()` (întoarce `OkResponse`) și `answerPlan()` în `Api.kt`.
- **Ecranul.** Ordinea: întrebările „A ajutat planul „…”?” („Da, a ajutat”, „Nu prea”, „Sar peste”, cu „Răspunsul tău îl vede și {partener}. Dacă sari peste, nu află nimeni și nu te mai întreb.”), „Propuneri primite” („Accept”, „Nu acum”), „Planuri pornite” („Încheie planul”, cu confirmare), „Propuse de mine” („Retrage propunerea”), „Încheiate în ultima lună”. Jos: „Propune un plan” (omul din `GET /me/family`, apoi tipul, apoi „Trimite propunerea”; `SHIELD_TALK` apare doar dacă unul dintre cei doi e minor).
- **Textele** (`PlanTexts`) sunt la persoana întâi, pentru fiecare dintre cei doi, cu numele celuilalt: „Înainte să trimit bani sau să dau un cod, îl sun pe Andrei.” / „…o sun pe Bunica Maria.”, cu genul și genitivul din `RomanianNames`.
- **Erorile** de la server (409 dublură, 5 active, 429 limita pe zi, 404 altă familie) se arată cu mesajul în română din `detail` (`PlansData.planCall`), nu cu mesajul generic din `NetErrors`.
- **Cardul discret** (`PlansHomeCard`) pe ecranul bunicii, al omului de sprijin (inbox) și al minorului: apare doar dacă există o întrebare datorată sau o propunere primită („O întrebare scurtă despre planul cu Andrei.” / „Andrei îți propune un plan.”). Fără insigne și fără contoare. Lista se citește la `ON_RESUME`, fără polling și fără notificări (principiul 9).
| `ro.vatra.ui.dns.FamilyDnsScreen(nav: NavController)` | `ui/dns/FamilyDnsScreen.kt` (+ `FamilyDnsParts.kt`) | DNS de familie |

**„Scutul și pe laptop”** (`Routes.familyDns`): butonul „Scutul și pe laptop” doar pe ecranul minorului. Legătura din meniul adultului a fost scoasă la merge, fiindcă serverul face adresa doar pentru minori (`POST /shield/dns-token` → 403 pentru alt rol; verificat pe emulator). Ecranul: ce face (2–3 propoziții), limita spusă deschis („Pe laptop, familia nu primește starea «protecția s-a oprit»…”), apoi după `GET /shield/dns-token`:
- fără adresă: „Creează adresa” → URL-ul (monospace, selectabil), „Copiază adresa” (clipboard marcat sensibil pe Android 13+), „Trimite adresa” (`ACTION_SEND`, cu `ShareActivity` exclusă, ca la „Trimite codul”), pașii scurți pentru Chrome/Edge și Firefox, „Oprește adresa”;
- cu adresă pornită: data creării, „Fă o adresă nouă” și „Oprește adresa”, fiecare cu confirmare (browserele cu adresa veche nu mai deschid site-uri până nu o scoți sau nu o înlocuiești).
URL-ul stă doar în memoria ecranului (`remember`, nu `rememberSaveable`), nu se salvează și nu se loghează. Fără permisiuni noi.
| `ro.vatra.ui.availability.AvailabilityScreen(nav: NavController)` | `ui/availability/AvailabilityScreen.kt` | Țintă: disponibilitatea |

**„Ore de liniște”** (`ui/availability/`, pe pagina web „Când pot fi anunțat”): fusul orar (al telefonului, marcat „(al telefonului)”, plus
București, Londra, Madrid, Roma, Berlin, Paris, Dublin, New York, Toronto, Chicago), comutatorul „Ore de
liniște” cu două `TimePicker` (24 h, implicit 22:00–08:00) și „Salvează”. Intrarea e în „Setări”, pentru
fiecare rol. Contractele sunt în `core/model/AvailabilityContracts.kt`
(`AvailabilityUpdate`, `AvailabilityOut`, `HelperRef`). `MyFamilyResponse.helpers` se citește acum din
`helperTimes: List<HelperRef>` (JSON `helpers`, cu `local_time` și `quiet_now`), iar proprietatea `helpers:
List<PersonRef>` rămâne pentru codul existent. În „Oamenii mei de sprijin”, `HelperCard` arată nota din
`helperTimeNote`: „Acum e noapte la Ioana (03:10)”, „Ioana are acum ore de liniște (14:00)” sau „La Ioana e
acum 08:10” (doar dacă diferă de ora telefonului). „Al telefonului” salvează fusul de acum, fără sincronizare
automată la călătorii.

**„Exportă jurnalul”** (`ui/journal/JournalExport.kt`, `JournalCsv.kt`): `CreateDocument("text/csv")`, fără
permisiuni noi. Scrie CSV-ul de la `GET me/journal/export`; fără rețea (`IOException`/`HttpException`),
construiește aceleași coloane din copia Room, cu fusul telefonului. Mesaj: „Am salvat jurnalul.”

**Pornirea.** `MainActivity` citește `Session.token()`. Fără token deschide `Routes.rolePicker`, iar din etapa 1 deschide onboarding-ul (primul ecran: „Am un cod de invitație” sau „Creez o familie nouă”; cel care creează e `ADULT`). La finalul onboarding-ului: „Invită-ți familia” pentru cel care tocmai a creat familia și „Oamenii tăi de sprijin” pentru cine intră într-o familie fără legături, ambele opționale. „Familia mea” și „Oamenii mei de sprijin” sunt în meniul fiecărui rol. După `PUT /me/helpers` și la fiecare `GET /me/family`, legăturile din `Session` se actualizează (folosite de „Ajutor acum”, de „Cererile de ajutor” la minor și de numerele locale). Cu token deschide `Routes.startFor(Session.member().role)`. `OnboardingScreen.onDone` duce la ecranul rolului și golește stiva. `NavHost` primește deja `safeDrawingPadding()`, deci ecranele nu trebuie să trateze singure marginile.

**Tema.** `VatraTheme { … }` folosește Material3 cu text mare (corpul de 20–22sp, butoanele de 22sp) și contrast peste 7:1. Mai expune `VatraColors` și `VatraDimens` (`ButtonHeight = 72.dp`, `ScreenPadding`, `Gap`).

### Stub-urile pentru celelalte benzi

| Semnătură | Pachet | WP | Ce face stub-ul |
| --- | --- | --- | --- |
| `object HelpQueue { suspend fun enqueue(context: Context, kind: HelpKind, situation: Situation? = null, requestId: String = UUID.randomUUID().toString()): String }` | `core.queue` | WP-C1 | Validează (`REQUEST_ID_PATTERN`; `HELP_REQUEST` cere `situation`), scrie `OutboxItem` PENDING și întoarce `requestId`. TODO: worker-ul de trimitere |
| `class VatraMessagingService : FirebaseMessagingService` | `core.push` | WP-C1 | Doar loguri (fără token, fără conținut) |
| `class ShareActivity : ComponentActivity` | `sensors.share` | WP-D1 | Arată textul provizoriu |
| `class CallListenService : Service` cu `companion object { fun start(context: Context); fun stop(context: Context) }` | `sensors.call` | WP-D2 | `start` verifică `RECORD_AUDIO` și pornește serviciul în prim-plan de tip microfon, cu notificare pe `listening`. Fără audio |
| `class VatraAccessibilityService : AccessibilityService` | `sensors.call` | WP-D2 | Gol |
| `class VatraCallScreeningService : CallScreeningService` | `sensors.context` | WP-D2 | Lasă mereu apelul să treacă (`CallResponse.Builder().build()`) |
| `object ShieldController { fun prepareIntent(context: Context): Intent?; fun start(context: Context); fun stop(context: Context); val running: StateFlow<Boolean> }` | `shield` | WP-C3 | `prepareIntent` = `VpnService.prepare`. `start`/`stop` trimit `ACTION_START`/`ACTION_STOP` către serviciu. `internal fun setRunning(Boolean)` este doar pentru serviciu |
| `class ShieldVpnService : VpnService` | `shield` | WP-C3 | Primește `ACTION_START`/`ACTION_STOP`, dar nu stabilește tunelul; `onRevoke` pune `running=false` |

Ajutoare în plus: `Push.isAvailable(context)` (Firebase inițializat?) și `NetErrors.userMessage(e)`.

### Verificarea mesajelor pe telefon (`sensors/share/ondevice`, coloana „Țintă”)

`LocalRules.kt` (6 reguli simple) a fost înlocuit de un analizor care aplică exact regulile serverului,
din `assets/rules/rules.json` (generat de `backend/scripts/export_rules.py`, vezi INTERFACES-agents).

| Semnătură | Fișier | Ce face |
| --- | --- | --- |
| `object OnDeviceAnalyzer { suspend fun check(context: Context, text: String): CheckResponse }` | `OnDeviceAnalyzer.kt` | Încarcă o dată `rules.json` (strict, `format_version` 1), întoarce forma lui `POST /companion/check` cu `check_id = "chk_local_<aleator>"`. Aruncă `RulesUnavailableException` dacă fișierul lipsește sau e greșit |
| `object OnDeviceSetting { fun flow(context): Flow<Boolean>; suspend fun enabled(context): Boolean; suspend fun set(context, Boolean) }` | `OnDeviceSetting.kt` | „Verific mesajele doar pe telefon”, DataStore separat (`vatra_check`), implicit `false`. Dacă nu poate fi citit, se ia `true` (nu trimitem textul împotriva alegerii omului) |
| `RulesFile` / `CompiledRules` / `TextFold` / `LinkRules` + `UrlSplit` / `RuleEngine` | `ondevice/*.kt` | Forma JSON-ului, compilarea cu validare, normalizarea (NFKD + `UCharacter.getCombiningClass`, pe puncte de cod), linkurile (`urlsplit` din Python 3.12 cât îl folosește `rules._split`), apoi `detect` → `risk_from_findings` (inclusiv „două tipare diferite peste WARN_SOFT = risc mare”) → `explainer.fixed`. Pur Kotlin, fără Android, deci se poate compila și pe JVM |
| `enum class CheckOrigin { SERVER, PHONE_FALLBACK, PHONE_ONLY }`, `object CheckEvents { fun onCheckShown(risk: Risk, origin: CheckOrigin) }` | `sensors/share/CheckEvents.kt` | Punctul de agățare pentru contoarele locale ale rezumatului săptămânal: chemat o dată pe rezultat arătat, din `ShareViewModel.start`. Gol deocamdată; primește doar riscul și drumul |
| `fun OnDeviceCheckCard()` | `ui/consents/OnDeviceCheckCard.kt` | Comutatorul din „Ce se trimite despre mine”, cu explicația „Textul nu pleacă de pe telefon. Verificarea e mai simplă: fără AI și fără baza de alerte DNSC.” |

**Reguli pentru `ShareViewModel`:**

- Setarea pornită: nu se cheamă deloc `/companion/check`; rezultatul vine de la `OnDeviceAnalyzer`, iar ecranul
  arată discret „Verificat pe telefon”.
- Setarea oprită: ca înainte, serverul, iar la timeout, fără rețea, 5xx sau răspuns neînțeles, tot
  `OnDeviceAnalyzer`, cu „Verificare fără internet”. Un 4xx rămâne eroare.
- „Cere părerea lui …” trimite doar `HELP_REQUEST` / `ASKED_FOR_OPINION`, cu `request_id` de la `ShareRequestIds`,
  ales abia la apăsare (înainte se alegea la afișare). Același mesaj cerut din nou în 10 minute primește același
  id; „Sar peste” nu mai lasă nici măcar intrarea din memorie.
- `CheckOutcome.offline` a devenit `CheckOutcome.origin`; `requestId` a ieșit din `CheckOutcome`.
- Ce lipsește față de server (scris și pe ecran): modelul (Mesaje, Judecător, Explicator) și Verificatorul
  (alertele DNSC, numerele raportate). Exemplu: „Cardul dvs. a fost suspendat. Sunați urgent la 0700 000 101”
  e risc mare pe server (număr raportat) și mediu pe telefon.
- Diferențe cunoscute, doar teoretice (ICU față de `re` din Python): `ı`/`İ` turcești în nume de domeniu,
  diacritice descompuse (NFD) lipite de un link, separatoarele ASCII `\x1c–\x1f` în linkuri.

## 4. Manifestul și permisiunile

**Permisiunile declarate de noi:** `INTERNET`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS`, `RECORD_AUDIO`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE` și, pentru VPN, `FOREGROUND_SERVICE_SYSTEM_EXEMPTED`. Pentru telefonul copilului (`WP-K2-telefon.md`), și `PACKAGE_USAGE_STATS`, `SYSTEM_ALERT_WINDOW` și `RECEIVE_BOOT_COMPLETED`. Nu cerem SMS, jurnal de apeluri, contacte, `READ_PHONE_STATE` sau `CALL_PHONE`: apelurile se fac cu `Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone"))`.

**Telefonul copilului.** Trei accesuri se dau doar de om, din setările telefonului, după informare și numai pe telefonul unui copil (`GuardPermissions.kt`):

- „Acces la utilizare” (`PACKAGE_USAGE_STATS`): ce aplicație e în față și minutele;
- „Afișare peste alte aplicații” (`SYSTEM_ALERT_WINDOW`): ecranul „oprit” peste o aplicație oprită;
- „Acces la notificări”, doar dacă un tutore a pornit verificarea mesajelor: până atunci `MessageGuardService` e oprit (`enabled="false"`) și nu apare în setări.

`RECEIVE_BOOT_COMPLETED` e o permisiune normală, fără dialog: scutul și aplicațiile oprite rămân la fel după repornire. Lista aplicațiilor se citește prin `<queries>` (doar cele cu icoană, plus ecranul de pornire și telefonul), fără `QUERY_ALL_PACKAGES`.

**Varianta de televizor** (`src/tv/AndroidManifest.xml`) scoate `PACKAGE_USAGE_STATS`, `SYSTEM_ALERT_WINDOW` și toate componentele din `guard/`. Păstrează `RECEIVE_BOOT_COMPLETED`, pentru `TvBootReceiver`. `TvActivity` primește și `USB_DEVICE_ATTACHED`, cu filtrul `@xml/vatra_stick` (un singur model de stick, după producător și model): sistemul o deschide când omul bagă stickul, fără nicio permisiune în plus. La `USB_DEVICE_DETACHED` pentru același stick, activitatea se închide; `ShieldVpnService` rămâne pornit.

**Permisiunile adăugate de biblioteci la merge.** Sunt toate normale, acordate la instalare, fără dialog:

- `WAKE_LOCK`, de la WorkManager; tot el cere și `RECEIVE_BOOT_COMPLETED`, pe care o declarăm și noi;
- `com.google.android.c2dm.permission.RECEIVE`, de la FCM;
- `ro.vatra.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, de la androidx.core (o permisiune internă, de semnătură).

Le-am verificat cu `aapt2 dump badging` pe APK-ul de debug.

**Tipul de serviciu în prim-plan pentru VPN: `systemExempted`.** Din targetSdk 34, `startForeground()` cere un tip declarat în manifest. Android rezervă `systemExempted` aplicațiilor sistem și câtorva integrări, între care aplicațiile VPN configurate de utilizator. Tipul cere două lucruri:

- permisiunea normală `FOREGROUND_SERVICE_SYSTEM_EXEMPTED`;
- una dintre `SCHEDULE_EXACT_ALARM`, `USE_EXACT_ALARM` sau app-op-ul `ACTIVATE_VPN`. App-op-ul îl primește aplicația când utilizatorul acceptă dialogul `VpnService.prepare()`.

Lint cunoaște doar primele două variante și raportează eroarea `ForegroundServicePermission`, de aceea serviciul are `tools:ignore="ForegroundServicePermission"`, cu comentariu în manifest. Nu adăugăm permisiunile de alarmă exactă. Celelalte tipuri nu se potrivesc: `specialUse` cere justificare la Play și altă permisiune, iar `dataSync` și `connectedDevice` nu descriu un VPN.

Reguli pentru WP-C3:

1. `startForeground(id, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)` se cheamă doar după ce `establish()` a întors un descriptor valid.
2. Apelul se pune în `try/catch (SecurityException)`. Dacă aruncă, rămâneți pe o notificare permanentă simplă (`setOngoing(true)`, canalul `shield`). Sistemul ține oricum activ un `VpnService` cu tunelul stabilit, fiindcă e legat de el prin `BIND_VPN_SERVICE`.
3. Comportamentul se verifică pe telefonul lui Andrei.

**Componentele declarate:**

- `MainActivity` (launcher);
- `ShareActivity` (`SEND`, `text/plain` și `image/*`, eticheta „Verifică cu Vatra”);
- `VatraAccessibilityService` (`BIND_ACCESSIBILITY_SERVICE`, cu `@xml/accessibility_config`: doar `typeWindowStateChanged`, fără `canRetrieveWindowContent`, descriere în română);
- `CallListenService` (`foregroundServiceType="microphone"`);
- `VatraCallScreeningService` (`BIND_SCREENING_SERVICE`);
- `ShieldVpnService` (`BIND_VPN_SERVICE`, `systemExempted`);
- `VatraMessagingService` (`MESSAGING_EVENT`);
- `GateActivity` (ecranul „oprit”) și `WarningActivity` (avertismentul după un mesaj periculos), neexportate și fără loc în lista aplicațiilor recente;
- `GuardBootReceiver` (`BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`);
- `MessageGuardService` (`BIND_NOTIFICATION_LISTENER_SERVICE`, oprit în manifest);
- canalul FCM implicit este `help`.

Aplicația are `allowBackup="false"` și reguli de extragere a datelor care exclud tot.

## 5. Ce nu se schimbă fără anunț

`app/build.gradle.kts` (dependențele), `AndroidManifest.xml`, `app/Nav.kt`, fișierele `core/model/Contracts*.kt`, `core/net/Api.kt` și `core/db/VatraDb.kt` (entitățile) sunt fișiere comune ale benzii C (00-MASTER §2). Un agent căruia îi lipsește ceva de aici nu le schimbă singur: notează la „Note de la agent” în WP-ul lui și pune un `TODO`.


## 6. Coloana „Țintă”: rezumat, propuneri, Legătura

Toate schimbările de aici sunt aditive. Nu există permisiuni noi și nici modificări în manifest.

| Pachet / fișier | Ce conține |
| --- | --- |
| `core/model/Contracts.kt` | `SignalType.PROPOSAL`, `SignalType.ALL_GOOD`, `ProposalKind.CALL_ME`, plus `SIGNAL_FIELDS` pentru ambele |
| `core/model/ContractsApi.kt` | `ConsentCreate` acceptă `ALL_GOOD`, doar cu `autoSend=true`. `InboxItem` are în plus `signalId`, `proposalKind`, `periodDays`, `messagesChecked`, `warnings`, `helpRequests` |
| `core/model/ConnectionContracts.kt` | `AllGoodRequest`/`AllGoodResponse`, `TalkedResponse`, `SuggestionState`, `SuggestionOut`, `SuggestionResponse`, `SuggestionActionResponse` |
| `core/net/Api.kt` | `allGood`, `familySignals()`, `talked(signalId)`, `suggestion()`, `suggestionDone/Notify/Dismiss(id)` |
| `core/connection/WeeklyCounters.kt` | Contoarele locale, ca `ShieldStats`, într-o singură cheie ShieldMeta (`family_weekly_counts` = `aaaa-ll-zz\|verificate\|avertizări\|cereri`). `record(context, Counter)` nu blochează apelantul; mai sunt `snapshot`, `clear(sent)` (scade ce s-a trimis) și `periodDays()` (între 1 și 31). Nu țin conținut sau ore exacte |
| `core/connection/AllGoodWorker.kt` | Periodic, la 7 zile, doar cu rețea, `KEEP`, programat din `MainActivity.resumeSessionWork()`. Dacă există un acord ALL_GOOD activ, trimite `POST /companion/all-good` cu `request_id = "allgood-" + ziua de început`; dacă nu, nu trimite nimic. În ambele cazuri contoarele pornesc din nou. Un minor nu trimite niciodată |
| `ui/connection/SuggestionCard.kt` | `ConnectionSuggestion()`: „N-ați mai vorbit de ceva vreme. Vrei să-l suni pe Andrei?”, cu „Sună-l acum” (ACTION_DIAL cu numărul local sau `PhoneDialog`, apoi `done`), „Anunță-l că vrei să vorbiți” (`notify`) și „Sar peste” (`dismiss`). Se recitește la `ON_RESUME`; fără rețea nu apare |
| `ui/connection/FamilySignalCards.kt` | `ProposalCard`: „Maria ar vrea să vorbiți”, cu „Sun-o acum” și „Am vorbit”. `AllGoodCard`: doar citire. Mai sunt `FamilySignalList` și `FamilySignalsSection()`, pentru ecranele bunicii și ale minorului (citesc `GET /signals` la 15 s cât ecranul e vizibil; nu `/inbox`, care ar marca văzute și cererile de ajutor) |
| `ui/connection/ConnectionTexts.kt` | `suggestionText`, `proposalHeadline`, `allGoodText`, cu numerele în română: „niciun/un/3/20 de …”. Textele sunt aceleași ca pe pagina web |
| `sensors/share/RomanianNames.kt` | `wantToCall` („Vrei să-l suni pe X?” / „Vrei s-o suni pe X?”), `letKnowYouWantToTalk`, `notifiedWantToTalk` |

**Unde apar.**
- `ConnectionSuggestion` stă pe ecranul principal al fiecărui rol: `ElderHome`, `MinorHome` și `HelperInbox`. În inbox, ordinea e: cererile de ajutor, PROPOSAL/ALL_GOOD, „Protecții”, apoi sugestia. La bunica, sugestia și propunerile stau sub „Ascultă apelul”.
- Cardurile PROPOSAL/ALL_GOOD apar în inbox-ul omului de sprijin și pe ecranele bunicii și ale minorului, fiindcă oricine poate primi o propunere.
- Comutatorul „Trimite-i lui X un rezumat săptămânal (doar numere)” stă pe `HelperCard`. La minori lipsește.
- „Ce se trimite despre mine” explică ce câmpuri are fiecare semnal.
- Jurnalul are etichete pentru câmpurile și motivele noi.
- Notificarea PROPOSAL spune doar „Cineva din familie vrea să vorbiți”.

**Contoarele.**
- `ShareViewModel`: +1 mesaj verificat la fiecare verificare, de pe server sau doar locală, și +1 avertizare dacă riscul nu e `none`.
- `CallAlerts`: +1 avertizare pe apel, la primul `warning` cu risc, și +1 cerere de ajutor la `help_sent`.
- `HelpQueue.enqueue`: +1 cerere de ajutor, doar pentru o cerere nouă în coadă.

**Pe telefon**, rezumatul se poate porni fără să aștepți 7 zile. Caută jobul cu `adb shell dumpsys jobscheduler | grep -A3 ro.vatra`, apoi rulează `adb shell cmd jobscheduler run -f -n androidx.work.systemjobscheduler ro.vatra <id>` (pe Android 16 jobul are acest spațiu de nume). Jobul se programează imediat după onboarding (și la fiecare pornire cu sesiune, cu KEEP). Prima rulare vine imediat ce e rețea, iar după ea un job forțat e amânat de WorkManager („before schedule”). De aceea, pe emulator rețeaua se oprește (`svc wifi`/`svc data`) înainte de repornire; `adb reverse` ține backend-ul accesibil (DEMO, E, nota 1).
