package ro.vatra.guard

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.PowerManager
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import ro.vatra.core.model.BlockedApp
import ro.vatra.core.model.Role
import ro.vatra.ui.theme.VatraTheme

/** Aplicația oprită, cum o știe telefonul. [smallWindow]: se mai vede într-o fereastră mică, peste celelalte. */
internal data class GateApp(val packageName: String, val title: String, val isGame: Boolean, val smallWindow: Boolean)

/**
 * Ecranul „oprit”, peste o aplicație oprită. E pornit doar de [AppGate]. „Înapoi” și „Acasă” duc la ecranul de pornire,
 * nu la joc. Când copilul pleacă din el, ecranul se închide; dacă jocul revine, AppGate îl arată din nou.
 */
class GateActivity : ComponentActivity() {

    private var target by mutableStateOf<GateApp?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        target = read(intent)
        if (target == null) {
            finish()
            return
        }
        setContent {
            VatraTheme(Role.MINOR) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                        BackHandler(onBack = ::goHome)
                        target?.let { app ->
                            key(app.packageName) { GateScreen(app, onHome = ::goHome, onOpen = { open(app.packageName) }) }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        read(intent)?.let { target = it }
    }

    /** Ecranul stins și rotirea nu îl închid. */
    override fun onStop() {
        super.onStop()
        val screenOn = getSystemService(PowerManager::class.java)?.isInteractive ?: true
        if (!isChangingConfigurations && screenOn) finish()
    }

    /** Fără finish() aici: s-ar vedea o clipă jocul de dedesubt. Îl închide [onStop], după ce apare ecranul de pornire. */
    private fun goHome() {
        launch(this, homeIntent())
    }

    private fun open(packageName: String) {
        val intent = packageManager.getLaunchIntentForPackage(packageName)
        if (intent == null || !launch(this, intent)) goHome()
    }

    private fun read(intent: Intent): GateApp? {
        val name = intent.getStringExtra(EXTRA_PACKAGE) ?: return null
        return GateApp(
            packageName = name,
            title = intent.getStringExtra(EXTRA_TITLE).orEmpty(),
            isGame = isGame(name),
            smallWindow = intent.getBooleanExtra(EXTRA_SMALL_WINDOW, false),
        )
    }

    @Suppress("DEPRECATION") // FLAG_IS_GAME: jocurile mai vechi nu au altfel scris că sunt jocuri
    private fun isGame(name: String): Boolean = try {
        val info = packageManager.getApplicationInfo(name, 0)
        info.category == ApplicationInfo.CATEGORY_GAME || (info.flags and ApplicationInfo.FLAG_IS_GAME) != 0
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    companion object {
        private const val TAG = "VatraGuard"
        private const val EXTRA_PACKAGE = "ro.vatra.guard.package"
        private const val EXTRA_TITLE = "ro.vatra.guard.title"
        private const val EXTRA_SMALL_WINDOW = "ro.vatra.guard.small_window"

        /**
         * Pornit din fundal: Android îl lasă doar cu „Afișare peste alte aplicații”, verificată de [AppGate].
         * FLAG_ACTIVITY_NO_USER_ACTION: aplicația acoperită nu trece singură în „imagine în imagine”.
         */
        internal fun show(context: Context, app: BlockedApp, homeFirst: Boolean, smallWindow: Boolean) {
            if (homeFirst) launch(context, homeIntent().addFlags(Intent.FLAG_ACTIVITY_NO_USER_ACTION))
            launch(
                context,
                Intent(context, GateActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
                    .putExtra(EXTRA_PACKAGE, app.packageName)
                    .putExtra(EXTRA_TITLE, app.title)
                    .putExtra(EXTRA_SMALL_WINDOW, smallWindow),
            )
        }

        private fun homeIntent(): Intent =
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        private fun launch(context: Context, intent: Intent): Boolean = try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "Un ecran nu se poate deschide (${e.javaClass.simpleName})")
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "Telefonul nu lasă deschiderea unui ecran (${e.javaClass.simpleName})")
            false
        }
    }
}
