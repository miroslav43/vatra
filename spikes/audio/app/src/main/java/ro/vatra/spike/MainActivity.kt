package ro.vatra.spike

import android.Manifest
import android.app.Activity
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Ecranul spike-ului: selector de sursă, butoanele de test și starea în timp real. */
class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var statusView: TextView
    private lateinit var levelsView: TextView
    private lateinit var eventsView: TextView
    private var selectedSource = AudioSourceOption.VOICE_RECOGNITION
    private var ticks = 0L

    private val refresh = object : Runnable {
        override fun run() {
            render(full = ticks % STATUS_EVERY_TICKS == 0L)
            ticks++
            handler.postDelayed(this, REFRESH_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selectedSource = AudioSourceOption.fromName(savedInstanceState?.getString(KEY_SOURCE))
        setContentView(buildContent())
        requestRuntimePermissions()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_SOURCE, selectedSource.name)
    }

    override fun onResume() {
        super.onResume()
        SpikeState.uiOnTop = true
        ticks = 0
        handler.post(refresh)
    }

    override fun onPause() {
        SpikeState.uiOnTop = false
        handler.removeCallbacks(refresh)
        super.onPause()
    }

    private fun buildContent(): View {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(24))
        }
        statusView = monoText()
        levelsView = monoText()
        eventsView = monoText()
        column.addView(title("Vatra · spike S1 (sunet apel, filtrare, mod audio)"))
        column.addView(section("Stare"))
        column.addView(statusView)
        column.addView(section("Sursa audio"))
        column.addView(sourceSelector())
        column.addView(button("Pornește înregistrarea (serviciu)") { startFromService() })
        column.addView(button("Pornește înregistrarea (accesibilitate)") { startFromAccessibility() })
        column.addView(button("Oprește") { stopAll() })
        column.addView(button("Cere rolul de filtrare apeluri") { requestScreeningRole() })
        column.addView(button("Deschide setările de accesibilitate") { openAccessibilitySettings() })
        column.addView(section("Nivel RMS (dBFS, ferestre de 100 ms; liniște = sub -80 timp de 3 s)"))
        column.addView(levelsView)
        column.addView(section("Ultimele evenimente (și în logcat, tag VatraSpike)"))
        column.addView(eventsView)
        column.addView(button("Golește evenimentele și nivelurile oprite") { clearShown() })
        return ScrollView(this).apply {
            fitsSystemWindows = true
            addView(column)
        }
    }

    private fun render(full: Boolean) {
        if (full) statusView.text = StatusText.status(this)
        levelsView.text = StatusText.levels()
        eventsView.text = StatusText.events()
    }

    private fun startFromService() {
        if (!hasMicPermission()) return
        SpikeLog.event("UI: pornesc serviciul în prim-plan cu ${selectedSource.name}")
        try {
            MicForegroundService.start(this, selectedSource)
        } catch (e: Exception) {
            SpikeLog.error("startForegroundService a eșuat", e)
        }
    }

    private fun startFromAccessibility() {
        if (!hasMicPermission()) return
        val service = VatraAccessibilityService.instance
        if (service == null) {
            SpikeLog.event("UI: serviciul de accesibilitate NU e conectat; pornește-l din setări")
            toast("Pornește întâi serviciul de accesibilitate „Vatra spike S1”.")
            return
        }
        service.startRecording(selectedSource)
    }

    private fun stopAll() {
        SpikeLog.event("UI: Oprește (toate înregistrările)")
        MicForegroundService.stop(this)
        VatraAccessibilityService.instance?.stopRecording()
        Recorders.stopAll()
    }

    private fun requestScreeningRole() {
        val roles = getSystemService(RoleManager::class.java)
        when {
            roles == null || !roles.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) ->
                SpikeLog.event("rolul de filtrare a apelurilor NU e disponibil pe acest telefon")
            roles.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) ->
                SpikeLog.event("rolul de filtrare a apelurilor e deja deținut")
            else -> try {
                startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING), REQ_ROLE)
            } catch (e: ActivityNotFoundException) {
                SpikeLog.error("nu pot deschide cererea de rol", e)
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_ROLE) return
        val result = if (resultCode == RESULT_OK) "ACORDAT" else "refuzat sau anulat (cod $resultCode)"
        SpikeLog.event("cerere rol filtrare apeluri: $result")
    }

    private fun openAccessibilitySettings() {
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (e: ActivityNotFoundException) {
            SpikeLog.error("nu pot deschide setările de accesibilitate", e)
        }
    }

    private fun clearShown() {
        SpikeLog.clear()
        Recorders.clearStopped()
        render(full = true)
    }

    private fun requestRuntimePermissions() {
        val wanted = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = wanted.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), REQ_PERMISSIONS)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_PERMISSIONS) return
        permissions.zip(grantResults.toList()).forEach { (name, result) ->
            val state = if (result == PackageManager.PERMISSION_GRANTED) "acordată" else "REFUZATĂ"
            SpikeLog.event("permisiune ${name.substringAfterLast('.')}: $state")
        }
        render(full = true)
    }

    private fun hasMicPermission(): Boolean {
        val granted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            SpikeLog.event("UI: lipsește RECORD_AUDIO; o cer din nou")
            requestRuntimePermissions()
        }
        return granted
    }

    private fun sourceSelector(): RadioGroup = RadioGroup(this).apply {
        orientation = RadioGroup.VERTICAL
        val idToSource = AudioSourceOption.entries.associateBy { View.generateViewId() }
        idToSource.forEach { (id, source) ->
            addView(RadioButton(this@MainActivity).apply {
                this.id = id
                text = source.name
            })
        }
        idToSource.entries.firstOrNull { it.value == selectedSource }?.let { check(it.key) }
        setOnCheckedChangeListener { _, checkedId ->
            idToSource[checkedId]?.let { selectedSource = it }
        }
    }

    private fun title(text: String) = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        setTypeface(typeface, Typeface.BOLD)
    }

    private fun section(text: String) = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(16), 0, dp(4))
    }

    private fun monoText() = TextView(this).apply {
        typeface = Typeface.MONOSPACE
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextIsSelectable(true)
    }

    private fun button(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val KEY_SOURCE = "selected_source"
        private const val REQ_PERMISSIONS = 10
        private const val REQ_ROLE = 11
        private const val REFRESH_MS = 250L
        private const val STATUS_EVERY_TICKS = 4L
    }
}
