package ro.vatra.ui.elder

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ro.vatra.R
import ro.vatra.sensors.share.RomanianNames
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.HelpNowButton
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraDimens
import ro.vatra.ui.theme.VatraScreen

/** Peste mărimea asta a textului din Android, plăcile trec una sub alta, ca să nu se taie cuvintele. */
private const val ONE_COLUMN_FONT_SCALE = 1.3f

data class ElderHomeState(
    /** null = încă se citește; titlul apare când știm forma („Ești protejată” / „Ești protejat”). */
    val name: String?,
    val hasHelpers: Boolean = true,
    val listening: Boolean = false,
    val micDenied: Boolean = false,
    val protectionReady: Boolean = true,
)

class ElderHomeActions(
    val onHelpNow: () -> Unit,
    val onChooseHelpers: () -> Unit,
    val onListen: () -> Unit,
    val onStopListening: () -> Unit,
    val onCheckMessage: () -> Unit,
    val onCallSomeone: () -> Unit,
    val onSettings: () -> Unit,
    val onProtection: () -> Unit,
)

/** Ecranul bunicii: butonul roșu și patru plăci mari. Restul (familie, planuri, jurnal) e în Setări. */
@Composable
fun ElderHomeContent(state: ElderHomeState, actions: ElderHomeActions, notices: @Composable () -> Unit = {}) {
    // „Ești protejată” doar când chiar e: cu protecția la apeluri oprită, titlul e un simplu salut.
    val title = state.name?.let { if (state.protectionReady) RomanianNames.youAreProtected(it) else "Bună, $it" }
    VatraScreen(title = title) {
        HelpNowButton(onClick = actions.onHelpNow)
        if (!state.hasHelpers) {
            InfoCard(color = VatraColors.EmberContainer) {
                Text("Cine te ajută?", style = MaterialTheme.typography.titleLarge)
                Text("Alege pe cineva, ca cererea de ajutor să aibă cui să plece.", style = MaterialTheme.typography.bodyLarge)
                BigButton("Alege oamenii", onClick = actions.onChooseHelpers)
            }
        }
        if (state.listening) ListeningCard()
        if (state.micDenied) {
            MessageBox("Fără microfon nu pot asculta apelul. Îl poți permite din setările telefonului.", MessageKind.ERROR)
        }
        Tiles(
            listOf(
                // Același loc pornește și oprește, deci plăcile nu se mută când ascultă.
                if (state.listening) {
                    Tile("Oprește ascultarea", R.drawable.ic_hearing, actions.onStopListening, strong = true)
                } else {
                    Tile("Ascultă apelul", R.drawable.ic_hearing, actions.onListen)
                },
                Tile("Verifică un mesaj", R.drawable.ic_chat, actions.onCheckMessage),
                Tile("Sună pe cineva", R.drawable.ic_call_fill, actions.onCallSomeone),
                Tile("Setări", R.drawable.ic_settings_fill, actions.onSettings),
            ),
        )
        if (!state.protectionReady) {
            InfoCard {
                Text("Protecția la apeluri e oprită", style = MaterialTheme.typography.titleLarge)
                BigButton("Pornește protecția", onClick = actions.onProtection)
            }
        }
        // Sub plăci, ca butonul de apel să nu fie împins în jos de carduri.
        notices()
    }
}

@Composable
private fun ListeningCard() {
    InfoCard(
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text("Ascult apelul", style = MaterialTheme.typography.titleLarge)
        Text("Pune telefonul pe difuzor.", style = MaterialTheme.typography.bodyLarge)
    }
}

private class Tile(val label: String, @DrawableRes val icon: Int, val onClick: () -> Unit, val strong: Boolean = false)

@Composable
private fun Tiles(tiles: List<Tile>) {
    val columns = if (LocalDensity.current.fontScale > ONE_COLUMN_FONT_SCALE) 1 else 2
    tiles.chunked(columns).forEach { row ->
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(VatraDimens.Gap),
        ) {
            row.forEach { tile -> TileCard(tile, Modifier.weight(1f).fillMaxHeight()) }
        }
    }
}

@Composable
private fun TileCard(tile: Tile, modifier: Modifier) {
    Surface(
        onClick = tile.onClick,
        color = if (tile.strong) MaterialTheme.colorScheme.primary else VatraColors.Paper,
        contentColor = if (tile.strong) VatraColors.Paper else VatraColors.Ink,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.heightIn(min = 132.dp).semantics { role = Role.Button },
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            Icon(
                painterResource(tile.icon),
                contentDescription = null,
                tint = if (tile.strong) VatraColors.Paper else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(40.dp),
            )
            Text(tile.label, style = MaterialTheme.typography.titleMedium)
        }
    }
}
