package ro.vatra.sensors.share.ondevice

import ro.vatra.core.model.Pattern
import ro.vatra.core.model.Risk

/** Ce a găsit analizorul: aceleași câmpuri ca `CheckResponse`, fără check_id. */
internal data class Verdict(
    val risk: Risk,
    val patterns: List<Pattern>,
    val headline: String,
    val detail: String,
    val buttonLabel: String,
)

/**
 * Lanțul de pe server cu modelul oprit, pe telefon: `rules.detect` → `thresholds.risk_from_findings`
 * → tiparele peste WARN_SOFT, în ordinea priorității → `explainer.fixed` (mesajele fixe).
 * Fără Verificator: baza de alerte DNSC și numerele raportate rămân pe server.
 * Nu loghează și nu păstrează nimic din text.
 */
internal class RuleEngine(private val rules: CompiledRules) {

    fun analyze(text: String): Verdict {
        val best = detect(text)
        val risk = risk(best)
        val strong = best.filterValues { it >= rules.thresholds.warnSoft }.keys
        val patterns = ordered(strong)
        if (risk == Risk.NONE || patterns.isEmpty()) return noneVerdict()
        return explain(risk, patterns)
    }

    /** `rules.detect`: pentru fiecare tipar, încrederea maximă (aceeași ordine a regulilor ca pe server). */
    private fun detect(text: String): Map<Pattern, Double> {
        val folded = rules.fold.fold(text)
        val best = LinkedHashMap<Pattern, Double>()
        for (rule in rules.rules) {
            if (rule.context != null && !rule.context.matcher(folded).find()) continue
            val matcher = rule.regex.matcher(folded)
            while (matcher.find()) {
                if (negated(folded, matcher.start())) continue
                val confidence = if (boosted(rule, folded, matcher.start(), matcher.end())) rule.boosted else rule.confidence
                if (confidence > (best[rule.pattern] ?: 0.0)) best[rule.pattern] = confidence
            }
        }
        for (link in rules.links.extract(text)) {
            val confidence = rules.links.confidence(link, folded)
            if (confidence > (best[Pattern.PHISHING_LINK] ?: 0.0)) best[Pattern.PHISHING_LINK] = confidence
        }
        return best
    }

    /**
     * Urgența lângă potrivire (`boost.search(folded, start - 60, end + 60)`). Ca în Python, începutul
     * ferestrei vede caracterul dinainte (pentru `\b`), iar sfârșitul ei se poartă ca sfârșitul textului.
     */
    private fun boosted(rule: CompiledRule, folded: String, start: Int, end: Int): Boolean {
        val boost = rule.boost ?: return false
        val window = rules.boostWindowChars
        val from = TextFold.shift(folded, start, -window)
        val to = TextFold.shift(folded, end, window)
        return boost.matcher(folded.substring(0, to)).find(from)
    }

    /** `rules._negated`: negație în aceeași propoziție, în ultimele cuvinte dinaintea potrivirii. */
    private fun negated(folded: String, start: Int): Boolean {
        val negation = rules.negation
        val clause = folded.substring(clauseStart(folded, start), start)
        val prefix = negation.conditional.matcher(clause).replaceAll(" ")
        val window = rules.fold.words(prefix).takeLast(negation.windowWords).joinToString(" ")
        return negation.regex.matcher(window).find()
    }

    /** Începutul propoziției; „2.000” și „4,99” nu închid propoziția. */
    private fun clauseStart(folded: String, pos: Int): Int {
        for (i in pos - 1 downTo 0) {
            val insideNumber = i > 0 && i < folded.length - 1 && folded[i - 1].isDigit() && folded[i + 1].isDigit()
            if (folded[i] in rules.negation.clauseBreaks && !insideNumber) return i + 1
        }
        return 0
    }

    /** `thresholds.risk_from_findings`: încrederea maximă; destule tipare diferite peste prag = risc mare. */
    private fun risk(best: Map<Pattern, Double>): Risk {
        if (best.isEmpty()) return Risk.NONE
        val thresholds = rules.thresholds
        val strong = best.count { it.value >= thresholds.warnSoft }
        if (strong >= thresholds.distinctPatternsHigh) return Risk.HIGH
        val top = best.values.max()
        return when {
            top >= thresholds.warnFirm -> Risk.HIGH
            top >= thresholds.warnSoft -> Risk.MEDIUM
            else -> Risk.NONE
        }
    }

    /** `rules.ordered`: tiparele unice, cel mai grav primul. */
    private fun ordered(patterns: Collection<Pattern>): List<Pattern> {
        val priority = rules.explainer.priority
        return patterns.filter { it != Pattern.NONE }.distinct()
            .sortedBy { priority.indexOf(it).let { index -> if (index < 0) priority.size else index } }
    }

    /** `explainer.fixed(risk, patterns, "elder")`. */
    private fun explain(risk: Risk, patterns: List<Pattern>): Verdict {
        val spec = rules.explainer
        val main = spec.patterns.getValue(patterns.first())
        val observed = patterns.joinToString(spec.observedSeparator) { spec.patterns.getValue(it).observed }
        val detail = TEMPLATE_FIELD.replace(spec.detailTemplate) { field ->
            if (field.groupValues[1] == "detail") main.detail else observed
        }
        return Verdict(risk, patterns, main.headline, detail, spec.buttonLabel[risk] ?: spec.none.buttonLabel)
    }

    private fun noneVerdict(): Verdict = with(rules.explainer.none) {
        Verdict(Risk.NONE, emptyList(), headline, detail, buttonLabel)
    }

    private companion object {
        val TEMPLATE_FIELD = Regex("""\{(detail|observed)\}""")
    }
}
