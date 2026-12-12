package ro.vatra.tv

import ro.vatra.core.model.HelpCard
import ro.vatra.core.model.HelpLine
import ro.vatra.core.model.KidPolicy
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Textele mai lungi pentru copil, pe trepte: scurte, calde, fără amenințări și fără nimic ascuns. */
object TvTexts {

    /** Răspunsurile la „Cer voie”, când serverul n-a trimis un text. */
    const val REFUSED = "Rămâne închis acum. Dacă vrei să știi de ce, vorbiți împreună."
    const val APPROVED = "Ai primit voie. Mai încearcă o dată peste puțin timp."

    /**
     * Butonul „Ajutor”: aceleași numere ca pe cardurile serverului (help_cards.py). Se arată pe loc, fără apel la
     * server, și nu anunță niciun părinte.
     */
    val HELP = HelpCard(
        title = "Ai cu cine vorbi",
        text = "Poți suna gratuit la 116 111, Telefonul Copilului. Dacă ești în pericol chiar acum, sună la 112. " +
            "Apăsarea pe „Ajutor” nu trimite nimic și nu anunță pe nimeni.",
        lines = listOf(HelpLine("Telefonul Copilului", "116 111"), HelpLine("Urgențe", "112")),
        guardianTold = false,
    )

    private val HOUR = DateTimeFormatter.ofPattern("HH:mm")

    /** Cum merge televizorul la treapta asta; ce se vede despre copil e în KidNotice. */
    fun howItWorks(tier: Int): String = when (tier) {
        1 -> "Aici găsești video-urile alese pentru tine. Vrei unul nou? Cere-i unui om mare: îl adaugă de pe telefon. " +
            "Dacă ceva de pe ecran te sperie, oprește și spune-i unui om mare în care ai încredere."
        2 -> "Vezi video-urile și canalele de pe lista ta. Poți căuta, iar pentru ceva nou apeși „Cer voie”."
        else -> "Poți căuta și vedea ce vrei, cu filtrul strict al YouTube, mai puțin ce e blocat pentru tine."
    }

    /** „un minut”, „12 minute”, „25 de minute”. */
    fun minutes(count: Int): String {
        val lastTwo = count % 100
        return when {
            count == 1 -> "un minut"
            count >= 20 && (lastTwo == 0 || lastTwo >= 20) -> "$count de minute"
            else -> "$count minute"
        }
    }

    /** Rândul de sub salut: cât a mai rămas azi sau, fără limită, cât s-a văzut. */
    fun timeLine(policy: KidPolicy, usedSeconds: Int): String {
        val left = KidRules.minutesLeft(policy, usedSeconds) ?: return "Azi ai văzut ${minutes(usedSeconds / 60)}."
        return "Mai ai ${minutes(left)} azi."
    }

    fun hour(at: Instant): String = at.atZone(ZoneId.systemDefault()).format(HOUR)

    /** „3:07” sau „1:02:45”. */
    fun duration(seconds: Int): String {
        val hours = seconds / 3600
        val rest = "%02d".format(seconds % 60)
        return if (hours > 0) "$hours:${"%02d".format(seconds / 60 % 60)}:$rest" else "${seconds / 60}:$rest"
    }
}
