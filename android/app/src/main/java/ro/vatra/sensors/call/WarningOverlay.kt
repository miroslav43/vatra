package ro.vatra.sensors.call

import ro.vatra.R
import android.content.res.Resources
import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import ro.vatra.core.model.Risk
import ro.vatra.ui.theme.VatraColors

/**
 * Avertizarea peste ecranul de apel: o fereastră TYPE_ACCESSIBILITY_OVERLAY (android-facts C4), fără
 * SYSTEM_ALERT_WINDOW, în jumătatea de sus a ecranului, ca să nu acopere butonul de închidere a apelului.
 * Un mesaj mare, un singur buton principal și, de obicei, „Sar peste”; la avertizări, dedesubt, un buton
 * text mic „Îl cunosc, nu e fraudă” (corecția). Views simple, fără Compose,
 * ca fereastra să nu aibă nevoie de lifecycle owner. Se folosește doar pe firul principal.
 */
internal class WarningOverlay(private val service: AccessibilityService) {

    private val windowManager: WindowManager? = service.getSystemService(WindowManager::class.java)
    private val themed: Context = ContextThemeWrapper(service, android.R.style.Theme_Material_Light_NoActionBar)
    private var root: View? = null

    // Fontul aplicației; fără el (nu ar trebui), avertizarea apare oricum, cu fontul telefonului.
    private val regularFont: Typeface = try { service.resources.getFont(R.font.inter) } catch (e: Resources.NotFoundException) { Typeface.DEFAULT }
    private val boldFont: Typeface = Typeface.create(regularFont, BOLD_WEIGHT, false)

    /** @return false dacă fereastra nu a putut fi adăugată (atunci se folosește notificarea de rezervă). */
    fun show(alert: CallAlert, onPrimary: () -> Unit, onSkip: () -> Unit, onCorrect: () -> Unit): Boolean {
        val wm = windowManager ?: return false
        hide()
        val view = build(alert, onPrimary, onSkip, onCorrect)
        return try {
            wm.addView(view, layoutParams())
            root = view
            true
        } catch (e: WindowManager.BadTokenException) {
            Log.e(TAG, "Overlay-ul nu poate fi adăugat (serviciul nu mai e conectat)")
            false
        } catch (e: WindowManager.InvalidDisplayException) {
            Log.e(TAG, "Overlay-ul nu poate fi adăugat pe acest ecran")
            false
        } catch (e: SecurityException) {
            Log.e(TAG, "Sistemul a refuzat overlay-ul")
            false
        }
    }

    fun hide() {
        val view = root ?: return
        root = null
        try {
            windowManager?.removeViewImmediate(view)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Overlay-ul era deja scos")
        }
    }

    private fun layoutParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP
        y = dp(TOP_OFFSET_DP)
        title = "Vatra"
    }

    private fun build(alert: CallAlert, onPrimary: () -> Unit, onSkip: () -> Unit, onCorrect: () -> Unit): View {
        val high = alert.risk != Risk.MEDIUM
        val card = LinearLayout(themed).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(CARD_PADDING_DP), dp(CARD_PADDING_DP), dp(CARD_PADDING_DP), dp(CARD_PADDING_DP))
            background = rounded(
                fill = if (high) VatraColors.DangerContainer.toArgb() else VatraColors.EmberContainer.toArgb(),
                stroke = if (high) VatraColors.DangerElder.toArgb() else VatraColors.Attention.toArgb(),
            )
        }
        card.addView(text(alert.headline, HEADLINE_SP, bold = true, color = if (high) VatraColors.DangerElder.toArgb() else VatraColors.Ink.toArgb()).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_ASSERTIVE
        })
        if (alert.detail.isNotBlank()) card.addView(text(alert.detail, DETAIL_SP, bold = false, color = VatraColors.Ink.toArgb()))
        card.addView(button(alert.primaryLabel, primary = true, onClick = onPrimary))
        if (alert.showSkip) card.addView(button("Sar peste", primary = false, onClick = onSkip))
        if (alert.showCorrection) card.addView(textButton(CallAlerts.CORRECTION_LABEL, onCorrect))

        val scroll = ScrollView(themed).apply { addView(card) }
        val maxHeight = service.resources.displayMetrics.heightPixels / 2 - dp(TOP_OFFSET_DP)
        return MaxHeightFrame(themed, maxHeight).apply {
            setPadding(dp(SIDE_MARGIN_DP), 0, dp(SIDE_MARGIN_DP), 0)
            addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun text(value: String, sizeSp: Float, bold: Boolean, color: Int) = TextView(themed).apply {
        text = value
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        typeface = if (bold) boldFont else regularFont
        setPadding(0, 0, 0, dp(GAP_DP))
    }

    private fun button(label: String, primary: Boolean, onClick: () -> Unit) = Button(themed).apply {
        text = label
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, BUTTON_SP)
        typeface = boldFont
        minHeight = dp(BUTTON_HEIGHT_DP)
        stateListAnimator = null
        if (primary) {
            setTextColor(VatraColors.Paper.toArgb())
            background = rounded(fill = VatraColors.AccentElder.toArgb(), stroke = VatraColors.AccentElder.toArgb(), corner = BUTTON_CORNER_DP)
        } else {
            setTextColor(VatraColors.Ink.toArgb())
            background = rounded(fill = VatraColors.Paper.toArgb(), stroke = VatraColors.Paper.toArgb(), corner = BUTTON_CORNER_DP)
        }
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(GAP_DP)
        }
    }

    /** Buton text mic, fără fundal, ca să nu concureze cu butonul mare. */
    private fun textButton(label: String, onClick: () -> Unit) = Button(themed, null, android.R.attr.borderlessButtonStyle).apply {
        text = label
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, LINK_SP)
        typeface = regularFont
        setTextColor(VatraColors.Ink.toArgb())
        minHeight = dp(LINK_HEIGHT_DP)
        stateListAnimator = null
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(GAP_DP / 2)
        }
    }

    private fun rounded(fill: Int, stroke: Int, corner: Int = CORNER_DP) = GradientDrawable().apply {
        cornerRadius = dp(corner).toFloat()
        setColor(fill)
        setStroke(dp(STROKE_DP), stroke)
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), service.resources.displayMetrics,
    ).toInt()

    /** Un FrameLayout care nu crește peste [maxHeight]: avertizarea rămâne în jumătatea de sus. */
    @SuppressLint("ViewConstructor") // creat doar din cod, niciodată din XML
    private class MaxHeightFrame(context: Context, private val maxHeight: Int) : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST))
        }
    }

    private companion object {
        const val TAG = "VatraOverlay"
        const val TOP_OFFSET_DP = 32
        const val SIDE_MARGIN_DP = 12
        const val CARD_PADDING_DP = 20
        const val GAP_DP = 12
        const val CORNER_DP = 28
        const val BUTTON_CORNER_DP = 16
        const val BOLD_WEIGHT = 700
        const val STROKE_DP = 2
        const val BUTTON_HEIGHT_DP = 64
        const val HEADLINE_SP = 28f
        const val DETAIL_SP = 20f
        const val BUTTON_SP = 22f
        const val LINK_SP = 17f
        const val LINK_HEIGHT_DP = 48
    }
}
