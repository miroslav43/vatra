package ro.vatra.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Oglinda `backend/app/contracts_availability.py`: „Când pot fi anunțat” (`/me/availability`) și ora
 * oamenilor de sprijin din `GET /me/family`. Orele sunt „HH:MM”, ora locală din `time_zone`.
 */

const val CLOCK_PATTERN = "^([01]\\d|2[0-3]):[0-5]\\d$"
val CLOCK_REGEX = Regex(CLOCK_PATTERN)

/** `PUT /me/availability`: fusul IANA și orele de liniște, ambele sau niciuna, diferite între ele. */
@Serializable
data class AvailabilityUpdate(
    @SerialName("time_zone") val timeZone: String,
    @SerialName("quiet_from") val quietFrom: String? = null,
    @SerialName("quiet_to") val quietTo: String? = null,
) {
    init {
        require(timeZone.isNotBlank() && timeZone.length <= TIME_ZONE_MAX_LENGTH) { "time_zone" }
        require((quietFrom == null) == (quietTo == null)) { "quiet_from/quiet_to" }
        require(quietFrom == null || CLOCK_REGEX.matches(quietFrom)) { "quiet_from" }
        require(quietTo == null || CLOCK_REGEX.matches(quietTo)) { "quiet_to" }
        require(quietFrom == null || quietFrom != quietTo) { "quiet_from == quiet_to" }
    }
}

/** `GET`/`PUT /me/availability`. `configured=false`: încă nesetat, `timeZone` e fusul familiei. */
@Serializable
data class AvailabilityOut(
    @SerialName("time_zone") val timeZone: String,
    @SerialName("quiet_from") val quietFrom: String? = null,
    @SerialName("quiet_to") val quietTo: String? = null,
    val configured: Boolean = false,
    @SerialName("local_time") val localTime: String? = null,
    @SerialName("quiet_now") val quietNow: Boolean = false,
    @SerialName("updated_at") val updatedAt: String? = null,
)

/**
 * Un om de sprijin din `GET /me/family`, cu ora la el și dacă e acum în orele lui de liniște
 * (adăugare compatibilă: un server vechi nu trimite câmpurile noi).
 */
@Serializable
data class HelperRef(
    val id: String,
    @SerialName("display_name") val displayName: String,
    @SerialName("local_time") val localTime: String? = null,
    @SerialName("quiet_now") val quietNow: Boolean? = null,
) {
    fun toPersonRef(): PersonRef = PersonRef(id = id, displayName = displayName)
}
