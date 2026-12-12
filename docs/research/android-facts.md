# Fapte Android pentru etapele 4 și 5

Apelul se poate asculta doar dintr-un serviciu de accesibilitate pornit, cu sursa `VOICE_RECOGNITION`, și doar ce ajunge la microfon, deci apelantul se aude numai cu difuzorul pornit; scutul funcționează cu un `VpnService` care rutează doar DNS-ul, dar pe telefonul de demo „DNS privat” și Secure DNS din Chrome trebuie oprite.

„Neconfirmat” înseamnă că documentația nu spune; „din codul AOSP” înseamnă că am citit sursa Android (ramura `main`), nu documentația, iar producătorii de telefoane o pot modifica. Tot ce e marcat așa se verifică în spike-ul S1 sau pe telefonul de demo.

## C1. Ce primește o aplicație prin `AudioRecord` în timpul unui apel

**Concluzie:** cât timp modul audio este `MODE_IN_CALL` sau `MODE_IN_COMMUNICATION`, o aplicație obișnuită primește liniște; un serviciu de accesibilitate poate captura microfonul. Vocea celuilalt (downlink) cere `CAPTURE_AUDIO_OUTPUT`, o permisiune rezervată aplicațiilor preinstalate.

**Ce spune documentația** (pagina „Sharing audio input”):

> „A voice call is active if the audio mode returned by AudioManager.getMode() is MODE_IN_CALL or MODE_IN_COMMUNICATION. […] The call always receives audio. The app can capture audio if it is an accessibility service. The app can capture the voice call if it is a privileged (pre-installed) app with permission CAPTURE_AUDIO_OUTPUT. To capture the voice call's uplink (TX), downlink (RX), or both, the app must specify the audio sources MediaRecorder.AudioSource.VOICE_UPLINK or MediaRecorder.AudioSource.VOICE_DOWNLINK, and/or the device AudioDeviceInfo.TYPE_TELEPHONY.”

Pagina nu spune ce sursă audio trebuie folosită și nici dacă serviciul trebuie să fie în prim-plan; din documentație, acestea rămân neconfirmate.

**Condițiile exacte, din codul AOSP** (`AudioPolicyService.cpp`, `updateUidStates_l`):

> „For accessibility service allow capture if: The assistant is not on TOP AND there is no active privacy sensitive capture or call OR client has CAPTURE_AUDIO_OUTPUT privileged permission OR Is on TOP AND the source is VOICE_RECOGNITION or HOTWORD”

- În timpul unui apel, prima ramură cade, pentru că există un apel activ. Rămâne a doua: serviciul de accesibilitate este „on TOP” **și** sursa este `VOICE_RECOGNITION`. Sursa `HOTWORD` cere `CAPTURE_AUDIO_HOTWORD`, rezervată aplicațiilor privilegiate.
- „On TOP” (`isA11yOnTop`) înseamnă că un serviciu de accesibilitate activat are starea de proces între `TOP` (2) și `BOUND_FOREGROUND_SERVICE` (5). Intervalul include și `FOREGROUND_SERVICE` (4).
- Sistemul trimite politicii audio UID-urile serviciilor de accesibilitate **conectate**, adică pornite din Setări (`AccessibilityManagerService` → `setAccessibilityServiceUids`). Se conectează la ele cu `BIND_FOREGROUND_SERVICE_WHILE_AWAKE`, adică „Like BIND_FOREGROUND_SERVICE, but only applies while the device is awake”.

**Ce înseamnă pentru implementare (S1, E4):**

- Serviciul de accesibilitate trebuie să fie pornit de bunică din Setări → Accesibilitate. După cod, nu are nevoie de o interfață în prim-plan.
- `AudioRecord` se pornește cu `MediaRecorder.AudioSource.VOICE_RECOGNITION`, din procesul aplicației care are serviciul de accesibilitate. După cod, `MIC` și `VOICE_COMMUNICATION` vor primi liniște în timpul apelului. S1 încearcă întâi `VOICE_RECOGNITION`.
- Apelul se ține pe difuzor: vocea apelantului ajunge la noi doar prin microfon. De obicei, cu difuzorul pornit, telefonul nu stă la ureche și ecranul rămâne aprins; neconfirmat pentru telefonul de demo. Cu ecranul stins, legătura „WHILE_AWAKE” poate scoate procesul din interval și captura devine liniște (dedus din cod, neconfirmat). Un serviciu în prim-plan al aplicației ține procesul în starea `FOREGROUND_SERVICE`, adică tot în interval (tot dedus din cod).
- Liniștea se poate detecta din program: `AudioRecord.registerAudioRecordingCallback()`, apoi `AudioRecordingConfiguration.isClientSilenced()`, care „Returns true if the audio returned to the client is currently being silenced due to the capture policy”. S1 trebuie să logheze valoarea asta pentru fiecare sursă încercată.
- Pe Android 14+, un serviciu în prim-plan de tip `microphone` pornit din fundal aruncă `SecurityException`, iar lista de excepții de la documentație nu include serviciile de accesibilitate. Deci: ori capturăm direct din serviciul de accesibilitate, ori pornim serviciul `microphone` cât aplicația e vizibilă. Dacă serviciul de accesibilitate primește acces la microfon fără serviciu în prim-plan este neconfirmat. Sistemul se conectează la el cu `BIND_INCLUDE_CAPABILITIES`, ceea ce sugerează că da; S1 decide.

## C2. `CallScreeningService`: când face sistemul bind și ce primim

**Concluzie:** cu rolul `ROLE_CALL_SCREENING` (Android 10+, acordat de utilizator), sistemul face bind la fiecare apel telefonic nou, de intrare sau de ieșire. Fără `READ_CONTACTS` primim **doar** apelurile de la numere care nu sunt în agendă, așa că simplul fapt că primim un apel înseamnă „număr necunoscut”. Numărul vine în `Call.Details.getHandle()` și nu cere `READ_CALL_LOG`.

**Ce spune documentația:**

> „The framework binds to the CallScreeningService implemented by the user-chosen app filling the RoleManager.ROLE_CALL_SCREENING role when incoming calls are received (prior to ringing) and when outgoing calls are placed.”

> „Only calls where the handle scheme is PhoneAccount.SCHEME_TEL are passed for call screening. Further, only calls which are not in the user's contacts are passed for screening, unless the CallScreeningService has been granted Manifest.permission.READ_CONTACTS permission by the user.”

> „Calls with a Call.Details.getHandlePresentation() of TelecomManager.PRESENTATION_RESTRICTED, TelecomManager.PRESENTATION_UNKNOWN, TelecomManager.PRESENTATION_UNAVAILABLE or TelecomManager.PRESENTATION_PAYPHONE presentation are not provided to the CallScreeningService.”

- Câmpurile completate sunt doar `getCallDirection()`, `getCallerNumberVerificationStatus()`, `getConnectTimeMillis()`, `getCreationTimeMillis()` și `getHandle()`; restul sunt nule sau au valori implicite.
- Serviciul trebuie să răspundă cu `respondToCall()` în 5 secunde: „Your app must do this even if it is primarily performing caller ID operations”. Telefonul nu sună până nu primește răspunsul sau nu expiră timpul.
- Versiuni: clasa există din API 24, dar atunci o putea folosi doar aplicația implicită de telefon. `RoleManager`, cu `ROLE_CALL_SCREENING`, apare în API 29. Pagina de noutăți Android 10 spune: „Use of this API eliminates the requirement to obtain READ_CALL_LOG permissions”.

**Ce înseamnă pentru implementare:**

- Cerem rolul cu `RoleManager.createRequestRoleIntent(ROLE_CALL_SCREENING)`. În `onScreenCall`, la `DIRECTION_INCOMING`, răspundem imediat că apelul e permis și emitem semnalul de context „număr necunoscut”; numărul rămâne pe telefon.
- Fără `READ_CONTACTS`, un apel de la un număr din agendă nu ajunge la noi. Numerele ascunse nu ajung nici ele. Un apel fără screening îl aflăm doar din modul audio (C5) și nu putem ști dacă era din agendă sau ascuns.
- Apelurile WhatsApp și celelalte apeluri VoIP nu au schema `tel` și nu trec prin screening; le vedem doar ca `MODE_IN_COMMUNICATION` (C5).
- Rolul îl are o singură aplicație. Pe telefonul de demo îl poate avea aplicația de identificare a apelantului instalată de producător; neconfirmat, de verificat în Setări → Aplicații implicite.

## C3. `VpnService`

**Concluzie:** pe telefon poate fi activ un singur VPN. Când utilizatorul pornește altul, primim `onRevoke()` cu interfața deja oprită și trimitem `POST /shield/status`. Pe Android 14+ folosim tipul de serviciu în prim-plan `systemExempted`, permis aplicațiilor VPN. Rutăm doar adresa serverului DNS virtual. „DNS privat” în modul cu nume de server și Chrome cu un furnizor DoH ales ocolesc filtrul.

**Un singur VPN și `onRevoke`:**

> „There can be only one VPN connection running at the same time. The existing interface is deactivated when a new one is created.” (`VpnService`)

> „Only one application can be granted at the same time. The right is revoked when another application is granted. The application losing the right will be notified via its onRevoke().” (`VpnService.prepare`)

> „Invoked when the application is revoked. At this moment, the VPN interface is already deactivated by the system. […] The default implementation of this method is calling Service.stopSelf(). Calls to this method may not happen on the main thread of the process.” (`onRevoke`)

- Ghidul VPN spune că sistemul oprește VPN-ul și când utilizatorul „disconnects or forgets the VPN app” sau „switches off always-on VPN” din Setări → VPN.
- Pentru implementare: în `onRevoke()`, `ShieldVpnService` închide descriptorul de fișier și pune `POST /shield/status {active:false}` în coada WorkManager. Metoda poate rula pe alt fir decât cel principal. Înainte de fiecare repornire chemăm din nou `VpnService.prepare()`.

**Tipul de serviciu în prim-plan pe Android 14+:**

> „systemExempted […] To use this type, an app must meet at least one of the following criteria: […] VPN apps (configured using Settings > Network & Internet > VPN)”

- Codul AOSP (`ForegroundServiceTypePolicy`) verifică aici operația `OP_ACTIVATE_VPN`. `Vpn.setPackageAuthorization` o setează pe `MODE_ALLOWED` când utilizatorul acceptă dialogul VPN.
- În manifest: `android:foregroundServiceType="systemExempted"` și permisiunea `FOREGROUND_SERVICE_SYSTEM_EXEMPTED`. Dacă acordul este retras, `startForeground` aruncă `ForegroundServiceTypeNotAllowedException`, care trebuie prinsă.
- Ghidul cere oricum `startForeground()` de la API 26 și „A non-dismissible notification when the service is active”. La publicarea în Play, tipul se declară în Play Console.

**Cum se rutează doar DNS-ul:**

- `addRoute`: „Add at least one route if you want the system to send traffic through the VPN interface. Routes filter by destination addresses.”
- `addDnsServer`: „If none is set, the DNS servers of the default network will be used.”
- `allowFamily`: „By default, if no address, route or DNS server of a specific family (IPv4 or IPv6) is added to this VPN, then all outgoing traffic of that family is blocked.”
- `protect`: „data sent through this socket will go directly to the underlying network, so its traffic will not be forwarded through the VPN.”
- Configurarea propusă: `addAddress("10.111.222.1", 32)`, `addDnsServer("10.111.222.2")`, `addRoute("10.111.222.2", 32)`, plus `allowFamily(OsConstants.AF_INET6)` sau echivalentele IPv6. **Fără IPv6, tot traficul IPv6 al telefonului este blocat.** Răspunsul de la DNS-ul real vine printr-un `DatagramSocket` protejat cu `protect()`.
- Limită: aplicațiile care trimit DNS direct la o adresă fixă, de exemplu 8.8.8.8, sau care au propriul DoH nu trec prin rută, deci nu sunt filtrate.

**„DNS privat” (DoT) din Android:**

- Blogul Android Developers despre Android P: „By default, devices automatically upgrade to DNS over TLS if a network's DNS server supports it.” Și: „Users can enter a hostname if they want to use a private DNS provider. Android then sends all DNS queries over a secure channel to this server”.
- Documentația nu descrie ce se întâmplă cu DNS-ul privat când e activ un VPN; neconfirmat. Dedus din rutare: în modul cu nume de server, DoT pleacă spre IP-ul furnizorului, care nu e în rutele noastre, deci ocolește filtrul. În modul automatic, sistemul încearcă portul 853 pe serverul nostru virtual și, fără răspuns, ar trebui să revină la portul 53; neconfirmat.
- Aplicația poate detecta modul cu nume de server: `LinkProperties.getPrivateDnsServerName()` (API 28) „If not null, private DNS is in strict mode”. În acest caz afișăm un avertisment.
- Pentru demo: Setări → Rețea și internet → DNS privat → Dezactivat. Pe Pixel calea vine din blog: „We added a Private DNS mode to the Network & internet settings”; pe alte telefoane meniul poate diferi.

**Secure DNS (DoH) din Chrome:**

- Blogul Chromium despre Chrome 85 pe Android: „Chrome will automatically switch to DNS-over-HTTPS if your current DNS provider is known to support it. This also applies to your current Android Private DNS (DNS-over-TLS) if you have configured one.” Tot acolo: „manual configuration options allowing you to use a specific provider without fallback”.
- Ajutorul Chrome: „If your device is managed or parental controls are turned on, you can't use Chrome's secure DNS feature.”
- Dedus: în modul automatic, serverul nostru virtual nu este un furnizor DoH cunoscut, așa că Chrome rămâne pe DNS obișnuit și trece prin filtru. Cu un furnizor ales de mână sau cu DNS privat setat pe un furnizor cunoscut, Chrome folosește DoH și ocolește filtrul.
- Pentru demo: Chrome → More → Settings → Privacy and security → la „Security”, „Use secure DNS” → dezactivat. Am luat calea din ajutorul Chrome în engleză; etichetele din interfața în română pot diferi.

## C4. Fereastră peste ecranul de apel, din serviciul de accesibilitate

**Concluzie:** da. Un serviciu de accesibilitate conectat poate adăuga o fereastră `TYPE_ACCESSIBILITY_OVERLAY` (API 22) fără permisiunea `SYSTEM_ALERT_WINDOW`. În AOSP, fereastra stă deasupra ecranului de apel, a ecranului de blocare și a barelor sistemului, iar o aplicație de telefon nu o poate ascunde cu `setHideOverlayWindows`.

- `WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY`: „Windows that are overlaid only by a connected AccessibilityService for interception of user interactions without changing the windows an accessibility service can introspect.”
- `AccessibilityService`: „Accessibility services can draw overlays on top of existing screen contents.” Din API 34 există și `attachAccessibilityOverlayToDisplay` și `attachAccessibilityOverlayToWindow`, care primesc un `SurfaceControl`.
- `Window.setHideOverlayWindows` (API 31): „Prevent non-system overlay windows from being drawn on top of this window.” Din codul AOSP (`WindowState.setForceHideNonSystemOverlayWindowIfNeeded`): ascunderea se aplică doar tipurilor care cer `SYSTEM_ALERT_WINDOW`, adică `TYPE_PHONE`, `TYPE_PRIORITY_PHONE`, `TYPE_SYSTEM_ALERT`, `TYPE_SYSTEM_ERROR`, `TYPE_SYSTEM_OVERLAY` și `TYPE_APPLICATION_OVERLAY`, plus `TYPE_TOAST`. Nu se aplică ferestrei de accesibilitate.
- Ordinea ferestrelor, din codul AOSP (`WindowManagerPolicy.getWindowLayerFromTypeLw`): `TYPE_ACCESSIBILITY_OVERLAY` are stratul 31. `TYPE_NOTIFICATION_SHADE` (ecranul de blocare) are 17, `TYPE_STATUS_BAR` are 15, `TYPE_NAVIGATION_BAR` are 24, iar `TYPE_APPLICATION_OVERLAY` are 11.
- Android 12 blochează atingerile care trec prin ferestre suprapuse, dar „Trusted windows. These windows include […] Accessibility windows”.

**Limitări și ce înseamnă pentru implementare:**

- Fereastra se adaugă cu `WindowManager`-ul luat din contextul serviciului de accesibilitate și trăiește doar cât serviciul e conectat.
- Dacă fereastra primește atingeri, le interceptează. Nu acoperim butonul de închidere a apelului: o bandă compactă sus, cu `FLAG_NOT_FOCUSABLE` și cu un buton „Am înțeles”.
- Cum arată peste ecranul de apel al producătorului de pe telefonul de demo este neconfirmat; de verificat pe telefon.

## C5. `AudioManager.addOnModeChangedListener` și modurile unui apel

**Concluzie:** `addOnModeChangedListener` există din API 31 (Android 12). Sub API 31 citim periodic `getMode()` (API 1). La un apel GSM primit, ne așteptăm la `MODE_RINGTONE` → `MODE_IN_CALL` → `MODE_NORMAL`, iar la WhatsApp la `MODE_IN_COMMUNICATION`.

| Constantă | Valoare | API | Text din documentație |
| --- | --- | --- | --- |
| `MODE_NORMAL` | 0 | 1 | „Normal audio mode: not ringing and no call established.” |
| `MODE_RINGTONE` | 1 | 1 | „Ringing audio mode. An incoming is being signaled.” |
| `MODE_IN_CALL` | 2 | 1 | „In call audio mode. A telephony call is established.” |
| `MODE_IN_COMMUNICATION` | 3 | 1 | „In communication audio mode. An audio/video chat or VoIP call is established.” |
| `MODE_CALL_SCREENING` | 4 | 30 | „Call screening in progress. Call is connected and audio is accessible to call screening applications but other audio use cases are still possible.” |
| `MODE_CALL_REDIRECT` | 5 | 33 | „A telephony call is established and its audio is being redirected to another device.” |
| `MODE_COMMUNICATION_REDIRECT` | 6 | 33 | „An audio/video chat or VoIP call is established and its audio is being redirected to another device.” |

- `addOnModeChangedListener(Executor, OnModeChangedListener)`: „Adds a listener to be notified of changes to the audio mode.” Apoi `onModeChanged(int mode)`: „Called on the listener to indicate that the audio mode has changed”.
- Ordinea exactă a modurilor la începutul și la sfârșitul unui apel nu este descrisă; am dedus-o din definiții. La un apel dat de bunică ar trebui să lipsească `MODE_RINGTONE`. Documentația nu cere nicio permisiune pentru `getMode()` sau pentru ascultător. Ambele se verifică în logcat pe telefonul de demo.
- Pentru implementare: ascultătorul se înregistrează din serviciul de accesibilitate. La `MODE_IN_CALL` pornim `AudioRecord` (C1), la `MODE_NORMAL` îl oprim. Semnalul din `CallScreeningService` (C2) vine înainte de `MODE_RINGTONE`, așa că îl putem lega de apelul care urmează.

## Surse (consultate pe 12.12.2026)

- Android, Sharing audio input: https://developer.android.com/media/platform/sharing-audio-input
- AOSP, `AudioPolicyService.cpp` (main): https://android.googlesource.com/platform/frameworks/av/+/refs/heads/main/services/audiopolicy/service/AudioPolicyService.cpp
- AOSP, `AccessibilityManagerService.java` și `AccessibilityServiceConnection.java` (main): https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/accessibility/java/com/android/server/accessibility/
- AOSP, `Context.java`, `ActivityManager.java` și `ProcessStateEnum.aidl` (main): https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/
- Android, Foreground service types: https://developer.android.com/develop/background-work/services/fgs/service-types
- Android, Foreground service types are required (Android 14): https://developer.android.com/about/versions/14/changes/fgs-types-required
- Android, Restrictions on starting a foreground service from the background: https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start
- Android, `CallScreeningService`: https://developer.android.com/reference/android/telecom/CallScreeningService
- Android, `RoleManager`: https://developer.android.com/reference/android/app/role/RoleManager
- Android 10, features and APIs: https://developer.android.com/about/versions/10/features
- Android, VPN guide: https://developer.android.com/develop/connectivity/vpn
- Android, `VpnService`: https://developer.android.com/reference/android/net/VpnService
- Android, `VpnService.Builder`: https://developer.android.com/reference/android/net/VpnService.Builder
- AOSP, `ForegroundServiceTypePolicy.java`: https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/app/ForegroundServiceTypePolicy.java
- AOSP, `Vpn.java`: https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/connectivity/Vpn.java
- Android, `LinkProperties`: https://developer.android.com/reference/android/net/LinkProperties
- Android Developers Blog, DNS over TLS support in Android P: https://android-developers.googleblog.com/2018/04/dns-over-tls-support-in-android-p.html
- AOSP, DNS Resolver module (fără informații despre VPN și DNS privat): https://source.android.com/docs/core/ota/modular-system/dns-resolver
- Chromium, DNS over HTTPS: https://www.chromium.org/developers/dns-over-https/
- Chromium Blog, Secure DNS pe Android (Chrome 85): https://blog.chromium.org/2020/09/a-safer-and-more-private-browsing.html
- Google Chrome Help, Manage Chrome safety and security (Android): https://support.google.com/chrome/answer/10468685?hl=en&co=GENIE.Platform%3DAndroid
- Android, `WindowManager.LayoutParams`: https://developer.android.com/reference/android/view/WindowManager.LayoutParams
- Android, `AccessibilityService`: https://developer.android.com/reference/android/accessibilityservice/AccessibilityService
- Android, `Window`: https://developer.android.com/reference/android/view/Window
- Android, `Manifest.permission`: https://developer.android.com/reference/android/Manifest.permission
- AOSP, `WindowState.java`, `WindowManager.java` și `WindowManagerPolicy.java` (main): https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/
- Android 12, behavior changes for all apps (untrusted touch): https://developer.android.com/about/versions/12/behavior-changes-all
- Android, `AudioManager`: https://developer.android.com/reference/android/media/AudioManager
- Android, `AudioManager.OnModeChangedListener`: https://developer.android.com/reference/android/media/AudioManager.OnModeChangedListener
