package ro.vatra.ui.theme

import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext

/*
 * Mișcarea Vatrei (reguli din .ux-profile.md): doar 100, 150, 200 sau 300 ms; la intrare ease-out, la ieșire
 * ease-in; se animă doar scara și transparența. Cu „Elimină animațiile” din Android nu se mișcă nimic.
 */
object VatraMotion {
    const val Micro = 100
    const val Exit = 150
    const val Enter = 200
    const val Large = 300
    val EaseOut: Easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
    val EaseIn: Easing = CubicBezierEasing(0.7f, 0f, 0.84f, 0f)
}

/** Adevărat când omul a oprit animațiile din setările telefonului. */
@Composable
fun reduceMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

/** La apăsare, elementul coboară puțin (0,98) în 100 ms, fără săritură. */
fun Modifier.pressLift(interactionSource: MutableInteractionSource): Modifier = composed {
    val still = reduceMotion()
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !still) 0.98f else 1f,
        animationSpec = tween(VatraMotion.Micro, easing = VatraMotion.EaseOut),
        label = "pressLift",
    )
    graphicsLayer { scaleX = scale; scaleY = scale }
}
