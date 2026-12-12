package ro.vatra.tv

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ro.vatra.core.model.KidPolicy

/**
 * Singura activitate a variantei de televizor (docs/plans/WP-K0-copii.md). Cât se vede, trimite minutele și ia
 * politica la `poll_seconds`; în fundal rămâne doar scutul (ShieldVpnService).
 */
class TvActivity : ComponentActivity() {

    private val vm: TvViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    vm.sync()
                    delay(vm.pollMs())
                }
            }
        }
        setContent {
            TvTheme {
                Surface(modifier = Modifier.fillMaxSize()) { TvRoot(vm) }
            }
        }
    }

    override fun onStop() {
        vm.onHidden()
        super.onStop()
    }

    /** Cu playerul deschis, tastele lui trec înaintea WebView-ului și a listelor. */
    @SuppressLint("RestrictedApi")   // avertisment fals: ComponentActivity redefinește metoda publică din Activity
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        vm.playerKeys?.invoke(event) == true || super.dispatchKeyEvent(event)
}

/** Ordinea ecranelor: ce e mai sus ține locul tuturor celor de mai jos. */
@Composable
private fun TvRoot(vm: TvViewModel) {
    val policy = vm.policy
    val help = vm.help
    val pausedUntil = vm.pausedUntil
    val pages = rememberSaveableStateHolder()
    when {
        vm.phase == TvPhase.LOADING -> LoadingScreen(null)
        vm.phase == TvPhase.PAIRING -> PairScreen(vm)
        help != null -> HelpScreen(help, vm::closeHelp)
        policy == null -> LoadingScreen(vm.problem)
        vm.shield.pinStep -> ShieldPinScreen(vm.shield)
        vm.shield.asking -> ShieldScreen(vm.shield)
        !vm.noticeRead -> NoticeScreen(vm, policy)
        pausedUntil != null -> PausedScreen(vm, pausedUntil)
        else -> {
            BackHandler(enabled = vm.canGoBack, onBack = vm::back)
            if (vm.limitReached && vm.page != TvPage.Pin) {
                LimitScreen(vm, policy)
            } else {
                pages.SaveableStateProvider(vm.page.key) { PageContent(vm, policy) }
            }
        }
    }
}

@Composable
private fun PageContent(vm: TvViewModel, policy: KidPolicy) {
    when (val page = vm.page) {
        TvPage.Home -> HomeScreen(vm, policy)
        TvPage.Search -> SearchScreen(vm, policy)
        TvPage.Pin -> PinScreen(
            title = "Pauză pentru adulți",
            text = "Scrie PIN-ul părintelui. Două ore, Vatra nu blochează și nu notează nimic pe acest televizor.",
            note = vm.note,
            busy = vm.busy,
            onSubmit = vm::startPause,
        )
        TvPage.Settings -> SettingsScreen(vm)
        TvPage.Notice -> NoticeScreen(vm, policy, onClose = vm::back)
        is TvPage.Channel -> ChannelScreen(vm, policy, page)
        is TvPage.Player -> PlayerScreen(vm, page.item)
    }
}
