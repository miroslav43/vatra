package ro.vatra.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

/** Intervalul de reîmprospătare cât un ecran e vizibil (inbox, starea cererii). */
const val POLL_INTERVAL_MS = 3_000L

/**
 * Rulează [block] imediat și apoi la fiecare [intervalMs], DOAR cât ecranul e vizibil (STARTED).
 * Se oprește singur când aplicația trece în fundal și repornește când revine; fără polling în fundal.
 */
@Composable
fun PollWhileVisible(
    key: Any?,
    enabled: Boolean = true,
    intervalMs: Long = POLL_INTERVAL_MS,
    block: suspend () -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentBlock by rememberUpdatedState(block)
    LaunchedEffect(key, enabled, lifecycle) {
        if (!enabled) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                currentBlock()
                delay(intervalMs)
            }
        }
    }
}
