package ro.vatra.ui.minor

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import ro.vatra.R
import ro.vatra.core.model.PhonePermissions
import ro.vatra.guard.GuardPermission
import ro.vatra.guard.GuardPermissions
import ro.vatra.guard.PhoneSyncWorker
import ro.vatra.guard.PhoneZone
import ro.vatra.shield.KidZoneInfo
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.IconTile
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.StatusPill
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraScreen

/** Ce trebuie pornit pe telefonul copilului și ce e pornit acum. */
data class PhoneSetup(val permissions: PhonePermissions, val needed: List<GuardPermission>) {
    private val on: Int get() = needed.count { isOn(it) }
    val complete: Boolean get() = on == needed.size
    val summary: String get() = "$on din ${needed.size} pornite"

    fun isOn(permission: GuardPermission): Boolean = GuardPermissions.isOn(permissions, permission)
}

/**
 * Starea protecției telefonului, recitită la fiecare întoarcere în Vatra: permisiunile se schimbă doar din setări. null
 * fără zona pornită sau cu informarea necitită. O schimbare pleacă imediat și la tutore.
 */
@Composable
internal fun rememberPhoneSetup(zone: KidZoneInfo?): PhoneSetup? {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rulesFlow = remember(context) { PhoneZone.observe(context) }
    val rules by rulesFlow.collectAsStateWithLifecycle(initialValue = null)
    var permissions by remember { mutableStateOf<PhonePermissions?>(null) }
    val open = zone?.noticeSeen == true

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val before = permissions
        val now = GuardPermissions.snapshot(context)
        permissions = now
        if (open && before != null && before != now) PhoneSyncWorker.now(context)
        scope.launch { PhoneZone.refresh(context) }
    }
    val current = permissions
    if (!open || current == null) return null
    return PhoneSetup(current, GuardPermissions.needed(rules?.messagesEnabled == true, rules?.searchEnabled == true))
}

/** Pe ecranul principal, cât mai e ceva de pornit. Se poate amâna oricât. */
@Composable
internal fun PhoneSetupCard(setup: PhoneSetup, onOpen: () -> Unit) {
    InfoCard(color = VatraColors.EmberContainer) {
        Text("Protecția telefonului: ${setup.summary}", style = MaterialTheme.typography.titleMedium)
        SecondaryButton("Vezi ce mai e de pornit", onClick = onOpen)
    }
}

/**
 * Permisiunile telefonului copilului, pe rând: de ce e nevoie de fiecare și butonul spre pagina ei din setări. Nimic nu
 * se blochează dacă rămân oprite; tutorele vede doar care lipsesc.
 */
@Composable
internal fun PhoneSetupScreen(setup: PhoneSetup, onBack: () -> Unit) {
    val context = LocalContext.current
    var opened by rememberSaveable { mutableStateOf<GuardPermission?>(null) }
    var returned by rememberSaveable { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    BackHandler(onBack = onBack)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { returned = true }

    PhoneSetupContent(
        setup = setup,
        stuck = opened.takeIf { returned && GuardPermissions.mayBeRestricted },
        failed = failed,
        onTurnOn = { permission ->
            opened = permission
            returned = false
            failed = !GuardPermissions.open(context, permission)
        },
        onOpenAppPage = { failed = !GuardPermissions.openAppPage(context) },
        onBack = onBack,
    )
}

/** [stuck]: permisiunea încercată ultima dată; dacă tot lipsește, explicăm „setările restricționate”. */
@Composable
internal fun PhoneSetupContent(
    setup: PhoneSetup,
    stuck: GuardPermission?,
    failed: Boolean,
    onTurnOn: (GuardPermission) -> Unit,
    onOpenAppPage: () -> Unit,
    onBack: () -> Unit,
) {
    VatraScreen(title = "Protecția telefonului", onBack = onBack) {
        Text(
            "Fiecare pas deschide o pagină din setările telefonului, iar acolo pornești tu. Le poți face pe rând, când " +
                "vrei. Tutorele tău vede doar care sunt pornite.",
            style = MaterialTheme.typography.bodyLarge,
        )
        if (setup.complete) MessageBox("Totul e pornit. Mulțumim!", MessageKind.SUCCESS)
        if (failed) MessageBox("Nu pot deschide pagina. Caută „Vatra” în setările telefonului.", MessageKind.ERROR)
        val next = setup.needed.firstOrNull { !setup.isOn(it) }
        setup.needed.forEach { permission ->
            StepCard(step = stepOf(permission), isOn = setup.isOn(permission)) {
                if (permission == stuck) RestrictedHelp(onOpenAppPage)
                if (permission == next) {
                    BigButton("Pornește", onClick = { onTurnOn(permission) })
                } else {
                    SecondaryButton("Pornește", onClick = { onTurnOn(permission) })
                }
            }
        }
        if (!setup.complete) SmallLink("Mai târziu", onClick = onBack)
    }
}

/** [missing]: ce apare sub explicație cât timp permisiunea e oprită. */
@Composable
private fun StepCard(step: Step, isOn: Boolean, missing: @Composable () -> Unit) {
    InfoCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IconTile(step.icon)
            Text(step.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        }
        if (isOn) StatusPill("Pornit", VatraColors.Safe, VatraColors.SafeContainer, R.drawable.ic_check_circle)
        Text(step.why, style = MaterialTheme.typography.bodyLarge)
        if (!isOn) {
            SecondaryText(step.how)
            missing()
        }
    }
}

@Composable
private fun RestrictedHelp(onOpenAppPage: () -> Unit) {
    MessageBox(
        "Nu a mers? Poate telefonul ține pagina aceasta încuiată. Deschide Setări → Aplicații → Vatra → cele trei " +
            "puncte → „Permite setări restricționate”. Apoi încearcă din nou.",
    )
    SmallLink("Deschide pagina Vatra din setări", onClick = onOpenAppPage)
}

private class Step(@DrawableRes val icon: Int, val title: String, val why: String, val how: String)

private fun stepOf(permission: GuardPermission): Step = when (permission) {
    GuardPermission.USAGE -> Step(
        icon = R.drawable.ic_history,
        title = "Ca să țină minte cât folosești aplicațiile",
        why = "Vatra vede ce aplicație e deschisă și câte minute. Nu vede ce faci în ea.",
        how = "Caută Vatra în listă și pornește „Permite accesul la utilizare”.",
    )
    GuardPermission.OVERLAY -> Step(
        icon = R.drawable.ic_block,
        title = "Ca să poată opri un joc",
        why = "Dacă un joc sau o aplicație e oprită, Vatra arată un ecran peste ea. De acolo poți cere voie.",
        how = "Caută Vatra în listă și pornește „Afișare peste alte aplicații”.",
    )
    GuardPermission.MESSAGES -> Step(
        icon = R.drawable.ic_chat,
        title = "Ca să recunoască mesajele periculoase",
        why = "Telefonul caută lucruri periculoase în notificările de la mesaje. Dacă un mesaj pare periculos, îl " +
            "citește un program, cu cel mult cinci dinaintea lui. Ce scrii tu nu se citește.",
        how = "Caută Vatra în listă și pornește accesul la notificări.",
    )
    GuardPermission.SEARCH -> Step(
        icon = R.drawable.ic_globe,
        title = "Ca să țină minte ce cauți în Chrome",
        why = "Vatra citește adresa și titlul paginii din Chrome, ca să afle ce ai căutat. Căutările le poate vedea și " +
            "tutorele tău. Nu citește parole, mesaje sau ce scrii în pagini.",
        how = "Caută „Vatra: căutările din Chrome” în listă și pornește serviciul.",
    )
}
