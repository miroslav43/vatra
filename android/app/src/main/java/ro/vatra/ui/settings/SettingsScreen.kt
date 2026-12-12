package ro.vatra.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import ro.vatra.R
import ro.vatra.app.Routes
import ro.vatra.app.onboarding.ProtectionSetup
import ro.vatra.app.tabBack
import ro.vatra.core.Session
import ro.vatra.core.model.Role
import ro.vatra.ui.minor.rememberKidZone
import ro.vatra.ui.theme.Avatar
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.LocalVatraStyle
import ro.vatra.ui.theme.MenuRow
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraScreen

/** Cine ține telefonul, cum apare sus în Setări. */
data class SettingsProfile(val id: String, val name: String, val family: String?)

/** Setări: tot ce se schimbă rar, într-un singur loc. Ce apare depinde de rol. */
@Composable
fun SettingsScreen(nav: NavController) {
    var profile by remember { mutableStateOf<SettingsProfile?>(null) }
    var showProtection by rememberSaveable { mutableStateOf(false) }
    val zone = rememberKidZone()
    val needsAccount = rememberNeedsAccount()

    LaunchedEffect(Unit) {
        profile = Session.member()?.let { SettingsProfile(it.id, it.displayName, Session.family()?.name) }
    }
    if (showProtection) {
        BackHandler { showProtection = false }
        ProtectionSetup(onFinished = { showProtection = false })
        return
    }
    SettingsContent(
        profile = profile,
        hasKidZone = zone != null,
        onBack = tabBack(nav, Routes.settings),
        onOpen = { route -> nav.navigate(route) },
        onProtection = { showProtection = true },
        needsAccount = needsAccount,
    )
}

@Composable
fun SettingsContent(
    profile: SettingsProfile?,
    hasKidZone: Boolean,
    onBack: (() -> Unit)?,
    onOpen: (String) -> Unit,
    onProtection: () -> Unit,
    needsAccount: Boolean = false,
) {
    val role = LocalVatraStyle.current.role
    VatraScreen(title = "Setări", onBack = onBack) {
        profile?.let { ProfileCard(it) }
        if (needsAccount) AccountReminderCard(onOpen = { onOpen(Routes.account) })
        SectionTitle("Ajutor")
        GroupedList {
            MenuRow("Oamenii mei de sprijin", R.drawable.ic_favorite, { onOpen(Routes.helpers) }, tint = VatraColors.Danger)
            RowDivider()
            MenuRow("Ore de liniște", R.drawable.ic_bedtime, { onOpen(Routes.availability) }, tint = VatraColors.AccentMinor)
            if (role == Role.ELDER) {
                RowDivider()
                MenuRow("Protecția la apeluri", R.drawable.ic_shield, onProtection, tint = VatraColors.Safe)
            }
            if (role == Role.MINOR) {
                RowDivider()
                MenuRow("Scutul și pe laptop", R.drawable.ic_computer, { onOpen(Routes.familyDns) }, tint = VatraColors.Safe)
            }
        }
        if (role != Role.MINOR) {
            SectionTitle("Familie")
            GroupedList {
                MenuRow("Familia mea", R.drawable.ic_group, { onOpen(Routes.family) })
                if (role == Role.ELDER) {
                    RowDivider()
                    MenuRow("Planurile noastre", R.drawable.ic_event, { onOpen(Routes.plans) }, tint = VatraColors.Attention)
                }
            }
        }
        SectionTitle("Cont")
        GroupedList {
            MenuRow(
                "Contul meu",
                R.drawable.ic_lock,
                { onOpen(Routes.account) },
                detail = if (role == Role.MINOR) "Cu ce nume intri" else "Nume de utilizator, parolă, dispozitive",
            )
        }
        SectionTitle("Confidențialitate")
        GroupedList {
            MenuRow("Ce se trimite despre mine", R.drawable.ic_lock, { onOpen(Routes.consents) }, tint = VatraColors.InkSecondary)
            RowDivider()
            MenuRow("Jurnal", R.drawable.ic_history, { onOpen(Routes.journal) }, tint = VatraColors.InkSecondary)
            if (hasKidZone) {
                RowDivider()
                MenuRow("Ce știe Vatra despre mine", R.drawable.ic_visibility, { onOpen(Routes.kidAbout) }, tint = VatraColors.InkSecondary)
            }
        }
    }
}

@Composable
private fun ProfileCard(profile: SettingsProfile) {
    InfoCard {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(profile.name, profile.id, size = 56.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(profile.name, style = MaterialTheme.typography.titleLarge)
                profile.family?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
