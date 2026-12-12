package ro.vatra.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Fundal deschis și literă închisă, din aceeași nuanță (contrast peste 4,5:1). */
private val AVATAR_COLORS = listOf(
    Color(0xFFE5EEFB) to Color(0xFF0A4699),
    Color(0xFFEDE9FC) to Color(0xFF4A2FC0),
    Color(0xFFE4F4E8) to Color(0xFF14592A),
    Color(0xFFFFF0DE) to Color(0xFF7D3C00),
    Color(0xFFFCE7F1) to Color(0xFF8E1B55),
    Color(0xFFDFF3F3) to Color(0xFF0B5458),
    Color(0xFFF3EBDD) to Color(0xFF5E4312),
)

/**
 * Inițiala omului, pe un cerc colorat. Culoarea iese din [id], deci rămâne aceeași pe toate ecranele.
 * Numele scrie mereu alături, așa că TalkBack sare peste avatar.
 */
@Composable
fun Avatar(name: String, id: String, size: Dp = LocalVatraStyle.current.iconTile) {
    val (background, letter) = AVATAR_COLORS[Math.floorMod(id.hashCode(), AVATAR_COLORS.size)]
    Box(
        modifier = Modifier.size(size).clip(CircleShape).background(background).clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        // Mărimea literei urmează cercul, nu setarea de text: numele întreg scrie alături.
        val letterSize = with(LocalDensity.current) { (size * 0.44f).toSp() }
        Text(initial(name), style = MaterialTheme.typography.titleMedium.copy(fontSize = letterSize, lineHeight = letterSize), color = letter)
    }
}

/** Capul unui card despre cineva: avatarul, ce se întâmplă și, dacă are rost, când. */
@Composable
fun PersonHeader(name: String, id: String, title: String, detail: String? = null) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(name, id, size = 48.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (detail != null) SecondaryText(detail)
        }
    }
}

/** „Bunica Maria” → M: ultimul cuvânt e numele propriu. */
private fun initial(name: String): String =
    name.trim().split(' ').lastOrNull { it.isNotBlank() }?.first()?.uppercase() ?: "?"
