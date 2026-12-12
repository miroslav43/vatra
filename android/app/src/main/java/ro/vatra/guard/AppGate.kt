package ro.vatra.guard

import android.app.KeyguardManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import ro.vatra.core.model.BlockedApp
import ro.vatra.ui.theme.UiResult

/**
 * Oprește aplicațiile oprite de pe telefonul copilului: cât e ecranul aprins și telefonul deblocat, se uită cam o dată pe
 * secundă ce e în față și, dacă e ceva oprit, arată [GateActivity] peste. Stă în ShieldVpnService fiindcă doar el rulează
 * mereu.
 *
 * Cu ecranul stins sau fără nicio aplicație oprită nu verifică nimic. Fără accesul la utilizare sau fără afișarea peste
 * alte aplicații nu poate opri, așa că așteaptă; tutorele vede ce lipsește. Pe telefonul unui adult nu pornește deloc.
 */
class AppGate(context: Context) {
    private val app = context.applicationContext
    private val keyguard = app.getSystemService(KeyguardManager::class.java)
    private val usage = app.getSystemService(UsageStatsManager::class.java)

    /** Un singur fir de lucru: starea de mai jos se citește și se scrie doar de aici. */
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default.limitedParallelism(1) + CoroutineExceptionHandler { _, e ->
            Log.e(TAG, "Verificarea aplicațiilor s-a oprit până la următoarea aprindere (${e.javaClass.simpleName})")
        },
    )
    private val front = FrontApps()
    private var lastEventAt = 0L
    private var seenAtLast = 0
    private val attempts = HashMap<String, Attempt>()
    private var nextRefreshAt = 0L

    // Scrise și de pe firul principal: doar cu lacătul luat.
    private var watching: Job? = null
    private var registered = false
    private var stopped = false

    private class Attempt(val count: Int, val at: Long)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> watch()
                Intent.ACTION_SCREEN_OFF -> rest()
                Intent.ACTION_PACKAGE_ADDED, Intent.ACTION_PACKAGE_REMOVED ->
                    // La o simplă actualizare, lista aplicațiilor rămâne aceeași.
                    if (!intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) PhoneSyncWorker.now(app, INSTALL_SETTLE_S)
            }
        }
    }

    fun start() {
        scope.launch {
            if (!PhoneZone.isKidPhone()) return@launch
            PhoneSyncWorker.schedule(app)
            listen()
            if (app.getSystemService(PowerManager::class.java)?.isInteractive != false) watch()
        }
    }

    /** Definitivă; la o nouă pornire a scutului se face alt AppGate. Sigură de pe orice fir. */
    fun stop() {
        synchronized(this) {
            if (stopped) return
            stopped = true
            if (registered) app.unregisterReceiver(receiver)
        }
        scope.cancel()
    }

    private fun listen() {
        val screen = IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }
        val packages = IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply {
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        synchronized(this) {
            if (stopped) return
            ContextCompat.registerReceiver(app, receiver, screen, ContextCompat.RECEIVER_NOT_EXPORTED)
            registered = true
            ContextCompat.registerReceiver(app, receiver, packages, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }

    private fun watch() {
        synchronized(this) {
            if (stopped || watching?.isActive == true) return
            watching = scope.launch {
                launch { keepRules() }
                guard()
            }
        }
    }

    private fun rest() {
        synchronized(this) {
            watching?.cancel()
            watching = null
        }
    }

    /** Regulile de pe server, cât e ecranul aprins. Fără rețea rămân cele știute. */
    private suspend fun keepRules() {
        while (true) {
            delay((nextRefreshAt - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
            val result = PhoneZone.refresh(app)
            val seconds = if (result is UiResult.Ok) result.value.pollSeconds else DEFAULT_POLL_S
            nextRefreshAt = SystemClock.elapsedRealtime() + seconds.coerceAtLeast(MIN_POLL_S) * 1000L
        }
    }

    private suspend fun guard() {
        PhoneZone.observe(app).collectLatest { policy ->
            val listed = policy?.blocked.orEmpty()
            val safe = if (listed.isEmpty()) emptySet() else ProtectedApps.find(app)
            val blocked = listed.filter { it.packageName !in safe }.associateBy { it.packageName }
            while (blocked.isNotEmpty()) {
                if (!GuardPermissions.usage(app) || !GuardPermissions.overlay(app)) {
                    delay(NO_ACCESS_MS)
                    continue
                }
                // Permisiunile se verifică din când în când, nu la fiecare privire.
                repeat(LOOKS_PER_CHECK) {
                    look(blocked)
                    delay(LOOK_MS)
                }
            }
        }
    }

    private fun look(blocked: Map<String, BlockedApp>) {
        if (keyguard?.isKeyguardLocked == true) return
        readEvents()
        val seen = front.visible.filter { it in blocked }
        attempts.keys.retainAll(seen.toSet())
        val name = seen.firstOrNull { it in front.resumed } ?: seen.firstOrNull() ?: return
        cover(blocked.getValue(name), inFront = name in front.resumed)
    }

    /** Doar evenimentele noi, de la ultimul văzut încoace. La pornire citește și câteva ore din urmă. */
    private fun readEvents() {
        val now = System.currentTimeMillis()
        if (lastEventAt == 0L || lastEventAt > now) { // la început sau după ce ceasul a fost dat înapoi
            lastEventAt = if (lastEventAt == 0L) now - LOOKBACK_MS else now
            seenAtLast = 0
        }
        val events = usage?.queryEvents(lastEventAt, now + AHEAD_MS) ?: return
        val event = UsageEvents.Event()
        var known = seenAtLast
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.timeStamp == lastEventAt && known > 0) {
                known--
                continue
            }
            front.onEvent(event)
            if (event.timeStamp == lastEventAt) {
                seenAtLast++
            } else {
                lastEventAt = event.timeStamp
                seenAtLast = 1
            }
        }
    }

    /**
     * Arată ecranul „oprit”. Dacă după câteva secunde aplicația e tot în față (ecran împărțit pe un Android mai vechi),
     * trimite întâi telefonul acasă. Rămasă doar în fereastra mică, ecranul revine de câteva ori, cu rugămintea de a o
     * închide, apoi renunță: telefonul trebuie să rămână bun de folosit.
     */
    private fun cover(target: BlockedApp, inFront: Boolean) {
        val now = SystemClock.elapsedRealtime()
        val last = attempts[target.packageName]
        if (last != null) {
            if (now - last.at < (RETRY_MS * last.count).coerceAtMost(MAX_RETRY_MS)) return
            // Cu ecranul „oprit” deja în față, aplicația de dedesubt mai are nevoie de puțin ca să se oprească.
            if (!inFront && (last.count >= MAX_SMALL_WINDOW_TRIES || app.packageName in front.resumed)) return
        }
        // Ecranul de pornire sau tastatura s-au putut schimba de când am citit regulile.
        if (!GuardPermissions.overlay(app) || target.packageName in ProtectedApps.find(app)) return
        val count = (last?.count ?: 0) + 1
        attempts[target.packageName] = Attempt(count, now)
        GateActivity.show(app, target, homeFirst = count > 1 && inFront, smallWindow = count > 1 && !inFront)
    }

    private companion object {
        const val TAG = "VatraGuard"
        const val LOOK_MS = 1_000L
        const val LOOKS_PER_CHECK = 10
        const val NO_ACCESS_MS = 10_000L
        const val RETRY_MS = 3_000L
        const val MAX_RETRY_MS = 30_000L
        const val MAX_SMALL_WINDOW_TRIES = 4
        const val DEFAULT_POLL_S = 60
        const val MIN_POLL_S = 15
        const val INSTALL_SETTLE_S = 10L
        const val AHEAD_MS = 1_000L
        const val LOOKBACK_MS = 6 * 60 * 60 * 1000L
    }
}
