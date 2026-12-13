package ro.vatra.tv

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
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
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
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

    /** Stickul care a deschis Vatra (docs/INSTALARE-TV.md); null dacă a fost deschisă din telecomandă. */
    private var stick: UsbDevice? = null

    /** Scos stickul, se închide și Vatra. Scutul rămâne: altfel ar fi de ajuns să scoți stickul ca să scapi de el. */
    private val stickOut = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (stick != null && usbDevice(intent) == stick) finishAndRemoveTask()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        rememberStick(intent)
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        rememberStick(intent)
    }

    /** Doar cât se vede: un stick scos cu Vatra în fundal nu are ce închide. */
    override fun onStart() {
        super.onStart()
        val detached = IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED)
        ContextCompat.registerReceiver(this, stickOut, detached, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStop() {
        unregisterReceiver(stickOut)
        vm.onHidden()
        super.onStop()
    }

    private fun rememberStick(intent: Intent) {
        if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) stick = usbDevice(intent)
    }

    private fun usbDevice(intent: Intent): UsbDevice? =
        IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)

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
