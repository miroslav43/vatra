package ro.vatra.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Zona copilului: oglinda backend/app/contracts_kids.py (docs/plans/WP-K0-copii.md).
 * Rutele sunt în core/net/KidsApi.kt. Datele circulă ca String ISO-8601.
 */

const val GUARDIAN_CONSENT_VERSION = 1
const val PAIR_CODE_LENGTH = 6
const val WATCH_CHUNK_SECONDS = 60
const val EVENTS_PER_BATCH = 50

@Serializable
enum class KidDeviceKind {
    @SerialName("TV") TV,
    @SerialName("BROWSER") BROWSER,
    @SerialName("PHONE") PHONE,
}

@Serializable
enum class TargetKind {
    @SerialName("VIDEO") VIDEO,
    @SerialName("CHANNEL") CHANNEL,
    @SerialName("SITE") SITE,

    /** O aplicație de pe telefonul copilului, după numele pachetului (WP-K2). */
    @SerialName("APP") APP,
}

@Serializable
enum class Decision {
    @SerialName("ALLOW") ALLOW,
    @SerialName("DENY") DENY,
}

/** Tema o alege părintele la aprobare. */
@Serializable
enum class KidTopic(val label: String) {
    @SerialName("LEARNING") LEARNING("Învățare"),
    @SerialName("SCIENCE") SCIENCE("Știință"),
    @SerialName("STORIES") STORIES("Povești"),
    @SerialName("CARTOONS") CARTOONS("Desene animate"),
    @SerialName("MUSIC") MUSIC("Muzică"),
    @SerialName("CRAFTS") CRAFTS("Desen și lucru manual"),
    @SerialName("GAMES") GAMES("Jocuri"),
    @SerialName("SPORT") SPORT("Sport"),
    @SerialName("NATURE") NATURE("Natură și animale"),
    @SerialName("OTHER") OTHER("Altceva"),
}

@Serializable
enum class KidRequestState {
    @SerialName("OPEN") OPEN,
    @SerialName("APPROVED") APPROVED,
    @SerialName("DENIED") DENIED,
}

@Serializable
enum class KidEventKind {
    @SerialName("WATCH") WATCH,
    @SerialName("SEARCH") SEARCH,
    @SerialName("SITE") SITE,
    @SerialName("BLOCKED") BLOCKED,
}

@Serializable
enum class KidAlertCategory(val label: String) {
    @SerialName("SELF_HARM") SELF_HARM("Se gândește să-și facă rău"),
    @SerialName("EATING") EATING("Probleme cu mâncatul"),
    @SerialName("DRUGS") DRUGS("Droguri"),
    @SerialName("BULLYING") BULLYING("Hărțuire între copii"),
    @SerialName("GROOMING") GROOMING("Un adult necunoscut insistă"),
    @SerialName("VIOLENCE") VIOLENCE("Violență"),
    @SerialName("EXTREMISM") EXTREMISM("Atras de o grupare extremistă"),
    /** O categorie adăugată pe server după versiunea asta a aplicației: alerta apare, cu un nume general. */
    @SerialName("OTHER") OTHER("Ceva grav"),
}

/** `GET/PUT /kids/{id}/theme-notify`: notificarea săptămânală a tutorelui (temele grele cresc mult); oprită implicit. */
@Serializable
data class ThemeNotify(val on: Boolean)

/** Tema grea a unei căutări (SearchTheme pe server), cu numele din „Căutări despre …” din profil. */
@Serializable
enum class SearchTheme(val label: String) {
    @SerialName("VIOLENCE") VIOLENCE("violență"),
    @SerialName("WEAPONS") WEAPONS("arme"),
    @SerialName("EXTREMISM") EXTREMISM("terorism și extremism"),
    @SerialName("DRUGS") DRUGS("droguri"),
    @SerialName("GAMBLING") GAMBLING("pariuri și jocuri de noroc"),
    @SerialName("ADULT") ADULT("sex și conținut pentru adulți"),
}

// -------------------------------------------------------------- conectarea

@Serializable
data class PairStartRequest(val kind: KidDeviceKind, val label: String)

@Serializable
data class PairStartResponse(
    val code: String,
    @SerialName("poll_secret") val pollSecret: String,
    @SerialName("expires_at") val expiresAt: String,
    @SerialName("poll_seconds") val pollSeconds: Int = 3,
)

@Serializable
data class PairPollRequest(@SerialName("poll_secret") val pollSecret: String)

/** [state]: PENDING sau READY; READY vine o singură dată, cu [session]. */
@Serializable
data class PairPollResponse(val state: String, val session: AcceptResponse? = null)

@Serializable
data class PairClaimRequest(val code: String)

// -------------------------------------------------------------- tutorele

@Serializable
data class KidDeviceOut(
    val id: String,
    val kind: KidDeviceKind,
    val label: String,
    @SerialName("last_seen_at") val lastSeenAt: String? = null,
    val removed: Boolean = false,
    val silent: Boolean = false,
)

@Serializable
data class TierAdviceOut(
    val id: String,
    @SerialName("from_tier") val fromTier: Int,
    @SerialName("to_tier") val toTier: Int,
    val reason: String,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class KidOut(
    val id: String,
    @SerialName("display_name") val displayName: String,
    val tier: Int,
    @SerialName("daily_minutes") val dailyMinutes: Int? = null,
    @SerialName("minutes_today") val minutesToday: Int,
    @SerialName("has_pin") val hasPin: Boolean,
    @SerialName("notice_seen") val noticeSeen: Boolean,
    @SerialName("open_requests") val openRequests: Int,
    @SerialName("unseen_alerts") val unseenAlerts: Int,
    val guardians: List<PersonRef>,
    val devices: List<KidDeviceOut>,
    @SerialName("tier_advice") val tierAdvice: TierAdviceOut? = null,
    @SerialName("agent_enabled") val agentEnabled: Boolean = false,
    @SerialName("unseen_actions") val unseenActions: Int = 0,
    /** Cu ce intră copilul pe dispozitivele lui; null = încă nu are cont. */
    @SerialName("account_username") val accountUsername: String? = null,
    /** false: „Ajutor acum” nu ajunge încă la nimeni. */
    @SerialName("has_helpers") val hasHelpers: Boolean = true,
    /** Propuși ca tutori, n-au acceptat încă. */
    @SerialName("pending_guardians") val pendingGuardians: List<PersonRef> = emptyList(),
)

/** [unclaimed]: minorii fără tutore pe care îi poate prelua doar [claimsBy], cel mai vechi adult. */
@Serializable
data class KidsResponse(
    val kids: List<KidOut>,
    val claimable: List<PersonRef>,
    val unclaimed: List<PersonRef> = emptyList(),
    @SerialName("claims_by") val claimsBy: String? = null,
    val offers: List<GuardianOfferOut> = emptyList(),
)

@Serializable
data class KidCreate(
    @SerialName("display_name") val displayName: String,
    val tier: Int,
    @SerialName("consent_version") val consentVersion: Int = GUARDIAN_CONSENT_VERSION,
)

@Serializable
data class KidClaim(
    val tier: Int,
    @SerialName("consent_version") val consentVersion: Int = GUARDIAN_CONSENT_VERSION,
)

@Serializable
data class GuardianAdd(@SerialName("member_id") val memberId: String)

/** Doar câmpurile ne-null se schimbă; [noLimit] scoate limita zilnică, [clearPin] scoate PIN-ul. */
@Serializable
data class KidSettingsUpdate(
    val tier: Int? = null,
    @SerialName("daily_minutes") val dailyMinutes: Int? = null,
    @SerialName("no_limit") val noLimit: Boolean = false,
    val pin: String? = null,
    @SerialName("clear_pin") val clearPin: Boolean = false,
    @SerialName("display_name") val displayName: String? = null,
)

/** O țintă gata de afișat; la SITE [title] e domeniul. */
@Serializable
data class ItemOut(
    val kind: TargetKind,
    val target: String,
    val title: String,
    @SerialName("channel_id") val channelId: String? = null,
    @SerialName("channel_title") val channelTitle: String? = null,
    @SerialName("image_url") val imageUrl: String? = null,
    @SerialName("duration_s") val durationS: Int? = null,
    val embeddable: Boolean? = null,
)

@Serializable
data class LookupRequest(val url: String)

@Serializable
data class LookupResponse(val item: ItemOut, val channel: ItemOut? = null)

@Serializable
data class ApprovalCreate(
    val kind: TargetKind,
    val target: String,
    val decision: Decision = Decision.ALLOW,
    val topic: KidTopic? = null,
)

@Serializable
data class ApprovalOut(
    val id: String,
    val item: ItemOut,
    val decision: Decision,
    val topic: KidTopic? = null,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("by_agent") val byAgent: Boolean = false,
)

@Serializable
data class KidRequestOut(
    val id: String,
    val item: ItemOut,
    val channel: ItemOut? = null,
    val state: KidRequestState,
    @SerialName("created_at") val createdAt: String,
    /** Pentru copil, când agentul a răspuns pe loc: [state] e APPROVED sau DENIED. */
    @SerialName("answer_text") val answerText: String? = null,
)

@Serializable
data class RequestAnswer(
    val approve: Boolean,
    @SerialName("whole_channel") val wholeChannel: Boolean = false,
    val topic: KidTopic? = null,
)

/** WATCH e adunat pe video și zi; fără [item] = „YouTube”, doar minutele. */
@Serializable
data class HistoryItem(
    val kind: KidEventKind,
    val at: String,
    val minutes: Int = 0,
    val item: ItemOut? = null,
    val query: String? = null,
    @SerialName("device_label") val deviceLabel: String? = null,
    /** Doar la SEARCH; o temă necunoscută (adăugată mai târziu pe server) devine null (coerceInputValues). */
    val theme: SearchTheme? = null,
)

@Serializable
data class HistoryDay(
    val day: String,
    @SerialName("watch_minutes") val watchMinutes: Int,
    val items: List<HistoryItem>,
)

@Serializable
data class HistoryResponse(val days: List<HistoryDay>)

@Serializable
data class KidAlertOut(
    val id: String,
    val category: KidAlertCategory = KidAlertCategory.OTHER,   // coerceInputValues: necunoscută → OTHER
    @SerialName("created_at") val createdAt: String,
    val seen: Boolean,
    val advice: List<String>,
    /** Doar la o alertă dintr-un mesaj primit pe telefonul copilului. */
    val message: MessageAlertOut? = null,
)

// -------------------------------------------------------------- copilul

/** Regulile complete sunt în contracts_kids.KidPolicy; le aplică TV-ul, extensia și telefonul. */
@Serializable
data class KidPolicy(
    @SerialName("kid_id") val kidId: String,
    @SerialName("display_name") val displayName: String,
    val tier: Int,
    @SerialName("notice_version") val noticeVersion: Int,
    @SerialName("notice_seen") val noticeSeen: Boolean,
    @SerialName("daily_minutes") val dailyMinutes: Int? = null,
    @SerialName("minutes_today") val minutesToday: Int,
    /** Când a început „azi”, după server. null: o copie locală mai veche. */
    @SerialName("day_start") val dayStart: String? = null,
    @SerialName("has_pin") val hasPin: Boolean,
    @SerialName("paused_until") val pausedUntil: String? = null,
    val videos: List<ItemOut>,
    val channels: List<ItemOut>,
    @SerialName("denied_videos") val deniedVideos: List<String>,
    @SerialName("denied_channels") val deniedChannels: List<String>,
    @SerialName("sites_allowed") val sitesAllowed: List<String>,
    @SerialName("sites_denied") val sitesDenied: List<String>,
    val pending: List<String>,
    @SerialName("uninstall_url") val uninstallUrl: String? = null,
    @SerialName("poll_seconds") val pollSeconds: Int = 10,
    /** Numele tutorilor: copilul știe cine îi vede zona. */
    val guardians: List<String> = emptyList(),
)

@Serializable
data class NoticeSeen(val version: Int, @SerialName("text_version") val textVersion: Int)

@Serializable
data class KidEventIn(
    @SerialName("event_id") val eventId: String,
    val kind: KidEventKind,
    val at: String,
    val seconds: Int = 0,
    @SerialName("video_id") val videoId: String? = null,
    @SerialName("channel_id") val channelId: String? = null,
    val query: String? = null,
    val domain: String? = null,
)

@Serializable
data class KidEventsRequest(val events: List<KidEventIn>)

@Serializable
data class HelpLine(val name: String, val number: String)

@Serializable
data class HelpCard(
    val title: String,
    val text: String,
    val lines: List<HelpLine>,
    @SerialName("guardian_told") val guardianTold: Boolean,
)

@Serializable
data class KidEventsResponse(
    val accepted: Int,
    @SerialName("minutes_today") val minutesToday: Int,
    val help: HelpCard? = null,
)

@Serializable
data class KidRequestCreate(val kind: TargetKind, val target: String)

@Serializable
data class KidSearchRequest(val query: String)

@Serializable
data class KidSearchItem(val item: ItemOut, val allowed: Boolean, val pending: Boolean = false)

@Serializable
data class KidSearchResponse(val items: List<KidSearchItem>, val help: HelpCard? = null)

@Serializable
data class ChannelVideosRequest(@SerialName("channel_id") val channelId: String)

@Serializable
data class ChannelVideosResponse(val items: List<ItemOut>)

@Serializable
data class AdultPauseRequest(val pin: String)

@Serializable
data class AdultPauseResponse(@SerialName("paused_until") val pausedUntil: String)

// -------------------------------------------------------------- profilul

@Serializable
data class ProfileFact(val id: String, val text: String)

@Serializable
data class ProfileNote(val text: String, val facts: List<String>)

@Serializable
data class KidProfileContent(
    val summary: String,
    val interests: List<ProfileNote>,
    val changes: List<ProfileNote>,
    @SerialName("talk_about") val talkAbout: List<ProfileNote>,
    val facts: List<ProfileFact>,
    val portrait: List<PortraitNote> = emptyList(),
    val traits: List<TraitNote> = emptyList(),
)

@Serializable
data class ChannelSuggestion(val item: ItemOut, val topic: KidTopic, val why: String)

/** [source]: AI sau RULES (fără model, doar cifrele). */
@Serializable
data class KidProfileOut(
    @SerialName("week_start") val weekStart: String,
    @SerialName("created_at") val createdAt: String,
    val source: String,
    val content: KidProfileContent,
    val suggestions: List<ChannelSuggestion>,
    @SerialName("kid_reply") val kidReply: String? = null,
)

@Serializable
data class MyProfileResponse(val tier: Int, val explanation: List<String>, val profile: KidProfileOut? = null)

@Serializable
data class ProfileReply(val text: String)

@Serializable
data class TierAdviceAnswer(val accept: Boolean)
