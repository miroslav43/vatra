package ro.vatra.core

/**
 * Informarea copilului (regula 2 din docs/plans/WP-K0-copii.md), aceeași pe telefon și pe televizor, iar cuvânt cu
 * cuvânt și în `extension/pages/notice.js`. Spune tot ce se vede de pe toate dispozitivele lui, nu doar de pe cel
 * pe care citește. Când se schimbă ce se colectează, se schimbă aici, în extensie, cu [VERSION], și NOTICE_VERSION pe
 * server.
 */
object KidNotice {

    /** Versiunea textului de mai jos: pe ea o confirmă copilul, nu pe cea cerută de server. */
    const val VERSION = 3

    /** Serverul cere un text mai nou decât cel din aplicația asta: nu avem ce să-i dăm copilului să confirme. */
    fun isOutdated(wanted: Int): Boolean = wanted > VERSION

    const val UPDATE_FIRST = "Actualizează Vatra ca să continui"

    data class Section(val title: String, val lines: List<String>)

    fun sections(tier: Int): List<Section> = listOf(
        Section("Ce vede tutorele tău", seen(tier)),
        Section("Ce nu vede", notSeen(tier)),
        Section("Cine hotărăște", decides(tier)),
        Section(
            "Dacă pari în pericol",
            listOf(
                "Îți arătăm imediat unde găsești ajutor. Poți suna oricând la Telefonul Copilului, 116 111, iar în pericol la 112.",
                "Uneori află și tutorele, dar numai felul pericolului și ora, nu și ce ai scris. Pe ecran îți spunem dacă l-am anunțat.",
            ),
        ),
        Section(
            "Cât se ține și cine vede",
            listOf(
                "Ce vezi, ce cauți și ce ceri: 30 de zile, apoi se șterge singur.",
                "Ce a scris tutorele tău despre tine: până când șterge el zona copilului.",
                "Văd doar tutorii tăi: părintele sau adultul care răspunde de tine în Vatra. Ceilalți din familie nu văd.",
            ),
        ),
    )

    private fun seen(tier: Int): List<String> = when (tier) {
        1 -> listOf(
            "Ce video-uri vezi pe televizor și pe calculator și câte minute.",
            "Ce site-uri deschizi în browserul cu Vatra și ce a fost oprit acolo.",
            "Ce cauți pe Google sau pe alt site de căutare, în browserul cu Vatra.",
            "Ce site-uri a blocat scutul pe telefonul tău.",
            "Ce ceri cu „Cer voie”.",
            "Un rezumat făcut din acestea, cel mult o dată pe zi. Spune și câte căutări și video-uri au fost despre lucruri " +
                "grele, ca violența.",
        )
        2 -> listOf(
            "Video-urile YouTube pornite pe televizor și în browserul cu Vatra și câte minute te uiți.",
            "Ce cauți acolo și pe Google sau pe alte site-uri de căutare, ce ceri cu „Cer voie” și ce a fost oprit.",
            "Numele site-urilor deschise în browserul cu Vatra, nu și paginile citite.",
            "Site-urile blocate de scut pe telefonul tău.",
            "Un rezumat făcut din acestea de un program, cel mult o dată pe zi. Spune și câte căutări și video-uri au fost " +
                "despre lucruri grele, ca violența, armele sau drogurile.",
        )
        else -> listOf(
            "Video-urile YouTube pornite pe televizor și în browserul cu Vatra și câte minute te uiți.",
            "Ce cauți acolo și pe Google sau pe alte site-uri de căutare, și ce a fost oprit.",
            "Numele site-urilor deschise în browserul cu Vatra, nu și paginile citite.",
            "Site-urile blocate de scut pe telefonul tău.",
            "Un profil făcut din acestea de un program, cel mult o dată pe zi, cu câte căutări și video-uri au fost despre " +
                "lucruri grele, ca violența, armele sau drogurile. Îl vezi și tu, la fel, în Vatra, pe telefon sau în browser, " +
                "și poți răspunde.",
        )
    }

    private fun notSeen(tier: Int): List<String> {
        val everyday = if (tier == 1) {
            listOf("Mesajele, apelurile și parolele tale.")
        } else {
            listOf(
                "Mesajele, apelurile, parolele și ce scrii pe site-uri, în afară de căutări.",
                "Ce faci în alte aplicații și site-urile care se deschid normal pe telefon.",
                "Ce se întâmplă cât e pornită „Pauza pentru adulți”.",
            )
        }
        return everyday + HELP_IS_PRIVATE
    }

    private fun decides(tier: Int): List<String> = when (tier) {
        1 -> listOf(
            "Când ceri voie, uneori răspunde un program, imediat.",
            "Alteori răspunde părintele tău.",
            "Programul citește titlurile video-urilor tale.",
            "Poate pune video-uri noi în lista ta și poate opri altele.",
            "Poate schimba și minutele tale sau treapta ta.",
            "Un om mare poate schimba oricând ce a hotărât programul.",
            "Tutorele tău îi poate scrie programului câteva lucruri despre tine.",
            "Așa, programul hotărăște mai bine.",
            "Aici nu le poți citi. Poți să-l întrebi ce a scris.",
        )
        2 -> listOf(
            "Când ceri voie, uneori răspunde un program, imediat. Alteori răspunde un părinte.",
            "Programul citește titlurile video-urilor pe care le ceri sau le vezi.",
            "Poate adăuga sau opri video-uri și canale și poate schimba minutele sau treapta, în limitele puse de " +
                "tutorele tău.",
            "Programul poate greși. Un om poate schimba oricând ce a hotărât.",
            "Tutorele tău a scris sau poate scrie câteva lucruri despre tine, ca programul să hotărască mai bine. " +
                "Aici nu se pot citi, dar îl poți întreba.",
        )
        else -> listOf(
            "Când ceri voie pentru ceva oprit, uneori răspunde un program, imediat. Alteori răspunde un părinte.",
            "Programul citește titlurile video-urilor pe care le ceri sau le vezi.",
            "Poate adăuga sau opri video-uri și canale și poate schimba minutele sau treapta, în limitele puse de " +
                "tutorele tău.",
            "Programul poate greși. Un om poate schimba oricând ce a hotărât.",
            "Tutorele tău a scris sau poate scrie câteva lucruri despre tine, ca programul să hotărască mai bine. " +
                "Aici nu se pot citi, dar îl poți întreba.",
        )
    }

    private const val HELP_IS_PRIVATE =
        "Căutările în care ceri ajutor, de exemplu Telefonul Copilului sau ce poți face când cineva îți face rău " +
            "acasă. Nu le păstrăm și nu le spunem nimănui."
}
