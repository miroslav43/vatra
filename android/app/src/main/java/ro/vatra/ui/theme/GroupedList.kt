package ro.vatra.ui.theme

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ro.vatra.R

/*
 * Liste grupate: un card alb cu rânduri despărțite de linii subțiri, ca în Setări pe iPhone.
 * Aici stau navigarea spre ecranele secundare și listele de oameni.
 */

/** Titlul mic de deasupra unui grup. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 4.dp, top = 8.dp).semantics { heading() },
    )
}

/** Cardul care ține rândurile. Între rânduri puneți [RowDivider]. */
@Composable
fun GroupedList(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = VatraColors.Paper,
        contentColor = VatraColors.Ink,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth(),
    ) { Column(content = content) }
}

/** Linia dintre rânduri, aliniată cu textul. [inset] false: rândurile nu au pictogramă sau avatar. */
@Composable
fun RowDivider(inset: Boolean = true) {
    val start = if (inset) VatraDimens.Gap + LocalVatraStyle.current.iconTile + 14.dp else VatraDimens.Gap
    HorizontalDivider(thickness = 0.5.dp, color = VatraColors.Separator, modifier = Modifier.padding(start = start))
}

/**
 * Un rând de listă: [leading] (pictogramă sau avatar), titlu, detaliu și, la capăt, [trailing].
 * Cu [onClick] și fără [trailing] apare săgeata, iar tot rândul e un singur buton pentru TalkBack.
 */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    titleColor: Color = Color.Unspecified,
    detailColor: Color = Color.Unspecified,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val click = if (onClick != null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick) else Modifier
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(click)
            .heightIn(min = LocalVatraStyle.current.rowHeight)
            .padding(horizontal = VatraDimens.Gap, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        leading?.invoke()
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = titleColor)
            if (detail != null) {
                Text(
                    detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = detailColor.takeOrElse { MaterialTheme.colorScheme.onSurfaceVariant },
                )
            }
        }
        when {
            trailing != null -> trailing()
            onClick != null -> Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = VatraColors.Chevron,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/** Rândul obișnuit de meniu: pictogramă colorată, text, săgeată. */
@Composable
fun MenuRow(
    title: String,
    @DrawableRes icon: Int,
    onClick: () -> Unit,
    detail: String? = null,
    tint: Color = Color.Unspecified,
) {
    ListRow(title = title, detail = detail, onClick = onClick, leading = { IconTile(icon, tint) })
}

/** Pictograma albă pe pătratul colorat rotunjit. */
@Composable
fun IconTile(@DrawableRes icon: Int, color: Color = Color.Unspecified) {
    val size = LocalVatraStyle.current.iconTile
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.24f))
            .background(color.takeOrElse { MaterialTheme.colorScheme.primary }),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = VatraColors.Paper, modifier = Modifier.size(size * 0.62f))
    }
}

/** Stare scurtă, cu text: culoarea nu poartă niciodată singură informația. */
@Composable
fun StatusPill(text: String, color: Color, container: Color, @DrawableRes icon: Int? = null) {
    Surface(color = container, contentColor = color, shape = CircleShape) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (icon != null) Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(16.dp))
            Text(text, style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** Când nu e nimic de arătat: pictogramă, o propoziție și, dacă are rost, ce poate face omul. */
@Composable
fun EmptyState(
    @DrawableRes icon: Int,
    title: String,
    detail: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(icon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp),
            )
        }
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        if (detail != null) {
            Text(
                detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        action?.invoke()
    }
}
