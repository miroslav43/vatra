package ro.vatra.guard.messages

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.serialization.SerializationException
import ro.vatra.R
import ro.vatra.core.model.HelpCard
import ro.vatra.core.model.Role
import ro.vatra.core.net.Net
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.HeroIcon
import ro.vatra.ui.theme.MenuRow
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.NO_DIALER_MESSAGE
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.ScreenTitle
import ro.vatra.ui.theme.VatraScreen
import ro.vatra.ui.theme.VatraTheme
import ro.vatra.ui.theme.openDialer

/**
 * Avertismentul copilului după un mesaj periculos, pe tot ecranul. Cardul vine de la server, prin intent, și nu se
 * salvează nicăieri pe telefon; fără card, ecranul se închide singur.
 *
 * Nu se închide când copilul pleacă din el: poate tocmai sună la 116 111 și vrea să revină.
 */
class WarningActivity : ComponentActivity() {

    private var card by mutableStateOf<HelpCard?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        card = read(intent)
        if (card == null) {
            finish()
            return
        }
        onShown()
        setContent {
            VatraTheme(Role.MINOR) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                        card?.let { WarningScreen(it, onClose = ::finishAndRemoveTask) }
                    }
                }
            }
        }
    }

    /** Un avertisment nou, cu cel vechi încă pe ecran: îl arată pe cel nou. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val next = read(intent) ?: return
        setIntent(intent)
        card = next
        onShown()
    }

    private fun onShown() {
        openedAt = SystemClock.elapsedRealtime()
        WarningNotice.cancel(this)
    }

    private fun read(intent: Intent?): HelpCard? {
        val raw = intent?.getStringExtra(EXTRA_CARD) ?: return null
        return try {
            Net.json.decodeFromString(HelpCard.serializer(), raw)
        } catch (e: SerializationException) {
            Log.e(TAG, "Cardul de ajutor nu poate fi citit (${e.javaClass.simpleName})")
            null
        }
    }

    companion object {
        private const val TAG = "VatraMessages"
        private const val EXTRA_CARD = "ro.vatra.guard.card"

        /** Când s-a arătat ultimul card (`elapsedRealtime`): [WarningNotice] află așa dacă ecranul chiar a apărut. */
        @Volatile
        internal var openedAt = 0L
            private set

        internal fun intentFor(context: Context, card: HelpCard): Intent =
            Intent(context, WarningActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA_CARD, Net.json.encodeToString(HelpCard.serializer(), card))
    }
}

/** Textul e al serverului, întreg: doar el știe dacă un tutore chiar a fost anunțat, deci aici nu se adaugă nimic. */
@Composable
internal fun WarningScreen(card: HelpCard, onClose: () -> Unit) {
    val context = LocalContext.current
    var noDialer by remember { mutableStateOf(false) }
    VatraScreen(title = null) {
        HeroIcon(R.drawable.ic_favorite)
        ScreenTitle(card.title)
        Text(card.text, style = MaterialTheme.typography.bodyLarge)
        if (card.lines.isNotEmpty()) {
            GroupedList {
                card.lines.forEachIndexed { index, line ->
                    if (index > 0) RowDivider()
                    MenuRow(
                        title = "Sună la ${line.number}",
                        detail = line.name,
                        icon = R.drawable.ic_call_fill,
                        onClick = { noDialer = !openDialer(context, line.number.filter { it.isDigit() || it == '+' }) },
                    )
                }
            }
        }
        if (noDialer) MessageBox(NO_DIALER_MESSAGE, MessageKind.ERROR)
        BigButton("Am înțeles", onClick = onClose)
    }
}
