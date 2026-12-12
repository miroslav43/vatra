package ro.vatra.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context

/**
 * Canalele de notificare. ID-urile sunt stabile: le folosesc FCM (meta-data default_notification_channel_id),
 * VatraMessagingService, ShieldVpnService și CallListenService.
 */
object NotificationChannels {
    /** Cereri de ajutor: importanță mare (sunet, apare peste ecran). */
    const val HELP = "help"

    /** Scutul activ: notificare permanentă, discretă. */
    const val SHIELD = "shield"

    /** Ascultarea apelului: notificare vizibilă cât timp microfonul e folosit. */
    const val LISTENING = "listening"

    /** Zona copilului („cer voie”, extensia scoasă): se vede, dar nu sună ca o cerere de ajutor. */
    const val KIDS = "kids"

    /** Telefonul copilului: un mesaj primit pare periculos (WP-K2). Vezi [createWarning]. */
    const val WARNING = "kid_warning"

    fun createAll(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channels = listOf(
            NotificationChannel(HELP, "Cereri de ajutor", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Când cineva din familie are nevoie de tine."
            },
            NotificationChannel(SHIELD, "Scutul", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Arată că scutul este pornit și ce a blocat."
                setShowBadge(false)
            },
            NotificationChannel(LISTENING, "Ascultarea apelului", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Arată că Vatra ascultă apelul pus pe difuzor."
                setShowBadge(false)
            },
            NotificationChannel(KIDS, "Copiii mei", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Când copilul îți cere voie, când Vatra a hotărât ceva în locul tău sau o protecție a fost scoasă."
                setSound(null, null)
            },
        )
        manager.createNotificationChannels(channels)
    }

    /**
     * Canalul avertismentelor pentru copil. Nu e în [createAll]: pe telefonul unui adult nu se verifică niciun mesaj,
     * deci nici setările lui nu trebuie să spună altceva. Chemat din nou, nu schimbă nimic.
     */
    fun createWarning(context: Context) {
        val channel = NotificationChannel(WARNING, "Avertismente pentru tine", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Când un mesaj primit pare periculos."
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }
}
