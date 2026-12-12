package ro.vatra.tv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ro.vatra.core.model.HelpCard
import ro.vatra.core.model.KidPolicy
import java.time.Instant

/* Ecranele care țin loc de listă: ajutorul, „Gata pe azi” și „Pauză pentru adulți”. */

/** Pe tot ecranul, imediat. Despre familie spune ceva doar dacă un tutore chiar a fost anunțat. */
@Composable
fun HelpScreen(card: HelpCard, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    TvReadScreen(
        title = card.title,
        buttons = { first -> TvButton("Închide", onClose, first, primary = true) },
    ) {
        Text(card.text, style = MaterialTheme.typography.bodyLarge)
        card.lines.forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(line.number, style = MaterialTheme.typography.headlineLarge, color = TvColors.Focus)
                Text(line.name, style = MaterialTheme.typography.headlineSmall)
            }
        }
        if (card.guardianTold) {
            Text(
                "Am anunțat și un adult care are grijă de tine.",
                style = MaterialTheme.typography.bodyLarge,
                color = TvColors.TextSoft,
            )
        }
    }
}

@Composable
fun LimitScreen(vm: TvViewModel, policy: KidPolicy) {
    val first = remember { FocusRequester() }
    FocusOnStart(first)
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = TvDimens.SideMargin, vertical = TvDimens.TopMargin),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Gata pe azi, ${policy.displayName}!", style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
        Text(
            "Ai văzut cele ${TvTexts.minutes(policy.dailyMinutes ?: 0)} de azi. Mâine e o zi nouă.",
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(TvDimens.Gap)) {
            if (policy.hasPin) {
                TvButton("Pauză pentru adulți", { vm.open(TvPage.Pin) }, Modifier.focusRequester(first))
            }
            // Fără PIN, „Ajutor” e singurul buton: el ține focusul.
            TvButton("Ajutor", vm::openHelp, if (policy.hasPin) Modifier else Modifier.focusRequester(first))
        }
        TvNote(vm.note)
    }
}

/** Cât ține pauza, Vatra nu aplică nimic și nu trimite nimic; restul televizorului e liber. */
@Composable
fun PausedScreen(vm: TvViewModel, until: Instant) {
    TvReadScreen(
        title = "Pauză pentru adulți până la ${TvTexts.hour(until)}",
        buttons = { first ->
            TvButton("Oprește pauza", vm::endPause, first, primary = true)
            TvButton("Ajutor", vm::openHelp)
        },
    ) {
        Text(
            "YouTube-ul obișnuit merge pe acest televizor, iar Vatra nu notează nimic. Apasă „Acasă” pe telecomandă " +
                "ca să ieși de aici.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            "Pauza se termină singură. Dacă predai telecomanda mai devreme, oprește-o de aici.",
            style = MaterialTheme.typography.bodyLarge,
            color = TvColors.TextSoft,
        )
        TvNote(vm.note)
    }
}

/**
 * PIN-ul se scrie cu săgețile, pe tastele de pe ecran, sau cu cifrele telecomenzii, dacă le are. Același ecran
 * merge pentru pauză și pentru „Nu acum” de la scut: [onSubmit] primește PIN-ul și ce să facă la un PIN greșit.
 */
@Composable
fun PinScreen(
    title: String,
    text: String,
    note: String?,
    busy: Boolean,
    onSubmit: (pin: String, onWrong: () -> Unit) -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    val first = remember { FocusRequester() }
    FocusOnStart(first)
    val add: (Char) -> Unit = { digit -> if (pin.length < PIN_MAX && !busy) pin += digit }
    val submit = { if (pin.length >= PIN_MIN) onSubmit(pin, { pin = "" }) }
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = TvDimens.SideMargin, vertical = TvDimens.TopMargin)
            .onPreviewKeyEvent { event ->
                val digit = digitOf(event.nativeKeyEvent.keyCode) ?: return@onPreviewKeyEvent false
                if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN && event.nativeKeyEvent.repeatCount == 0) add(digit)
                true
            },
        horizontalArrangement = Arrangement.spacedBy(48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TvDimens.Gap)) {
            Text(title, style = MaterialTheme.typography.headlineLarge)
            Text(text, style = MaterialTheme.typography.bodyLarge)
            Text(
                if (pin.isEmpty()) "PIN din 4–8 cifre" else "●".repeat(pin.length),
                style = MaterialTheme.typography.headlineLarge,
                color = if (pin.isEmpty()) TvColors.TextSoft else TvColors.Text,
            )
            TvNote(note)
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf("123", "456", "789").forEachIndexed { index, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { digit ->
                        val focus = if (index == 0 && digit == '1') Modifier.focusRequester(first) else Modifier
                        TvButton("$digit", { add(digit) }, focus.width(KEY_WIDTH))
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton("Șterge", { pin = pin.dropLast(1) }, Modifier.width(KEY_WIDTH))
                TvButton("0", { add('0') }, Modifier.width(KEY_WIDTH))
                TvButton("Gata", submit, Modifier.width(KEY_WIDTH), primary = true)
            }
        }
    }
}

private fun digitOf(keyCode: Int): Char? = when (keyCode) {
    in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> '0' + (keyCode - KeyEvent.KEYCODE_0)
    in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> '0' + (keyCode - KeyEvent.KEYCODE_NUMPAD_0)
    else -> null
}

private const val PIN_MIN = 4
private const val PIN_MAX = 8
private val KEY_WIDTH = 128.dp
