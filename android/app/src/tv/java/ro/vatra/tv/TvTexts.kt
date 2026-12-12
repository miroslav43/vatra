package ro.vatra.tv

import ro.vatra.core.model.KidPolicy
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Textele mai lungi pentru copil, pe trepte: scurte, calde, fără amenințări și fără nimic ascuns. */
object TvTexts {

    private val HOUR = DateTimeFormatter.ofPattern("HH:mm")

    /** Tot ce se adună, spus înainte să se adune ceva (regula 2 din WP-K0). */
    fun notice(tier: Int): List<String> = when (tier) {
        1 -> listOf(
            "Aici găsești video-urile alese pentru tine de părintele tău.",
            "Părintele vede ce video-uri ai văzut și câte minute. O dată pe săptămână primește și un rezumat.",
            "Vrei un video nou? Cere-i unui om mare: îl adaugă de pe telefon.",
            "Dacă ceva de pe ecran te sperie, oprește și spune-i unui om mare în care ai încredere.",
        )
        2 -> listOf(
            "Vezi video-urile și canalele de pe lista ta. Poți căuta, iar pentru ceva nou apeși „Cer voie”.",
            "Părintele vede ce ai văzut, câte minute, ce ai căutat și ce ai cerut, din ultimele 30 de zile.",
            "O dată pe săptămână primește un rezumat: ce îți place și despre ce ați putea vorbi.",
            HELP,
        )
        else -> listOf(
            "Poți căuta și vedea ce vrei, cu filtrul strict al YouTube, mai puțin ce a blocat părintele.",
            "Părintele vede ce ai văzut, câte minute și ce ai căutat, din ultimele 30 de zile.",
            "O dată pe săptămână se face un profil. Îl poți citi și tu în Vatra, pe telefon, și poți răspunde.",
            HELP,
        )
    }

    /** Pe măsura regulii 3 din WP-K0: la abuz în familie și la liniile de ajutor nu află niciun tutore. */
    private const val HELP =
        "Dacă ce cauți arată că treci prin ceva greu, îți spunem pe loc cine te poate ajuta. Uneori primește un " +
            "semn și părintele, fără cuvintele tale. Dacă e vorba de ceva rău acasă sau cauți un număr de ajutor, " +
            "nu îl anunțăm. Poți suna gratuit la 116 111, Telefonul Copilului, iar în pericol la 112."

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
