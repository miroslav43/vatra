package ro.vatra.core.push

/**
 * Notificările zonei copilului (backend/app/kids/push.py): `data.kind` din FCM. Toate deschid „Copiii mei”.
 * Nu sunt SignalType: nu trec prin poartă și nu apar în inbox.
 */
object KidPush {
    private const val PREFIX = "KID_"

    /** „Cer voie”: poate aștepta. */
    const val REQUEST = "KID_REQUEST"

    /** Copilul poate fi în pericol: singura care sună ca o cerere de ajutor. */
    const val ALERT = "KID_ALERT"

    /** Extensia a fost scoasă din browser. */
    const val REMOVED = "KID_REMOVED"

    /** Ce a hotărât agentul familiei azi: poate aștepta. */
    const val AGENT = "KID_AGENT"

    /** Profilul săptămânii: temele grele au crescut mult. Doar pentru tutorele care a cerut-o; poate aștepta. */
    const val THEMES = "KID_THEMES"

    fun isKid(kind: String?): Boolean = kind != null && kind.startsWith(PREFIX)
}
