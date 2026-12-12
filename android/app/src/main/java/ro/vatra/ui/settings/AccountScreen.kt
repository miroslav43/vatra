package ro.vatra.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.navigation.NavController
import ro.vatra.R
import ro.vatra.app.onboarding.CreateAccountForm
import ro.vatra.app.onboarding.RecoveryCodeStep
import ro.vatra.app.onboarding.ShownRecoveryCode
import ro.vatra.core.Session
import ro.vatra.core.model.Role
import ro.vatra.core.net.accountCall
import ro.vatra.ui.theme.GroupedList
import ro.vatra.ui.theme.IconTile
import ro.vatra.ui.theme.ListRow
import ro.vatra.ui.theme.LoadingBlock
import ro.vatra.ui.theme.MenuRow
import ro.vatra.ui.theme.MessageBox
import ro.vatra.ui.theme.MessageKind
import ro.vatra.ui.theme.RowDivider
import ro.vatra.ui.theme.SecondaryButton
import ro.vatra.ui.theme.SectionNote
import ro.vatra.ui.theme.SectionTitle
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.VatraColors
import ro.vatra.ui.theme.VatraScreen

private const val MODE_MAIN = "main"
private const val MODE_PASSWORD = "password"
private const val MODE_NEW_CODE = "newcode"
private const val MODE_DEVICES = "devices"
private const val MODE_CODE = "code"
private const val HTTP_NOT_FOUND = 404
private const val HTTP_NOT_IMPLEMENTED = 501

/** Ce știe ecranul „Contul meu” despre cont. */
sealed interface AccountState {
    data object Loading : AccountState

    data class Failed(val message: String) : AccountState

    /** Adult sau bunic fără cont: poate să-și facă unul. */
    data object None : AccountState

    data class Mine(val username: String) : AccountState

    /** Copil: contul îl pune și îl schimbă tutorele; [username] null = încă nu are. */
    data class Managed(val username: String?) : AccountState
}

/** Ce poate face omul de pe „Contul meu”. */
class AccountActions(
    val onBack: () -> Unit,
    val onRetry: () -> Unit,
    val onPassword: () -> Unit,
    val onNewCode: () -> Unit,
    val onDevices: () -> Unit,
    val onLogout: () -> Unit,
)

internal suspend fun loadAccountState(): AccountState = when (val result = accountCall("contul meu") { account() }) {
    is UiResult.Ok -> {
        val name = result.value.username
        when {
            result.value.managedByGuardian -> AccountState.Managed(name)
            name != null -> AccountState.Mine(name)
            else -> AccountState.None
        }
    }
    is UiResult.Error ->
        if (result.httpCode == HTTP_NOT_FOUND || result.httpCode == HTTP_NOT_IMPLEMENTED) {
            AccountState.Failed("Serverul nu are încă conturile. Încearcă mai târziu.")
        } else {
            AccountState.Failed(result.message)
        }
}

/**
 * „Contul meu” (Setări → Cont): numele de utilizator, schimbarea parolei (vine cu un cod de recuperare nou, arătat cu
 * același ecran ca la creare), cod nou (cere parola), „Unde sunt conectat” și „Ieși din cont”. Cine nu are cont își
 * poate face unul aici. Copilul vede doar cu ce nume intră și „Ieși din cont”, cu PIN-ul părintelui.
 */
@Composable
fun AccountScreen(nav: NavController) {
    var state by remember { mutableStateOf<AccountState>(AccountState.Loading) }
    var role by remember { mutableStateOf<Role?>(null) }
    var mode by rememberSaveable { mutableStateOf(MODE_MAIN) }
    var askLogout by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(attempt) {
        role = Session.member()?.role
        state = AccountState.Loading
        state = loadAccountState()
    }
    // Codul de recuperare nu se sare cu „Înapoi”: se arată o singură dată.
    BackHandler(enabled = mode != MODE_MAIN) { if (mode != MODE_CODE) mode = MODE_MAIN }

    val backToMain: () -> Unit = {
        mode = MODE_MAIN
        attempt += 1
    }
    when (mode) {
        MODE_PASSWORD -> ChangePasswordStep(onCode = { mode = MODE_CODE }, onBack = { mode = MODE_MAIN })
        MODE_NEW_CODE -> NewCodeStep(onCode = { mode = MODE_CODE }, onBack = { mode = MODE_MAIN })
        MODE_DEVICES -> DevicesStep(onBack = { mode = MODE_MAIN })
        MODE_CODE -> ShownCode(renewed = state is AccountState.Mine, onDone = backToMain)
        else -> AccountContent(
            state = state,
            error = error,
            actions = AccountActions(
                onBack = { nav.popBackStack() },
                onRetry = { attempt += 1 },
                onPassword = { mode = MODE_PASSWORD },
                onNewCode = { mode = MODE_NEW_CODE },
                onDevices = { mode = MODE_DEVICES },
                onLogout = { askLogout = true },
            ),
            createForm = { CreateAccountForm(onCreated = { mode = MODE_CODE }) },
        )
    }
    if (askLogout) {
        LogoutFlow(
            who = LogoutWho(isMinor = role == Role.MINOR, hasAccount = state !is AccountState.None),
            onClose = { askLogout = false },
            onError = { error = it },
        )
    }
}

/** Codul de recuperare de arătat. Dacă s-a pierdut din memorie (procesul a fost oprit), se întoarce la cont. */
@Composable
private fun ShownCode(renewed: Boolean, onDone: () -> Unit) {
    val code = ShownRecoveryCode.value
    if (code == null) {
        LaunchedEffect(Unit) { onDone() }
        LoadingBlock()
        return
    }
    val intro = if (renewed) {
        "Acesta e codul tău nou de recuperare. Cel de dinainte nu mai merge."
    } else {
        "Dacă îți pierzi telefonul sau uiți parola, cu acest cod îți faci altă parolă și intri din nou în cont."
    }
    RecoveryCodeStep(code = code, onDone = onDone, intro = intro)
}

/** @param createForm formularul pentru un cont nou; vine din afară, fiindcă vorbește cu serverul. */
@Composable
fun AccountContent(state: AccountState, error: String?, actions: AccountActions, createForm: @Composable () -> Unit) {
    VatraScreen(title = "Contul meu", onBack = actions.onBack) {
        error?.let { MessageBox(it, MessageKind.ERROR) }
        when (state) {
            AccountState.Loading -> LoadingBlock()
            is AccountState.Failed -> {
                MessageBox(state.message, MessageKind.ERROR)
                SecondaryButton(text = "Încearcă din nou", onClick = actions.onRetry)
            }
            AccountState.None -> {
                MessageBox(
                    "Încă nu ai cont. Fără el, dacă îți schimbi sau îți pierzi telefonul, " +
                        "nu mai poți intra în familie.",
                    MessageKind.INFO,
                )
                createForm()
                LogoutRow(actions.onLogout, "Fără cont nu te mai poți întoarce în familie după ce ieși.")
            }
            is AccountState.Mine -> {
                SectionTitle("Cum intri")
                GroupedList { ListRow(title = "Numele de utilizator", detail = state.username) }
                SectionTitle("Securitate")
                GroupedList {
                    MenuRow("Schimbă parola", R.drawable.ic_lock, actions.onPassword)
                    RowDivider()
                    MenuRow(
                        "Cod de recuperare nou",
                        R.drawable.ic_shield,
                        actions.onNewCode,
                        detail = "Dacă l-ai pierdut",
                    )
                    RowDivider()
                    MenuRow(
                        "Unde sunt conectat",
                        R.drawable.ic_computer,
                        actions.onDevices,
                        detail = "Telefoane, televizoare și browsere",
                    )
                }
                LogoutRow(actions.onLogout, "Intri la loc cu „Am cont”, cu numele și parola ta.")
            }
            is AccountState.Managed -> {
                SectionTitle("Cum intri")
                GroupedList {
                    ListRow(title = "Numele tău", detail = state.username ?: "Părintele tău încă nu ți-a făcut cont")
                }
                SectionNote("Parola ți-o schimbă părintele, din „Copiii mei”. Dacă ai uitat-o, spune-i lui.")
                LogoutRow(actions.onLogout, "Ai nevoie de PIN-ul părintelui.")
            }
        }
    }
}

@Composable
private fun LogoutRow(onLogout: () -> Unit, note: String) {
    SectionTitle("Ieșire")
    GroupedList {
        ListRow(
            title = "Ieși din cont",
            titleColor = VatraColors.Danger,
            onClick = onLogout,
            leading = { IconTile(R.drawable.ic_close, VatraColors.Danger) },
        )
    }
    SectionNote(note)
}
