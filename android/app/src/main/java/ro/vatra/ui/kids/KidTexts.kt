package ro.vatra.ui.kids

import ro.vatra.core.model.HistoryItem
import ro.vatra.core.model.ItemOut
import ro.vatra.core.model.KidDeviceKind
import ro.vatra.core.model.KidDeviceOut
import ro.vatra.core.model.KidEventKind
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.TargetKind
import ro.vatra.ui.theme.formatLocalTime
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/** Textele zonei copilului pentru tutore: treptele, acordul, minutele, dispozitivele și istoricul. */
object KidTexts {

    private val DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("ro-RO"))

    val TIERS = listOf(1, 2, 3)

    fun tierTitle(tier: Int): String = when (tier) {
        1 -> "Treapta 1 (de la 3–8 ani)"
        2 -> "Treapta 2 (de la 9–12 ani)"
        else -> "Treapta 3 (de la 13–17 ani)"
    }

    /**
     * Ce se schimbă la fiecare treaptă. Lista de site-uri (aprobate și blocate) se aplică doar în browserul cu
     * extensia Vatra; pe telefon lucrează doar scutul, care închide site-urile de pariuri și pentru adulți.
     */
    fun tierDetail(tier: Int): String = when (tier) {
        1 -> "YouTube: doar video-urile și canalele aprobate de tine, fără căutare. Browser cu extensia Vatra: doar " +
            "site-urile de pe lista ta; pentru altele îți poate cere voie. Pe telefon, doar scutul (pariuri și " +
            "site-uri pentru adulți)."
        2 -> "YouTube: ce ai aprobat tu, plus căutare cu „Cer voie”. Browser cu extensia Vatra: site-urile " +
            "obișnuite se deschid, cele de pariuri și pentru adulți rămân închise, fără cerere, iar pentru un site " +
            "blocat de tine copilul îți poate cere voie. Pe telefon, doar scutul."
        else -> "YouTube: caută singur, cu filtru strict, în afară de ce blochezi tu. Browser cu extensia Vatra: " +
            "ca la treapta 2, dar fără „Cer voie”. Pe telefon, doar scutul. Copilul vede profilul făcut de Vatra " +
            "și poate răspunde."
    }

    /** Acordul tutorelui, GUARDIAN_CONSENT_VERSION = 1. O schimbare de sens cere o versiune nouă. */
    val CONSENT_POINTS = listOf(
        "Ce vezi: video-urile YouTube pornite pe televizor și în browserul conectat, căutările de acolo și de pe Google " +
            "sau alte site-uri de căutare din acel browser, site-urile deschise în browser, încercările blocate (și de pe " +
            "telefon), aplicațiile de pe telefonul copilului cu minutele de folosire (și cele de după ora 22:00) și un " +
            "profil pe săptămână.",
        "În profil vezi și câte căutări (și minute de video) au fost despre teme grele (violență, arme, terorism și " +
            "extremism, droguri, pariuri, sex), față de săptămâna dinainte. Sunt doar cifre, nu alerte: te ajută " +
            "să știi despre ce să vorbiți.",
        "Ce nu vezi: apelurile, conversațiile, ce face copilul în aplicații și site-urile obișnuite deschise pe " +
            "telefon. Mesajele le vezi doar dacă pornești verificarea lor, cu acord separat, și atunci doar un " +
            "mesaj periculos. Nici unele căutări în care copilul cere ajutor, de exemplu Telefonul Copilului.",
        "Dacă o căutare arată un pericol, afli felul pericolului și ora, nu și textul.",
        "Istoricul se ține 30 de zile, apoi se șterge singur.",
        "Copilul e informat: citește pe ecran ce vezi tu. Nimic nu pornește până nu apasă „Am înțeles”.",
        "Poți șterge oricând istoricul sau toată zona copilului.",
        "Văd doar tutorii copilului, nu toată familia. Profilul descrie ce a văzut; nu pune diagnostice și nu dă note.",
    )

    /** „un minut”, „35 de minute”; pluralul românesc cere „de” de la 20 în sus. */
    fun minutes(count: Int): String = counted(count, "un minut", "minute")

    fun requests(count: Int): String = counted(count, "o cerere", "cereri")

    fun alerts(count: Int): String = counted(count, "o alertă", "alerte")

    fun newDecisions(count: Int): String = counted(count, "o decizie nouă", "decizii noi")

    fun differences(count: Int): String = counted(count, "o diferență", "diferențe")

    private fun counted(count: Int, one: String, many: String): String {
        val lastTwo = count % 100
        return when {
            count == 1 -> one
            count >= 20 && (lastTwo == 0 || lastTwo >= 20) -> "$count de $many"
            else -> "$count $many"
        }
    }

    fun today(kid: KidOut): String {
        val limit = kid.dailyMinutes ?: return "YouTube azi: ${minutes(kid.minutesToday)}, fără limită"
        return "YouTube azi: ${kid.minutesToday} din ${minutes(limit)}"
    }

    /** Dispozitivele care cer atenție: scoase sau tăcute. */
    fun deviceProblem(device: KidDeviceOut): String? = when {
        device.removed -> "${device.label}: extensia a fost scoasă"
        isSilent(device) -> "${device.label}: n-a mai răspuns"
        else -> null
    }

    /** Telefonul vorbește cu zona copilului doar când el deschide Vatra; tăcerea lui nu spune că scutul e oprit. */
    private fun isSilent(device: KidDeviceOut): Boolean = device.silent && device.kind != KidDeviceKind.PHONE

    /** Are copilul un telefon conectat? Doar atunci „Ajutor acum” se alege de pe telefonul lui. */
    fun hasPhone(kid: KidOut): Boolean = kid.devices.any { it.kind == KidDeviceKind.PHONE && !it.removed }

    fun deviceStatus(device: KidDeviceOut): String {
        val seen = device.lastSeenAt?.let { "Ultimul semn: ${formatLocalTime(it)}" } ?: "Încă nu a dat niciun semn"
        return when {
            device.removed -> "Extensia a fost scoasă din browser. $seen."
            isSilent(device) -> "N-a mai răspuns de cel puțin două zile. $seen."
            else -> "$seen."
        }
    }

    /** Al doilea rând al unei ținte: „Video · Canalul X · 12:05”. */
    fun itemSubtitle(item: ItemOut): String {
        val kind = when (item.kind) {
            TargetKind.VIDEO -> "Video"
            TargetKind.CHANNEL -> "Canal YouTube"
            TargetKind.SITE -> "Site"
            TargetKind.APP -> "Aplicație"
        }
        val channel = item.channelTitle.takeIf { item.kind == TargetKind.VIDEO }
        return listOfNotNull(kind, channel, item.durationS?.let(::duration)).joinToString(" · ")
    }

    private fun duration(seconds: Int): String {
        val hours = seconds / 3600
        val minutes = seconds % 3600 / 60
        val rest = "%02d".format(Locale.ROOT, seconds % 60)
        return if (hours > 0) "$hours:${"%02d".format(Locale.ROOT, minutes)}:$rest" else "$minutes:$rest"
    }

    fun historyTitle(entry: HistoryItem): String {
        val title = entry.item?.title
        return when (entry.kind) {
            KidEventKind.WATCH -> title ?: "YouTube"
            KidEventKind.SEARCH -> entry.query?.let { "A căutat: „$it”" } ?: "O căutare"
            KidEventKind.SITE -> title ?: "Un site"
            KidEventKind.BLOCKED -> "Blocat: ${title ?: "o încercare"}"
        }
    }

    fun historyDetail(entry: HistoryItem): String = listOfNotNull(
        minutes(entry.minutes).takeIf { entry.kind == KidEventKind.WATCH },
        formatLocalTime(entry.at),
        entry.deviceLabel,
    ).joinToString(" · ")

    /** „azi”, „ieri” sau „3 decembrie”, dintr-o zi `aaaa-ll-zz`. */
    fun day(iso: String): String {
        val day = try {
            LocalDate.parse(iso)
        } catch (e: DateTimeParseException) {
            return iso
        }
        val today = LocalDate.now()
        return when (day) {
            today -> "Azi"
            today.minusDays(1) -> "Ieri"
            else -> day.format(DAY_FORMAT)
        }
    }
}
