package ro.vatra.ui.kids

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ro.vatra.R
import ro.vatra.core.model.ApprovalCreate
import ro.vatra.core.model.ApprovalOut
import ro.vatra.core.model.Decision
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.LookupRequest
import ro.vatra.core.model.LookupResponse
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraDimens
import ro.vatra.ui.theme.VatraField
import ro.vatra.ui.theme.VatraScreen

private const val URL_MAX_LENGTH = 2000
private const val URL_MIN_LENGTH = 3

/**
 * Ce e aprobat și ce e blocat pentru copil; se adaugă printr-un link YouTube sau un site și se poate șterge.
 * Aplicațiile se adaugă doar din „Telefonul copilului”, dar deciziile despre ele se văd și aici.
 */
@Composable
fun KidApprovalsView(kid: KidOut, onBack: () -> Unit) {
    var approvals by remember { mutableStateOf<List<ApprovalOut>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var url by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<LookupResponse?>(null) }

    val reload: suspend () -> Unit = {
        when (val result = kidCall("lista aprobată") { approvals(kid.id) }) {
            is UiResult.Ok -> {
                approvals = result.value
                error = null
            }
            is UiResult.Error -> error = result.message
        }
    }
    LaunchedEffect(kid.id) { reload() }
    val actions = rememberKidActions(reload)

    VatraScreen(title = "Aprobat și blocat", onBack = onBack) {
        error?.let { MessageBox(it, MessageKind.ERROR) }
        ActionMessages(actions)
        InfoCard {
            Text("Adaugă cu un link", style = MaterialTheme.typography.titleLarge)
            SecondaryText("Un video sau un canal YouTube, ori adresa unui site. Poți și apăsa „Partajează” în YouTube și alege Vatra.")
            VatraField(
                value = url,
                onValueChange = {
                    url = it.take(URL_MAX_LENGTH)
                    found = null
                },
                label = "Linkul",
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
            )
            val result = found
            if (result == null) {
                BigButton(
                    text = if (actions.busy) "Caut…" else "Caută",
                    enabled = url.trim().length >= URL_MIN_LENGTH && !actions.busy,
                    onClick = { actions.run(null, { kidCall("linkul") { lookup(LookupRequest(url.trim())) } }) { found = it } },
                )
            } else {
                LookupPanel(result) { target, topic ->
                    val decide: (Decision) -> Unit = { decision ->
                        val done = if (decision == Decision.ALLOW) "Am aprobat „${target.title}”." else "Am blocat „${target.title}”."
                        actions.run(done, {
                            kidCall("decizia") { approve(kid.id, ApprovalCreate(target.kind, target.target, decision, topic)) }
                        }) {
                            found = null
                            url = ""
                        }
                    }
                    BigButton("Aprobă", enabled = !actions.busy, onClick = { decide(Decision.ALLOW) })
                    SecondaryButton("Blochează", enabled = !actions.busy, onClick = { decide(Decision.DENY) })
                }
            }
        }
        val current = approvals
        if (current == null) {
            if (error == null) LoadingBlock()
            return@VatraScreen
        }
        val (apps, others) = current.partition { KidPhoneTexts.isApp(it.item) }
        val (allowed, denied) = others.partition { it.decision == Decision.ALLOW }
        val remove: (ApprovalOut) -> Unit = { approval ->
            actions.run("Am șters din listă.", { kidCall("ștergerea din listă") { removeApproval(kid.id, approval.id) } })
        }
        ApprovalList("Aprobate", "Încă nu ai aprobat nimic.", allowed, actions.busy, remove)
        ApprovalList("Blocate", "Nimic blocat de tine.", denied, actions.busy, remove)
        if (apps.isNotEmpty()) {
            ApprovalList("Aplicații", "Nicio aplicație.", apps, actions.busy, remove)
            SectionNote("O aplicație scoasă din listă se poate deschide. Toate aplicațiile sunt în „Telefonul copilului”.")
        }
    }
}

@Composable
internal fun ApprovalList(title: String, empty: String, approvals: List<ApprovalOut>, busy: Boolean, onRemove: (ApprovalOut) -> Unit) {
    SectionTitle(title)
    if (approvals.isEmpty()) {
        SectionNote(empty)
        return
    }
    GroupedList {
        approvals.forEachIndexed { index, approval ->
            if (index > 0) RowDivider(inset = false)
            Row(
                modifier = Modifier.padding(start = VatraDimens.Gap, end = 4.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val notes = listOfNotNull(
                        approval.topic?.let { "Tema: ${it.label}" },
                        // Aplicațiile stau într-o singură listă, deci fiecare rând spune ce s-a hotărât.
                        KidPhoneTexts.decision(approval.decision).takeIf { KidPhoneTexts.isApp(approval.item) },
                        "Hotărât de Vatra".takeIf { approval.byAgent },
                    )
                    ItemRow(approval.item, note = notes.joinToString(" · ").ifEmpty { null })
                }
                IconButton(onClick = { onRemove(approval) }, enabled = !busy, modifier = Modifier.size(48.dp)) {
                    Icon(
                        painterResource(R.drawable.ic_close),
                        contentDescription = "Șterge din listă: ${approval.item.title}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}
