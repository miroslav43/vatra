package ro.vatra.tv

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import ro.vatra.core.model.ItemOut
import ro.vatra.core.model.KidRequestCreate
import ro.vatra.core.model.KidRequestOut
import ro.vatra.core.model.KidRequestState
import ro.vatra.core.net.Net
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.uiCall

/**
 * „Cer voie”: serverul răspunde uneori pe loc, după câteva secunde, alteori cererea pleacă la părinte. Cât se
 * așteaptă, lista, PIN-ul și playerul merg mai departe. Nimic de aici nu se salvează.
 */
class TvAsk(private val vm: TvViewModel, private val scope: CoroutineScope) {

    /** Ce s-a cerut și n-are încă răspuns; câte una odată. */
    var asking by mutableStateOf<ItemOut?>(null); private set

    /** Refuzate pe loc de program: o nouă apăsare trimite cererea la un părinte, iar cardul o spune. */
    private val refused = mutableStateMapOf<String, Boolean>()

    /** Pagina de pe care s-a cerut; null dacă între timp televizorul a trecut la altceva. */
    private var askedFrom: TvPage? = null

    fun isRefused(target: String): Boolean = target in refused

    /** Ieșit din prim-plan: nimic nu pornește singur în fundal. */
    fun onHidden() {
        askedFrom = null
        refused.clear()
    }

    fun ask(item: ItemOut) {
        val current = asking
        when {
            current == null -> send(item)
            current.target != item.target -> vm.note = "Întreb pe rând. Mai așteaptă puțin."
        }
    }

    private fun send(item: ItemOut) {
        asking = item
        askedFrom = vm.page
        scope.launch {
            val result = uiCall(TvViewModel.TAG, "cererea") { Net.kids().ask(KidRequestCreate(item.kind, item.target)) }
            if (result is UiResult.Ok && result.value.state == KidRequestState.APPROVED) vm.sync()
            asking = null
            when (result) {
                is UiResult.Ok -> onAnswer(item, result.value)
                is UiResult.Error -> if (!vm.handledDisconnect(result)) tell(result.message)
            }
        }
    }

    private fun onAnswer(item: ItemOut, answer: KidRequestOut) = when (answer.state) {
        KidRequestState.OPEN -> {
            refused.remove(item.target)
            vm.setPending(item.target, waiting = true)
            tell(null)
        }
        KidRequestState.DENIED -> {
            refused[item.target] = true
            vm.setPending(item.target, waiting = false)
            tell(answer.answerText ?: TvTexts.REFUSED)
        }
        KidRequestState.APPROVED ->
            if (stillHere() && vm.canStart(item)) vm.choose(item) else tell(answer.answerText ?: TvTexts.APPROVED)
    }

    private fun tell(text: String?) {
        if (stillHere()) vm.note = text
    }

    private fun stillHere(): Boolean = askedFrom == vm.page
}
