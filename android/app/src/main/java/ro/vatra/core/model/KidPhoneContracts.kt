package ro.vatra.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/*
 * Telefonul copilului (docs/plans/WP-K2-telefon.md): aplicațiile, minutele lor și mesajele periculoase.
 * Oglinda lui `backend/app/contracts_phone.py`; rutele sunt în `core/net/KidPhoneApi.kt`.
 */

/** Versiunea acordului dat de tutore pentru verificarea mesajelor. */
const val MESSAGES_CONSENT_VERSION = 1

const val MAX_REPORTED_APPS = 300
const val MAX_USAGE_DAYS = 3

/** Mesajul suspect și cel mult cinci dinaintea lui, fiecare de cel mult [MAX_MESSAGE_CHARS]. */
const val MAX_MESSAGES = 6
const val MAX_MESSAGE_CHARS = 500

@Serializable
enum class AppCategory(val label: String) {
    GAME("Joc"),
    SOCIAL("Rețea socială"),
    COMMUNICATION("Mesaje și apeluri"),
    VIDEO("Video și muzică"),
    LEARNING("Învățare"),
    TOOLS("Unealtă"),
    OTHER("Aplicație"),
}

/** Orice în afară de [BLOCKED] e deschis pe telefon. */
@Serializable
enum class AppState {
    /** Încă neverificată, sau agentul e oprit. */
    NEW,
    OK,

    /** Vatra nu e sigură: hotărăște un părinte. */
    CHECK,
    BLOCKED,

    /** Lăsată deschisă de un tutore. */
    ALLOWED,
}

// -------------------------------------------------------------- telefonul copilului

@Serializable
data class InstalledApp(
    @SerialName("package") val packageName: String,
    /** Cel mult 100 de caractere. */
    val title: String,
    /** A venit cu telefonul. */
    val system: Boolean = false,
)

/** [lateSeconds]: între 22:00 și 05:00, pe ora telefonului. */
@Serializable
data class AppUsage(
    @SerialName("package") val packageName: String,
    val seconds: Int,
    @SerialName("late_seconds") val lateSeconds: Int = 0,
)

/** [day]: `AAAA-LL-ZZ`, ziua de pe telefon. */
@Serializable
data class AppUsageDay(val day: String, val apps: List<AppUsage>)

/** [messages]: accesul la notificări. [search]: căutările din Chrome; rămâne pe telefon, nu pleacă la server. */
@Serializable
data class PhonePermissions(
    val usage: Boolean,
    val overlay: Boolean,
    val messages: Boolean,
    val shield: Boolean,
    @Transient val search: Boolean = false,
)

/** Tot ce știe telefonul acum; trimis din nou, înlocuiește. Cel mult [MAX_REPORTED_APPS] aplicații, [MAX_USAGE_DAYS] zile. */
@Serializable
data class PhoneReport(
    val permissions: PhonePermissions,
    val apps: List<InstalledApp>,
    val usage: List<AppUsageDay> = emptyList(),
)

@Serializable
data class BlockedApp(@SerialName("package") val packageName: String, val title: String)

/** Ce nu e în [blocked] e deschis. [pending]: pachetele cu „Cer voie” trimis și fără răspuns. */
@Serializable
data class PhonePolicy(
    val blocked: List<BlockedApp>,
    val pending: List<String>,
    @SerialName("messages_enabled") val messagesEnabled: Boolean,
    @SerialName("search_enabled") val searchEnabled: Boolean = false,
    @SerialName("poll_seconds") val pollSeconds: Int = 60,
)

/** Ce a recunoscut regula de pe telefon într-un mesaj. */
@Serializable
enum class MessageSign { PHOTOS, SECRET, MEETING, MONEY, BLACKMAIL, THREAT, ADULT }

/** Doar ce a recunoscut o regulă. Mesajele scrise de copil nu se trimit niciodată. [messages]: cel mai nou la final. */
@Serializable
data class MessageCheck(
    val app: String,
    val sender: String,
    val group: Boolean = false,
    val signs: List<MessageSign>,
    val messages: List<String>,
)

/** null = nimic periculos. Altfel, cardul se arată imediat. */
@Serializable
data class MessageCheckOut(val help: HelpCard? = null)

// -------------------------------------------------------------- tutorele

@Serializable
data class KidAppOut(
    /** `kind` APP, `target` = pachetul: cu ele se trimite și decizia. */
    val item: ItemOut,
    val category: AppCategory,
    val pegi: Int? = null,
    val state: AppState,
    @SerialName("by_agent") val byAgent: Boolean = false,
    val reason: String? = null,
    @SerialName("minutes_today") val minutesToday: Int,
    @SerialName("minutes_week") val minutesWeek: Int,
    @SerialName("late_minutes_week") val lateMinutesWeek: Int,
)

@Serializable
data class PhoneOut(
    val label: String,
    @SerialName("reported_at") val reportedAt: String,
    val permissions: PhonePermissions,
)

/** [phones] gol: niciun telefon conectat încă sau informarea necitită. */
@Serializable
data class KidPhoneOut(
    val phones: List<PhoneOut>,
    val apps: List<KidAppOut>,
    @SerialName("messages_enabled") val messagesEnabled: Boolean,
)

@Serializable
data class PhoneMessagesUpdate(
    val enabled: Boolean,
    @SerialName("consent_version") val consentVersion: Int,
)

/** Aplicația, cine a scris și fragmentul, la o alertă dintr-un mesaj. */
@Serializable
data class MessageAlertOut(
    @SerialName("app_title") val appTitle: String,
    val sender: String,
    val fragment: String,
)
