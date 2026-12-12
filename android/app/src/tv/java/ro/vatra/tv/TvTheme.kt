package ro.vatra.tv

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * Tema televizorului: aceeași vatră, noaptea. Un televizor are ~960x540 dp oricât de mare e, iar copilul stă la
 * trei metri: textul începe de la 18sp, contrastul e mare, iar focusul e un chenar galben gros.
 */

object TvColors {
    val Night = Color(0xFF17110E)        // la fel ca @color/tv_night
    val Card = Color(0xFF2A201B)
    val CardHigh = Color(0xFF3A2D26)
    val Text = Color(0xFFFFF6F0)
    val TextSoft = Color(0xFFD9C8BD)
    val Ember = Color(0xFFB23A10)        // butonul principal, text alb pe el
    val Focus = Color(0xFFFFC107)        // galbenul din flacără: doar pentru focus
}

/** Marginile: 5% pe fiecare latură, pentru televizoarele care taie din imagine. */
object TvDimens {
    val SideMargin = 48.dp
    val TopMargin = 27.dp
    val Gap = 16.dp
}

private val Colors = darkColorScheme(
    primary = TvColors.Focus,
    onPrimary = TvColors.Night,
    background = TvColors.Night,
    onBackground = TvColors.Text,
    surface = TvColors.Night,
    onSurface = TvColors.Text,
    surfaceVariant = TvColors.Card,
    onSurfaceVariant = TvColors.TextSoft,
    outline = TvColors.TextSoft,
)

private val Type = Typography(
    displayLarge = TextStyle(fontSize = 84.sp, lineHeight = 92.sp, fontWeight = FontWeight.Bold),
    headlineLarge = TextStyle(fontSize = 34.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold),
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 18.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 20.sp, lineHeight = 28.sp),
    bodyMedium = TextStyle(fontSize = 18.sp, lineHeight = 24.sp),
    labelLarge = TextStyle(fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
)

@Composable
fun TvTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, typography = Type, content = content)
}
