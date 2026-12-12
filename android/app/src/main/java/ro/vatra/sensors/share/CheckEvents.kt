package ro.vatra.sensors.share

import android.content.Context
import ro.vatra.core.connection.WeeklyCounters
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
 * Aici se numără, pe telefon, pentru rezumatul săptămânal (ALL_GOOD): o verificare și, dacă riscul nu e
 * „none”, o avertizare. Primește doar riscul și drumul, niciodată textul sau tiparele. „Sar peste” nu
 * trece pe aici și nu lasă nicio urmă.
 */
object CheckEvents {

    @Suppress("UNUSED_PARAMETER") // drumul nu schimbă numărătoarea; rămâne pentru cine are nevoie de el
    fun onCheckShown(context: Context, risk: Risk, origin: CheckOrigin) {
        WeeklyCounters.record(context, WeeklyCounters.Counter.MESSAGES_CHECKED)
        if (risk != Risk.NONE) WeeklyCounters.record(context, WeeklyCounters.Counter.WARNINGS)
    }
}
