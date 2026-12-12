package ro.vatra.ui.kids

import ro.vatra.core.model.AgentActionKind
import ro.vatra.core.model.AgentActionOut
import ro.vatra.core.model.AgentActionState
import ro.vatra.core.model.AgentSettingsOut
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.PortraitKind

/** Textele agentului familiei: scala trăsăturilor, ce a hotărât Vatra și limitele ei. */
object KidAgentTexts {

    /** Treptele unei trăsături, de la puțin la mult. */
    val LEVELS = 1..5

    const val KID_KNOWS = "Copilul află că ai scris un profil, dar nu îl poate citi."

    const val WHEN_MADE = "Se face singur când apar date noi, cel mult o dată pe zi."

    const val NOT_GRADES = "Trăsăturile nu sunt note: niciun capăt al scalei nu e mai bun decât celălalt."

    /** Pe telefonul copilului, aceleași titluri ca în browser (`extension/pages/profile.js`), la persoana a doua. */
    fun portraitTitle(kind: PortraitKind, forKid: Boolean): String = when {
        !forKid -> kind.label
        kind == PortraitKind.ATTRACTS -> "Ce te atrage"
        kind == PortraitKind.LEARNS -> "Cum înveți"
        kind == PortraitKind.ROUTINE -> "Rutina ta"
        kind == PortraitKind.LIMITS -> "Cum reacționezi la limite"
        else -> kind.label
    }

    /** „4 din 5, mai degrabă mult”. */
    fun level(level: Int): String {
        val words = when (level) {
            1 -> "puțin"
            2 -> "mai degrabă puțin"
            3 -> "la mijloc"
            4 -> "mai degrabă mult"
            else -> "mult"
        }
        return "$level din ${LEVELS.last}, $words"
    }

    /** Pe cardul copilului: agentul pornit și deciziile nevăzute; null când nu e nimic de spus. */
    fun card(kid: KidOut): String? = listOfNotNull(
        "Agentul familiei e pornit".takeIf { kid.agentEnabled },
        KidTexts.newDecisions(kid.unseenActions).takeIf { kid.unseenActions > 0 },
    ).joinToString(" · ").replaceFirstChar(Char::uppercase).ifEmpty { null }

    /** „A schimbat minutele: 60 → 75 pe zi”. */
    fun actionTitle(action: AgentActionOut): String = change(action)?.let { (from, to) -> "${verb(action)}: $from → $to" }
        ?: verb(action)

    /** La fel, pentru TalkBack, care ar citi săgeata ca pe un semn. */
    fun actionSpoken(action: AgentActionOut): String =
        change(action)?.let { (from, to) -> "${verb(action)}: de la $from la $to" } ?: verb(action)

    private fun verb(action: AgentActionOut): String = when (action.kind) {
        AgentActionKind.ALLOW -> if (isApp(action)) "A lăsat o aplicație" else "A aprobat"
        AgentActionKind.DENY -> if (isApp(action)) "A oprit o aplicație" else "A refuzat"
        AgentActionKind.ADD -> "A adăugat în listă"
        AgentActionKind.MINUTES -> "A schimbat minutele"
        AgentActionKind.TIER -> "A schimbat treapta"
    }

    private fun change(action: AgentActionOut): Pair<String, String>? = when (action.kind) {
        AgentActionKind.MINUTES -> Pair(
            action.fromValue?.toString() ?: NO_LIMIT,
            action.toValue?.let { "$it pe zi" } ?: NO_LIMIT,
        )
        AgentActionKind.TIER -> action.fromValue?.let { from -> action.toValue?.let { to -> Pair("$from", "$to") } }
        AgentActionKind.ALLOW, AgentActionKind.DENY, AgentActionKind.ADD -> null
    }

    fun actionState(state: AgentActionState): String? = when (state) {
        AgentActionState.ACTIVE -> null
        AgentActionState.UNDONE -> "Ai întors decizia"
        AgentActionState.REPLACED -> "Ai hotărât altfel"
    }

    /** Un refuz întors devine „Da”-ul părintelui, deci butonul spune ce se întâmplă. */
    fun undo(action: AgentActionOut): String = when {
        action.kind != AgentActionKind.DENY -> "Întoarce"
        isApp(action) -> "Lasă aplicația"
        else -> "Permite"
    }

    fun undone(action: AgentActionOut): String = when (action.kind) {
        AgentActionKind.DENY ->
            if (isApp(action)) "Ai lăsat aplicația. Se poate deschide din nou." else "Ai permis. Acum se poate deschide."
        AgentActionKind.ALLOW, AgentActionKind.ADD ->
            if (isApp(action)) {
                "Ai întors decizia. Dacă vrei, o poți opri din „Telefonul copilului”."
            } else {
                "Ai întors decizia. Nu mai e în lista aprobată."
            }
        AgentActionKind.MINUTES -> "Ai întors decizia. Minutele sunt ca înainte."
        AgentActionKind.TIER -> "Ai întors decizia. Treapta e ca înainte."
    }

    fun minutesNow(settings: AgentSettingsOut): String {
        val min = settings.minMinutes
        val max = settings.maxMinutes
        if (min == null || max == null) return "Acum: Vatra nu schimbă minutele."
        return "Acum: între $min și ${KidTexts.minutes(max)} pe zi."
    }

    private fun isApp(action: AgentActionOut): Boolean = action.item?.let(KidPhoneTexts::isApp) == true

    private const val NO_LIMIT = "fără limită"
}
