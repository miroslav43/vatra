package ro.vatra.shield

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.database.SQLException
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.OsConstants
import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ro.vatra.BuildConfig
import ro.vatra.app.MainActivity
import ro.vatra.core.db.VatraDb
import ro.vatra.core.model.Category
import ro.vatra.guard.AppGate

/**
 * Scutul: un VPN local care interceptează DOAR DNS-ul (F3, WP-C3).
 *
 * Interfața are adresa [VIRTUAL_ADDRESS], un singur server DNS, virtual, [VIRTUAL_DNS], și o singură rută,
 * spre el (/32). Restul traficului IPv4 nu intră în tunel, iar IPv6 este lăsat să treacă pe lângă
 * (`allowFamily(AF_INET6)`; fără asta, Android ar bloca tot IPv6-ul telefonului). Aplicația Vatra este
 * exclusă din VPN: apelurile ei la server și DNS-ul ei nu trec prin filtru.
 *
 * Fiecare interogare: BLOCK după liste → NXDOMAIN + contor zilnic + notificare; altfel trimisă mai departe
 * (DnsTunnel). Domeniile nu se loghează și nu se păstrează; rămâne doar contorul de azi (ShieldStats).
 * Excepția declarată: în zona copilului, după ce el citește informarea, tutorele vede ce s-a blocat (BlockedReports).
 *
 * Prim-planul: startForeground(systemExempted) DOAR după establish(), în try/catch; dacă sistemul refuză,
 * rămâne notificarea permanentă simplă (INTERFACES-android.md §4).
 */
class ShieldVpnService : VpnService() {

    private val errors = CoroutineExceptionHandler { _, e -> Log.e(TAG, "Eroare neașteptată în scut", e) }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + errors)
    private var startJob: Job? = null

    @Volatile
    private var session: TunnelSession? = null

    /** Citit de tunel la fiecare întrebare: o valoare simplă, schimbată din [KidZone.observe]. */
    @Volatile
    private var strictYoutube = false

    /** Tot ce ține de un tunel pornit; se oprește dintr-o bucată. [appGate]: doar pe telefon (WP-K2). */
    private class TunnelSession(val tunnel: DnsTunnel, val scope: CoroutineScope, val appGate: AppGate?)

    /** Domeniu → momentul ultimei blocări raportate, ca A + AAAA + reîncercările să numere o dată. Doar în memorie. */
    private val recentBlocks = object : LinkedHashMap<String, Long>(RECENT_CAPACITY, LOAD_FACTOR, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean = size > RECENT_CAPACITY
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                teardown(reportInactive = true)
                stopSelf()
                return START_NOT_STICKY
            }
            // ACTION_START din aplicație, SERVICE_INTERFACE de la „VPN permanent” din setări, null la
            // repornirea după ce sistemul a oprit procesul (START_STICKY).
            ACTION_START, VpnService.SERVICE_INTERFACE, null -> startShield()
            else -> Log.w(TAG, "Acțiune necunoscută pentru scut")
        }
        return START_STICKY
    }

    private fun startShield() {
        if (session != null || startJob?.isActive == true) return
        if (VpnService.prepare(this) != null) {
            fail("Scutul are nevoie de acordul tău pentru VPN. Apasă „Pornește scutul”.")
            return
        }
        startJob = serviceScope.launch {
            try {
                ShieldRules.ensureStaticLoaded(applicationContext)
                val dynamic = withContext(Dispatchers.IO) { VatraDb.get(applicationContext).shieldDomains().all() }
                ShieldRules.setDynamic(dynamic)
            } catch (e: SQLException) {
                // Fără lista dinamică pornim doar cu listele locale; nu e un motiv să lăsăm telefonul neprotejat.
                Log.e(TAG, "Lista dinamică nu s-a putut citi; pornesc cu listele locale", e)
            }
            val tun = establishTunnel() ?: return@launch
            onTunnelEstablished(tun)
        }
    }

    private fun establishTunnel(): ParcelFileDescriptor? {
        val builder = Builder()
            .setSession(SESSION_NAME)
            .addAddress(VIRTUAL_ADDRESS, 32)
            .addDnsServer(VIRTUAL_DNS)
            .addRoute(VIRTUAL_DNS, 32)
            .allowFamily(OsConstants.AF_INET6)
            .setMtu(MTU)
            .setBlocking(true)
            .setMetered(false)          // moștenește „cu date limitate” de la rețeaua de dedesubt
            .setConfigureIntent(openAppIntent())
        try {
            builder.addDisallowedApplication(packageName)
        } catch (e: PackageManager.NameNotFoundException) {
            Log.w(TAG, "Nu pot exclude aplicația din VPN; DNS-ul ei trece prin filtru", e)
        }
        return try {
            builder.establish() ?: run {
                fail("Scutul nu a primit acordul pentru VPN. Apasă din nou „Pornește scutul”.")
                null
            }
        } catch (e: IllegalStateException) {
            Log.e(TAG, "establish() a eșuat", e)
            fail("Telefonul nu a putut porni scutul. Încearcă din nou.")
            null
        } catch (e: SecurityException) {
            Log.e(TAG, "establish() a fost refuzat", e)
            fail("Telefonul nu a permis pornirea scutului.")
            null
        }
    }

    private fun onTunnelEstablished(tun: ParcelFileDescriptor) {
        val workScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(FORWARD_PARALLELISM) + errors)
        val classifier = ShieldClassifier(applicationContext, workScope)
        val tunnel = DnsTunnel(
            tun = tun,
            forwarder = DnsForwarder(this),
            scope = workScope,
            onBlocked = { domain, category -> workScope.launch { reportBlock(domain, category) } },
            onSuspicious = classifier::maybeClassify,
            strictYoutube = { strictYoutube },
        )
        // Serviciul acesta rulează mereu, deci tot el oprește și jocurile. AppGate pornește singur doar la un copil.
        val appGate = if (BuildConfig.TV) null else AppGate(applicationContext)
        session = TunnelSession(tunnel, workScope, appGate)
        tunnel.start()
        appGate?.start()
        workScope.launch {
            VatraDb.get(applicationContext).shieldDomains().observeAll().collect { ShieldRules.setDynamic(it) }
        }
        workScope.launch {
            KidZone.observe(applicationContext).collect { strictYoutube = it != null && it.tier <= STRICT_YOUTUBE_MAX_TIER }
        }
        ShieldController.setLastError(null)
        ShieldController.setRunning(true)
        goForeground()
        reportStatus(active = true)
        ShieldSyncWorker.schedule(applicationContext)
        Log.i(TAG, "Scutul este activ")
    }

    /** Familia vede o singură stare a scutului pentru copil, cea a telefonului: televizorul nu o suprascrie. */
    private fun reportStatus(active: Boolean) {
        if (!BuildConfig.TV) ShieldStatusWorker.enqueue(applicationContext, active)
    }

    /** Cel mult o raportare pe domeniu la [REPEAT_WINDOW_MS]: o pagină blocată face mai multe interogări. */
    private suspend fun reportBlock(domain: String, category: Category) {
        if (BuildConfig.TV) return   // aplicațiile televizorului întreabă mereu de YouTube: fără contor și notificări
        val now = SystemClock.elapsedRealtime()
        val isNew = synchronized(recentBlocks) {
            val last = recentBlocks[domain]
            if (last != null && now - last < REPEAT_WINDOW_MS) {
                false
            } else {
                recentBlocks[domain] = now
                true
            }
        }
        if (!isNew) return
        BlockedReports.onBlocked(applicationContext, domain)  // doar în zona copilului, după informare
        try {
            ShieldStats.recordBlock(applicationContext)
        } catch (e: SQLException) {
            Log.e(TAG, "Contorul de azi nu s-a putut actualiza", e)
        }
        ShieldNotifications.showBlocked(applicationContext, domain, category)
    }

    private fun goForeground() {
        val notification = ShieldNotifications.ongoing(this)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(ShieldNotifications.ONGOING_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
            } else {
                startForeground(ShieldNotifications.ONGOING_ID, notification)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "startForeground(systemExempted) refuzat; rămân pe notificarea permanentă simplă", e)
            ShieldNotifications.showOngoingFallback(this)
        } catch (e: IllegalStateException) {
            // Android 12+: ForegroundServiceStartNotAllowedException / ForegroundServiceTypeNotAllowedException.
            Log.w(TAG, "startForeground nu e permis acum; rămân pe notificarea permanentă simplă", e)
            ShieldNotifications.showOngoingFallback(this)
        }
    }

    /** Oprește tunelul și curăță. Sigur de chemat de mai multe ori și de pe orice fir (onRevoke). */
    private fun teardown(reportInactive: Boolean) {
        startJob?.cancel()
        val current = synchronized(this) {
            val value = session
            session = null
            value
        }
        if (current == null) return
        current.tunnel.stop()
        current.scope.cancel()
        current.appGate?.stop()
        synchronized(recentBlocks) { recentBlocks.clear() }
        ShieldController.setRunning(false)
        stopForeground(Service.STOP_FOREGROUND_REMOVE)
        ShieldNotifications.cancelOngoing(this)
        if (reportInactive) reportStatus(active = false)
        Log.i(TAG, "Scutul s-a oprit")
    }

    private fun fail(message: String) {
        Log.w(TAG, "Scutul nu pornește")
        ShieldController.setLastError(message)
        ShieldController.setRunning(false)
        stopSelf()
    }

    private fun openAppIntent(): PendingIntent =
        PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )

    override fun onRevoke() {
        // Alt VPN a pornit sau utilizatorul a oprit VPN-ul din setări; interfața e deja oprită.
        teardown(reportInactive = true)
        super.onRevoke()
    }

    override fun onDestroy() {
        teardown(reportInactive = true)
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "VatraShield"
        /** Până la treapta asta inclusiv, YouTube primește „Modul restricționat” strict; peste ea, cel moderat. */
        private const val STRICT_YOUTUBE_MAX_TIER = 2
        const val ACTION_START = "ro.vatra.shield.START"
        const val ACTION_STOP = "ro.vatra.shield.STOP"

        /** Adresa interfeței VPN și serverul DNS virtual: un /32 privat, puțin probabil folosit de rețele. */
        const val VIRTUAL_ADDRESS = "10.111.222.1"
        const val VIRTUAL_DNS = "10.111.222.2"

        private const val SESSION_NAME = "Scutul Vatra"
        private const val MTU = 1500
        private const val FORWARD_PARALLELISM = 16
        private const val REPEAT_WINDOW_MS = 30_000L
        private const val RECENT_CAPACITY = 64
        private const val LOAD_FACTOR = 0.75f
    }
}
