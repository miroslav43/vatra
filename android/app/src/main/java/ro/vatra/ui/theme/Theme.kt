package ro.vatra.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * Tema Vatra: Material3, text mare și contrast mare (gândită pentru bunică, folosită de toate rolurile).
 * Fără culori dinamice: aceleași culori pe toate telefoanele de demo. Textul de bază are 20sp,
 * butoanele 22sp; culorile de text pe fundal au contrast peste 7:1 (WCAG AAA).
 */

object VatraColors {
    val Ink = Color(0xFF111111)
    val Paper = Color(0xFFFFFFFF)
    val PaperMuted = Color(0xFFF2F2F2)
    val Ember = Color(0xFF8A2A06)        // primar: butoane principale, text alb pe el
    val EmberContainer = Color(0xFFFFE0D2)
    val Calm = Color(0xFF0B3D91)         // secundar: acțiuni liniștite
    val CalmContainer = Color(0xFFDCE6FA)
    val Danger = Color(0xFFB00020)       // avertizări
    val DangerContainer = Color(0xFFFFDAD6)
    val Safe = Color(0xFF1B5E20)         // „E în siguranță”, scut activ
    val Outline = Color(0xFF444444)
}

private val VatraColorScheme = lightColorScheme(
    primary = VatraColors.Ember,
    onPrimary = VatraColors.Paper,
    primaryContainer = VatraColors.EmberContainer,
    onPrimaryContainer = VatraColors.Ink,
    secondary = VatraColors.Calm,
    onSecondary = VatraColors.Paper,
    secondaryContainer = VatraColors.CalmContainer,
    onSecondaryContainer = VatraColors.Ink,
    tertiary = VatraColors.Safe,
    onTertiary = VatraColors.Paper,
    error = VatraColors.Danger,
    onError = VatraColors.Paper,
    errorContainer = VatraColors.DangerContainer,
    onErrorContainer = VatraColors.Ink,
    background = VatraColors.Paper,
    onBackground = VatraColors.Ink,
    surface = VatraColors.Paper,
    onSurface = VatraColors.Ink,
    surfaceVariant = VatraColors.PaperMuted,
    onSurfaceVariant = VatraColors.Ink,
    outline = VatraColors.Outline,
)

private val VatraTypography = Typography(
    displaySmall = TextStyle(fontSize = 40.sp, lineHeight = 48.sp, fontWeight = FontWeight.Bold),
    headlineLarge = TextStyle(fontSize = 36.sp, lineHeight = 44.sp, fontWeight = FontWeight.Bold),
    headlineMedium = TextStyle(fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold),
    headlineSmall = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 22.sp, lineHeight = 30.sp),
    bodyMedium = TextStyle(fontSize = 20.sp, lineHeight = 28.sp),
    bodySmall = TextStyle(fontSize = 18.sp, lineHeight = 24.sp),
    labelLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
)

/** Dimensiuni comune: butoane mari, ușor de apăsat. */
object VatraDimens {
    val ButtonHeight = 72.dp
    val ScreenPadding = 24.dp
    val Gap = 16.dp
}

@Composable
fun VatraTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VatraColorScheme,
        typography = VatraTypography,
        content = content,
    )
}
