package ro.vatra.ui.kids

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import ro.vatra.R
import ro.vatra.app.Routes
import ro.vatra.app.tabBack
import ro.vatra.core.Session
import ro.vatra.core.model.KidDeviceKind
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.KidsResponse
import ro.vatra.core.model.PersonRef
import ro.vatra.core.model.Role
import ro.vatra.ui.theme.Avatar
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.EmptyState
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.IconTile
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.StatusPill
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraDimens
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

    KidsContent(
        kids = kids,
        isAdult = role == null || role == Role.ADULT,
        error = error,
        onBack = tabBack(nav, Routes.kids),
        onOpen = { kid -> nav.navigate(Routes.kid(kid.id)) },
        onSetup = { person -> setup = Setup(person) },
    )
}

@Composable
fun KidsContent(
    kids: KidsResponse?,
    isAdult: Boolean,
    error: String?,
    onBack: (() -> Unit)?,
    onOpen: (KidOut) -> Unit,
    onSetup: (PersonRef?) -> Unit,
) {
    VatraScreen(title = "Copiii mei", onBack = onBack) {
        if (!isAdult) {
            Text("„Copiii mei” e doar pentru adulții familiei.", style = MaterialTheme.typography.bodyLarge)
            return@VatraScreen
        }
        error?.let { MessageBox(it, MessageKind.ERROR) }
        if (kids == null) {
            if (error == null) LoadingBlock()
            return@VatraScreen
        }
        if (kids.kids.isEmpty()) {
            EmptyState(
                R.drawable.ic_face,
                "Aici hotărăști ce vede copilul",
                "Pe YouTube, pe televizor și în browser. Când îți cere voie, îi răspunzi tot de aici.",
            )
        }
        kids.kids.forEach { kid -> KidCard(kid, onOpen = { onOpen(kid) }) }
        SectionTitle(if (kids.kids.isEmpty()) "Începe cu" else "Adaugă")
        GroupedList {
            kids.claimable.forEach { person ->
                ListRow(
                    title = person.displayName,
                    detail = "Pornește zona copilului",
                    onClick = { onSetup(person) },
                    leading = { Avatar(person.displayName, person.id) },
                )
                RowDivider()
            }
            ListRow(
                title = "Un copil fără telefon",
                detail = "Doar televizorul și browserul",
                onClick = { onSetup(null) },
                leading = { IconTile(R.drawable.ic_person_add) },
            )
        }
    }
}

/** Un copil: ce așteaptă un răspuns, cât s-a uitat azi și ce nu merge. Tot cardul se apasă. */
@Composable
private fun KidCard(kid: KidOut, onOpen: () -> Unit) {
    GroupedList {
        ListRow(
            title = kid.displayName,
            detail = KidTexts.tierTitle(kid.tier),
            onClick = onOpen,
            leading = { Avatar(kid.displayName, kid.id) },
        )
        Column(
            modifier = Modifier.padding(horizontal = VatraDimens.Gap).padding(bottom = VatraDimens.Gap),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            KidWaitingPills(kid)
            WatchTime(kid)
            KidAgentTexts.card(kid)?.let { SecondaryText(it) }
            KidWarnings(kid)
        }
    }
}

/** Alertele, cererile și propunerea de treaptă, ca etichete scurte. */
@Composable
private fun KidWaitingPills(kid: KidOut) {
    if (kid.unseenAlerts == 0 && kid.openRequests == 0 && kid.tierAdvice == null) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (kid.unseenAlerts > 0) {
            StatusPill(
                KidTexts.alerts(kid.unseenAlerts).replaceFirstChar(Char::uppercase),
                MaterialTheme.colorScheme.error,
                VatraColors.DangerContainer,
                R.drawable.ic_warning,
            )
        }
        if (kid.openRequests > 0) {
            StatusPill(
                "${KidTexts.requests(kid.openRequests)} de voie".replaceFirstChar(Char::uppercase),
                VatraColors.Attention,
                VatraColors.EmberContainer,
            )
        }
        if (kid.tierAdvice != null) {
            StatusPill("O propunere de treaptă", MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer)
        }
    }
}

/** Minutele de azi; bara apare doar când există o limită. */
@Composable
internal fun WatchTime(kid: KidOut) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(KidTexts.today(kid), style = MaterialTheme.typography.bodyLarge)
        val limit = kid.dailyMinutes
        if (limit != null && limit > 0) {
            val part = (kid.minutesToday.toFloat() / limit).coerceIn(0f, 1f)
            Box(modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(VatraColors.Separator)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(part)
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(if (part >= 1f) VatraColors.Attention else MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
}

/** Ce oprește zona să meargă: copilul n-a citit informarea, nimic conectat sau un dispozitiv care nu mai răspunde. */
@Composable
internal fun KidWarnings(kid: KidOut) {
    if (!kid.noticeSeen) SecondaryText(NOTICE_WAITING)
    if (kid.devices.none { it.kind != KidDeviceKind.PHONE }) SecondaryText("Conectează un televizor sau un browser ca să înceapă.")
    kid.devices.mapNotNull(KidTexts::deviceProblem).forEach { problem ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(R.drawable.ic_error),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp),
            )
            Text(problem, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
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
                    Text(waitingFor.joinToString(" · ").replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.bodyMedium)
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
