package ro.vatra.tv

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ro.vatra.core.model.ChannelVideosRequest
import ro.vatra.core.model.ItemOut
import ro.vatra.core.model.KidSearchRequest
import ro.vatra.core.net.Net
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.uiCall

/** Listele venite la cerere: video-urile unui canal și rezultatele căutării. Doar în memorie. */
class TvBrowse(private val vm: TvViewModel, private val scope: CoroutineScope) {

    var text by mutableStateOf("")
    var results by mutableStateOf<List<ItemOut>?>(null); private set
    var searching by mutableStateOf(false); private set
    var searchNote by mutableStateOf<String?>(null); private set

    var channelVideos by mutableStateOf<List<ItemOut>?>(null); private set
    var channelNote by mutableStateOf<String?>(null); private set

    private var channelJob: Job? = null

    fun clear() {
        text = ""
        results = null
        searchNote = null
    }

    /** Serverul notează singur căutarea, după filtrul de pericol; aici nu se salvează nimic. */
    fun search() {
        val query = text.trim().take(MAX_QUERY)
        if (query.isEmpty() || searching) return
        searching = true
        searchNote = null
        vm.note = null
        scope.launch {
            val result = uiCall(TvViewModel.TAG, "căutarea") { Net.kids().search(KidSearchRequest(query)) }
            searching = false
            when (result) {
                is UiResult.Ok -> {
                    val card = result.value.help
                    if (card != null) {
                        vm.showHelp(card)
                    } else {
                        results = result.value.items.map { it.item }
                        if (results.isNullOrEmpty()) searchNote = "Nu am găsit nimic. Încearcă alte cuvinte."
                    }
                }
                is UiResult.Error -> if (!vm.handledDisconnect(result)) {
                    results = null
                    searchNote = when (result.httpCode) {
                        FORBIDDEN -> "Căutarea nu e pornită pentru tine. Alege din lista ta."
                        CONFLICT -> "Citește întâi cum funcționează Vatra, apoi poți căuta."
                        TOO_MANY -> "Ai căutat de multe ori la rând. Mai încearcă peste puțin timp."
                        UNAVAILABLE -> "Căutarea nu merge încă. Spune-i părintelui; până atunci, alege din lista ta."
                        else -> result.message
                    }
                }
            }
        }
    }

    fun loadChannel(channel: ItemOut) {
        channelJob?.cancel()
        channelVideos = null
        channelNote = null
        channelJob = scope.launch {
            val body = ChannelVideosRequest(channel.target)
            when (val result = uiCall(TvViewModel.TAG, "canalul") { Net.kids().channelVideos(body) }) {
                is UiResult.Ok -> {
                    // Canalul e știut și când serverul nu-l repetă pe fiecare video: de el depinde decizia (KidRules).
                    channelVideos = result.value.items.map { it.copy(channelId = it.channelId ?: channel.target) }
                    if (result.value.items.isEmpty()) channelNote = "Canalul nu are încă video-uri."
                }
                is UiResult.Error -> if (!vm.handledDisconnect(result)) {
                    channelNote = when (result.httpCode) {
                        FORBIDDEN -> "Canalul acesta nu mai e pe lista ta."
                        UNAVAILABLE -> "Nu pot aduce acum video-urile canalului. Încearcă mai târziu."
                        else -> result.message
                    }
                }
            }
        }
    }

    companion object {
        private const val MAX_QUERY = 200
        private const val FORBIDDEN = 403
        private const val CONFLICT = 409
        private const val TOO_MANY = 429
        private const val UNAVAILABLE = 503
    }
}
