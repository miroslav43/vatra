package ro.vatra.app.onboarding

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
import kotlinx.coroutines.launch
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SmallLink
import ro.vatra.ui.theme.VatraScreen

/** Ce se vede pe ecranul „Am cont”. Parola stă doar aici, în memorie. */
data class LoginForm(
    val username: String = "",
    val password: String = "",
    val shown: Boolean = false,
    val error: String? = null,
    val loading: Boolean = false,
) {
    val complete: Boolean get() = username.isNotBlank() && password.isNotEmpty()
}

/**
 * „Am cont”: numele de utilizator și parola → `POST /account/login`. Același om, cu tot ce avea, pe telefonul acesta.
 * Numele și parola se țin cu `remember`, nu cu `rememberSaveable`.
 * @param notice un mesaj de deasupra, de exemplu „Telefonul a fost scos din cont…”.
 */
@Composable
fun LoginStep(onLoggedIn: () -> Unit, onForgot: () -> Unit, onBack: () -> Unit, notice: String? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var form by remember { mutableStateOf(LoginForm()) }

    val submit: () -> Unit = {
        val current = form
        if (!current.loading && current.username.isNotBlank() && current.password.isNotEmpty()) {
            scope.launch {
                form = current.copy(loading = true, error = null)
                val error = logIn(context, current.username, current.password)
                form = if (error == null) LoginForm() else form.copy(error = error, loading = false)
                if (error == null) onLoggedIn()
            }
        }
    }
    LoginContent(
        form = form,
        notice = notice,
        onUsername = { form = form.copy(username = it, error = null) },
        onPassword = { form = form.copy(password = it, error = null) },
        onToggleShown = { form = form.copy(shown = !form.shown) },
        onSubmit = submit,
        onForgot = onForgot,
        onBack = onBack,
    )
}

@Composable
fun LoginContent(
    form: LoginForm,
    notice: String?,
    onUsername: (String) -> Unit,
    onPassword: (String) -> Unit,
    onToggleShown: () -> Unit,
    onSubmit: () -> Unit,
    onForgot: () -> Unit,
    onBack: () -> Unit,
) {
    VatraScreen(title = "Intru în cont", onBack = if (form.loading) null else onBack) {
        notice?.let { MessageBox(it, MessageKind.INFO) }
        Text(
            "Scrie numele și parola cu care ți-ai făcut contul. Intri cu ele de pe orice telefon, " +
                "fără cod de invitație.",
            style = MaterialTheme.typography.bodyLarge,
        )
        UsernameField(form.username, onUsername)
        PasswordField(form.password, onPassword, "Parola", form.shown, imeAction = ImeAction.Done, onDone = onSubmit)
        ShowPasswordLink(form.shown, onToggleShown)
        form.error?.let { MessageBox(it, MessageKind.ERROR) }
        if (form.loading) {
            LoadingBlock("Intru…")
        } else {
            BigButton(text = "Intră", onClick = onSubmit, enabled = form.complete)
            SmallLink("Am uitat parola", onClick = onForgot)
        }
    }
}
