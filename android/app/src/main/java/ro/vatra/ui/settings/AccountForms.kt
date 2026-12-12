package ro.vatra.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.ImeAction
import kotlinx.coroutines.launch
import ro.vatra.app.onboarding.PasswordField
import ro.vatra.app.onboarding.ShowPasswordLink
import ro.vatra.app.onboarding.ShownRecoveryCode
import ro.vatra.app.onboarding.TickRow
import ro.vatra.app.onboarding.passwordProblem
import ro.vatra.core.model.PasswordChange
import ro.vatra.core.model.PasswordConfirm
import ro.vatra.core.net.accountCall
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraScreen

/** Câmpurile schimbării parolei. Parolele stau doar în memorie. */
data class PasswordForm(
    val current: String = "",
    val new: String = "",
    val repeat: String = "",
    val shown: Boolean = false,
    val logoutOthers: Boolean = false,
    val error: String? = null,
    val loading: Boolean = false,
) {
    val complete: Boolean get() = current.isNotEmpty() && new.isNotEmpty() && repeat.isNotEmpty()
}

/**
 * „Schimbă parola” (`POST /me/account/password`): parola de acum, cea nouă de două ori și, dacă vrea, „Deconectează
 * celelalte telefoane”. Serverul întoarce și un cod de recuperare NOU; [onCode] îl arată (e în [ShownRecoveryCode]).
 */
@Composable
fun ChangePasswordStep(onCode: () -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var form by remember { mutableStateOf(PasswordForm()) }

    val submit: () -> Unit = submit@{
        val current = form
        if (current.loading || !current.complete) return@submit
        val problem = passwordProblem(current.new, current.repeat)
        if (problem != null) {
            form = current.copy(error = problem)
            return@submit
        }
        scope.launch {
            form = current.copy(loading = true, error = null)
            val body = PasswordChange(current.current, current.new, current.logoutOthers)
            when (val result = accountCall("schimbarea parolei") { changePassword(body) }) {
                is UiResult.Ok -> {
                    ShownRecoveryCode.value = result.value.recoveryCode
                    form = PasswordForm()
                    onCode()
                }
                is UiResult.Error -> form = form.copy(error = result.message, loading = false)
            }
        }
    }
    ChangePasswordContent(
        form = form,
        onCurrent = { form = form.copy(current = it, error = null) },
        onNew = { form = form.copy(new = it, error = null) },
        onRepeat = { form = form.copy(repeat = it, error = null) },
        onToggleShown = { form = form.copy(shown = !form.shown) },
        onLogoutOthers = { form = form.copy(logoutOthers = it) },
        onSubmit = submit,
        onBack = onBack,
    )
}

@Composable
fun ChangePasswordContent(
    form: PasswordForm,
    onCurrent: (String) -> Unit,
    onNew: (String) -> Unit,
    onRepeat: (String) -> Unit,
    onToggleShown: () -> Unit,
    onLogoutOthers: (Boolean) -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
) {
    VatraScreen(title = "Schimbă parola", onBack = if (form.loading) null else onBack) {
        Text(
            "După ce o schimbi, primești un cod de recuperare nou. Cel vechi nu mai merge.",
            style = MaterialTheme.typography.bodyLarge,
        )
        PasswordField(form.current, onCurrent, "Parola de acum", form.shown)
        PasswordField(form.new, onNew, "Parola nouă", form.shown)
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
            BigButton(text = "Schimbă parola", onClick = onSubmit, enabled = form.complete)
            SmallLink("Renunț", onClick = onBack)
        }
    }
}

/** Parola scrisă pentru un cod nou, cu ce a mers prost. */
data class NewCodeForm(
    val password: String = "",
    val shown: Boolean = false,
    val error: String? = null,
    val loading: Boolean = false,
)

/** „Cod de recuperare nou” (`POST /me/account/recovery-code`): cere parola; cel vechi nu mai merge. */
@Composable
fun NewCodeStep(onCode: () -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var form by remember { mutableStateOf(NewCodeForm()) }

    val submit: () -> Unit = submit@{
        val current = form
        if (current.loading || current.password.isEmpty()) return@submit
        scope.launch {
            form = current.copy(loading = true, error = null)
            val confirm = PasswordConfirm(current.password)
            when (val result = accountCall("codul de recuperare nou") { renewRecoveryCode(confirm) }) {
                is UiResult.Ok -> {
                    ShownRecoveryCode.value = result.value.recoveryCode
                    form = NewCodeForm()
                    onCode()
                }
                is UiResult.Error -> form = form.copy(error = result.message, loading = false)
            }
        }
    }
    NewCodeContent(
        form = form,
        onPassword = { form = form.copy(password = it, error = null) },
        onToggleShown = { form = form.copy(shown = !form.shown) },
        onSubmit = submit,
        onBack = onBack,
    )
}

@Composable
fun NewCodeContent(
    form: NewCodeForm,
    onPassword: (String) -> Unit,
    onToggleShown: () -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
) {
    VatraScreen(title = "Cod de recuperare nou", onBack = if (form.loading) null else onBack) {
        Text(
            "Ți-ai pierdut codul sau crezi că l-a văzut cineva? Fă unul nou. Cel vechi nu va mai merge. " +
                "Scrie parola, ca să știm că ești tu.",
            style = MaterialTheme.typography.bodyLarge,
        )
        PasswordField(form.password, onPassword, "Parola", form.shown, ImeAction.Done, onDone = onSubmit)
        ShowPasswordLink(form.shown, onToggleShown)
        form.error?.let { MessageBox(it, MessageKind.ERROR) }
        if (form.loading) {
            LoadingBlock("Fac codul…")
        } else {
            BigButton(text = "Fă un cod nou", onClick = onSubmit, enabled = form.password.isNotEmpty())
            SmallLink("Renunț", onClick = onBack)
        }
    }
}
