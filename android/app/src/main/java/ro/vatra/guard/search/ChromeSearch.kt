package ro.vatra.guard.search

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import android.view.accessibility.AccessibilityManager
import ro.vatra.BuildConfig
import ro.vatra.core.Session
import ro.vatra.guard.PhoneZone
import ro.vatra.shield.KidZone

/**
 * Când are voie telefonul să citească ce se caută în Chrome (docs/plans/WP-K2-telefon.md, „Căutările din Chrome”).
 *
 * [ChromeSearchService] e oprit în manifest, deci pe telefonul unui adult nu apare în setări. Îl face vizibil doar
 * răspunsul serverului, pentru un copil, iar de pornit îl pornește omul, din setările de accesibilitate.
 */
object ChromeSearch {
    private const val TAG = "VatraSearch"

    /** Serviciul apare în setări. Chemată din nou, nu schimbă nimic. */
    fun offer(context: Context) = setComponent(context, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)

    /**
     * Telefonul nu mai e al unui copil: serviciul dispare din setări. Doar atunci, nu și în „Pauză pentru adulți”: Android
     * uită permisiunea unui serviciu scos, iar în pauză ajunge [mayRead].
     */
    fun remove(context: Context) = setComponent(context, PackageManager.COMPONENT_ENABLED_STATE_DISABLED)

    /** Pornit de om din setări, chiar serviciul acesta, nu cel pentru apeluri. */
    fun hasAccess(context: Context): Boolean {
        if (BuildConfig.TV) return false
        val manager = context.getSystemService(AccessibilityManager::class.java) ?: return false
        val mine = component(context)
        return manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any {
            val service = it.resolveInfo?.serviceInfo
            service?.packageName == mine.packageName && service?.name == mine.className
        }
    }

    /** Are voie Vatra să citească acum o căutare? Orice „nu știm” înseamnă nu. */
    internal suspend fun mayRead(context: Context): Boolean =
        Session.member()?.isMinor == true &&
            KidZone.current(context)?.noticeSeen == true &&
            PhoneZone.current(context)?.searchEnabled == true

    private fun setComponent(context: Context, wanted: Int) {
        if (BuildConfig.TV) return // serviciul e scos din manifestul televizorului
        val app = context.applicationContext
        val service = component(app)
        try {
            val now = app.packageManager.getComponentEnabledSetting(service)
            // „Implicit” înseamnă ca în manifest, adică oprit.
            val off = now != PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            val already = now == wanted || (off && wanted == PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
            if (!already) app.packageManager.setComponentEnabledSetting(service, wanted, PackageManager.DONT_KILL_APP)
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "Serviciul pentru Chrome lipsește din aplicație (${e.javaClass.simpleName})")
        } catch (e: SecurityException) {
            Log.e(TAG, "Telefonul nu lasă schimbarea serviciului pentru Chrome (${e.javaClass.simpleName})")
        }
    }

    private fun component(context: Context) = ComponentName(context, ChromeSearchService::class.java)
}
