package ro.vatra.ui.kids

import ro.vatra.core.model.AppState
import ro.vatra.core.model.Decision
import ro.vatra.core.model.HistoryItem
import ro.vatra.core.model.ItemOut
import ro.vatra.core.model.KidAppOut
import ro.vatra.core.model.KidPhoneOut
import ro.vatra.core.model.PhoneOut
import ro.vatra.core.model.PhonePermissions
import ro.vatra.core.model.TargetKind
import java.text.Collator
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * Textele telefonului copilului, pentru tutore. Spun mereu și ce nu merge: o aplicație „oprită” care se deschide
 * totuși, fără ca părintele să știe, e mai rea decât una neoprită.
 */
internal object KidPhoneTexts {

    private const val MINUTES_PER_HOUR = 60
    private const val TWENTY = 20
    private const val HUNDRED = 100

    /** După atâta timp fără niciun semn, ce se vede pe ecran poate fi vechi. */
    private val SILENT_AFTER: Duration = Duration.ofDays(2)

    private val RO: Locale = Locale.forLanguageTag("ro-RO")

    const val NOTIFICATIONS_ACCESS = "„Acces la notificări”"

    const val SILENT = "Telefonul n-a mai trimis nimic de peste două zile. Ce vezi aici poate fi vechi."

    const val SILENT_ADVICE = "Vezi dacă telefonul e pornit și are internet, apoi deschideți Vatra pe el."

    const val TURN_ON_TOGETHER = "Porniți împreună ce lipsește, din Vatra, pe telefonul copilului."

    /** Adevărat și cu codul de invitație, și cu un cont făcut de părinte. */
    val CONNECT_STEPS = listOf(
        "Instalează Vatra pe telefonul copilului.",
        "Copilul intră acolo în familie în numele său, nu în al tău.",
        "Copilul citește ce vezi tu și apasă „Am înțeles”.",
        "Porniți împreună permisiunile pe care le cere Vatra acolo.",
    )

    // ---------------------------------------------------------- mesajele

    const val MESSAGES_INTRO =
        "Verificarea e oprită. Citește întâi ce face și ce nu vede, apoi hotărăști tu dacă o pornești."

    /** Acordul pentru mesaje, MESSAGES_CONSENT_VERSION = 1. O schimbare de sens cere o versiune nouă. */
    val MESSAGES_DOES = listOf(
        "Se uită doar la notificările aplicațiilor de mesaje, pe telefonul copilului. Textul lor rămâne pe " +
            "telefon, în afară de cazul de mai jos.",
        "Doar când un mesaj pare periculos (cere poze, secrete, o întâlnire sau bani, are conținut sexual, amenință ori " +
            "șantajează), pleacă la verificare acel mesaj și cel mult cinci dinaintea lui, de la același om. Le " +
            "verifică un AI.",
        "Dacă pericolul se confirmă, afli aplicația, cine a scris și mesajul acela. Nu și conversația. Altfel nu se " +
            "păstrează nimic.",
        "Copilul vede pe loc un avertisment, cu numărul Telefonului Copilului, 116 111.",
        "În unele situații, Vatra îi arată ajutorul doar copilului.",
        "Copilul află din informarea de pe telefonul său ce se verifică. E bine să-i spui și tu, înainte să pornești.",
        "Mesajul dintr-o alertă se șterge după 30 de zile sau când ștergi istoricul.",
    )

    val MESSAGES_CANNOT = listOf(
        "Ce scrie copilul. Mesajele acestea nu pleacă niciodată de pe telefon.",
        "Pozele primite sau trimise.",
        "Conversația deja deschisă pe ecran.",
        "Notificările cu textul ascuns.",
    )

    const val MESSAGES_LIMITS = "Verificarea poate greși sau poate rata un mesaj. Nu ține locul discuțiilor voastre."

    fun messagesDetail(phone: KidPhoneOut): String = when {
        !phone.messagesEnabled -> "Oprit"
        else -> messagesProblem(phone) ?: "Pornit"
    }

    /** De ce nu se verifică nimic, deși tutorele a pornit verificarea; null când merge. */
    fun messagesProblem(phone: KidPhoneOut): String? = when {
        !phone.messagesEnabled -> null
        phone.phones.isEmpty() -> "Pornit, dar niciun telefon al copilului nu e conectat"
        phone.phones.any { !it.permissions.messages } -> "Pornit, dar telefonul nu are $NOTIFICATIONS_ACCESS"
        else -> null
    }

    // ---------------------------------------------------------- meniul și starea

    /** Rândul din meniul copilului. null: nu știm încă nimic de la server și nu inventăm. */
    fun menuDetail(phone: KidPhoneOut?): String? {
        if (phone == null) return null
        val check = phone.apps.count { it.state == AppState.CHECK }
        val blocked = phone.apps.count { it.state == AppState.BLOCKED }
        return when {
            phone.phones.isEmpty() -> "Niciun telefon conectat"
            check > 0 -> toCheck(check)
            phone.phones.any(::isSilent) -> "N-a mai trimis nimic de peste două zile"
            phone.phones.any { missing(it, phone.messagesEnabled).isNotEmpty() } -> "Ceva nu merge pe telefon"
            blocked > 0 -> counted(blocked, "O aplicație oprită", "aplicații oprite")
            else -> "Nicio aplicație oprită"
        }
    }

    fun toCheck(count: Int): String = counted(count, "O aplicație de verificat", "aplicații de verificat")

    fun isSilent(phone: PhoneOut): Boolean {
        val reported = parseInstant(phone.reportedAt) ?: return false
        return Duration.between(reported, Instant.now()) > SILENT_AFTER
    }

    /** Ce e oprit pe telefon și ce nu merge din cauza asta, câte un rând de fiecare. */
    fun missing(phone: PhoneOut, messagesOn: Boolean): List<String> = with(phone.permissions) {
        listOfNotNull(
            "Fără „Acces la utilizare”, Vatra nu vede minutele, iar un joc oprit se deschide totuși.".takeIf { !usage },
            "Fără „Afișare peste alte aplicații”, un joc oprit se deschide totuși.".takeIf { !overlay },
            "Scutul e oprit. Cât e oprit, jocurile oprite se deschid.".takeIf { !shield },
            "Fără $NOTIFICATIONS_ACCESS, Vatra nu verifică mesajele.".takeIf { messagesOn && !messages },
        )
    }

    private fun canStop(permissions: PhonePermissions): Boolean =
        permissions.usage && permissions.overlay && permissions.shield

    // ---------------------------------------------------------- aplicațiile

    /** „Joc · PEGI 12 (de la 12 ani)”. */
    fun kind(app: KidAppOut): String =
        listOfNotNull(app.category.label, app.pegi?.let { "PEGI $it (de la $it ani)" }).joinToString(" · ")

    /** Cât s-a folosit în ultimele 7 zile; null când nu e nimic de arătat. */
    fun usage(app: KidAppOut): String? = listOfNotNull(
        app.minutesWeek.takeIf { it > 0 }?.let { "În 7 zile: ${time(it)}" },
        app.minutesToday.takeIf { it > 0 }?.let { "Azi: ${time(it)}" },
        app.lateMinutesWeek.takeIf { it > 0 }?.let { "După ora 22:00: ${time(it)}" },
    ).joinToString("\n").ifEmpty { null }

    fun rowDetail(app: KidAppOut): String = listOfNotNull(kind(app), usage(app), state(app)).joinToString("\n")

    fun blockedDetail(app: KidAppOut): String = listOfNotNull(state(app), app.reason).joinToString("\n")

    private fun state(app: KidAppOut): String = when (app.state) {
        AppState.NEW -> "Neverificată"
        AppState.OK -> "Verificată, în regulă"
        AppState.CHECK -> "De verificat de tine"
        AppState.BLOCKED -> if (app.byAgent) "Oprită de Vatra" else "Oprită de un tutore"
        AppState.ALLOWED -> "Lăsată de un tutore"
    }

    /** După nume, ca o aplicație să se găsească ușor într-o listă lungă. */
    fun byName(apps: List<KidAppOut>): List<KidAppOut> =
        apps.sortedWith(compareBy<KidAppOut, String>(Collator.getInstance(RO)) { it.item.title })

    fun decided(app: KidAppOut, decision: Decision): String = when (decision) {
        Decision.ALLOW -> "„${app.item.title}” rămâne deschisă."
        Decision.DENY -> "Am oprit „${app.item.title}”."
    }

    fun stopText(phone: KidPhoneOut): String {
        val stops = phone.phones.isNotEmpty() && phone.phones.all { canStop(it.permissions) }
        val late = if (stops) "" else " Pe telefon se oprește abia după ce porniți ce lipsește acolo."
        return "Copilul nu o mai poate deschide, dar îți poate cere voie. O poți lăsa din nou oricând.$late"
    }

    /** În lista „Aprobat și blocat”, unde cele două feluri stau împreună. */
    fun decision(decision: Decision): String = when (decision) {
        Decision.ALLOW -> "Lăsată deschisă"
        Decision.DENY -> "Oprită"
    }

    fun historyTitle(entry: HistoryItem): String? = entry.item?.takeIf(::isApp)?.let { "Oprită: ${it.title}" }

    fun isApp(item: ItemOut): Boolean = item.kind == TargetKind.APP

    // ---------------------------------------------------------- unelte

    /** „45 de minute”, „3 ore și 20 de minute”: pe o săptămână, doar minutele se citesc greu. */
    private fun time(minutes: Int): String {
        val hours = minutes / MINUTES_PER_HOUR
        val rest = minutes % MINUTES_PER_HOUR
        if (hours == 0) return KidTexts.minutes(rest)
        val whole = counted(hours, "o oră", "ore")
        return if (rest == 0) whole else "$whole și ${KidTexts.minutes(rest)}"
    }

    private fun counted(count: Int, one: String, many: String): String {
        val lastTwo = count % HUNDRED
        return when {
            count == 1 -> one
            count >= TWENTY && (lastTwo == 0 || lastTwo >= TWENTY) -> "$count de $many"
            else -> "$count $many"
        }
    }

    private fun parseInstant(iso: String): Instant? = try {
        OffsetDateTime.parse(iso.trim()).toInstant()
    } catch (e: DateTimeParseException) {
        null
    }
}
