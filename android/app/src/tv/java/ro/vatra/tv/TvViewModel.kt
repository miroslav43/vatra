package ro.vatra.tv

import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ro.vatra.app.VatraApp
import ro.vatra.core.KidNotice
import ro.vatra.core.Session
import ro.vatra.core.model.AcceptResponse
import ro.vatra.core.model.AdultPauseRequest
import ro.vatra.core.model.HelpCard
import ro.vatra.core.model.ItemOut
import ro.vatra.core.model.KidEventIn
import ro.vatra.core.model.KidEventsRequest
import ro.vatra.core.model.KidPolicy
import ro.vatra.core.model.NoticeSeen
import ro.vatra.core.model.TargetKind
import ro.vatra.core.net.Net
import ro.vatra.core.net.TrustedClock
import ro.vatra.shield.ShieldController
import ro.vatra.shield.ShieldRules
import ro.vatra.shield.onSessionLost
import ro.vatra.ui.theme.UiResult
import ro.vatra.ui.theme.uiCall
import java.time.Duration
import java.time.Instant

enum class TvPhase { LOADING, PAIRING, CONNECTED }

/** Paginile de după conectare. [key] ține minte poziția în listă și cardul ales. */
sealed class TvPage(val key: String) {
    data object Home : TvPage("home")
    data object Search : TvPage("search")
    data object Pin : TvPage("pin")
    data object Settings : TvPage("settings")
    data object Notice : TvPage("notice")
    data class Channel(val item: ItemOut) : TvPage("channel:${item.target}")
    data class Player(val item: ItemOut) : TvPage("player:${item.target}")
}

/** Starea televizorului: conectarea, politica, minutele de azi și paginile. Totul pe firul principal. */
class TvViewModel : ViewModel() {

    private val app = VatraApp.instance
    private val store = TvStore(app)
    private val queue = WatchQueue(app)

    /** O singură discuție cu serverul odată: minutele trimise și politica nu se calcă una pe alta. */
    private val netLock = Mutex()

    val pairing = TvPairing(app, ::connect)
    val meter = WatchMeter(::onWatched)
    val browse = TvBrowse(this, viewModelScope)
    val asks = TvAsk(this, viewModelScope)

    var phase by mutableStateOf(TvPhase.LOADING); private set
    var policy by mutableStateOf<KidPolicy?>(null); private set

    /** Informarea a fost citită pe televizorul acesta, la treapta de acum. Până atunci nu pleacă nimic. */
    var noticeRead by mutableStateOf(false); private set
    var offline by mutableStateOf(false); private set
    var wasDisconnected by mutableStateOf(false); private set
    var problem by mutableStateOf<String?>(null); private set
    var help by mutableStateOf<HelpCard?>(null); private set
    var usedSeconds by mutableIntStateOf(0); private set
    var pausedUntil by mutableStateOf<Instant?>(null); private set
    var shieldStep by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set

    /** Un mesaj scurt pe pagina curentă; dispare la schimbarea paginii. */
    var note by mutableStateOf<String?>(null)

    /** Tastele telecomenzii cât e deschis playerul; le dă mai departe TvActivity. */
    var playerKeys: ((KeyEvent) -> Boolean)? = null

    private var shieldTried = false

    /** Ziua și limita la care s-a ajuns: serverul rotunjește minutele, iar „Gata pe azi” nu trebuie să pâlpâie. */
    private var limitHit by mutableStateOf<Pair<Instant?, Int?>?>(null)
    val limitReached: Boolean get() = limitHit != null

    private val pages = mutableStateListOf<TvPage>(TvPage.Home)
    val page: TvPage get() = pages.last()
    val lastFocus = HashMap<String, String>()

    init {
        viewModelScope.launch {
            policy = store.policy()
            checkNotice()
            refreshClock()
            phase = if (Session.token().isNullOrBlank()) TvPhase.PAIRING else TvPhase.CONNECTED
            sync()
        }
    }

    fun pollMs(): Long = (policy?.pollSeconds ?: RETRY_SECONDS).coerceIn(RETRY_SECONDS, MAX_POLL_SECONDS) * 1_000L

    // ------------------------------------------------ paginile

    fun open(next: TvPage) {
        note = null
        if (page != next) pages.add(next)
    }

    fun back() {
        note = null
        if (pages.size > 1) pages.removeAt(pages.lastIndex)
    }

    val canGoBack: Boolean get() = pages.size > 1

    private fun goHome() {
        while (pages.size > 1) pages.removeAt(pages.lastIndex)
    }

    /** Ieșit din prim-plan: cardul de ajutor nu rămâne pe ecran pentru următorul om din cameră. */
    fun onHidden() {
        help = null
        meter.flush()
        asks.onHidden()
        shieldTried = false
    }

    // ------------------------------------------------ conectarea

    /** Un pas al conectării; merge până la capăt și dacă ecranul dispare: `READY` vine o singură dată. */
    suspend fun pairStep(): Long = viewModelScope.async { pairing.step() }.await()

    private suspend fun connect(session: AcceptResponse) {
        Session.save(session)
        wasDisconnected = false
        phase = TvPhase.CONNECTED
        sync()
    }

    /** 401: tutorele a deconectat televizorul. Nu rămâne nimic local, nici YouTube-ul blocat. */
    private suspend fun disconnect() {
        onSessionLost(app)
        goHome()
        meter.finish()
        queue.clear()      // copia din memorie; fișierul l-a golit onSessionLost
        browse.clear()
        asks.onHidden()
        policy = null
        noticeRead = false
        pausedUntil = null
        limitHit = null
        help = null
        shieldStep = false
        wasDisconnected = true
        pairing.reset()
        phase = TvPhase.PAIRING
    }

    /** true dacă răspunsul a fost 401 și televizorul s-a întors la cod. */
    suspend fun handledDisconnect(error: UiResult.Error): Boolean {
        if (error.httpCode != UNAUTHORIZED) return false
        if (phase == TvPhase.CONNECTED) disconnect()
        return true
    }

    // ------------------------------------------------ politica și minutele

    /** Trimite minutele rămase, apoi ia politica. Fără rețea rămâne ultima copie. */
    suspend fun sync() {
        if (phase != TvPhase.CONNECTED) return
        netLock.withLock {
            sendWatched()
            if (phase != TvPhase.CONNECTED) return
            when (val result = uiCall(TAG, "politica") { Net.kids().policy() }) {
                is UiResult.Ok -> accept(result.value)
                is UiResult.Error -> if (!handledDisconnect(result)) {
                    offline = true
                    problem = if (result.httpCode == CONFLICT) {
                        "Zona copilului nu e pornită. Cere-i unui părinte să deschidă „Copiii mei” în Vatra."
                    } else {
                        "Nu pot ajunge la Vatra. Verifică internetul televizorului; încerc singur din nou."
                    }
                }
            }
        }
        refreshClock()
    }

    private fun accept(next: KidPolicy) {
        offline = false
        problem = null
        policy = next
        checkNotice()
        store.savePolicy(next)
        val playing = (page as? TvPage.Player)?.item
        if (playing != null && !KidRules.allowed(next, playing)) {
            back()
            note = "Video-ul acesta nu mai e pe lista ta."
        }
        if (next.noticeSeen) startShield()
    }

    private fun checkNotice() {
        noticeRead = policy?.let { it.noticeSeen && store.noticeShown(it) } == true
    }

    private suspend fun sendWatched() {
        while (phase == TvPhase.CONNECTED && pausedUntil == null && noticeRead) {
            val batch = queue.nextBatch()
            if (batch.isEmpty()) return
            when (val result = uiCall(TAG, "minutele") { Net.kids().sendEvents(KidEventsRequest(batch)) }) {
                is UiResult.Ok -> {
                    queue.remove(batch)
                    policy = policy?.copy(minutesToday = result.value.minutesToday)
                    result.value.help?.let(::showHelp)
                }
                is UiResult.Error -> {
                    if (handledDisconnect(result)) return
                    // Date pe care serverul nu le primește niciodată: nu le ținem în coadă la nesfârșit.
                    if (result.httpCode in REJECTED) queue.remove(batch) else return
                }
            }
        }
    }

    private fun onWatched(event: KidEventIn) {
        if (pausedUntil != null || phase != TvPhase.CONNECTED) return
        queue.add(event)
        refreshClock()
        viewModelScope.launch {
            netLock.withLock { sendWatched() }
            refreshClock()
        }
    }

    /** O dată pe secundă cât rulează un video. */
    fun onPlayerTick() {
        meter.tick()
        refreshClock()
    }

    /** Ce se schimbă doar pentru că trece timpul: pauza, minutele de azi, limita. */
    private fun refreshClock() {
        val current = policy ?: return
        val now = TrustedClock.now()
        val until = current.pausedUntil?.let(::instantOrNull)?.let { minOf(it, now.plus(MAX_PAUSE)) }
        pausedUntil = until?.takeIf { it > now }
        ShieldRules.pauseUntil(app, pausedUntil?.toEpochMilli() ?: 0)

        // O zi nouă începe când o spune serverul. Dacă el nu răspunde, la 24 de ore măsurate după ora lui; după o
        // repornire fără internet nu știm ora exactă, deci rămân minutele ultimei zile știute.
        val dayStart = current.dayStart?.let(::instantOrNull)
        val daysPast = if (dayStart != null && TrustedClock.isExact) Duration.between(dayStart, now).toDays().coerceAtLeast(0) else 0
        val today = dayStart?.plus(Duration.ofDays(daysPast))
        val counted = if (daysPast == 0L) current.minutesToday * 60 else 0
        usedSeconds = counted + queue.secondsSince(today) + meter.liveSeconds
        val hit = limitHit
        if (KidRules.limitReached(current, usedSeconds)) {
            if (hit == null) goHome()
            limitHit = today to current.dailyMinutes
        } else if (hit != null && (hit != today to current.dailyMinutes || KidRules.clearlyUnderLimit(current, usedSeconds))) {
            limitHit = null
        }
    }

    // ------------------------------------------------ ce apasă copilul

    /** Se ține minte treapta citită: dacă a crescut între timp, informarea apare din nou. */
    fun confirmNotice() {
        val read = policy ?: return
        if (KidNotice.isOutdated(read.noticeVersion)) return      // NoticeScreen cere actualizarea
        act("informarea", { Net.kids().noticeSeen(NoticeSeen(KidNotice.VERSION, KidNotice.VERSION)) }) {
            store.saveNoticeShown(read.tier)
            policy = policy?.copy(noticeSeen = true)
            checkNotice()
            startShield()
        }
    }

    /** Pornește ce e permis; altfel cere voie. */
    fun choose(item: ItemOut) {
        val current = policy ?: return
        note = null
        when {
            !KidRules.allowed(current, item) ->
                if (item.target in current.pending) note = "Am cerut deja. Așteptăm răspunsul." else asks.ask(item)
            item.kind == TargetKind.CHANNEL -> {
                open(TvPage.Channel(item))
                browse.loadChannel(item)
            }
            item.embeddable == false -> note = "Video-ul acesta nu poate fi văzut aici."
            else -> open(TvPage.Player(item))
        }
    }

    /** După o aprobare: regulile noi o știu și nimic altceva nu ține locul listei. */
    fun canStart(item: ItemOut): Boolean =
        policy?.let { KidRules.allowed(it, item) } == true && noticeRead && help == null && pausedUntil == null && !limitReached

    /** Până la politica următoare: cererea așteaptă un părinte sau tocmai a primit răspuns. */
    fun setPending(target: String, waiting: Boolean) {
        policy = policy?.let { it.copy(pending = if (waiting) (it.pending + target).distinct() else it.pending - target) }
    }

    fun showHelp(card: HelpCard) {
        browse.clear()     // ce a scris copilul nu rămâne pe ecran
        help = card
    }

    fun closeHelp() {
        help = null
    }

    // ------------------------------------------------ pauza pentru adulți

    fun startPause(pin: String, onWrong: () -> Unit) {
        if (busy) return
        busy = true
        note = null
        viewModelScope.launch {
            val result = uiCall(TAG, "pauza") { Net.kids().adultPause(AdultPauseRequest(pin)) }
            busy = false
            when (result) {
                is UiResult.Ok -> {
                    goHome()
                    policy = policy?.copy(pausedUntil = result.value.pausedUntil)
                    refreshClock()
                }
                is UiResult.Error -> if (!handledDisconnect(result)) {
                    onWrong()
                    note = when (result.httpCode) {
                        FORBIDDEN -> "PIN-ul nu e bun. Mai încearcă."
                        CONFLICT -> "Nu e pus încă un PIN. Părintele îl alege din Vatra, pe telefon."
                        TOO_MANY -> "Prea multe încercări. Așteaptă câteva minute."
                        else -> result.message
                    }
                }
            }
        }
    }

    fun endPause() = act("sfârșitul pauzei", { Net.kids().endAdultPause() }) {
        policy = policy?.copy(pausedUntil = null)
        refreshClock()
    }

    // ------------------------------------------------ scutul

    /** Cu acordul VPN dat, scutul pornește singur; fără el, întrebăm o dată, după informare. */
    private fun startShield() {
        if (ShieldController.running.value) return
        if (ShieldController.prepareIntent(app) != null) {
            shieldStep = !store.shieldAsked
        } else if (!shieldTried) {
            shieldTried = true
            ShieldController.start(app)
        }
    }

    fun closeShieldStep() {
        store.shieldAsked = true
        shieldStep = false
    }

    /** Un apel scurt, câte unul odată; eroarea ajunge în [note]. */
    private fun <T> act(what: String, call: suspend () -> T, onOk: (T) -> Unit) {
        if (busy) return
        busy = true
        note = null
        viewModelScope.launch {
            val result = uiCall(TAG, what, call)
            busy = false
            when (result) {
                is UiResult.Ok -> onOk(result.value)
                is UiResult.Error -> if (!handledDisconnect(result)) note = result.message
            }
        }
    }

    override fun onCleared() = meter.finish()

    companion object {
        const val TAG = "VatraTv"
        private const val UNAUTHORIZED = 401
        private const val FORBIDDEN = 403
        private const val CONFLICT = 409
        private const val TOO_MANY = 429
        private val REJECTED = setOf(400, 413, 422)
        private const val RETRY_SECONDS = 5
        private const val MAX_POLL_SECONDS = 60
        private val MAX_PAUSE: Duration = Duration.ofMinutes(120)   // ADULT_PAUSE_MINUTES
    }
}
