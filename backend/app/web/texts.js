// Textele în română pentru valorile din contract, aceleași ca pe telefon
// (android/.../ui/theme/Texts.kt și sensors/share/RomanianNames.kt). Doar etichete, fără date.

const SITUATIONS = Object.freeze({
  POSSIBLE_BANK_FRAUD: 'posibilă fraudă bancară',
  POSSIBLE_IMPERSONATION: 'cineva se dă drept altcineva',
  SUSPICIOUS_MESSAGE: 'un mesaj suspect',
  ASKED_FOR_OPINION: 'vrea părerea ta despre un mesaj',
});

const URGENCIES = Object.freeze({ high: 'Urgență mare', medium: 'Urgență medie' });

const STATES = Object.freeze({
  HELP_REQUESTED: 'Nu a preluat-o încă nimeni',
  ACCEPTED: 'Preluată',
  CLOSED: 'Închisă',
});

const MASCULINE_ENDING_IN_A = new Set([
  'luca', 'mihnea', 'toma', 'horia', 'mircea', 'sava', 'costea', 'nicola', 'matia', 'ilia',
  'tata',
]);
const FEMININE_KINSHIP = new Set([
  'bunica', 'buni', 'mama', 'mamaia', 'mătușa', 'matusa', 'sora', 'fiica', 'nepoata', 'tanti',
]);

const TIME_FORMAT = new Intl.DateTimeFormat('ro-RO', { hour: '2-digit', minute: '2-digit' });
const DATE_TIME_FORMAT = new Intl.DateTimeFormat('ro-RO', {
  day: 'numeric', month: 'long', hour: '2-digit', minute: '2-digit',
});
const DAY_MS = 24 * 60 * 60 * 1000;

/** „Bunica Maria are nevoie de ajutor: posibilă fraudă bancară” sau „Bunica Maria a apăsat Ajutor acum”. */
export function helpHeadline(subjectName, kind, situation) {
  const pressedHelpNow = kind === 'HELP_NOW' || !situation || situation === 'URGENT';
  if (pressedHelpNow) return `${subjectName} a apăsat Ajutor acum`;
  const text = SITUATIONS[situation];
  return text ? `${subjectName} are nevoie de ajutor: ${text}` : `${subjectName} are nevoie de ajutor`;
}

export function urgencyText(urgency) {
  return URGENCIES[urgency] ?? null;
}

export function incidentStateText(state) {
  return STATES[state] ?? null;
}

function firstWord(name) {
  return name.trim().split(' ')[0];
}

/** Genul ghicit din primul cuvânt: prenumele feminine se termină de obicei în „a”. */
export function isFeminine(name) {
  const first = firstWord(name ?? '').toLocaleLowerCase('ro-RO');
  if (FEMININE_KINSHIP.has(first)) return true;
  return first.endsWith('a') && !MASCULINE_ENDING_IN_A.has(first);
}

// „Bunica Maria” → „bunicii Maria”, „Bunicul Ion” → „bunicului Ion” (ca pe Android, RomanianNames).
const KINSHIP_GENITIVE = new Map([
  ['bunica', 'bunicii'], ['buni', 'lui buni'], ['mama', 'mamei'], ['mamaia', 'mamaiei'],
  ['mătușa', 'mătușii'], ['matusa', 'matusii'], ['sora', 'surorii'], ['fiica', 'fiicei'],
  ['nepoata', 'nepoatei'], ['tanti', 'lui tanti'], ['bunicul', 'bunicului'], ['tata', 'tatălui'],
  ['tataie', 'lui tataie'], ['fratele', 'fratelui'], ['unchiul', 'unchiului'],
  ['nepotul', 'nepotului'], ['fiul', 'fiului'],
]);

/** „lui Andrei”, „Ioanei”, „Monicăi”, „bunicii Maria”; pentru nume gol: „cuiva din familie”. */
export function genitive(name) {
  const clean = (name ?? '').trim();
  if (!clean) return 'cuiva din familie';
  const first = firstWord(clean);
  const rest = clean.slice(first.length);
  const kinship = KINSHIP_GENITIVE.get(first.toLocaleLowerCase('ro-RO'));
  if (kinship) return kinship + rest;
  if (!isFeminine(clean)) return `lui ${clean}`;
  const stem = first.slice(0, -1);
  const ending = stem.endsWith('c') || stem.endsWith('g') ? 'ăi' : 'ei';
  return stem + ending + rest;
}

/** „Scutul lui Andrei: activ” / „oprit”. */
export function shieldText(subjectName, active) {
  const status = active === true ? 'activ' : active === false ? 'oprit' : 'necunoscut';
  return `Scutul ${genitive(subjectName)}: ${status}`;
}

/** PROPOSAL: „Bunica Maria ar vrea să vorbiți”. */
export function proposalHeadline(subjectName) {
  return `${subjectName} ar vrea să vorbiți`;
}

/** Numărul cu substantivul potrivit: 0 → „nicio…”, 1 → „o…”, 2–19 → „3 …”, 20+ → „20 de …”. */
function counted(value, forms) {
  if (value === 0) return forms.none;
  if (value === 1) return forms.one;
  const lastTwo = value % 100;
  return lastTwo === 0 || lastTwo >= 20 ? `${value} de ${forms.many}` : `${value} ${forms.many}`;
}

const MESSAGES = Object.freeze({ none: 'niciun mesaj verificat', one: 'un mesaj verificat', many: 'mesaje verificate' });
const WARNINGS = Object.freeze({ none: 'nicio avertizare', one: 'o avertizare', many: 'avertizări' });
const HELP_REQUESTS = Object.freeze({
  none: 'nicio cerere de ajutor', one: 'o cerere de ajutor', many: 'cereri de ajutor',
});

/** ALL_GOOD: „Săptămâna bunicii Maria: 3 mesaje verificate, nicio avertizare, nicio cerere de ajutor”. */
export function allGoodText(subjectName, item) {
  const days = item.periodDays ?? 7;
  const owner = genitive(subjectName);
  const period = days === 7 ? `Săptămâna ${owner}` : days === 1 ? `Ziua ${owner}` : `Ultimele ${days} zile ale ${owner}`;
  const parts = [
    counted(item.messagesChecked ?? 0, MESSAGES),
    counted(item.warnings ?? 0, WARNINGS),
    counted(item.helpRequests ?? 0, HELP_REQUESTS),
  ];
  return `${period}: ${parts.join(', ')}`;
}

/** Pagina nu știe numărul: apelul pleacă de pe telefon. */
export function callFromPhone(subjectName) {
  const feminine = isFeminine(subjectName);
  return Object.freeze({
    title: feminine ? 'Sun-o acum de pe telefon' : 'Sună-l acum de pe telefon',
    detail: feminine
      ? 'Pagina nu îi știe numărul: numerele stau doar pe telefoanele familiei, nu pe server. '
        + 'Sun-o din agenda telefonului sau din aplicația Vatra.'
      : 'Pagina nu îi știe numărul: numerele stau doar pe telefoanele familiei, nu pe server. '
        + 'Sună-l din agenda telefonului sau din aplicația Vatra.',
  });
}

function startOfDay(date) {
  return new Date(date.getFullYear(), date.getMonth(), date.getDate()).getTime();
}

/** Data ISO de la server, în ora locală: „azi, 14:05”, „ieri, 09:30” sau „3 decembrie, 18:20”. */
export function formatLocalTime(iso) {
  const hasZone = /(?:Z|[+-]\d{2}:?\d{2})$/.test(iso);
  const date = new Date(hasZone ? iso : `${iso}Z`);
  if (Number.isNaN(date.getTime())) return 'ora necunoscută';
  const days = Math.round((startOfDay(new Date()) - startOfDay(date)) / DAY_MS);
  if (days === 0) return `azi, ${TIME_FORMAT.format(date)}`;
  if (days === 1) return `ieri, ${TIME_FORMAT.format(date)}`;
  return DATE_TIME_FORMAT.format(date);
}

/** Propoziția de stare de pe pagină: spune doar ce știe pagina, adică cererile deschise. */
export function statusSentence(openRequests) {
  const count = openRequests.length;
  if (count === 0) return 'Nicio cerere de ajutor';
  if (count === 1) return `${openRequests[0].subjectName} te cheamă`;
  if (count === 2) return 'Două cereri așteaptă';
  return count < 20 ? `${count} cereri așteaptă` : `${count} de cereri așteaptă`;
}

export const STATUS_CALM_DETAIL = 'Te anunțăm pe telefon când cineva are nevoie de tine.';
