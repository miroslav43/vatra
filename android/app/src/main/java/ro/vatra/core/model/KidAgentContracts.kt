package ro.vatra.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Agentul familiei (docs/plans/WP-K1-agent.md): cele două profiluri, limitele și jurnalul.
 * Oglinda lui `backend/app/contracts_agent.py`; rutele sunt în `core/net/KidAgentApi.kt`.
 */

/** Cele șase trăsături, aceleași în profilul părintelui și în cel AI. */
@Serializable
enum class Trait(val label: String) {
    CURIOSITY("Curiozitate"),
    CREATIVITY("Creativitate"),
    SOCIAL("Sociabilitate"),
    ROUTINE("Nevoie de rutină"),
    PATIENCE("Răbdare"),
    SELF_CONTROL("Autocontrol la ecran"),
}

@Serializable
enum class PortraitKind(val label: String) {
    ATTRACTS("Ce îl atrage"),
    LEARNS("Cum învață"),
    ROUTINE("Rutina"),
    LIMITS("Cum reacționează la limite"),
    MOOD("Semne din ultima vreme"),
    HELPS("Ce ar ajuta"),
}

/** [facts]: id-uri din `KidProfileContent.facts`. */
@Serializable
data class PortraitNote(val kind: PortraitKind, val text: String, val facts: List<String>)

/** [level] 1 (puțin) … 5 (mult); null = „Nu știu încă”. */
@Serializable
data class TraitNote(
    val trait: Trait,
    val level: Int? = null,
    val text: String = "",
    val facts: List<String> = emptyList(),
)

@Serializable
enum class Avoid(val label: String) {
    VIOLENCE("Violență"),
    HORROR("Groază"),
    SWEARING("Limbaj urât"),
    PRANKS("Farse și provocări periculoase"),
    SPENDING("Reclame și cumpărături în joc"),
    ROMANCE("Relații și conținut romantic"),
    CONSPIRACY("Teorii ale conspirației"),
    STRANGERS("Discuții cu necunoscuți"),
}

/** Scris de părinte. Măcar un câmp trebuie completat (altfel 422). Textele: 500 de caractere, [notes]: 1000. */
@Serializable
data class ParentProfile(
    val age: Int? = null,
    val likes: String = "",
    val encourage: String = "",
    val avoid: List<Avoid> = emptyList(),
    @SerialName("avoid_more") val avoidMore: String = "",
    val sensitive: String = "",
    val notes: String = "",
    val traits: Map<Trait, Int> = emptyMap(),
)

@Serializable
data class ParentProfileOut(
    val profile: ParentProfile,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("updated_by") val updatedBy: String? = null,
)

@Serializable
enum class CompareKind { AGREES, DIFFERS, NEW }

@Serializable
data class CompareNote(val kind: CompareKind, val text: String)

@Serializable
data class KidProfilesOut(
    val parent: ParentProfileOut? = null,
    val ai: KidProfileOut? = null,
    val compare: List<CompareNote> = emptyList(),
)

/** Minutele: ambele null = agentul nu le schimbă. */
@Serializable
data class AgentSettingsOut(
    val enabled: Boolean,
    @SerialName("min_minutes") val minMinutes: Int? = null,
    @SerialName("max_minutes") val maxMinutes: Int? = null,
    @SerialName("max_tier") val maxTier: Int,
    @SerialName("has_parent_profile") val hasParentProfile: Boolean,
)

@Serializable
data class AgentSettingsUpdate(
    val enabled: Boolean,
    @SerialName("min_minutes") val minMinutes: Int? = null,
    @SerialName("max_minutes") val maxMinutes: Int? = null,
    @SerialName("max_tier") val maxTier: Int,
)

@Serializable
enum class AgentActionKind { ALLOW, DENY, ADD, MINUTES, TIER }

@Serializable
enum class AgentActionState { ACTIVE, UNDONE, REPLACED }

/** [item] la ALLOW, DENY, ADD; [fromValue] și [toValue] la MINUTES și TIER (null = fără limită). */
@Serializable
data class AgentActionOut(
    val id: String,
    val kind: AgentActionKind,
    val item: ItemOut? = null,
    @SerialName("from_value") val fromValue: Int? = null,
    @SerialName("to_value") val toValue: Int? = null,
    val reason: String,
    val state: AgentActionState,
    @SerialName("can_undo") val canUndo: Boolean,
    val seen: Boolean,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class AgentActionsOut(val items: List<AgentActionOut>)
