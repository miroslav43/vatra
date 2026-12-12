// Verificarea unui mesaj doar pe telefon, cu aceleași reguli ca serverul (`assets/rules/rules.json`, copiat
// neschimbat din aplicația Android). Rezultatul are forma lui `POST /companion/check`, cu un `check_id` local.
// Textul nu se loghează, nu se scrie pe disc și nu pleacă de pe telefon. Față de server lipsesc modelul și
// Verificatorul (alertele DNSC, numerele raportate), ca pe Android.

import { randomUUID } from 'expo-crypto';

import type { CheckResult } from '../api/model';
import rawRules from '../../assets/rules/rules.json';
import { compileRules } from './compiledRules';
import { RuleEngine } from './ruleEngine';

export class RulesUnavailableError extends Error {
  constructor() {
    super('Regulile de pe telefon nu pot fi încărcate.');
    this.name = 'RulesUnavailableError';
  }
}

let engine: RuleEngine | null = null;

/** Aruncă RulesUnavailableError dacă `rules.json` nu poate fi compilat. */
export function checkOnDevice(text: string): CheckResult {
  if (!engine) {
    try {
      engine = new RuleEngine(compileRules(rawRules));
    } catch {
      throw new RulesUnavailableError();
    }
  }
  const verdict = engine.analyze(text);
  return Object.freeze({
    checkId: `chk_local_${randomUUID().replace(/-/g, '')}`,
    risk: verdict.risk,
    patterns: verdict.patterns,
    headline: verdict.headline,
    detail: verdict.detail,
    buttonLabel: verdict.buttonLabel,
  });
}
