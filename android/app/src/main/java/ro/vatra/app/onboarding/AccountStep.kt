package ro.vatra.app.onboarding

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.ImeAction
import kotlinx.coroutines.launch
import ro.vatra.core.model.PASSWORD_MIN_LENGTH
import ro.vatra.ui.theme.BigButton
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.SecondaryText
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraScreen

/** Câmpurile formularului „Fă-ți cont”. Parolele stau doar în memorie. */
data class AccountForm(
    val username: String = "",
    val password: String = "",
    val repeat: String = "",
    val shown: Boolean = false,
    val error: String? = null,
    val loading: Boolean = false,
) {
    val complete: Boolean get() = username.isNotBlank() && password.isNotEmpty() && repeat.isNotEmpty()
}

/**
 * Pasul de cont, imediat după codul de invitație sau după crearea familiei (adult și bunic; copilul nu îl vede).
 * Întâi întreabă serverul dacă mai e ceva de făcut: contul există deja sau serverul e mai vechi → [onSkip].
 * Altfel arată formularul; la reușită, [onCreated] (codul de recuperare e în [ShownRecoveryCode]).
 */
@Composable
fun AccountStep(onCreated: () -> Unit, onSkip: () -> Unit) {
    var probe by remember { mutableStateOf<AccountProbe?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        probe = null
        probe = probeAccount()
    }
    when (val current = probe) {
        null -> LoadingBlock()
        AccountProbe.Skip -> {
            LaunchedEffect(Unit) { onSkip() }
            LoadingBlock()
        }
        is AccountProbe.Failed -> VatraScreen(title = "Contul tău") {
            MessageBox(current.message, MessageKind.ERROR)
            BigButton(text = "Încearcă din nou", onClick = { attempt += 1 })
        }
        AccountProbe.Make -> VatraScreen(title = "Fă-ți cont") {
            Text(
                "Alege un nume de utilizator și o parolă. Cu ele intri în Vatra de pe orice telefon, " +
                    "fără să mai ai nevoie de un cod de invitație, și nu-ți pierzi familia dacă îți schimbi telefonul.",
                style = MaterialTheme.typography.bodyLarge,
            )
            CreateAccountForm(onCreated = onCreated)
        }
    }
}

/**
 * Câmpurile și butonul pentru un cont nou (`POST /me/account`); se pun într-un VatraScreen. Folosit în onboarding și în
 * „Contul meu”. La reușită codul de recuperare e în [ShownRecoveryCode], iar [onCreated] arată ecranul lui.
 */
@Composable
fun CreateAccountForm(onCreated: () -> Unit) {
    val scope = rememberCoroutineScope()
    var form by remember { mutableStateOf(AccountForm()) }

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
            when (val result = createMyAccount(current.username, current.password)) {
                is UiResult.Ok -> {
                    ShownRecoveryCode.value = result.value
                    form = AccountForm()
                    onCreated()
                }
                is UiResult.Error -> form = form.copy(error = result.message, loading = false)
            }
        }
    }
    AccountFormContent(
        form = form,
        onUsername = { form = form.copy(username = it, error = null) },
        onPassword = { form = form.copy(password = it, error = null) },
        onRepeat = { form = form.copy(repeat = it, error = null) },
        onToggleShown = { form = form.copy(shown = !form.shown) },
        onSubmit = submit,
    )
}

@Composable
fun AccountFormContent(
    form: AccountForm,
    onUsername: (String) -> Unit,
    onPassword: (String) -> Unit,
    onRepeat: (String) -> Unit,
    onToggleShown: () -> Unit,
    onSubmit: () -> Unit,
) {
    UsernameField(form.username, onUsername)
    SecondaryText("3 până la 32 de caractere: litere mici fără diacritice, cifre, punct sau liniuță.")
    PasswordField(form.password, onPassword, "Parola", form.shown)
    PasswordField(form.repeat, onRepeat, "Parola, încă o dată", form.shown, ImeAction.Done, onDone = onSubmit)
    SecondaryText("Cel puțin $PASSWORD_MIN_LENGTH caractere. O parolă lungă, pe care o ții minte, e cea mai bună.")
    ShowPasswordLink(form.shown, onToggleShown)
    form.error?.let { MessageBox(it, MessageKind.ERROR) }
    if (form.loading) {
        LoadingBlock("Fac contul…")
    } else {
        BigButton(text = "Fă contul", onClick = onSubmit, enabled = form.complete)
    }
}
