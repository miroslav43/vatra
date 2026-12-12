package ro.vatra.ui.minor

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import androidx.compose.runtime.Composable
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind

/*
 * Bucăți comune ale ecranelor minorului (MinorScreens.kt).
 */

private const val TAG = "VatraMinor"

/** „DNS privat” cu un server anume ocolește scutul (android-facts.md, C3). */
@Composable
internal fun PrivateDnsWarning() {
    MessageBox(
        "„DNS privat” este setat pe un anumit server, așa că scutul nu vede site-urile. " +
            "Oprește-l din Setări → Rețea și internet → DNS privat → Dezactivat.",
        MessageKind.ERROR,
    )
}

/**
 * true dacă „DNS privat” e în modul cu nume de server (`LinkProperties.getPrivateDnsServerName()` nu e
 * null). Cât scutul e pornit, aplicația e exclusă din VPN, deci vede rețeaua reală.
 */
internal fun isPrivateDnsStrict(context: Context): Boolean = try {
    val cm = context.getSystemService(ConnectivityManager::class.java)
    val network = cm?.activeNetwork
    network != null && cm.getLinkProperties(network)?.privateDnsServerName != null
} catch (e: SecurityException) {
    Log.w(TAG, "Nu pot citi setarea „DNS privat”", e)
    false
}
