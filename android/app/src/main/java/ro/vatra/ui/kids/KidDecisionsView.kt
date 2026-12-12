package ro.vatra.ui.kids

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ro.vatra.R
import ro.vatra.core.model.AgentActionKind
import ro.vatra.core.model.AgentActionOut
import ro.vatra.core.model.KidOut
import ro.vatra.ui.theme.EmptyState
import ro.vatra.ui.theme.IconTile
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.StatusPill
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraScreen
import ro.vatra.ui.theme.formatLocalTime

/** Câte decizii se văd din prima; restul, la cerere. */
private const val FIRST_SHOWN = 20

/**
 * „Ce a hotărât Vatra”: jurnalul agentului, cu „Întoarce”. Cât e deschis, deciziile se socotesc văzute;
 * cele noi de la deschidere rămân marcate până la ieșire.
 */
@Composable
fun KidDecisionsView(kid: KidOut, reload: suspend () -> Unit, onBack: () -> Unit) {
    var decisions by remember { mutableStateOf<List<AgentActionOut>?>(null) }
    var fresh by remember { mutableStateOf(emptySet<String>()) }
    var opened by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val load: suspend () -> Unit = {
        when (val result = kidCall("ce a hotărât Vatra") { agentActions(kid.id) }) {
            is UiResult.Ok -> {
                val unseen = result.value.items.filterNot { it.seen }.map { it.id }
                decisions = result.value.items
                fresh = fresh + unseen
                error = null
                // Prima dată mereu: numărul din meniu poate ține și de decizii mai vechi decât lista.
                if (!opened || unseen.isNotEmpty()) {
                    val seen = kidCall("deciziile văzute") { agentActionsSeen(kid.id) }
                    if (seen is UiResult.Ok) {
                        opened = true
                        reload()
                    }
                }
            }
            is UiResult.Error -> error = result.message
        }
    }
    KidsRefresh(key = kid.id, block = load)
    val actions = rememberKidActions(load)

    KidDecisionsContent(decisions, fresh, kid.agentEnabled, error, actions, onBack) { action ->
        actions.run(KidAgentTexts.undone(action.kind), {
            kidCall("întoarcerea deciziei") { undoAgentAction(kid.id, action.id) }
        })
    }
}

@Composable
fun KidDecisionsContent(
    decisions: List<AgentActionOut>?,
    fresh: Set<String>,
    agentOn: Boolean,
    error: String?,
    actions: KidActions,
    onBack: () -> Unit,
    onUndo: (AgentActionOut) -> Unit,
) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    VatraScreen(title = "Ce a hotărât Vatra", onBack = onBack) {
        error?.let { MessageBox(it, MessageKind.ERROR) }
        ActionMessages(actions)
        when {
            decisions == null -> if (error == null) LoadingBlock()
            decisions.isEmpty() -> EmptyState(
                R.drawable.ic_chat,
                "Nicio decizie încă",
                if (agentOn) {
                    "Aici apare tot ce hotărăște Vatra singură, cu motivul. Poți întoarce orice."
                } else {
                    "Vatra hotărăște singură doar dacă pornești „Agentul familiei”."
                },
            )
            else -> {
                SecondaryText("Din ultimele 30 de zile. Hotărârea ta bate mereu ce a hotărât Vatra.")
                val shown = if (showAll) decisions else decisions.take(FIRST_SHOWN)
                shown.forEach { DecisionCard(it, isNew = it.id in fresh, busy = actions.busy, onUndo = { onUndo(it) }) }
                if (shown.size < decisions.size) {
                    SmallLink("Arată-le pe toate (${decisions.size})", onClick = { showAll = true })
                }
            }
        }
    }
}

@Composable
private fun DecisionCard(action: AgentActionOut, isNew: Boolean, busy: Boolean, onUndo: () -> Unit) {
    val spoken = KidAgentTexts.actionSpoken(action)
    InfoCard {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(actionIcon(action.kind), actionColor(action.kind))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    KidAgentTexts.actionTitle(action),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { contentDescription = spoken },
                )
                SecondaryText(formatLocalTime(action.createdAt))
            }
            if (isNew) StatusPill("Nou", MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer)
        }
        action.item?.let { ItemRow(it) }
        Text(action.reason, style = MaterialTheme.typography.bodyLarge)
        KidAgentTexts.actionState(action.state)?.let { SecondaryText(it) }
        if (action.canUndo) {
            val undo = KidAgentTexts.undo(action.kind)
            SecondaryButton(
                undo,
                enabled = !busy,
                // Sunt multe butoane la fel pe ecran: TalkBack spune și despre ce decizie e vorba.
                modifier = Modifier.semantics {
                    contentDescription = listOfNotNull(undo, action.item?.title ?: spoken).joinToString(": ")
                },
                onClick = onUndo,
            )
        }
    }
}

@DrawableRes
private fun actionIcon(kind: AgentActionKind): Int = when (kind) {
    AgentActionKind.ALLOW -> R.drawable.ic_check_circle
    AgentActionKind.DENY -> R.drawable.ic_block
    AgentActionKind.ADD -> R.drawable.ic_add
    AgentActionKind.MINUTES -> R.drawable.ic_history
    AgentActionKind.TIER -> R.drawable.ic_settings
}

private fun actionColor(kind: AgentActionKind): Color = when (kind) {
    AgentActionKind.ALLOW, AgentActionKind.ADD -> VatraColors.Safe
    AgentActionKind.DENY -> VatraColors.Danger
    AgentActionKind.MINUTES, AgentActionKind.TIER -> VatraColors.Accent
}
