package ro.vatra.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import ro.vatra.core.model.ItemOut

/**
 * Playerul pe tot ecranul, fără nimic al nostru peste el. Mesajele (video care nu merge) vin în locul lui, nu
 * deasupra. La final se întoarce la listă; la limita de minute îl închide TvRoot.
 */
@Composable
fun PlayerScreen(vm: TvViewModel, item: ItemOut) {
    var problem by remember(item.target) { mutableStateOf<String?>(null) }
    val message = problem
    if (message != null) {
        TvReadScreen(
            title = message,
            buttons = { first -> TvButton("Înapoi la listă", vm::back, first, primary = true) },
        ) {
            Text("Alege altceva din listă.", style = MaterialTheme.typography.bodyLarge)
        }
        return
    }

    val context = LocalContext.current
    val player = remember(item.target) {
        vm.meter.start(item)
        YoutubePlayer(
            context, item.target,
            object : YoutubePlayer.Listener {
                override fun onPlaying(playing: Boolean) = vm.meter.setPlaying(playing)
                override fun onPaused() = vm.meter.flush()
                override fun onEnded() = vm.back()
                override fun onError(message: String) {
                    problem = message
                }
            },
        )
    }
    DisposableEffect(player) {
        vm.playerKeys = player::onKey
        onDispose {
            vm.playerKeys = null
            vm.meter.finish()
            player.release()
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(player, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                player.onHidden()
                vm.meter.setPlaying(false)   // nu așteptăm confirmarea playerului: în fundal nu se numără nimic
            }
            if (event == Lifecycle.Event.ON_START) player.onVisible()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(player) {
        while (true) {
            delay(TICK_MS)
            vm.onPlayerTick()
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        player.view?.let { view ->
            AndroidView(factory = { view.apply { post { requestFocus() } } }, modifier = Modifier.fillMaxSize())
        }
    }
}

private const val TICK_MS = 1_000L
