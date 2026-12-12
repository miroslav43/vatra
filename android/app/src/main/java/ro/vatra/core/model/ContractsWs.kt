package ro.vatra.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Mesajele text de pe WebSocket-ul /v1/companion/call: oglinda backend/app/contracts.py.
 * Fiecare mesaj are câmpul `type` (cu valoarea implicită corectă); Net.json are encodeDefaults=true,
 * deci `type` pleacă mereu. Cadrele binare (PCM s16le, 16 kHz, mono) nu au model.
 * Codificarea/decodificarea: ro.vatra.core.net.WsCodec.
 */

/** Mesaje trimise de telefon către server. */
sealed interface WsClientMessage

/** Mesaje trimise de server către telefon. */
sealed interface WsServerMessage

object WsTypes {
    const val CALL_STARTED = "call_started"
    const val APP_FOREGROUND = "app_foreground"
    const val CALL_ENDED = "call_ended"
    const val LISTEN = "listen"
    const val SEGMENT = "segment"
    const val CORRECTION = "correction"
    const val WARNING = "warning"
    const val HELP_OFFER = "help_offer"
    const val HELP_SENT = "help_sent"
}

const val WS_SEGMENT_TEXT_MAX_LENGTH = 1000

// ------------------------------------------------ de la telefon la server

@Serializable
data class WsCallStarted(
    val type: String = WsTypes.CALL_STARTED,
    @SerialName("unknown_number") val unknownNumber: Boolean = true,
) : WsClientMessage

@Serializable
data class WsAppForeground(
    val type: String = WsTypes.APP_FOREGROUND,
    /** Singura valoare acceptată: "banking". */
    val category: String = "banking",
) : WsClientMessage

@Serializable
data class WsCallEnded(
    val type: String = WsTypes.CALL_ENDED,
) : WsClientMessage

/** Conexiunea doar primește (al doilea dispozitiv ascultă, telefonul bunicii afișează). */
@Serializable
data class WsListen(
    val type: String = WsTypes.LISTEN,
) : WsClientMessage

/** Acceptat doar cu STT_PROVIDER=fake. `speaker`: "other", "elder" sau "unknown". */
@Serializable
data class WsSegment(
    val type: String = WsTypes.SEGMENT,
    val speaker: String = "other",
    val text: String,
) : WsClientMessage {
    init {
        require(text.length in 1..WS_SEGMENT_TEXT_MAX_LENGTH) { "text: 1–$WS_SEGMENT_TEXT_MAX_LENGTH caractere" }
        require(speaker in setOf("other", "elder", "unknown")) { "speaker: other, elder sau unknown" }
    }
}

/** „Îl cunosc, nu e fraudă”: serverul anulează constatările de până acum ale apelului. */
@Serializable
data class WsCorrection(
    val type: String = WsTypes.CORRECTION,
) : WsClientMessage

// ------------------------------------------------ de la server la telefon

@Serializable
data class WsWarning(
    val type: String = WsTypes.WARNING,
    val risk: Risk,
    val headline: String,
    val detail: String,
    @SerialName("button_label") val buttonLabel: String,
) : WsServerMessage

@Serializable
data class WsHelpOffer(
    val type: String = WsTypes.HELP_OFFER,
    val situation: Situation,
) : WsServerMessage

@Serializable
data class WsHelpSent(
    val type: String = WsTypes.HELP_SENT,
    @SerialName("incident_id") val incidentId: String,
    @SerialName("helper_name") val helperName: String? = null,
) : WsServerMessage
