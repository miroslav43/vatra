package ro.vatra.core.push

/**
 * Notificările zonei copilului și ale familiei (backend/app/kids/push.py, family/push.py): `data.kind` din FCM. Cele cu
 * „KID_” deschid „Copiii mei”, cele cu „FAMILY_” deschid „Familia mea”.
 * Nu sunt SignalType: nu trec prin poartă și nu apar în inbox.
 */
object KidPush {
    private const val PREFIX = "KID_"
    private const val FAMILY_PREFIX = "FAMILY_"

    /** „Cer voie”: poate aștepta. */
    const val REQUEST = "KID_REQUEST"

    /** Copilul poate fi în pericol: singura care sună ca o cerere de ajutor. */
    const val ALERT = "KID_ALERT"

    /** Un dispozitiv al copilului a fost scos sau a ieșit din cont. */
    const val REMOVED = "KID_REMOVED"

    /** Ce a hotărât agentul familiei azi: poate aștepta. */
    const val AGENT = "KID_AGENT"

    /** Copilul a intrat pe un dispozitiv nou. */
    const val DEVICE = "KID_DEVICE"

    /** Aplicația propune altă treaptă: poate aștepta. */
    const val TIER = "KID_TIER"

    /** Familia: mi s-a propus să fiu tutore; s-au schimbat tutorii; zona unui copil a fost ștearsă. */
    const val OFFER = "KID_OFFER"
    const val GUARDIANS = "KID_GUARDIANS"
    const val GONE = "KID_GONE"

    /** Cineva a intrat în familie, a ieșit din ea sau a primit alt rol. */
    const val JOINED = "FAMILY_JOINED"
    const val LEFT = "FAMILY_LEFT"
    const val ROLE = "FAMILY_ROLE"
    /** Profilul săptămânii: temele grele au crescut mult. Doar pentru tutorele care a cerut-o; poate aștepta. */
    const val THEMES = "KID_THEMES"

    fun isKid(kind: String?): Boolean = kind != null && kind.startsWith(PREFIX)

    fun isFamily(kind: String?): Boolean = kind != null && kind.startsWith(FAMILY_PREFIX)

    /** Textul generic, fără nume; același ca pe server (worker/fcm.py). null: nu e o notificare de aici. */
    fun body(kind: String?): String? = when (kind) {
        REQUEST -> "Cineva din familie îți cere voie"
        ALERT -> "Ai ceva important de citit în Vatra"
        REMOVED -> "O protecție s-a oprit"
        DEVICE -> "Un dispozitiv nou a intrat în familie"
        TIER -> "Vatra are o propunere pentru un copil"
        AGENT -> "Vezi ce a hotărât Vatra azi"
        THEMES -> "Profilul săptămânii are ceva de discutat"
        OFFER -> "Cineva te roagă să ai grijă de un copil"
        GUARDIANS -> "S-au schimbat tutorii unui copil"
        GONE -> "Zona unui copil a fost ștearsă"
        JOINED -> "Cineva a intrat în familie"
        LEFT -> "Cineva nu mai e în familie"
        ROLE -> "S-a schimbat un rol în familie"
        else -> if (isKid(kind)) "Vezi ce e nou la „Copiii mei”" else null
    }
}
