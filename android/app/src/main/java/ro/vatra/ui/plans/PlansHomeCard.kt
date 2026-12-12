package ro.vatra.ui.plans

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation.NavController
import kotlinx.coroutines.launch
import ro.vatra.R
import ro.vatra.app.Routes
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.MenuRow
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraColors

/**
 * Cardul discret de pe ecranul principal al fiecărui rol: apare DOAR când există o propunere primită
 * sau o întrebare „A ajutat?” datorată. Fără insigne, fără contoare, fără notificări; se verifică doar
 * când ecranul revine în față (principiul 9). O eroare de rețea nu arată nimic aici (se vede în listă).
 */
@Composable
fun PlansHomeCard(nav: NavController) {
    val scope = rememberCoroutineScope()
    var nudge by remember { mutableStateOf<String?>(null) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        scope.launch {
            when (val result = loadPlans()) {
                is UiResult.Ok -> nudge = homeNudge(result.value)
                is UiResult.Error -> Unit // uiCall a scris deja în log; cardul rămâne cum era
            }
        }
    }

    val text = nudge ?: return
    GroupedList {
        MenuRow("Planurile noastre", R.drawable.ic_event, { nav.navigate(Routes.plans) }, detail = text, tint = VatraColors.Attention)
    }
}
