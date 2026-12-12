// Textele în română pentru valorile din contract, aceleași ca pe web (backend/app/web/texts.js) și
// pe Android (ui/theme/Texts.kt, sensors/share/RomanianNames.kt). Doar etichete, fără date.

import type { Incident, InboxItem, IncidentState } from './api/model';

const SITUATIONS: Readonly<Record<string, string>> = {
  POSSIBLE_BANK_FRAUD: 'posibilă fraudă bancară',
  POSSIBLE_IMPERSONATION: 'cineva se dă drept altcineva',
  SUSPICIOUS_MESSAGE: 'un mesaj suspect',
  ASKED_FOR_OPINION: 'vrea părerea ta despre un mesaj',
};

const URGENCIES: Readonly<Record<string, string>> = { high: 'Urgență mare', medium: 'Urgență medie' };

const STATES: Readonly<Record<IncidentState, string>> = {
  HELP_REQUESTED: 'Nu a preluat-o încă nimeni',
  ACCEPTED: 'Preluată',
  CLOSED: 'Închisă',
};

const MASCULINE_ENDING_IN_A = new Set([
  'luca', 'mihnea', 'toma', 'horia', 'mircea', 'sava', 'costea', 'nicola', 'matia', 'ilia', 'tata',
]);
const FEMININE_KINSHIP = new Set([
  'bunica', 'buni', 'mama', 'mamaia', 'mătușa', 'matusa', 'sora', 'fiica', 'nepoata', 'tanti',
]);

// „Bunica Maria” → „bunicii Maria”, „Bunicul Ion” → „bunicului Ion” (ca pe Android, RomanianNames).
const KINSHIP_GENITIVE = new Map([
  ['bunica', 'bunicii'], ['buni', 'lui buni'], ['mama', 'mamei'], ['mamaia', 'mamaiei'],
  ['mătușa', 'mătușii'], ['matusa', 'matusii'], ['sora', 'surorii'], ['fiica', 'fiicei'],
  ['nepoata', 'nepoatei'], ['tanti', 'lui tanti'], ['bunicul', 'bunicului'], ['tata', 'tatălui'],
  ['tataie', 'lui tataie'], ['fratele', 'fratelui'], ['unchiul', 'unchiului'],
  ['nepotul', 'nepotului'], ['fiul', 'fiului'],
]);

const MONTHS = [
  'ianuarie', 'februarie', 'martie', 'aprilie', 'mai', 'iunie',
  'iulie', 'august', 'septembrie', 'octombrie', 'noiembrie', 'decembrie',
];
const DAY_MS = 24 * 60 * 60 * 1000;

/** „Bunica Maria are nevoie de ajutor: posibilă fraudă bancară” sau „Bunica Maria a apăsat Ajutor acum”. */
export function helpHeadline(subjectName: string, kind: string, situation: string | null): string {
  const pressedHelpNow = kind === 'HELP_NOW' || !situation || situation === 'URGENT';
  if (pressedHelpNow) return `${subjectName} a apăsat Ajutor acum`;
  const text = SITUATIONS[situation];
  return text ? `${subjectName} are nevoie de ajutor: ${text}` : `${subjectName} are nevoie de ajutor`;
}

/** Titlul unei cereri deschise din `GET /incidents/{id}` (fără `kind`: îl deducem din situație). */
export function incidentHeadline(incident: Incident): string {
  const kind = incident.situation ? 'HELP_REQUEST' : 'HELP_NOW';
  return helpHeadline(incident.subjectName, kind, incident.situation);
}

export function urgencyText(urgency: string | null): string | null {
  return urgency ? URGENCIES[urgency] ?? null : null;
}

export function incidentStateText(state: IncidentState | null): string | null {
  return state ? STATES[state] : null;
}

/** „Preluată de tine” / „Preluată de Andrei” / restul stărilor. */
export function stateLine(incident: Incident, me: string): string {
  const state = STATES[incident.state];
  if (incident.state !== 'ACCEPTED' || !incident.helperName) return state;
  return incident.helperName === me ? `${state} de tine` : `${state} de ${incident.helperName}`;
}

function firstWord(name: string): string {
  return name.trim().split(' ')[0] ?? '';
}

/** Genul ghicit din primul cuvânt: prenumele feminine se termină de obicei în „a”. */
export function isFeminine(name: string): boolean {
  const first = firstWord(name).toLowerCase();
  if (FEMININE_KINSHIP.has(first)) return true;
  return first.endsWith('a') && !MASCULINE_ENDING_IN_A.has(first);
}

/** „lui Andrei”, „Ioanei”, „Monicăi”, „bunicii Maria”; pentru nume gol: „cuiva din familie”. */
export function genitive(name: string): string {
  const clean = name.trim();
  if (!clean) return 'cuiva din familie';
  const first = firstWord(clean);
  const rest = clean.slice(first.length);
  const kinship = KINSHIP_GENITIVE.get(first.toLowerCase());
  if (kinship) return kinship + rest;
  if (!isFeminine(clean)) return `lui ${clean}`;
  const stem = first.slice(0, -1);
  const ending = stem.endsWith('c') || stem.endsWith('g') ? 'ăi' : 'ei';
  return stem + ending + rest;
}

/** „Sun-o acum” / „Sună-l acum”. */
export function callNow(name: string): string {
  return isFeminine(name) ? 'Sun-o acum' : 'Sună-l acum';
}

/** „Scutul lui Andrei: activ” / „oprit”. */
export function shieldText(subjectName: string, active: boolean | null): string {
  const status = active === true ? 'activ' : active === false ? 'oprit' : 'necunoscut';
  return `Scutul ${genitive(subjectName)}: ${status}`;
}

/** PROPOSAL: „Bunica Maria ar vrea să vorbiți”. */
export function proposalHeadline(subjectName: string): string {
  return `${subjectName} ar vrea să vorbiți`;
}

interface CountForms {
  readonly none: string;
  readonly one: string;
  readonly many: string;
}

/** Numărul cu substantivul potrivit: 0 → „nicio…”, 1 → „o…”, 2–19 → „3 …”, 20+ → „20 de …”. */
function counted(value: number, forms: CountForms): string {
  if (value === 0) return forms.none;
  if (value === 1) return forms.one;
  const lastTwo = value % 100;
  return lastTwo === 0 || lastTwo >= 20 ? `${value} de ${forms.many}` : `${value} ${forms.many}`;
}

const MESSAGES: CountForms = { none: 'niciun mesaj verificat', one: 'un mesaj verificat', many: 'mesaje verificate' };
const WARNINGS: CountForms = { none: 'nicio avertizare', one: 'o avertizare', many: 'avertizări' };
const HELP_REQUESTS: CountForms = {
  none: 'nicio cerere de ajutor', one: 'o cerere de ajutor', many: 'cereri de ajutor',
};

/** ALL_GOOD: „Săptămâna bunicii Maria: 3 mesaje verificate, nicio avertizare, nicio cerere de ajutor”. */
export function allGoodText(item: InboxItem): string {
  const days = item.periodDays ?? 7;
  const owner = genitive(item.subjectName);
  const period = days === 7 ? `Săptămâna ${owner}` : days === 1 ? `Ziua ${owner}` : `Ultimele ${days} zile ale ${owner}`;
  const parts = [
    counted(item.messagesChecked ?? 0, MESSAGES),
    counted(item.warnings ?? 0, WARNINGS),
    counted(item.helpRequests ?? 0, HELP_REQUESTS),
  ];
  return `${period}: ${parts.join(', ')}`;
}

function pad(value: number): string {
  return value < 10 ? `0${value}` : String(value);
}

function startOfDay(date: Date): number {
  return new Date(date.getFullYear(), date.getMonth(), date.getDate()).getTime();
}

/** Data ISO de la server, în ora locală: „azi, 14:05”, „ieri, 09:30” sau „3 decembrie, 18:20”. */
export function formatLocalTime(iso: string): string {
  // Serverul poate trimite microsecunde și poate lipsi fusul (atunci e UTC).
  const trimmed = iso.replace(/(\.\d{3})\d+/, '$1');
  const hasZone = /(?:Z|[+-]\d{2}:?\d{2})$/.test(trimmed);
  const date = new Date(hasZone ? trimmed : `${trimmed}Z`);
  if (Number.isNaN(date.getTime())) return 'ora necunoscută';
  const time = `${pad(date.getHours())}:${pad(date.getMinutes())}`;
  const days = Math.round((startOfDay(new Date()) - startOfDay(date)) / DAY_MS);
  if (days === 0) return `azi, ${time}`;
  if (days === 1) return `ieri, ${time}`;
  return `${date.getDate()} ${MONTHS[date.getMonth()]}, ${time}`;
}

// ----------------------------------------------------------- propoziția de stare (ca pe web, inbox.js)

/** „Nicio cerere de ajutor”, „Bunica Maria te cheamă”, „Două cereri așteaptă”: doar cererile deschise. */
export function statusSentence(open: readonly InboxItem[]): string {
  const count = open.length;
  if (count === 0) return 'Nicio cerere de ajutor';
  if (count === 1) return `${open[0]?.subjectName ?? 'Cineva'} te cheamă`;
  if (count === 2) return 'Două cereri așteaptă';
  return count < 20 ? `${count} cereri așteaptă` : `${count} de cereri așteaptă`;
}

export const STATUS_CALM_DETAIL = 'Te anunțăm aici, cât Vatra e deschisă, când cineva are nevoie de tine.';

// ----------------------------------------------------------- bunica: verificarea unui mesaj

const PATTERN_LABELS: Readonly<Record<string, readonly string[]>> = {
  changed_number: ['număr schimbat'],
  urgent_money: ['urgență', 'cerere de bani'],
  code_request: ['cerere de cod'],
  phishing_link: ['link suspect'],
  safe_account: ['„cont sigur” pentru bani'],
  bank_impersonation: ['se dă drept bancă'],
  remote_access: ['cere acces la telefon'],
  relative_in_trouble: ['rudă la necaz'],
  courier_fee: ['taxă pentru colet'],
  prize: ['premiu prea frumos'],
};

/** Ce s-a observat, în cuvinte simple (ca PatternLabels.kt). */
export function patternLabels(patterns: readonly string[]): string[] {
  return [...new Set(patterns.flatMap((pattern) => PATTERN_LABELS[pattern] ?? []))];
}

// ----------------------------------------------------------- bunica: jurnalul (ca ui/journal/JournalTexts.kt)

const SIGNAL_TYPES: Readonly<Record<string, string>> = {
  HELP_REQUEST: 'Cerere de ajutor',
  HELP_NOW: 'Ajutor acum',
  SHIELD_STATUS: 'Starea scutului',
  PROPOSAL: 'Propunere: hai să vorbim',
  ALL_GOOD: 'Rezumat săptămânal',
};

const MAIN_FIELDS: Readonly<Record<string, string>> = {
  type: 'tipul',
  situation: 'situația',
  urgency: 'urgența',
  active: 'dacă scutul e pornit',
  kind: 'propunerea (de exemplu „hai să vorbim”)',
  period_days: 'câte zile cuprinde rezumatul',
  messages_checked: 'câte mesaje ai verificat',
  warnings: 'câte avertizări ai primit',
  help_requests: 'câte cereri de ajutor ai trimis',
};

const TECHNICAL_FIELDS: Readonly<Record<string, string>> = {
  signal_id: 'codul semnalului',
  subject_id: 'codul tău',
  grant_id: 'codul acordului',
  grant_version: 'versiunea acordului',
  created_at: 'ora',
};

const REJECTION_REASONS: Readonly<Record<string, string>> = {
  NO_CONSENT: 'fără acordul tău',
  EXPIRED: 'acordul tău a expirat',
  REVOKED: 'ai oprit acest semnal',
  EXTRA_FIELD: 'conținea date nepermise',
  MISSING_FIELD: 'îi lipseau date',
  BAD_SITUATION: 'situația nu era din listă',
  NOT_AUTO_SEND: 'nu ai ales trimiterea automată',
  UNKNOWN_TYPE: 'tip de semnal necunoscut',
  NO_RECIPIENT: 'nu era nimeni care să-l primească',
  BAD_VALUE: 'o valoare nu era corectă',
  DUPLICATE_SIGNAL: 'codul semnalului era folosit deja',
  MANUAL_ONLY: 'pleacă doar când apeși tu',
  NOT_LINKED: 'nu e unul dintre oamenii tăi de sprijin',
  MINOR_SUBJECT: 'despre copii nu pleacă rezumate',
};

export function signalTypeLabel(type: string): string {
  return SIGNAL_TYPES[type] ?? type;
}

/** Câmpurile care spun ce a aflat destinatarul; unul necunoscut apare între ghilimele, ca pe Android. */
export function mainFieldLabels(fields: readonly string[]): string[] {
  return fields.filter((field) => !(field in TECHNICAL_FIELDS)).map((field) => MAIN_FIELDS[field] ?? `„${field}”`);
}

export function technicalFieldLabels(fields: readonly string[]): string[] {
  return fields.map((field) => TECHNICAL_FIELDS[field]).filter((label): label is string => !!label);
}

export function rejectionReasonText(reason: string | null): string {
  return (reason && REJECTION_REASONS[reason.toUpperCase()]) || 'motiv necunoscut';
}
