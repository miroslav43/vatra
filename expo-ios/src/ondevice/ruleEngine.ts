// Lanțul de pe server cu modelul oprit, pe telefon (portat din RuleEngine.kt): `rules.detect` →
// `thresholds.risk_from_findings` → tiparele peste WARN_SOFT, în ordinea priorității → mesajele fixe.
// Fără Verificator: alertele DNSC și numerele raportate rămân pe server. Nu păstrează nimic din text.

import type { CompiledRule, CompiledRules, Pattern, Risk } from './compiledRules';
import { TextFold } from './textFold';

export interface Verdict {
  readonly risk: Risk;
  readonly patterns: readonly Pattern[];
  readonly headline: string;
  readonly detail: string;
  readonly buttonLabel: string;
}

const TEMPLATE_FIELD = /\{(detail|observed)\}/g;
const isDigit = (char: string | undefined) => char !== undefined && char >= '0' && char <= '9';

export class RuleEngine {
  constructor(private readonly rules: CompiledRules) {}

  analyze(text: string): Verdict {
    const best = this.detect(text);
    const risk = this.risk(best);
    const strong = [...best].filter(([, confidence]) => confidence >= this.rules.thresholds.warnSoft).map(([p]) => p);
    const patterns = this.ordered(strong);
    if (risk === 'none' || patterns.length === 0) return this.noneVerdict();
    return this.explain(risk, patterns);
  }

  /** `rules.detect`: pentru fiecare tipar, încrederea maximă (aceeași ordine a regulilor ca pe server). */
  private detect(text: string): Map<Pattern, number> {
    const folded = this.rules.fold.fold(text);
    const best = new Map<Pattern, number>();
    for (const rule of this.rules.rules) {
      if (rule.context && !rule.context.test(folded)) continue;
      const regex = rule.regex;
      regex.lastIndex = 0;
      let match: RegExpExecArray | null;
      while ((match = regex.exec(folded)) !== null) {
        const start = match.index;
        const end = start + match[0].length;
        if (match[0].length === 0) regex.lastIndex += 1;
        if (this.negated(folded, start)) continue;
        const confidence = this.boosted(rule, folded, start, end) ? rule.boosted : rule.confidence;
        if (confidence > (best.get(rule.pattern) ?? 0)) best.set(rule.pattern, confidence);
      }
    }
    for (const link of this.rules.links.extract(text)) {
      const confidence = this.rules.links.confidence(link, folded);
      if (confidence > (best.get('phishing_link') ?? 0)) best.set('phishing_link', confidence);
    }
    return best;
  }

  /**
   * Urgența lângă potrivire (`boost.search(folded, start - 60, end + 60)`). Ca în Python, începutul ferestrei
   * vede caracterul dinainte (pentru `\b`), iar sfârșitul ei se poartă ca sfârșitul textului.
   */
  private boosted(rule: CompiledRule, folded: string, start: number, end: number): boolean {
    const boost = rule.boost;
    if (!boost) return false;
    const window = this.rules.boostWindowChars;
    const from = TextFold.shift(folded, start, -window);
    const to = TextFold.shift(folded, end, window);
    boost.lastIndex = from;
    return boost.exec(folded.slice(0, to)) !== null;
  }

  /** `rules._negated`: negație în aceeași propoziție, în ultimele cuvinte dinaintea potrivirii. */
  private negated(folded: string, start: number): boolean {
    const { negation } = this.rules;
    const clause = folded.slice(this.clauseStart(folded, start), start);
    negation.conditional.lastIndex = 0;
    const prefix = clause.replace(negation.conditional, ' ');
    const window = this.rules.fold.words(prefix).slice(-negation.windowWords).join(' ');
    return negation.regex.test(window);
  }

  /** Începutul propoziției; „2.000” și „4,99” nu închid propoziția. */
  private clauseStart(folded: string, position: number): number {
    for (let i = position - 1; i >= 0; i -= 1) {
      const insideNumber = i > 0 && i < folded.length - 1 && isDigit(folded[i - 1]) && isDigit(folded[i + 1]);
      if (this.rules.negation.clauseBreaks.has(folded[i] ?? '') && !insideNumber) return i + 1;
    }
    return 0;
  }

  /** `thresholds.risk_from_findings`: încrederea maximă; destule tipare diferite peste prag = risc mare. */
  private risk(best: Map<Pattern, number>): Risk {
    if (best.size === 0) return 'none';
    const { warnSoft, warnFirm, distinctPatternsHigh } = this.rules.thresholds;
    const values = [...best.values()];
    if (values.filter((value) => value >= warnSoft).length >= distinctPatternsHigh) return 'high';
    const top = Math.max(...values);
    if (top >= warnFirm) return 'high';
    if (top >= warnSoft) return 'medium';
    return 'none';
  }

  /** `rules.ordered`: tiparele unice, cel mai grav primul. */
  private ordered(patterns: readonly Pattern[]): Pattern[] {
    const { priority } = this.rules.explainer;
    const rank = (pattern: Pattern) => {
      const index = priority.indexOf(pattern);
      return index < 0 ? priority.length : index;
    };
    return [...new Set(patterns)].sort((a, b) => rank(a) - rank(b));
  }

  /** `explainer.fixed(risk, patterns, "elder")`. */
  private explain(risk: 'medium' | 'high', patterns: Pattern[]): Verdict {
    const spec = this.rules.explainer;
    const main = spec.patterns[patterns[0] as Pattern];
    const observed = patterns.map((pattern) => spec.patterns[pattern].observed).join(spec.observedSeparator);
    const detail = spec.detailTemplate.replace(TEMPLATE_FIELD, (_, field: string) => (field === 'detail' ? main.detail : observed));
    return { risk, patterns, headline: main.headline, detail, buttonLabel: spec.buttonLabel[risk] };
  }

  private noneVerdict(): Verdict {
    const { none } = this.rules.explainer;
    return { risk: 'none', patterns: [], headline: none.headline, detail: none.detail, buttonLabel: none.buttonLabel };
  }
}
