package ro.vatra.app

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import ro.vatra.R
import ro.vatra.core.model.Role
import ro.vatra.ui.theme.VatraColors

/*
 * Meniul de jos. Bunica nu are: la ea totul pornește dintr-un singur ecran. Fără cifre sau puncte roșii pe
 * file (principiul 9); ce cere un răspuns apare pe „Acasă”.
 */

/** O filă: ruta ei e una din [Routes], deci notificările care deschid ruta ajung direct în filă. */
data class Tab(val route: String, val label: String, @DrawableRes val icon: Int, @DrawableRes val selectedIcon: Int)

private val Plans = Tab(Routes.plans, "Planuri", R.drawable.ic_event, R.drawable.ic_event_fill)
private val Settings = Tab(Routes.settings, "Setări", R.drawable.ic_settings, R.drawable.ic_settings_fill)

/** @param kidsAvailable serverul are zona copilului (vezi KidsAvailability). */
fun tabsFor(role: Role, kidsAvailable: Boolean): List<Tab> = when (role) {
    Role.ELDER -> emptyList()
    Role.MINOR -> listOf(
        Tab(Routes.minorHome, "Scut", R.drawable.ic_shield, R.drawable.ic_shield_fill),
        Tab(Routes.family, "Familia", R.drawable.ic_group, R.drawable.ic_group_fill),
        Plans,
        Settings,
    )
    Role.ADULT -> listOfNotNull(
        Tab(Routes.helperInbox, "Acasă", R.drawable.ic_home, R.drawable.ic_home_fill),
        Tab(Routes.kids, "Copii", R.drawable.ic_face, R.drawable.ic_face_fill).takeIf { kidsAvailable },
        Plans,
        Settings,
    )
}

/** Rutele care sunt acum file; ecranele lor nu arată „Înapoi”. */
val LocalTabRoutes = staticCompositionLocalOf<Set<String>> { emptySet() }

/** „Înapoi” pentru un ecran care poate fi și filă, și pagină deschisă din altă parte. */
@Composable
fun tabBack(nav: NavController, route: String): (() -> Unit)? =
    if (route in LocalTabRoutes.current) null else ({ nav.popBackStack() })

/** Schimbă fila, păstrând starea fiecăreia; „Înapoi” din orice filă duce la prima. */
fun openTab(nav: NavController, tabs: List<Tab>, tab: Tab) {
    nav.navigate(tab.route) {
        popUpTo(tabs.first().route) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
fun BottomBar(tabs: List<Tab>, currentRoute: String?, onSelect: (Tab) -> Unit) {
    Surface(color = VatraColors.Paper) {
        Column {
            HorizontalDivider(color = VatraColors.Separator)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .selectableGroup()
                    .heightIn(min = 60.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEach { tab -> BarItem(tab, tab.route == currentRoute, Modifier.weight(1f)) { onSelect(tab) } }
            }
        }
    }
}

@Composable
private fun BarItem(tab: Tab, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = modifier
            .selectable(selected = selected, role = SemanticsRole.Tab, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            painterResource(if (selected) tab.selectedIcon else tab.icon),
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(26.dp),
        )
        Text(
            tab.label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
