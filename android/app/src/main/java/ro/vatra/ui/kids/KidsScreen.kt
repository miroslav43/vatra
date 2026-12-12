package ro.vatra.ui.kids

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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import ro.vatra.app.Routes
import ro.vatra.app.tabBack
import ro.vatra.core.Session
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.KidsResponse
import ro.vatra.core.model.PersonRef
import ro.vatra.core.model.Role
import ro.vatra.ui.theme.Avatar
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraScreen

/** Pentru cine se pornește zona: un copil nou, fără telefon ([person] null), sau un minor din familie. */
private data class Setup(val person: PersonRef?)

/**
 * „Copiii mei” (`GET /kids`), doar pentru adulți: copiii cărora le sunt tutore, cu ce așteaptă un răspuns,
 * minorii din familie fără tutore pe care îi pot prelua și „Adaugă un copil”.
 */
@Composable
fun KidsScreen(nav: NavController) {
    var role by remember { mutableStateOf<Role?>(null) }
    var kids by remember { mutableStateOf<KidsResponse?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var setup by remember { mutableStateOf<Setup?>(null) }

    LaunchedEffect(Unit) { role = Session.member()?.role }
    KidsRefresh(key = role, enabled = role == Role.ADULT) {
        when (val result = loadKids()) {
            is UiResult.Ok -> {
                kids = result.value
                error = null
            }
            is UiResult.Error -> error = result.message
        }
    }

    setup?.let { chosen ->
        BackHandler { setup = null }
        KidSetupView(
            person = chosen.person,
            onReady = { kid ->
                setup = null
                nav.navigate(Routes.kid(kid.id))
            },
            onCancel = { setup = null },
        )
        return
    }

    VatraScreen(title = "Copiii mei", onBack = tabBack(nav, Routes.kids)) {
        if (role != null && role != Role.ADULT) {
            Text("„Copiii mei” e doar pentru adulții familiei.", style = MaterialTheme.typography.bodyLarge)
            return@VatraScreen
        }
        error?.let { MessageBox(it, MessageKind.ERROR) }
        val current = kids
        if (current == null) {
            if (error == null) LoadingBlock()
            return@VatraScreen
        }
        if (current.kids.isEmpty()) {
            Text(
                "Aici hotărăști ce vede copilul pe YouTube, pe televizor și în browser, și răspunzi când îți cere voie.",
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        current.kids.forEach { kid -> KidCard(kid, onOpen = { nav.navigate(Routes.kid(kid.id)) }) }
        current.claimable.forEach { person ->
            InfoCard {
                Text(person.displayName, style = MaterialTheme.typography.titleLarge)
                Text("Nu are încă un tutore în zona copilului.", style = MaterialTheme.typography.bodyMedium)
                SecondaryButton("Pornește zona pentru ${person.displayName}", onClick = { setup = Setup(person) })
            }
        }
        SecondaryButton("Adaugă un copil fără telefon", onClick = { setup = Setup(person = null) })
    }
}

@Composable
private fun KidCard(kid: KidOut, onOpen: () -> Unit) {
    val waiting = kid.openRequests > 0 || kid.unseenAlerts > 0
    val color = when {
        kid.unseenAlerts > 0 -> VatraColors.DangerContainer
        waiting -> VatraColors.EmberContainer
        else -> VatraColors.PaperMuted
    }
    ColorCard(color) {
        Text(kid.displayName, style = MaterialTheme.typography.titleLarge)
        if (kid.unseenAlerts > 0) {
            Text("${KidTexts.alerts(kid.unseenAlerts)}: citește acum", style = MaterialTheme.typography.titleMedium)
        }
        if (kid.openRequests > 0) {
            Text("${KidTexts.requests(kid.openRequests)} de voie", style = MaterialTheme.typography.titleMedium)
        }
        if (kid.tierAdvice != null) Text("O propunere de treaptă", style = MaterialTheme.typography.bodyMedium)
        Text(KidTexts.today(kid), style = MaterialTheme.typography.bodyMedium)
        if (!kid.noticeSeen) Text(NOTICE_WAITING, style = MaterialTheme.typography.bodyMedium)
        kid.devices.mapNotNull(KidTexts::deviceProblem).forEach {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = VatraColors.Danger)
        }
        val connected = kid.devices.filter { KidTexts.deviceProblem(it) == null }
        Text(
            if (connected.isEmpty()) "Niciun dispozitiv activ" else connected.joinToString(", ") { it.label },
            style = MaterialTheme.typography.bodyMedium,
        )
        BigButton("Deschide", onClick = onOpen, color = if (waiting) VatraColors.Ember else VatraColors.Calm)
    }
}

internal const val NOTICE_WAITING =
    "Nu pornește nimic până când copilul nu citește pe ecranul lui ce vezi tu și apasă „Am înțeles”."

/**
 * Pe ecranul principal al adultului, doar când un copil așteaptă un răspuns: alertele întâi, apoi cererile de voie.
 * Restul timpului, copiii sunt în meniul de jos.
 */
@Composable
fun KidsHomeButton(nav: NavController) {
    var adult by remember { mutableStateOf(false) }
    var kids by remember { mutableStateOf<List<KidOut>>(emptyList()) }
    val available by KidsAvailability.available.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { adult = Session.member()?.role == Role.ADULT }
    KidsRefresh(key = Unit, enabled = adult && available != false) {
        (loadKids() as? UiResult.Ok)?.let { kids = it.value.kids }
    }
    if (adult) KidsWaiting(kids, onOpen = { kid -> nav.navigate(Routes.kid(kid.id)) })
}

@Composable
fun KidsWaiting(kids: List<KidOut>, onOpen: (KidOut) -> Unit) {
    val waiting = kids.filter { it.unseenAlerts > 0 || it.openRequests > 0 }.sortedByDescending { it.unseenAlerts }
    waiting.forEach { kid ->
        val alert = kid.unseenAlerts > 0
        InfoCard(color = if (alert) VatraColors.DangerContainer else VatraColors.CalmContainer) {
            val waitingFor = listOfNotNull(
                KidTexts.alerts(kid.unseenAlerts).takeIf { alert },
                "${KidTexts.requests(kid.openRequests)} de voie".takeIf { kid.openRequests > 0 },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(kid.displayName, kid.id, size = 48.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(kid.displayName, style = MaterialTheme.typography.titleLarge)
                    Text(waitingFor.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (alert) {
                BigButton("Vezi alerta", color = MaterialTheme.colorScheme.error, onClick = { onOpen(kid) })
            } else {
                BigButton("Răspunde", onClick = { onOpen(kid) })
            }
        }
    }
}
