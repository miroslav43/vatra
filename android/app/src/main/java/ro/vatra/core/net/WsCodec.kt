package ro.vatra.core.net

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import ro.vatra.core.model.WsAppForeground
import ro.vatra.core.model.WsCallEnded
import ro.vatra.core.model.WsCallStarted
import ro.vatra.core.model.WsClientMessage
import ro.vatra.core.model.WsCorrection
import ro.vatra.core.model.WsHelpOffer
import ro.vatra.core.model.WsHelpSent
import ro.vatra.core.model.WsListen
import ro.vatra.core.model.WsSegment
import ro.vatra.core.model.WsServerMessage
import ro.vatra.core.model.WsTypes
import ro.vatra.core.model.WsWarning

/** Codificarea mesajelor text de pe WebSocket-ul /v1/companion/call, după câmpul `type`. */
object WsCodec {

    fun encode(message: WsClientMessage): String = when (message) {
        is WsCallStarted -> Net.json.encodeToString(WsCallStarted.serializer(), message)
        is WsAppForeground -> Net.json.encodeToString(WsAppForeground.serializer(), message)
        is WsCallEnded -> Net.json.encodeToString(WsCallEnded.serializer(), message)
        is WsListen -> Net.json.encodeToString(WsListen.serializer(), message)
        is WsSegment -> Net.json.encodeToString(WsSegment.serializer(), message)
        is WsCorrection -> Net.json.encodeToString(WsCorrection.serializer(), message)
    }

    /**
     * Decodifică un mesaj de la server. Întoarce null pentru un `type` necunoscut sau un JSON stricat
     * (aplicația îl ignoră; nu logați textul primit).
     */
    fun decodeServer(text: String): WsServerMessage? {
        val obj: JsonObject = try {
            Net.json.parseToJsonElement(text).jsonObject
        } catch (e: SerializationException) {
            return null
        } catch (e: IllegalArgumentException) {
            return null
        }
        val type = (obj["type"] as? JsonPrimitive)?.content ?: return null
        return try {
            when (type) {
                WsTypes.WARNING -> Net.json.decodeFromJsonElement(WsWarning.serializer(), obj)
                WsTypes.HELP_OFFER -> Net.json.decodeFromJsonElement(WsHelpOffer.serializer(), obj)
                WsTypes.HELP_SENT -> Net.json.decodeFromJsonElement(WsHelpSent.serializer(), obj)
                else -> null
            }
        } catch (e: SerializationException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}
