package ro.vatra.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ro.vatra.core.model.ItemOut
import ro.vatra.core.model.KidPolicy
import ro.vatra.core.model.TargetKind

/* Listele copilului: acasă, un canal, căutarea. Ce pornește și ce nu hotărăște KidRules. */

/** Acasă: salutul cu minutele rămase, canalele aprobate pe un rând și video-urile aprobate dedesubt. */
@Composable
fun HomeScreen(vm: TvViewModel, policy: KidPolicy) {
    val channels = policy.channels.filter { KidRules.allowed(policy, it) }.distinctBy { it.target }
    val videos = policy.videos.filter { KidRules.allowed(policy, it) && it.embeddable != false }
    val focus = rememberListFocus(vm, TvPage.Home.key, channels + videos, first = videos.firstOrNull() ?: channels.firstOrNull())
    // Fără niciun card, focusul pornește de pe primul buton.
    val firstButton = if (focus.target == null) Modifier.focusRequester(focus.requester) else Modifier

    VideoGrid(vm, policy, TvPage.Home.key, videos, focus) {
        wide("header") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column {
                    Text("Salut, ${policy.displayName}!", style = MaterialTheme.typography.headlineLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(TvTexts.timeLine(policy, vm.usedSeconds), style = MaterialTheme.typography.bodyLarge, color = TvColors.TextSoft)
                }
                // „Ajutor” e mereu aici, între butoane: patru butoane nu încap lângă salut pe un ecran de 960 dp.
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val search = KidRules.canSearch(policy)
                    if (search) TvButton("Caută", { vm.open(TvPage.Search) }, firstButton, primary = true)
                    if (policy.hasPin) TvButton("Pauză pentru adulți", { vm.open(TvPage.Pin) })
                    TvButton("Ajutor", vm::openHelp)
                    TvButton("Setări", { vm.open(TvPage.Settings) }, if (search) Modifier else firstButton)
                }
            }
        }
        if (vm.offline) wide("offline") { TvNote("Fără internet. Lista e cea de data trecută, iar video-urile pornesc când revine.") }
        if (channels.isNotEmpty()) {
            wide("channels-title") { Text("Canale", style = MaterialTheme.typography.headlineSmall) }
            wide("channels") { ChannelRow(vm, channels, focus) }
        }
        if (videos.isNotEmpty()) wide("videos-title") { Text("Video-uri", style = MaterialTheme.typography.headlineSmall) }
        if (videos.isEmpty() && channels.isEmpty()) {
            wide("empty") {
                Text(
                    if (policy.tier >= 3) {
                        "Caută ceva care îți place. Ce se adaugă pe lista ta apare aici."
                    } else {
                        "Lista e goală încă. Părintele adaugă video-uri din Vatra, pe telefon: Copiii mei."
                    },
                    style = MaterialTheme.typography.headlineSmall,
                )
            }
        }
    }
}

@Composable
private fun ChannelRow(vm: TvViewModel, channels: List<ItemOut>, focus: ListFocus) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(TvDimens.Gap),
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
    ) {
        items(channels, key = { it.target }) { channel ->
            TvChoice(
                onClick = { vm.choose(channel) },
                onFocus = { vm.lastFocus[TvPage.Home.key] = channel.target },
                modifier = Modifier.focusFor(channel, focus).width(230.dp),
            ) {
                Row(
                    Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Thumb(channel.imageUrl, Modifier.size(56.dp).clip(CircleShape))
                    Text(channel.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun ChannelScreen(vm: TvViewModel, policy: KidPolicy, page: TvPage.Channel) {
    val videos = vm.browse.channelVideos.orEmpty().filterNot { it.target in policy.deniedVideos }
    val focus = rememberListFocus(vm, page.key, videos, videos.firstOrNull())
    val back = if (focus.target == null) Modifier.focusRequester(focus.requester) else Modifier
    VideoGrid(vm, policy, page.key, videos, focus) {
        wide("header") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TvDimens.Gap)) {
                Thumb(page.item.imageUrl, Modifier.size(64.dp).clip(CircleShape))
                Text(
                    page.item.title,
                    style = MaterialTheme.typography.headlineLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TvButton("Înapoi", vm::back, back)
            }
        }
        if (vm.browse.channelNote != null) wide("note") { TvNote(vm.browse.channelNote) }
        if (videos.isEmpty() && vm.browse.channelNote == null) {
            wide("loading") { Text("Se încarcă…", style = MaterialTheme.typography.bodyLarge) }
        }
    }
}

@Composable
fun SearchScreen(vm: TvViewModel, policy: KidPolicy) {
    val browse = vm.browse
    val results = browse.results.orEmpty()
    val focus = rememberListFocus(vm, TvPage.Search.key, results, results.firstOrNull(), moment = browse.results)
    val field = if (focus.target == null) Modifier.focusRequester(focus.requester) else Modifier
    VideoGrid(vm, policy, TvPage.Search.key, results, focus) {
        wide("field") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TvDimens.Gap)) {
                OutlinedTextField(
                    value = browse.text,
                    onValueChange = { browse.text = it.take(200) },
                    placeholder = { Text("Ce vrei să vezi?", style = MaterialTheme.typography.bodyLarge) },
                    textStyle = MaterialTheme.typography.bodyLarge,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { browse.search() }),
                    modifier = field.weight(1f),
                )
                TvButton(if (browse.searching) "Caut…" else "Caută", browse::search, primary = true)
            }
        }
        if (browse.searchNote != null) wide("note") { TvNote(browse.searchNote) }
        if (results.isNotEmpty()) {
            wide("source") {
                Text("Rezultate de pe YouTube", style = MaterialTheme.typography.bodyMedium, color = TvColors.TextSoft)
            }
        }
    }
}

// ------------------------------------------------ grila comună

/**
 * Cardul care primește focusul la intrarea pe pagină: ultimul ales sau primul din listă. Se alege din nou doar la
 * `moment` (lista a venit, altă căutare): o politică nouă nu mută focusul de sub degetul copilului.
 */
private class ListFocus(val target: String?, val requester: FocusRequester)

private fun Modifier.focusFor(item: ItemOut, focus: ListFocus): Modifier =
    if (item.target == focus.target) focusRequester(focus.requester) else this

@Composable
private fun rememberListFocus(
    vm: TvViewModel,
    page: String,
    items: List<ItemOut>,
    first: ItemOut?,
    moment: Any? = items.isEmpty(),
): ListFocus {
    val focus = remember(moment) {
        val last = vm.lastFocus[page]?.takeIf { id -> items.any { it.target == id } }
        ListFocus(last ?: first?.target, FocusRequester())
    }
    FocusOnStart(focus.requester)
    return focus
}

private fun LazyGridScope.wide(key: String, content: @Composable () -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

@Composable
private fun VideoGrid(
    vm: TvViewModel,
    policy: KidPolicy,
    page: String,
    items: List<ItemOut>,
    focus: ListFocus,
    header: LazyGridScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(COLUMNS),
            contentPadding = PaddingValues(horizontal = TvDimens.SideMargin, vertical = TvDimens.TopMargin),
            horizontalArrangement = Arrangement.spacedBy(TvDimens.Gap),
            verticalArrangement = Arrangement.spacedBy(TvDimens.Gap),
            modifier = Modifier.fillMaxWidth().weight(1f),
        ) {
            header()
            items(items.distinctBy { it.target }, key = { "item:${it.target}" }) { item ->
                ItemCard(
                    item = item,
                    label = labelOf(vm, policy, item),
                    onClick = { vm.choose(item) },
                    onFocus = { vm.lastFocus[page] = item.target },
                    modifier = Modifier.focusFor(item, focus),
                )
            }
        }
        // Sub listă, nu în capul ei: răspunsul la „Cer voie” se vede și de la al treilea rând de carduri.
        TvNote(
            vm.note ?: ASKING.takeIf { vm.asks.asking != null },
            Modifier
                .padding(start = TvDimens.SideMargin, end = TvDimens.SideMargin, top = 12.dp, bottom = TvDimens.TopMargin)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/** Ce se întâmplă la apăsare, scris pe card; null când pornește pur și simplu. */
private fun labelOf(vm: TvViewModel, policy: KidPolicy, item: ItemOut): String? = when {
    KidRules.allowed(policy, item) -> null
    item.target == vm.asks.asking?.target -> ASKING
    item.target in policy.pending -> "Am cerut, așteaptă"
    vm.asks.isRefused(item.target) -> "Întreabă un părinte"
    else -> "Cer voie"
}

@Composable
private fun ItemCard(item: ItemOut, label: String?, onClick: () -> Unit, onFocus: () -> Unit, modifier: Modifier) {
    TvChoice(onClick = onClick, onFocus = onFocus, modifier = modifier.fillMaxWidth()) {
        Column {
            Box {
                Thumb(item.imageUrl, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                val corner = label ?: item.durationS?.takeIf { item.kind == TargetKind.VIDEO }?.let(TvTexts::duration)
                if (corner != null) CornerLabel(corner, strong = label != null, modifier = Modifier.align(Alignment.BottomEnd))
            }
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.titleMedium,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    item.channelTitle.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TvColors.TextSoft,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private const val ASKING = "Întreb…"
private const val COLUMNS = 4
