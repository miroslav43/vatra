package ro.vatra.sensors.share

import ro.vatra.core.model.Risk

/** De unde vine rezultatul arătat. */
enum class CheckOrigin {
    /** `POST /companion/check` (agenții de pe server). */
    SERVER,

    /** Serverul nu a răspuns; a verificat analizorul de pe telefon. */
    PHONE_FALLBACK,

    /** Setarea „Verific mesajele doar pe telefon” e pornită; textul nu a plecat de pe telefon. */
    PHONE_ONLY,
}

/**
 * Punctul comun prin care trece fiecare rezultat de verificare arătat omului: o dată pe partajare
 * (nu la rotirea ecranului), după ce rezultatul e gata, oricare ar fi drumul (server, rezervă, doar telefon).
 *
 * Aici se leagă contoarele locale pentru rezumatul săptămânal (adăugate separat). Primește doar
 * riscul și drumul, niciodată textul sau tiparele. „Sar peste” nu trece pe aici și nu lasă nicio urmă.
 */
object CheckEvents {

    @Suppress("UNUSED_PARAMETER")
    fun onCheckShown(risk: Risk, origin: CheckOrigin) {
        // De legat după merge: contoarele locale ale rezumatului săptămânal.
    }
}
