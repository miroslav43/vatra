package ro.vatra.shield

import android.content.Context
import ro.vatra.core.Session
import ro.vatra.tv.TvStore
import ro.vatra.tv.WatchQueue

/**
 * Serverul nu mai recunoaște televizorul (401): tutorele l-a deconectat sau a șters zona. Nu rămâne nimic local,
 * nici YouTube-ul închis. Se cheamă și din fundal (ShieldSyncWorker), când Vatra nu e deschisă pe ecran.
 */
internal suspend fun onSessionLost(context: Context) {
    ShieldController.stop(context)
    ShieldRules.pauseUntil(context, 0)
    WatchQueue(context).clear()
    TvStore(context).clear()
    Session.clear()
}
