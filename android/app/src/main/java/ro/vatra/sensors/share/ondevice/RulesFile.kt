package ro.vatra.sensors.share.ondevice

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import ro.vatra.core.model.Pattern
import ro.vatra.core.model.Risk

/*
 * Forma lui `assets/rules/rules.json`, generat de `backend/scripts/export_rules.py` din
 * `app/companions/rules.py` și `thresholds.py`. Fișierul nu se editează de mână.
 * Decodarea e strictă (cheile necunoscute sau lipsă aruncă): un export din alt format nu trece neobservat.
 */

/** Versiunea de format pe care o înțelege analizorul (câmpul `format_version`). */
internal const val RULES_FORMAT_VERSION = 1

@Serializable
internal data class RulesFile(
    @SerialName("_nota") val note: String,
    @SerialName("format_version") val formatVersion: Int,
    val fold: FoldSpec,
    val negation: NegationSpec,
    @SerialName("boost_window_chars") val boostWindowChars: Int,
    val rules: List<RuleSpec>,
    val links: LinkSpec,
    val thresholds: ThresholdSpec,
    val explainer: ExplainerSpec,
)

/** Normalizarea: caracterele înlocuite (apostrofuri, cratime) și spațiile, ca `str.isspace()`. */
@Serializable
internal data class FoldSpec(
    @SerialName("char_map") val charMap: Map<String, String>,
    val whitespace: List<Int>,
)

/** Negația: în aceeași propoziție, în ultimele [windowWords] cuvinte dinaintea potrivirii. */
@Serializable
internal data class NegationSpec(
    val regex: String,
    val conditional: String,
    @SerialName("clause_breaks") val clauseBreaks: String,
    @SerialName("window_words") val windowWords: Int,
)

/** O regulă: tiparul, încrederea, expresia; opțional contextul cerut și urgența care o urcă. */
@Serializable
internal data class RuleSpec(
    val pattern: Pattern,
    val confidence: Double,
    val regex: String,
    val context: String?,
    val boost: String?,
    val boosted: Double,
)

/** Analiza locală a linkurilor (fără rețea), ca `rules.assess_link`. */
@Serializable
internal data class LinkSpec(
    val regex: String,
    @SerialName("web_scheme") val webScheme: String,
    @SerialName("strip_trailing") val stripTrailing: String,
    @SerialName("call_to_action") val callToAction: String,
    val confidence: Map<String, Double>,
    @SerialName("cta_confidence") val ctaConfidence: Double,
    val shorteners: List<String>,
    @SerialName("risky_tlds") val riskyTlds: List<String>,
    @SerialName("brand_tokens") val brandTokens: List<String>,
    @SerialName("brand_parts") val brandParts: List<String>,
    val official: List<String>,
    @SerialName("second_level") val secondLevel: List<String>,
    val points: Map<String, Int>,
    val score: Map<String, Int>,
    @SerialName("min_hyphens") val minHyphens: Int,
)

@Serializable
internal data class ThresholdSpec(
    @SerialName("warn_soft") val warnSoft: Double,
    @SerialName("warn_firm") val warnFirm: Double,
    @SerialName("distinct_patterns_high") val distinctPatternsHigh: Int,
)

/** Mesajele fixe ale Explicatorului (rezerva de pe server, aceeași pe telefon). */
@Serializable
internal data class ExplainerSpec(
    val priority: List<Pattern>,
    val patterns: Map<Pattern, PatternText>,
    val none: NoneText,
    @SerialName("button_label") val buttonLabel: Map<Risk, String>,
    @SerialName("detail_template") val detailTemplate: String,
    @SerialName("observed_separator") val observedSeparator: String,
)

@Serializable
internal data class PatternText(val observed: String, val headline: String, val detail: String)

@Serializable
internal data class NoneText(
    val headline: String,
    val detail: String,
    @SerialName("button_label") val buttonLabel: String,
)
