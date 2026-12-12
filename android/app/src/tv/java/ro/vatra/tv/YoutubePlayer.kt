package ro.vatra.tv

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.util.AndroidRuntimeException
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * Un singur video, în playerul oficial YouTube (IFrame Player API) dintr-un WebView.
 *
 *  - pagina are baza https://ro.vatra: identitatea aplicației, cerută de YouTube ca Referer (altfel eroarea 153);
 *  - controalele și reclamele sunt ale YouTube, neatinse; nu desenăm nimic peste player;
 *  - orice link, fereastră nouă sau alt video pornit din player e oprit: se vede doar [videoId];
 *  - la final se anunță [Listener.onEnded] și nu pornește nimic singur.
 *
 * Toate metodele se cheamă de pe firul principal, iar [release] obligatoriu la ieșire.
 */
@SuppressLint("SetJavaScriptEnabled")   // playerul YouTube e JavaScript; pagina e a noastră, fără navigare
class YoutubePlayer(context: Context, private val videoId: String, private val listener: Listener) {

    interface Listener {
        fun onPlaying(playing: Boolean)
        /** Pauză: bucata văzută poate pleca spre server. */
        fun onPaused()
        fun onEnded()
        fun onError(message: String)
    }

    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private var done = false
    private var ready = false
    private var strangeSince: Long? = null
    private var lastClickAt = -CLICK_WINDOW_MS
    private var nativeKeysUntil = 0L

    /** null când televizorul nu are WebView; atunci [Listener.onError] a fost deja chemat. */
    val view: View? get() = web

    init {
        require(VIDEO_ID.matches(videoId)) { "ID de video greșit" }
        try {
            web = create(context)
            main.postDelayed({ if (!ready) fail(NO_START) }, START_TIMEOUT_MS)
        } catch (e: AndroidRuntimeException) {
            noWebView(e)
        } catch (e: UnsupportedOperationException) {
            noWebView(e)
        }
    }

    /** Unele televizoare nu au componenta de sistem WebView sau o actualizează chiar acum. */
    private fun noWebView(error: RuntimeException) {
        Log.w(TAG, "WebView lipsește (${error.javaClass.simpleName})")
        main.post { fail("Televizorul acesta nu are ce îi trebuie ca să arate video-uri (Android System WebView).") }
    }

    @SuppressLint("ClickableViewAccessibility")   // doar notăm clicul; îl tratează tot WebView-ul
    private fun create(context: Context): WebView = WebView(context).apply {
        // Fără MATCH_PARENT, AndroidView îl adaugă cu WRAP_CONTENT, iar WebView-ul dă paginii înălțimea 0:
        // playerul ar avea 0 px, cu sunet și fără imagine.
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        setBackgroundColor(Color.BLACK)
        isFocusable = true
        isFocusableInTouchMode = true
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            setSupportMultipleWindows(true)           // ferestrele noi ajung în onCreateWindow, care le refuză
            javaScriptCanOpenWindowsAutomatically = false
        }
        webViewClient = Client()
        webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(view: WebView, dialog: Boolean, gesture: Boolean, result: Message): Boolean = false
        }
        setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_UP) lastClickAt = SystemClock.elapsedRealtime()
            false
        }
        addJavascriptInterface(Bridge(), "Vatra")
        loadDataWithBaseURL(BASE_URL, page(videoId), "text/html", "utf-8", null)
    }

    // ------------------------------------------------ telecomanda

    /**
     * Mijloc: pornește sau oprește. Stânga/dreapta: ±10 s. Sus/jos: trec prin butoanele playerului (și „Omite
     * reclama”); cât sunt alese, mijlocul le apasă. Înapoi nu se tratează aici: iese mereu din player.
     */
    fun onKey(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code !in KEYS) return false
        if (event.action != KeyEvent.ACTION_DOWN) return true
        val repeated = event.repeatCount > 0
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND ->
                if (event.repeatCount % SEEK_REPEAT == 0) js("seek(-$SEEK_SECONDS)")
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD ->
                if (event.repeatCount % SEEK_REPEAT == 0) js("seek($SEEK_SECONDS)")
            KeyEvent.KEYCODE_DPAD_DOWN -> nativeKey(KeyEvent.KEYCODE_TAB, 0)
            KeyEvent.KEYCODE_DPAD_UP -> nativeKey(KeyEvent.KEYCODE_TAB, KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON)
            KeyEvent.KEYCODE_MEDIA_PLAY -> js("play()")
            KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> pause()
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> if (!repeated) js("toggle()")
            else -> if (!repeated) {
                if (SystemClock.elapsedRealtime() < nativeKeysUntil) {
                    lastClickAt = SystemClock.elapsedRealtime()
                    nativeKey(KeyEvent.KEYCODE_ENTER, 0)
                } else {
                    js("toggle()")
                }
            }
        }
        return true
    }

    private fun nativeKey(code: Int, meta: Int) {
        val view = web ?: return
        nativeKeysUntil = SystemClock.elapsedRealtime() + NATIVE_KEYS_MS
        view.requestFocus()
        val now = SystemClock.uptimeMillis()
        view.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta))
        view.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, meta))
    }

    fun pause() = js("pause()")

    /** Aplicația nu se mai vede: se oprește și sunetul. La întoarcere, copilul apasă el pe pornire. */
    fun onHidden() {
        pause()
        web?.onPause()
    }

    fun onVisible() {
        web?.onResume()
    }

    fun release() {
        done = true
        main.removeCallbacksAndMessages(null)
        val view = web ?: return
        web = null
        view.keepScreenOn = false
        (view.parent as? ViewGroup)?.removeView(view)
        view.destroy()
    }

    private fun js(code: String) {
        if (ready) web?.evaluateJavascript(code, null)
    }

    private fun fail(message: String) {
        if (done) return
        done = true
        listener.onError(message)
    }

    // ------------------------------------------------ ce spune playerul

    private fun onState(state: Int, id: String?) {
        if (done) return
        if (leftTheVideo(id)) {
            Log.i(TAG, "Playerul a trecut la alt video; îl opresc")
            fail("Rămânem la video-ul ales.")
            return
        }
        val playing = state == STATE_PLAYING
        web?.keepScreenOn = playing
        listener.onPlaying(playing)
        when (state) {
            STATE_PAUSED -> listener.onPaused()
            STATE_ENDED -> {
                done = true
                listener.onEnded()
            }
        }
    }

    /**
     * Sugestiile din player pot porni alt video în același loc. Comparăm mereu cu [videoId]: după o apăsare în
     * player, alt ID oprește redarea pe loc; fără apăsare poate fi o reclamă, deci îl lăsăm cel mult
     * [STRANGE_GRACE_MS]. Cât rulează ceva, pagina trimite ID-ul în fiecare secundă.
     */
    private fun leftTheVideo(id: String?): Boolean {
        if (id == null) return false
        if (id == videoId) {
            strangeSince = null
            return false
        }
        val now = SystemClock.elapsedRealtime()
        val since = strangeSince ?: now.also { strangeSince = it }
        return since - lastClickAt < CLICK_WINDOW_MS || now - since > STRANGE_GRACE_MS
    }

    /** Se vede și din cadrul YouTube, deci primește doar numere și un ID, pe care le verificăm. */
    private inner class Bridge {
        @JavascriptInterface
        fun ready() = post { ready = true }

        @JavascriptInterface
        fun state(state: Int, id: String?) = post { onState(state, id?.takeIf(VIDEO_ID::matches)) }

        @JavascriptInterface
        fun error(code: Int) = post {
            Log.w(TAG, "Playerul a întors eroarea $code")
            fail(if (code in NOT_HERE) CANNOT_WATCH else "Video-ul nu merge acum. Alege altul.")
        }

        private fun post(block: () -> Unit) {
            main.post { if (!done) block() }
        }
    }

    private inner class Client : WebViewClient() {

        /** Pagina nu pleacă nicăieri; în cadru intră doar playerul încorporat. */
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url
            val embed = !request.isForMainFrame && url.scheme == "https" &&
                url.host in EMBED_HOSTS && url.path.orEmpty().startsWith("/embed/")
            return !embed
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!ready && request.url.path == "/iframe_api") fail(NO_START)
        }

        /** Televizor cu memorie puțină: fără asta, sistemul ar închide toată aplicația. */
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            Log.w(TAG, "Procesul playerului s-a oprit")
            fail("Video-ul s-a oprit. Mai încearcă o dată.")
            return true
        }
    }

    companion object {
        private const val TAG = "VatraTv"
        const val CANNOT_WATCH = "Video-ul acesta nu poate fi văzut aici."
        private const val NO_START = "Video-ul nu a pornit. Verifică internetul și încearcă din nou."

        /** https://<applicationId>: așa se prezintă o aplicație Android playerului YouTube. */
        private const val BASE_URL = "https://ro.vatra"
        private val VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")
        private val EMBED_HOSTS = setOf("www.youtube.com", "www.youtube-nocookie.com")

        private const val STATE_ENDED = 0
        private const val STATE_PLAYING = 1
        private const val STATE_PAUSED = 2

        /** 101 și 150: proprietarul nu permite redarea în alte aplicații; 153: fără Referer. */
        private val NOT_HERE = setOf(101, 150, 153)

        private const val SEEK_SECONDS = 10
        private const val SEEK_REPEAT = 4
        private const val START_TIMEOUT_MS = 25_000L
        private const val CLICK_WINDOW_MS = 10_000L   // și pe o rețea lentă
        private const val STRANGE_GRACE_MS = 45_000L
        private const val NATIVE_KEYS_MS = 6_000L

        private val KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_STOP, KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
        )

        private fun page(videoId: String): String = """
            <!DOCTYPE html>
            <html lang="ro"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <meta name="referrer" content="strict-origin-when-cross-origin">
            <style>html,body{margin:0;height:100%;background:#000;overflow:hidden}#player{width:100%;height:100%;border:0}</style>
            </head><body><div id="player"></div>
            <script>
              var player, last = -1;
              function id() {
                var found = /[?&]v=([A-Za-z0-9_-]{11})/.exec((player.getVideoUrl && player.getVideoUrl()) || '');
                return found ? found[1] : null;
              }
              function tell(state) { last = state; Vatra.state(state, id()); }
              function onYouTubeIframeAPIReady() {
                player = new YT.Player('player', {
                  width: '100%', height: '100%', videoId: '$videoId',
                  playerVars: { autoplay: 1, controls: 1, rel: 0, fs: 0, playsinline: 1, hl: 'ro', origin: '$BASE_URL' },
                  events: {
                    onReady: function () { Vatra.ready(); player.playVideo(); setInterval(check, 1000); },
                    onStateChange: function (event) { tell(event.data); },
                    onError: function (event) { Vatra.error(event.data); }
                  }
                });
              }
              function check() { var state = player.getPlayerState(); if (state !== last || state === 1) tell(state); }
              function play() { player.playVideo(); }
              function pause() { player.pauseVideo(); }
              function toggle() { if (player.getPlayerState() === 1) pause(); else play(); }
              function seek(delta) { player.seekTo(Math.max(0, player.getCurrentTime() + delta), true); }
            </script>
            <script src="https://www.youtube.com/iframe_api"></script>
            </body></html>
        """.trimIndent()
    }
}
