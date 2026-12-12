package ro.vatra.ui.elder

import androidx.navigation.NavController
import java.util.concurrent.atomic.AtomicBoolean
import ro.vatra.app.Routes

/**
 * Singurul drum care pornește o cerere „Ajutor acum”: apăsarea butonului din aplicație.
 *
 * Butonul armează un semnal din proces, iar [HelpNowScreen] îl consumă o singură dată. Dacă ecranul
 * e deschis pe alt drum (un intent din afară, o legătură de navigare), contactele apar, dar cererea
 * pleacă doar după o apăsare explicită pe „Trimite cererea”.
 */
object HelpNowLauncher {
    private val armed = AtomicBoolean(false)

    /** Din handler-ul de click al butonului „Ajutor acum”. */
    fun open(nav: NavController) {
        armed.set(true)
        nav.navigate(Routes.helpNow) { launchSingleTop = true }
    }

    /** true o singură dată după [open]. */
    internal fun consume(): Boolean = armed.getAndSet(false)
}
