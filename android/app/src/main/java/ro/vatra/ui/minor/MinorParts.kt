package ro.vatra.ui.minor

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraDimens

/*
 * Bucăți comune ale ecranelor minorului (MinorScreens.kt).
 */

private const val TAG = "VatraMinor"

/** Cardul scutului: starea, iar când e oprit, butonul „Pornește scutul”. */
@Composable
internal fun ShieldCard(running: Boolean, onStart: () -> Unit) {
    val container = if (running) VatraColors.Safe else VatraColors.DangerContainer
    val content = if (running) VatraColors.Paper else VatraColors.Ink
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
    ) {
        Column(
            modifier = Modifier.padding(VatraDimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(VatraDimens.Gap),
        ) {
            Text(
                text = if (running) "Scutul este activ" else "Scutul este oprit",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (running) {
                Text("Rămâne pornit și după ce închizi aplicația.", style = MaterialTheme.typography.bodyLarge)
            } else {
                Text("Pornește-l ca să fii protejat de site-urile de pariuri și pentru adulți.", style = MaterialTheme.typography.bodyLarge)
                BigButton("Pornește scutul", onClick = onStart)
            }
        }
    }
}

/** Un mesaj de eroare, citit și de TalkBack când apare. */
@Composable
internal fun ErrorCard(message: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = VatraColors.DangerContainer, contentColor = VatraColors.Ink),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier
                .padding(VatraDimens.Gap)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/** „DNS privat” cu un server anume ocolește scutul (android-facts.md, C3). */
@Composable
internal fun PrivateDnsWarning() {
    ErrorCard(
        "„DNS privat” este setat pe un anumit server, așa că scutul nu vede site-urile. " +
            "Oprește-l din Setări → Rețea și internet → DNS privat → Dezactivat.",
    )
}

@Composable
internal fun BigButton(label: String, onClick: () -> Unit, enabled: Boolean = true) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = VatraDimens.ButtonHeight),
        colors = ButtonDefaults.buttonColors(),
    ) {
        Text(label)
    }
}

@Composable
internal fun BigOutlinedButton(label: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = VatraDimens.ButtonHeight),
    ) {
        Text(label)
    }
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
