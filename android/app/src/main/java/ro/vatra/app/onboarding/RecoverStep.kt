package ro.vatra.app.onboarding

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.launch
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraField
import ro.vatra.ui.theme.VatraScreen

private const val CODE_FIELD_MAX = 40

/** Ce se vede pe ecranul „Am uitat parola”. Parolele și codul stau doar aici, în memorie. */
data class RecoverForm(
    val username: String = "",
    val code: String = "",
    val password: String = "",
    val repeat: String = "",
    val shown: Boolean = false,
    val logoutOthers: Boolean = false,
    val error: String? = null,
    val loading: Boolean = false,
) {
    val complete: Boolean
        get() = username.isNotBlank() && code.isNotBlank() && password.isNotEmpty() && repeat.isNotEmpty()
}

/**
 * „Am uitat parola”: numele, codul de recuperare și o parolă nouă → `POST /account/recover`. Telefonul intră în cont,
 * iar serverul întoarce un cod de recuperare NOU, pe care [onRecovered] îl arată (în [ShownRecoveryCode]).
 */
@Composable
fun RecoverStep(onRecovered: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var form by remember { mutableStateOf(RecoverForm()) }

    val submit: () -> Unit = submit@{
        val current = form
        if (current.loading || !current.complete) return@submit
        val problem = passwordProblem(current.password, current.repeat)
        if (problem != null) {
            form = current.copy(error = problem)
            return@submit
        }
        scope.launch {
            form = current.copy(loading = true, error = null)
            val result = recoverAccount(context, current.username, current.code, current.password, current.logoutOthers)
            when (result) {
                is UiResult.Ok -> {
                    ShownRecoveryCode.value = result.value
                    form = RecoverForm()
                    onRecovered()
                }
                is UiResult.Error -> form = form.copy(error = result.message, loading = false)
            }
        }
    }
    RecoverContent(
        form = form,
        onUsername = { form = form.copy(username = it, error = null) },
        onCode = { form = form.copy(code = it.take(CODE_FIELD_MAX), error = null) },
        onPassword = { form = form.copy(password = it, error = null) },
        onRepeat = { form = form.copy(repeat = it, error = null) },
        onToggleShown = { form = form.copy(shown = !form.shown) },
        onLogoutOthers = { form = form.copy(logoutOthers = it) },
        onSubmit = submit,
        onBack = onBack,
    )
}

@Composable
fun RecoverContent(
    form: RecoverForm,
    onUsername: (String) -> Unit,
    onCode: (String) -> Unit,
    onPassword: (String) -> Unit,
    onRepeat: (String) -> Unit,
    onToggleShown: () -> Unit,
    onLogoutOthers: (Boolean) -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
) {
    VatraScreen(title = "Am uitat parola", onBack = if (form.loading) null else onBack) {
        Text(
            "Scrie numele de utilizator și codul de recuperare primit când ți-ai făcut contul, " +
                "apoi alege o parolă nouă.",
            style = MaterialTheme.typography.bodyLarge,
        )
        MessageBox(
            "Dacă ești copil și ai uitat parola, spune-i părintelui: el ți-o schimbă din „Copiii mei”. " +
                "Dacă un adult și-a pierdut și parola, și codul, intră cu o invitație nouă, ca om nou.",
            MessageKind.INFO,
        )
        UsernameField(form.username, onUsername)
        VatraField(
            value = form.code,
            onValueChange = onCode,
            label = "Codul de recuperare",
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                keyboardType = KeyboardType.Ascii,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Next,
            ),
        )
        PasswordField(form.password, onPassword, "Parola nouă", form.shown)
        PasswordField(form.repeat, onRepeat, "Parola nouă, încă o dată", form.shown, ImeAction.Done, onDone = onSubmit)
        ShowPasswordLink(form.shown, onToggleShown)
        TickRow(
            "Deconectează celelalte telefoane",
            checked = form.logoutOthers,
            onChange = onLogoutOthers,
            enabled = !form.loading,
        )
        form.error?.let { MessageBox(it, MessageKind.ERROR) }
        if (form.loading) {
            LoadingBlock("Schimb parola…")
        } else {
            BigButton(text = "Schimbă parola și intră", onClick = onSubmit, enabled = form.complete)
            SmallLink("Înapoi la intrare", onClick = onBack)
        }
    }
}
