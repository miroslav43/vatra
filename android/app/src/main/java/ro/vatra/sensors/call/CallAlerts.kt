package ro.vatra.sensors.call

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ro.vatra.core.model.HelpKind
import ro.vatra.core.model.Risk
import ro.vatra.core.model.Situation
import ro.vatra.core.model.WsHelpOffer
import ro.vatra.core.model.WsHelpSent
import ro.vatra.core.model.WsServerMessage
import ro.vatra.core.model.WsWarning
import ro.vatra.core.connection.WeeklyCounters
import ro.vatra.core.net.NetErrors
import ro.vatra.core.queue.HelpQueue
import ro.vatra.sensors.share.HelperActions
import ro.vatra.sensors.share.RomanianNames

/** Ce face butonul principal al avertizării. */
enum class AlertAction { DIAL_HELPER, ASK_HELP, DISMISS }

/** O avertizare din timpul apelului: un mesaj mare, un singur buton principal și, de obicei, „Sar peste”. */
data class CallAlert(
    val risk: Risk,
    val headline: String,
    val detail: String,
    val primaryLabel: String,
    val primaryAction: AlertAction,
    val situation: Situation? = null,
    /** Pentru ASK_HELP: același id pentru tot apelul, deci două apăsări = o singură cerere. */
    val requestId: String? = null,
    val showSkip: Boolean = true,
    /** Butonul text mic „Îl cunosc, nu e fraudă” (doar la avertizări, nu la confirmări). */
    val showCorrection: Boolean = false,
)

/**
 * Avertizările din apel (F1): transformă mesajele serverului în [CallAlert], le arată și face acțiunile.
 *
 * Unde apare avertizarea: peste ecranul de apel, ca overlay al [VatraAccessibilityService], dacă serviciul
 * e conectat; altfel ca notificare cu prioritate mare care deschide ecranul de rezervă (ShareActivity cu
 * [ACTION_SHOW], care citește doar [current], din memorie, nu din extra-urile intent-ului).
 *
 * Toate funcțiile publice se cheamă pe firul principal. Textele primite nu se loghează.
 */
object CallAlerts {

    const val ACTION_SHOW = "ro.vatra.action.SHOW_CALL_ALERT"

    private const val TAG = "VatraCallAlert"
    private const val FALLBACK_HEADLINE = "Atenție! Poate fi o înșelătorie."
    const val CORRECTION_LABEL = "Îl cunosc, nu e fraudă"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _current = MutableStateFlow<CallAlert?>(null)
    val current: StateFlow<CallAlert?> = _current.asStateFlow()

    private var lastWarning: WsWarning? = null

    /** La începutul fiecărui apel: help_offer nu mai preia titlul avertizării din apelul trecut. */
    fun newCall() {
        lastWarning = null
    }

    fun onServerMessage(context: Context, message: WsServerMessage, requestId: String) {
        val alert = when (message) {
            is WsWarning -> {
                if (message.risk == Risk.NONE) return
                // rezumatul săptămânal: o avertizare pe apel (doar numărul)
                if (lastWarning == null) WeeklyCounters.record(context, WeeklyCounters.Counter.WARNINGS)
                lastWarning = message
                warningAlert(message)
            }
            is WsHelpOffer -> helpOfferAlert(message, requestId)
            is WsHelpSent -> {
                WeeklyCounters.record(context, WeeklyCounters.Counter.HELP_REQUESTS)  // trimisă automat
                helpSentAlert(message)
            }
        }
        show(context, alert)
    }

    fun show(context: Context, alert: CallAlert) {
        _current.value = alert
        if (VatraAccessibilityService.showAlert(alert)) {
            CallNotifications.cancelAlert(context)
        } else {
            CallNotifications.postAlert(context, alert)
        }
    }

    /** „Sar peste” / „Bine”: închide avertizarea și nu trimite nimic. */
    fun dismiss(context: Context) {
        _current.value = null
        VatraAccessibilityService.hideAlert()
        CallNotifications.cancelAlert(context)
    }

    /**
     * „Îl cunosc, nu e fraudă”: trimite `correction` (serverul anulează constatările de până acum ale
     * apelului; o dovadă nouă poate avertiza din nou) și închide avertizarea. O cerere de ajutor deja
     * trimisă rămâne; se închide din aplicație.
     */
    fun correct(context: Context) {
        if (!CallListenService.reportCorrection()) Log.w(TAG, "Corecția nu a ajuns la server")
        lastWarning = null
        dismiss(context)
    }

    fun perform(context: Context, alert: CallAlert) {
        val app = context.applicationContext
        when (alert.primaryAction) {
            AlertAction.DISMISS -> dismiss(app)
            AlertAction.DIAL_HELPER -> {
                dismiss(app)
                scope.launch { HelperActions.dialFirstHelper(app) }
            }
            AlertAction.ASK_HELP -> askHelp(app, alert)
        }
    }

    private fun askHelp(context: Context, alert: CallAlert) {
        val requestId = alert.requestId ?: return
        val situation = alert.situation ?: Situation.POSSIBLE_BANK_FRAUD
        scope.launch {
            val next = try {
                HelpQueue.enqueue(context, HelpKind.HELP_REQUEST, situation, requestId)
                val helper = HelperActions.firstHelper()?.displayName?.takeIf { it.isNotBlank() }
                CallAlert(
                    risk = alert.risk,
                    headline = "Am cerut ajutor pentru tine.",
                    detail = "${helper ?: "Familia ta"} află imediat. Nu da niciun cod și nu muta bani.",
                    primaryLabel = "Bine",
                    primaryAction = AlertAction.DISMISS,
                    showSkip = false,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Cererea de ajutor nu a putut fi pusă în coadă (${e.javaClass.simpleName})")
                alert.copy(headline = "Nu am putut cere ajutor.", detail = NetErrors.userMessage(e) + " Nu da niciun cod.")
            }
            show(context, next)
        }
    }

    private fun warningAlert(warning: WsWarning) = CallAlert(
        risk = warning.risk,
        headline = warning.headline.ifBlank { FALLBACK_HEADLINE },
        detail = warning.detail,
        primaryLabel = warning.buttonLabel.ifBlank { "Sun pe cineva cunoscut" },
        primaryAction = AlertAction.DIAL_HELPER,
        showCorrection = true,
    )

    private fun helpOfferAlert(offer: WsHelpOffer, requestId: String) = CallAlert(
        risk = lastWarning?.risk ?: Risk.HIGH,
        headline = lastWarning?.headline?.takeIf { it.isNotBlank() } ?: FALLBACK_HEADLINE,
        detail = "Vrei să anunț pe cineva din familie? Nu da niciun cod.",
        primaryLabel = "Cere ajutor",
        primaryAction = AlertAction.ASK_HELP,
        situation = offer.situation,
        requestId = requestId,
        showCorrection = true,
    )

    private fun helpSentAlert(sent: WsHelpSent) = CallAlert(
        risk = Risk.HIGH,
        headline = RomanianNames.notified(sent.helperName),
        detail = "Nu da niciun cod. Nu muta bani.",
        primaryLabel = "Bine",
        primaryAction = AlertAction.DISMISS,
        showSkip = false,
    )
}
