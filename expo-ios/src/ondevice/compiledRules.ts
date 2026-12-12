// Forma lui `assets/rules/rules.json` (generat de backend/scripts/export_rules.py, nu se editează de mână)
// și compilarea lui o singură dată, ca RulesFile.kt + CompiledRules.kt pe Android. Un fișier cu alt format,
// o expresie, un prag sau un mesaj lipsă aruncă: nu verificăm cu reguli pe jumătate.

import { LinkRules } from './linkRules';
import type { LinkRisk } from './linkRules';
import { TextFold } from './textFold';

export const RULES_FORMAT_VERSION = 1;

export type Pattern =
  | 'bank_impersonation' | 'safe_account' | 'code_request' | 'remote_access' | 'relative_in_trouble'
  | 'changed_number' | 'urgent_money' | 'courier_fee' | 'phishing_link' | 'prize';

export const PATTERNS: readonly Pattern[] = [
  'bank_impersonation', 'safe_account', 'code_request', 'remote_access', 'relative_in_trouble',
  'changed_number', 'urgent_money', 'courier_fee', 'phishing_link', 'prize',
];

export type Risk = 'none' | 'medium' | 'high';

interface PatternText {
  readonly observed: string;
  readonly headline: string;
  readonly detail: string;
}

export interface Explainer {
  readonly priority: readonly Pattern[];
  readonly patterns: Readonly<Record<Pattern, PatternText>>;
  readonly none: { readonly headline: string; readonly detail: string; readonly buttonLabel: string };
  readonly buttonLabel: Readonly<Record<'medium' | 'high', string>>;
  readonly detailTemplate: string;
  readonly observedSeparator: string;
}

export interface CompiledRule {
  readonly pattern: Pattern;
  readonly confidence: number;
  readonly regex: RegExp; // globală
  readonly context: RegExp | null;
  readonly boost: RegExp | null; // globală (căutare de la o poziție)
  readonly boosted: number;
}

export interface Negation {
  readonly regex: RegExp;
  readonly conditional: RegExp; // globală (înlocuire)
  readonly clauseBreaks: ReadonlySet<string>;
  readonly windowWords: number;
}

export interface CompiledRules {
  readonly fold: TextFold;
  readonly negation: Negation;
  readonly boostWindowChars: number;
  readonly rules: readonly CompiledRule[];
  readonly links: LinkRules;
  readonly thresholds: { readonly warnSoft: number; readonly warnFirm: number; readonly distinctPatternsHigh: number };
  readonly explainer: Explainer;
}

type Raw = Record<string, unknown>;

function fail(reason: string): never {
  throw new Error(`rules.json: ${reason}`);
}

function obj(value: unknown, name: string): Raw {
  if (!value || typeof value !== 'object' || Array.isArray(value)) fail(`${name} lipsește`);
  return value as Raw;
}

function str(value: unknown, name: string): string {
  if (typeof value !== 'string') fail(`${name} nu e text`);
  return value;
}

function num(value: unknown, name: string): number {
  if (typeof value !== 'number' || !Number.isFinite(value)) fail(`${name} nu e număr`);
  return value;
}

function list(value: unknown, name: string): unknown[] {
  if (!Array.isArray(value)) fail(`${name} nu e listă`);
  return value;
}

function strings(value: unknown, name: string): string[] {
  return list(value, name).map((item, index) => str(item, `${name}[${index}]`));
}

function isPattern(value: unknown): value is Pattern {
  return typeof value === 'string' && (PATTERNS as readonly string[]).includes(value);
}

/**
 * Expresiile vin din Python. Cu steagul `u` (puncte de cod, ca Python și Java), JavaScript nu acceptă
 * ghilimelele scăpate (`\"`, `\'`), care în Python înseamnă doar ghilimeaua; le scriem fără bară.
 */
function compile(source: string, flags = ''): RegExp {
  let cleaned = '';
  for (let i = 0; i < source.length; i += 1) {
    const char = source[i];
    if (char === '\\' && i + 1 < source.length) {
      const next = source[i + 1];
      cleaned += next === '"' || next === "'" ? next : char + next;
      i += 1;
    } else {
      cleaned += char;
    }
  }
  return new RegExp(cleaned, `u${flags}`);
}

function codePointMap(raw: Raw): Map<number, number> {
  const map = new Map<number, number>();
  for (const [from, to] of Object.entries(raw)) {
    if (typeof to !== 'string' || [...from].length !== 1 || [...to].length !== 1) {
      fail('char_map trebuie să lege un caracter de un caracter');
    }
    map.set(from.codePointAt(0) ?? 0, to.codePointAt(0) ?? 0);
  }
  return map;
}

function compileRule(value: unknown, index: number): CompiledRule {
  const spec = obj(value, `rules[${index}]`);
  if (!isPattern(spec.pattern)) fail(`rules[${index}] are un tipar necunoscut`);
  const confidence = num(spec.confidence, 'confidence');
  const boosted = num(spec.boosted, 'boosted');
  if (confidence < 0 || confidence > 1 || boosted < 0 || boosted > 1) fail('încredere în afara [0, 1]');
  return {
    pattern: spec.pattern,
    confidence,
    regex: compile(str(spec.regex, 'regex'), 'g'),
    context: spec.context == null ? null : compile(str(spec.context, 'context')),
    boost: spec.boost == null ? null : compile(str(spec.boost, 'boost'), 'g'),
    boosted,
  };
}

const LINK_RISKS: readonly LinkRisk[] = ['none', 'low', 'medium', 'high'];
const LINK_CHECKS = ['shortener', 'risky_tld', 'brand', 'hyphens'];

function compileLinks(value: unknown): LinkRules {
  const spec = obj(value, 'links');
  const confidence: Partial<Record<LinkRisk, number>> = {};
  for (const [key, level] of Object.entries(obj(spec.confidence, 'links.confidence'))) {
    if (!(LINK_RISKS as readonly string[]).includes(key)) fail(`risc de link necunoscut: ${key}`);
    confidence[key as LinkRisk] = num(level, `links.confidence.${key}`);
  }
  const points = obj(spec.points, 'links.points');
  if (!LINK_CHECKS.every((check) => typeof points[check] === 'number')) fail('lipsește punctajul unui link');
  const score = obj(spec.score, 'links.score');
  return new LinkRules(
    compile(str(spec.regex, 'links.regex'), 'gi'),
    new Set([...str(spec.strip_trailing, 'links.strip_trailing')]),
    compile(str(spec.call_to_action, 'links.call_to_action')),
    confidence,
    num(spec.cta_confidence, 'links.cta_confidence'),
    {
      shorteners: new Set(strings(spec.shorteners, 'links.shorteners')),
      riskyTlds: new Set(strings(spec.risky_tlds, 'links.risky_tlds')),
      brandTokens: new Set(strings(spec.brand_tokens, 'links.brand_tokens')),
      brandParts: strings(spec.brand_parts, 'links.brand_parts'),
      official: new Set(strings(spec.official, 'links.official')),
      secondLevel: new Set(strings(spec.second_level, 'links.second_level')),
      points: points as Record<string, number>,
      highScore: num(score.high, 'links.score.high'),
      mediumScore: num(score.medium, 'links.score.medium'),
      minHyphens: num(spec.min_hyphens, 'links.min_hyphens'),
    },
    compile(`^(?:${str(spec.web_scheme, 'links.web_scheme')})`, 'i'),
  );
}

function compileExplainer(value: unknown): Explainer {
  const spec = obj(value, 'explainer');
  const priority = list(spec.priority, 'explainer.priority').filter(isPattern);
  const rawPatterns = obj(spec.patterns, 'explainer.patterns');
  const patterns = {} as Record<Pattern, PatternText>;
  for (const pattern of PATTERNS) {
    const text = obj(rawPatterns[pattern], `explainer.patterns.${pattern}`);
    if (!priority.includes(pattern)) fail('lipsește mesajul fix al unui tipar');
    patterns[pattern] = {
      observed: str(text.observed, 'observed'),
      headline: str(text.headline, 'headline'),
      detail: str(text.detail, 'detail'),
    };
  }
  const none = obj(spec.none, 'explainer.none');
  const buttons = obj(spec.button_label, 'explainer.button_label');
  const detailTemplate = str(spec.detail_template, 'explainer.detail_template');
  if (!detailTemplate.includes('{detail}') || !detailTemplate.includes('{observed}')) {
    fail('detail_template trebuie să conțină {detail} și {observed}');
  }
  return {
    priority,
    patterns,
    none: {
      headline: str(none.headline, 'none.headline'),
      detail: str(none.detail, 'none.detail'),
      buttonLabel: str(none.button_label, 'none.button_label'),
    },
    buttonLabel: { high: str(buttons.high, 'button_label.high'), medium: str(buttons.medium, 'button_label.medium') },
    detailTemplate,
    observedSeparator: str(spec.observed_separator, 'explainer.observed_separator'),
  };
}

/** Compilează și validează fișierul; aruncă dacă ceva lipsește ori e greșit. */
export function compileRules(value: unknown): CompiledRules {
  const file = obj(value, 'fișierul');
  if (file.format_version !== RULES_FORMAT_VERSION) {
    fail(`formatul ${String(file.format_version)}, analizorul știe ${RULES_FORMAT_VERSION}`);
  }
  const fold = obj(file.fold, 'fold');
  const negation = obj(file.negation, 'negation');
  const windowWords = num(negation.window_words, 'negation.window_words');
  const clauseBreaks = str(negation.clause_breaks, 'negation.clause_breaks');
  if (windowWords <= 0 || !clauseBreaks) fail('negația are fereastra goală');
  const boostWindowChars = num(file.boost_window_chars, 'boost_window_chars');
  if (boostWindowChars < 0) fail('fereastra de urgență < 0');
  const thresholds = obj(file.thresholds, 'thresholds');
  const warnSoft = num(thresholds.warn_soft, 'warn_soft');
  const warnFirm = num(thresholds.warn_firm, 'warn_firm');
  const distinctPatternsHigh = num(thresholds.distinct_patterns_high, 'distinct_patterns_high');
  if (!(warnSoft >= 0 && warnSoft < warnFirm && warnFirm <= 1)) fail('pragurile nu respectă 0 ≤ soft < firm ≤ 1');
  if (distinctPatternsHigh < 1) fail('distinct_patterns_high < 1');
  return {
    fold: new TextFold(
      codePointMap(obj(fold.char_map, 'fold.char_map')),
      new Set(list(fold.whitespace, 'fold.whitespace').map((cp) => num(cp, 'fold.whitespace'))),
    ),
    negation: {
      regex: compile(str(negation.regex, 'negation.regex')),
      conditional: compile(str(negation.conditional, 'negation.conditional'), 'g'),
      clauseBreaks: new Set([...clauseBreaks]),
      windowWords,
    },
    boostWindowChars,
    rules: list(file.rules, 'rules').map(compileRule),
    links: compileLinks(file.links),
    thresholds: { warnSoft, warnFirm, distinctPatternsHigh },
    explainer: compileExplainer(file.explainer),
  };
}
