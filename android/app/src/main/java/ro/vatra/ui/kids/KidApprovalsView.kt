package ro.vatra.ui.kids

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import ro.vatra.core.model.ApprovalCreate
import ro.vatra.core.model.ApprovalOut
import ro.vatra.core.model.Decision
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.LookupRequest
import ro.vatra.core.model.LookupResponse
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.InfoCard
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraScreen

private const val URL_MAX_LENGTH = 2000
private const val URL_MIN_LENGTH = 3

/** Ce e aprobat și ce e blocat pentru copil; se adaugă printr-un link YouTube sau un site și se poate șterge. */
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
            Text(
                "Un video sau un canal YouTube, ori adresa unui site. Poți și apăsa „Partajează” în YouTube și alege Vatra.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = url,
                onValueChange = {
                    url = it.take(URL_MAX_LENGTH)
                    found = null
                },
                label = { Text("Linkul") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            val result = found
            if (result == null) {
                BigButton(
                    text = if (actions.busy) "Caut…" else "Caută",
                    enabled = url.trim().length >= URL_MIN_LENGTH && !actions.busy,
                    color = VatraColors.Calm,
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
        val (allowed, denied) = current.partition { it.decision == Decision.ALLOW }
        val remove: (ApprovalOut) -> Unit = { approval ->
            actions.run("Am șters din listă.", { kidCall("ștergerea din listă") { removeApproval(kid.id, approval.id) } })
        }
        ApprovalList("Aprobate", "Încă nu ai aprobat nimic.", allowed, remove)
        ApprovalList("Blocate", "Nimic blocat de tine.", denied, remove)
    }
}

@Composable
private fun ApprovalList(title: String, empty: String, approvals: List<ApprovalOut>, onRemove: (ApprovalOut) -> Unit) {
    Text(title, style = MaterialTheme.typography.titleLarge)
    if (approvals.isEmpty()) Text(empty, style = MaterialTheme.typography.bodyMedium)
    approvals.forEach { approval ->
        InfoCard {
            ItemRow(approval.item)
            approval.topic?.let { Text("Tema: ${it.label}", style = MaterialTheme.typography.bodySmall) }
            SmallLink("Șterge din listă", onClick = { onRemove(approval) })
        }
    }
}
