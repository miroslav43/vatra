package ro.vatra.core

/**
 * Informarea copilului (regula 2 din docs/plans/WP-K0-copii.md), aceeași pe telefon și pe televizor, iar cuvânt cu
 * cuvânt și în `extension/pages/notice.js`. Spune tot ce se vede de pe toate dispozitivele lui, nu doar de pe cel
 * pe care citește, și rămâne adevărată și cu verificarea mesajelor pornită, și cu ea oprită. Când se schimbă ce se
 * colectează, se schimbă aici, în extensie, cu [VERSION], și NOTICE_VERSION pe server.
 */
object KidNotice {

    /** Versiunea textului de mai jos: pe ea o confirmă copilul, nu pe cea cerută de server. */
    const val VERSION = 4

    /** Serverul cere un text mai nou decât cel din aplicația asta: nu avem ce să-i dăm copilului să confirme. */
    fun isOutdated(wanted: Int): Boolean = wanted > VERSION

    const val UPDATE_FIRST = "Actualizează Vatra ca să continui"

    data class Section(val title: String, val lines: List<String>)

    fun sections(tier: Int): List<Section> = listOf(
        Section("Ce vede tutorele tău", seen(tier)),
        Section("Mesajele, doar dacă tutorele pornește verificarea lor", messages(tier)),
        Section("Ce nu vede", notSeen(tier)),
        Section("Cine hotărăște", decides(tier)),
        Section("Dacă pari în pericol", danger(tier)),
        Section("Cât se ține și cine vede", KEPT),
    )

    private const val SUMMARY =
        "Un rezumat făcut din acestea de un program, cel mult o dată pe zi. Spune și câte căutări și video-uri au fost " +
            "despre lucruri grele, ca violența, armele sau drogurile."
    private const val PROFILE =
        "Un profil făcut din acestea de un program, cel mult o dată pe zi, cu câte căutări și video-uri au fost despre " +
            "lucruri grele, ca violența, armele sau drogurile. Îl vezi și tu, la fel, în Vatra, pe telefon sau în browser, " +
            "și poți răspunde."
    private const val NEW_DEVICE = "Părinții află când intri cu contul tău pe un dispozitiv nou."

    private fun seen(tier: Int): List<String> = if (tier == 1) listOf(
        "Ce video-uri vezi pe televizor și pe calculator și câte minute.",
        "Ce site-uri deschizi în browserul cu Vatra și ce a fost oprit acolo.",
        "Ce cauți pe Google sau pe alt site de căutare, în browserul cu Vatra.",
        "Ce site-uri a blocat scutul pe telefonul tău.",
        "Ce aplicații ai pe telefon și câte minute le folosești, și după ora 22:00.",
        "Dacă Vatra merge pe telefonul tău.",
        "Ce ceri cu „Cer voie”.",
        "Un rezumat făcut din acestea, cel mult o dată pe zi. Spune și câte căutări și video-uri au fost despre lucruri " +
            "grele, ca violența.",
        NEW_DEVICE,
    ) else listOf(
        "Video-urile YouTube pornite pe televizor și în browserul cu Vatra și câte minute te uiți.",
        "Ce cauți acolo și pe Google sau pe alte site-uri de căutare, ce ceri cu „Cer voie” și ce a fost oprit.",
        "Numele site-urilor deschise în browserul cu Vatra, nu și paginile citite.",
        "Site-urile blocate de scut pe telefonul tău.",
        "Ce aplicații ai pe telefon și câte minute le folosești, în total și după ora 22:00.",
        "Dacă Vatra merge pe telefonul tău și ce permisiuni îi lipsesc.",
        if (tier == 2) SUMMARY else PROFILE,
        NEW_DEVICE,
    )

    private const val YOUR_WORDS = "Ce scrii tu nu se citește."

    private fun messages(tier: Int): List<String> = if (tier == 1) listOf(
        "Telefonul caută lucruri periculoase în notificările de la mesaje.",
        "De exemplu, cineva îți cere poze, secrete, bani sau o întâlnire. Ori te amenință.",
        "Dacă un mesaj pare periculos, îl citește un program, cu câteva dinaintea lui. Restul rămâne pe telefon.",
        "Dacă e periculos, vezi un avertisment. Tutorele vede cine ți-a scris și mesajul acela.",
        YOUR_WORDS,
    ) else listOf(
        "Telefonul caută lucruri periculoase în notificările de la mesaje: cineva îți cere poze, secrete, o " +
            "întâlnire sau bani, te întreabă despre corpul tău, te amenință ori te șantajează.",
        "Dacă un mesaj pare periculos, îl citește un program, cu cel mult cinci dinaintea lui, de la același om. " +
            "Restul nu pleacă de pe telefon.",
        "Dacă programul confirmă, vezi un avertisment, iar tutorele vede aplicația, cine ți-a scris și mesajul acela.",
        YOUR_WORDS,
    )

    private fun notSeen(tier: Int): List<String> = if (tier == 1) listOf(
        "Apelurile, parolele și mesajele obișnuite.",
        "Ce faci în jocurile și aplicațiile de pe telefon.",
        "Când cauți ajutor, de exemplu la Telefonul Copilului. Nici aplicațiile de ajutor pe care le știm.",
    ) else listOf(
        "Apelurile, parolele și ce scrii pe site-uri sau în mesaje, în afară de căutări.",
        "Mesajele obișnuite pe care le primești.",
        "Ce faci în aplicațiile de pe telefon și site-urile care se deschid normal acolo.",
        "Ce se întâmplă pe televizor sau în browser cât e pornită acolo „Pauza pentru adulți”.",
        "Căutările, site-urile și video-urile prin care cauți ajutor, de exemplu Telefonul Copilului sau ce poți " +
            "face când cineva îți face rău acasă. Nu le spunem nimănui. De la video rămân doar minutele.",
        "Aplicațiile de ajutor de pe telefon, nici cu minute. Vatra poate să nu le recunoască pe toate.",
    )

    private fun decides(tier: Int): List<String> = if (tier == 1) listOf(
        "Când ceri voie, uneori răspunde un program, imediat. Alteori răspunde părintele tău.",
        "Programul citește titlurile video-urilor tale și numele aplicațiilor tale.",
        "Poate pune video-uri noi în lista ta și poate opri altele. Poate schimba și minutele sau treapta ta.",
        "Poate opri un joc care nu e pentru vârsta ta. Poți cere voie.",
        "Aplicația de telefon, mesajele SMS și setările nu se opresc.",
        "Un om mare poate schimba oricând ce a hotărât programul.",
        "Tutorele tău îi poate scrie programului câteva lucruri despre tine. Aici nu le poți citi, dar îl poți întreba.",
    ) else listOf(
        "Când ceri voie, uneori răspunde un program, imediat. Alteori răspunde un părinte.",
        "Programul citește titlurile video-urilor pe care le ceri sau le vezi și numele aplicațiilor de pe telefon.",
        "Poate adăuga sau opri video-uri și canale și poate schimba minutele sau treapta, în limitele puse de " +
            "tutorele tău.",
        "Poate opri un joc sau o aplicație care nu e pentru vârsta ta, iar tu poți cere voie. Aplicația de telefon, " +
            "mesajele SMS și setările nu se opresc.",
        "Programul poate greși. Un om poate schimba oricând ce a hotărât.",
        "Tutorele tău a scris sau poate scrie câteva lucruri despre tine, ca programul să hotărască mai bine. Aici " +
            "nu se pot citi, dar îl poți întreba.",
    )

    private const val HELP_NOW =
        "Îți arătăm imediat unde găsești ajutor. Poți suna oricând la Telefonul Copilului, 116 111, iar în pericol " +
            "la 112."
    private const val HARM_AT_HOME =
        "Dacă pare că cineva de acasă îți face rău, nu anunțăm pe nimeni de acasă. Îți arătăm doar unde găsești ajutor."

    private fun danger(tier: Int): List<String> = if (tier == 1) listOf(
        HELP_NOW,
        "Uneori află și tutorele ce fel de pericol e și ora, nu și ce ai scris tu. Pe ecran îți spunem dacă l-am " +
            "anunțat.",
        "Tutorele poate vedea și un mesaj periculos trimis de altcineva.",
        HARM_AT_HOME,
    ) else listOf(
        HELP_NOW,
        "Uneori află și tutorele: felul pericolului și ora, nu și ce ai scris tu. Pe ecran îți spunem dacă l-am anunțat.",
        "Dacă a pornit verificarea mesajelor, tutorele poate vedea și un mesaj periculos trimis de altcineva.",
        HARM_AT_HOME,
    )

    private val KEPT = listOf(
        "Ce vezi, ce cauți, ce ceri, minutele din aplicații și mesajele periculoase: 30 de zile, apoi se șterg singure.",
        "Lista aplicațiilor și ce a scris tutorele tău despre tine: până când șterge el zona copilului.",
        "Văd doar tutorii tăi: părintele sau adultul care răspunde de tine în Vatra. Ceilalți din familie nu văd.",
    )
}
