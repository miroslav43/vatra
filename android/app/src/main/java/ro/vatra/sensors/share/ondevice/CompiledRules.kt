package ro.vatra.sensors.share.ondevice

import ro.vatra.core.model.Pattern
import ro.vatra.core.model.Risk
import java.util.regex.Pattern as JPattern

/** O regulă cu expresiile compilate (textul normalizat, fără diacritice). */
internal class CompiledRule(
    val pattern: Pattern,
    val confidence: Double,
    val regex: JPattern,
    val context: JPattern?,
    val boost: JPattern?,
    val boosted: Double,
)

/** Negația: expresia, „dacă nu …” (amenințare, nu negație), semnele care închid propoziția, fereastra. */
internal class Negation(val regex: JPattern, val conditional: JPattern, val clauseBreaks: Set<Char>, val windowWords: Int)

/** Pragurile din `thresholds.py`. */
internal class Thresholds(val warnSoft: Double, val warnFirm: Double, val distinctPatternsHigh: Int)

/** Regulile gata de folosit; se construiesc o singură dată din `rules.json`. */
internal class CompiledRules(
    val fold: TextFold,
    val negation: Negation,
    val boostWindowChars: Int,
    val rules: List<CompiledRule>,
    val links: LinkRules,
    val thresholds: Thresholds,
    val explainer: ExplainerSpec,
) {
    companion object {
        /**
         * Compilează și validează fișierul. Aruncă IllegalArgumentException (sau PatternSyntaxException)
         * dacă formatul, o expresie, un prag sau un mesaj lipsește ori e greșit.
         *
         * [extraFlags] se adaugă la toate expresiile. Pe Android rămâne 0: ICU tratează deja `\w`, `\b`
         * și literele mari/mici după Unicode, ca Python (pe Android steagul UNICODE_CHARACTER_CLASS aruncă).
         */
        fun from(file: RulesFile, isCombining: (Int) -> Boolean, extraFlags: Int = 0): CompiledRules {
            require(file.formatVersion == RULES_FORMAT_VERSION) {
                "rules.json are formatul ${file.formatVersion}, analizorul știe $RULES_FORMAT_VERSION"
            }
            fun compile(source: String, flags: Int = 0): JPattern = JPattern.compile(source, flags or extraFlags)
            return CompiledRules(
                fold = TextFold(codePointMap(file.fold.charMap), file.fold.whitespace.toSet(), isCombining),
                negation = with(file.negation) {
                    require(windowWords > 0 && clauseBreaks.isNotEmpty()) { "negația are fereastra goală" }
                    Negation(compile(regex), compile(conditional), clauseBreaks.toSet(), windowWords)
                },
                boostWindowChars = file.boostWindowChars.also { require(it >= 0) { "fereastra de urgență < 0" } },
                rules = file.rules.map { spec -> compileRule(spec, ::compile) },
                links = compileLinks(file.links, ::compile),
                thresholds = compileThresholds(file.thresholds),
                explainer = file.explainer.also(::checkExplainer),
            )
        }

        private fun compileRule(spec: RuleSpec, compile: (String, Int) -> JPattern): CompiledRule {
            require(spec.pattern != Pattern.NONE) { "o regulă nu poate avea tiparul none" }
            require(spec.confidence in 0.0..1.0 && spec.boosted in 0.0..1.0) { "încredere în afara [0, 1]" }
            return CompiledRule(
                pattern = spec.pattern,
                confidence = spec.confidence,
                regex = compile(spec.regex, 0),
                context = spec.context?.let { compile(it, 0) },
                boost = spec.boost?.let { compile(it, 0) },
                boosted = spec.boosted,
            )
        }

        private fun compileLinks(spec: LinkSpec, compile: (String, Int) -> JPattern): LinkRules {
            val confidence = spec.confidence.mapKeys { (key, _) ->
                LinkRisk.entries.firstOrNull { it.wire == key } ?: throw IllegalArgumentException("risc de link necunoscut: $key")
            }
            require(LINK_CHECKS.all { it in spec.points }) { "lipsește punctajul unui link" }
            val lists = LinkRules.LinkLists(
                shorteners = spec.shorteners.toSet(),
                riskyTlds = spec.riskyTlds.toSet(),
                brandTokens = spec.brandTokens.toSet(),
                brandParts = spec.brandParts,
                official = spec.official.toSet(),
                secondLevel = spec.secondLevel.toSet(),
                points = spec.points,
                highScore = spec.score.getValue("high"),
                mediumScore = spec.score.getValue("medium"),
                minHyphens = spec.minHyphens,
            )
            return LinkRules(
                linkRegex = compile(spec.regex, JPattern.CASE_INSENSITIVE),
                stripTrailing = spec.stripTrailing.toSet(),
                callToAction = compile(spec.callToAction, 0),
                confidence = confidence,
                ctaConfidence = spec.ctaConfidence,
                lists = lists,
                webScheme = compile(spec.webScheme, JPattern.CASE_INSENSITIVE),
            )
        }

        private fun compileThresholds(spec: ThresholdSpec): Thresholds {
            require(spec.warnSoft >= 0 && spec.warnSoft < spec.warnFirm && spec.warnFirm <= 1) {
                "pragurile trebuie să respecte 0 ≤ warn_soft < warn_firm ≤ 1"
            }
            require(spec.distinctPatternsHigh >= 1) { "distinct_patterns_high trebuie să fie cel puțin 1" }
            return Thresholds(spec.warnSoft, spec.warnFirm, spec.distinctPatternsHigh)
        }

        private fun checkExplainer(spec: ExplainerSpec) {
            val real = Pattern.entries.filter { it != Pattern.NONE }
            require(real.all { it in spec.patterns && it in spec.priority }) { "lipsește mesajul fix al unui tipar" }
            require(Risk.HIGH in spec.buttonLabel && Risk.MEDIUM in spec.buttonLabel) { "lipsește eticheta butonului" }
            require("{detail}" in spec.detailTemplate && "{observed}" in spec.detailTemplate) {
                "detail_template trebuie să conțină {detail} și {observed}"
            }
        }

        private fun codePointMap(raw: Map<String, String>): Map<Int, Int> = raw.entries.associate { (from, to) ->
            require(from.codePointCount(0, from.length) == 1 && to.codePointCount(0, to.length) == 1) {
                "char_map trebuie să lege un caracter de un caracter"
            }
            from.codePointAt(0) to to.codePointAt(0)
        }

        private val LINK_CHECKS = listOf("shortener", "risky_tld", "brand", "hyphens")
    }
}
