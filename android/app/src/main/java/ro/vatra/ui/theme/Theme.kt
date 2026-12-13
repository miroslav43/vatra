package ro.vatra.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ro.vatra.R
import ro.vatra.core.model.Role

/*
 * Tema Vatra (runda 3, aprobată): ca aplicațiile Apple. Fundal #F2F2F7, liste albe grupate, separatoare
 * subțiri, un singur accent albastru. Două stiluri, după rol:
 *  - adultul și minorul: text de 17sp, butoane de 52dp, accent #0071E3;
 *  - bunica: text de 22sp, butoane de 72dp, accent închis #0A4699 (contrast peste 7:1, WCAG AAA).
 * Roșul înseamnă doar pericol sau „Ajutor acum”. Focul („vatra”) e în Hearth.kt. Vezi .ux-profile.md.
 */

object VatraColors {
    val Ink = Color(0xFF1C1C1E)
    val InkSecondary = Color(0xFF6C6C70)   // secondaryLabel, cu contrast 5,1:1 pe alb
    val Paper = Color(0xFFFFFFFF)        // carduri
    val Canvas = Color(0xFFF2F2F7)       // fundalul ecranelor
    val PaperMuted = Paper               // cardul neutru
    val Accent = Color(0xFF0071E3)       // adult și minor
    val AccentElder = Color(0xFF0A4699)
    val AccentMinor = Accent
    val Ember = Accent                   // numele vechi al accentului; preferați colorScheme.primary
    val EmberContainer = Color(0xFFFFF0DE)  // „uită-te aici”, fără alarmă
    val Attention = Color(0xFF9A4A00)
    val Calm = Accent
    val CalmContainer = Color(0xFFE5F0FC)
    val Danger = Color(0xFFC0182B)       // avertizări și „Ajutor acum”
    val DangerElder = Color(0xFFA30F22)
    val DangerContainer = Color(0xFFFDE8EA)
    val Safe = Color(0xFF1B6E34)         // „E în siguranță”, scut activ
    val SafeContainer = Color(0xFFE4F4E8)
    val Outline = Color(0xFF8E8E93)
    val Chevron = Color(0xFFC4C4C7)      // săgețile din liste, doar decorative
    val Separator = Color(0xFFC6C6C8)
    val Hearth = Color(0xFFF2A93B)       // jarul, doar decorativ
    val HearthNight = Color(0xFF120C09)  // fundalul din spatele focului
    val Indigo = Color(0xFF5856D6)       // pătratul „Copiii” de pe primul ecran
    val Orange = Color(0xFFFF9500)       // pătratul „Familia” de pe primul ecran
}

/** Ce diferă între roluri, în afară de culori și text. */
@Immutable
data class VatraStyle(
    val role: Role,
    val buttonHeight: Dp,
    val screenPadding: Dp,
    val gap: Dp,
    val rowHeight: Dp,
    val iconTile: Dp,
) {
    val isElder: Boolean get() = role == Role.ELDER
}

private val CompactStyle = VatraStyle(
    role = Role.ADULT,
    buttonHeight = 52.dp,
    screenPadding = 20.dp,
    gap = 16.dp,
    rowHeight = 60.dp,
    iconTile = 30.dp,
)

private val ElderStyle = VatraStyle(
    role = Role.ELDER,
    buttonHeight = 72.dp,
    screenPadding = 20.dp,
    gap = 16.dp,
    rowHeight = 76.dp,
    iconTile = 44.dp,
)

val LocalVatraStyle = staticCompositionLocalOf { CompactStyle }

/** Dimensiunile rolului curent (vezi [VatraStyle]). */
object VatraDimens {
    val ButtonHeight: Dp @Composable @ReadOnlyComposable get() = LocalVatraStyle.current.buttonHeight
    val ScreenPadding: Dp @Composable @ReadOnlyComposable get() = LocalVatraStyle.current.screenPadding
    val Gap: Dp @Composable @ReadOnlyComposable get() = LocalVatraStyle.current.gap
}

@OptIn(ExperimentalTextApi::class)
private fun inter(weight: FontWeight) = Font(
    resId = R.font.inter,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

/** Un singur fișier variabil pentru toate grosimile (licența: android/licenses/Inter-OFL.txt). */
private val Inter = FontFamily(
    inter(FontWeight.Normal),
    inter(FontWeight.Medium),
    inter(FontWeight.SemiBold),
    inter(FontWeight.Bold),
)

private fun style(size: Int, line: Int, weight: FontWeight, spacing: TextUnit = 0.sp) =
    TextStyle(fontFamily = Inter, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = spacing)

private val CompactTypography = Typography(
    displaySmall = style(36, 42, FontWeight.Bold, (-0.8).sp),
    headlineLarge = style(34, 40, FontWeight.Bold, (-0.7).sp),
    headlineMedium = style(32, 38, FontWeight.Bold, (-0.6).sp),
    headlineSmall = style(24, 30, FontWeight.Bold, (-0.4).sp),
    titleLarge = style(20, 26, FontWeight.SemiBold, (-0.2).sp),
    titleMedium = style(17, 23, FontWeight.SemiBold),
    titleSmall = style(15, 20, FontWeight.SemiBold),
    bodyLarge = style(17, 24, FontWeight.Normal),
    bodyMedium = style(15, 21, FontWeight.Normal),
    bodySmall = style(13, 18, FontWeight.Normal),
    labelLarge = style(17, 22, FontWeight.SemiBold),
    labelMedium = style(15, 20, FontWeight.Medium),
    labelSmall = style(12, 16, FontWeight.Medium),
)

private val ElderTypography = Typography(
    displaySmall = style(40, 48, FontWeight.Bold, (-0.8).sp),
    headlineLarge = style(36, 44, FontWeight.Bold, (-0.7).sp),
    headlineMedium = style(34, 42, FontWeight.Bold, (-0.6).sp),
    headlineSmall = style(28, 36, FontWeight.Bold, (-0.3).sp),
    titleLarge = style(26, 34, FontWeight.SemiBold),
    titleMedium = style(22, 30, FontWeight.SemiBold),
    titleSmall = style(20, 28, FontWeight.SemiBold),
    bodyLarge = style(22, 31, FontWeight.Normal),
    bodyMedium = style(20, 28, FontWeight.Normal),
    bodySmall = style(18, 25, FontWeight.Normal),
    labelLarge = style(22, 28, FontWeight.SemiBold),
    labelMedium = style(20, 26, FontWeight.Medium),
    labelSmall = style(18, 24, FontWeight.Medium),
)

private val VatraShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private fun colors(accent: Color, accentContainer: Color, danger: Color, secondaryText: Color): ColorScheme =
    lightColorScheme(
        primary = accent,
        onPrimary = VatraColors.Paper,
        primaryContainer = accentContainer,
        onPrimaryContainer = VatraColors.Ink,
        secondary = accent,
        onSecondary = VatraColors.Paper,
        secondaryContainer = accentContainer,
        onSecondaryContainer = VatraColors.Ink,
        tertiary = VatraColors.Safe,
        onTertiary = VatraColors.Paper,
        tertiaryContainer = VatraColors.SafeContainer,
        onTertiaryContainer = VatraColors.Ink,
        error = danger,
        onError = VatraColors.Paper,
        errorContainer = VatraColors.DangerContainer,
        onErrorContainer = VatraColors.Ink,
        background = VatraColors.Canvas,
        onBackground = VatraColors.Ink,
        surface = VatraColors.Canvas,
        onSurface = VatraColors.Ink,
        surfaceVariant = VatraColors.Canvas,
        onSurfaceVariant = secondaryText,
        surfaceContainerLowest = VatraColors.Paper,
        surfaceContainerLow = VatraColors.Paper,
        surfaceContainer = VatraColors.Paper,
        surfaceContainerHigh = VatraColors.Paper,
        surfaceContainerHighest = VatraColors.Separator,
        outline = VatraColors.Outline,
        outlineVariant = VatraColors.Separator,
    )

private val AdultColors = colors(VatraColors.Accent, VatraColors.CalmContainer, VatraColors.Danger, VatraColors.InkSecondary)
private val MinorColors = colors(VatraColors.AccentMinor, VatraColors.CalmContainer, VatraColors.Danger, VatraColors.InkSecondary)
private val ElderColors = colors(VatraColors.AccentElder, VatraColors.CalmContainer, VatraColors.DangerElder, Color(0xFF3A3A40))

/** @param role rolul celui care ține telefonul; hotărăște mărimea textului, a butoanelor și accentul. */
@Composable
fun VatraTheme(role: Role = Role.ADULT, content: @Composable () -> Unit) {
    val elder = role == Role.ELDER
    val style = if (elder) ElderStyle else CompactStyle.copy(role = role)
    CompositionLocalProvider(LocalVatraStyle provides style) {
        MaterialTheme(
            colorScheme = when (role) {
                Role.ELDER -> ElderColors
                Role.MINOR -> MinorColors
                Role.ADULT -> AdultColors
            },
            typography = if (elder) ElderTypography else CompactTypography,
            shapes = VatraShapes,
            content = content,
        )
    }
}
