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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import ro.vatra.R
import ro.vatra.app.Routes
import ro.vatra.app.tabBack
import ro.vatra.core.Session
import ro.vatra.core.model.GuardianOfferOut
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.KidsResponse
import ro.vatra.core.model.PersonRef
import ro.vatra.core.model.Role
import ro.vatra.core.net.accountCall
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
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraScreen

/** Pentru cine se pornește zona: un copil nou ([person] null) sau un minor din familie. */
private data class Setup(val person: PersonRef?)

/**
 * „Copiii mei” (`GET /kids`), doar pentru adulți: propunerile de a fi tutore, copiii cărora le sunt tutore, cu ce
 * așteaptă un răspuns, minorii fără tutore și „Adaugă un copil”.
 *
 * Cu [openSingle] (din notificare), după prima încărcare se deschide direct copilul care are ceva de văzut, dacă
 * e unul singur, sau singurul copil ([singleToOpen]). O singură dată: „înapoi” de la copil duce la listă.
 */
@Composable
fun KidsScreen(nav: NavController, openSingle: Boolean = false) {
    var role by remember { mutableStateOf<Role?>(null) }
    var kids by remember { mutableStateOf<KidsResponse?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var setup by remember { mutableStateOf<Setup?>(null) }
    var opened by rememberSaveable { mutableStateOf(false) }

    val reload: suspend () -> Unit = {
        when (val result = loadKids()) {
            is UiResult.Ok -> {
                kids = result.value
                error = null
            }
            is UiResult.Error -> error = result.message
        }
    }
    LaunchedEffect(Unit) { role = Session.member()?.role }
    KidsRefresh(key = role, enabled = role == Role.ADULT, block = reload)
    val actions = rememberKidActions(reload)

    LaunchedEffect(kids) {
        val loaded = kids ?: return@LaunchedEffect
        if (openSingle && !opened) {
            opened = true
            loaded.singleToOpen()?.let { nav.navigate(Routes.kid(it.id)) }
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
        actions = actions,
        onOffer = { offer, accept -> answerOffer(actions, offer, accept) },
    )
}

/** Acceptă sau refuză propunerea de a fi tutore; ecranul se reîncarcă după. */
private fun answerOffer(actions: KidActions, offer: GuardianOfferOut, accept: Boolean) {
    val id = offer.kid.id
    if (accept) {
        actions.run(KidOfferTexts.accepted(offer.kid.displayName), {
            accountCall("propunerea") { acceptGuardianOffer(id) }
        })
    } else {
        actions.run(KidOfferTexts.DECLINED, { accountCall("propunerea") { declineGuardianOffer(id) } })
    }
}

@Composable
fun KidsContent(
    kids: KidsResponse?,
    isAdult: Boolean,
    error: String?,
    onBack: (() -> Unit)?,
    onOpen: (KidOut) -> Unit,
    onSetup: (PersonRef?) -> Unit,
    actions: KidActions,
    onOffer: (GuardianOfferOut, Boolean) -> Unit,
) {
    VatraScreen(title = "Copiii mei", onBack = onBack) {
        if (!isAdult) {
            Text("„Copiii mei” e doar pentru adulții familiei.", style = MaterialTheme.typography.bodyLarge)
            return@VatraScreen
        }
        error?.let { MessageBox(it, MessageKind.ERROR) }
        ActionMessages(actions)
        if (kids == null) {
            if (error == null) LoadingBlock()
            return@VatraScreen
        }
        kids.offers.forEach { offer -> GuardianOfferCard(offer, actions.busy) { accept -> onOffer(offer, accept) } }
        if (kids.kids.isEmpty() && kids.offers.isEmpty()) {
            EmptyState(
                R.drawable.ic_face,
                "Aici hotărăști ce vede copilul",
                "Pe YouTube, pe televizor și în browser. Când îți cere voie, îi răspunzi tot de aici.",
            )
        }
        kids.kids.forEach { kid -> KidCard(kid, onOpen = { onOpen(kid) }) }
        UnclaimedKids(kids.unclaimed, kids.claimsBy)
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
                title = "Adaugă un copil",
                detail = "Cu telefon sau fără",
                onClick = { onSetup(null) },
                leading = { IconTile(R.drawable.ic_person_add) },
            )
        }
    }
}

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
