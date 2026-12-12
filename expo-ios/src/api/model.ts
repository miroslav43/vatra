// Răspunsurile serverului, verificate înainte de afișare (portat din backend/app/web/model.js;
// formele sunt în backend/app/contracts.py). Ce nu are forma așteptată se aruncă sau se lasă deoparte.

export type InboxKind = 'HELP_REQUEST' | 'HELP_NOW' | 'SHIELD_STATUS' | 'PROPOSAL' | 'ALL_GOOD';
export type IncidentState = 'HELP_REQUESTED' | 'ACCEPTED' | 'CLOSED';

export interface Person {
  readonly id: string;
  readonly name: string;
}

export interface InboxItem {
  readonly kind: InboxKind;
  readonly incidentId: string | null;
  readonly signalId: string | null;
  readonly subjectName: string;
  readonly situation: string | null;
  readonly urgency: string | null;
  readonly active: boolean | null;
  readonly state: IncidentState | null;
  readonly periodDays: number | null;
  readonly messagesChecked: number | null;
  readonly warnings: number | null;
  readonly helpRequests: number | null;
  readonly createdAt: string;
}

export interface Incident {
  readonly incidentId: string;
  readonly subjectId: string | null;
  readonly state: IncidentState;
  readonly situation: string | null;
  readonly urgency: string | null;
  readonly subjectName: string;
  readonly helperName: string | null;
  readonly deliveryStatus: string | null;
}

export interface AcceptResult {
  readonly token: string;
  readonly memberId: string;
  readonly name: string;
  readonly role: string;
  readonly family: string;
  readonly helpers: readonly Person[];
  readonly supported: readonly Person[];
}

export interface Member {
  readonly id: string;
  readonly name: string;
  readonly role: string;
  readonly isMinor: boolean;
  /** false doar la un copil care nu e pe niciun telefon: nu are cum să fie sunat, deci nu poate ajuta. */
  readonly hasPhone: boolean;
}

export interface FamilyLinks {
  readonly members: readonly Member[];
  readonly helpers: readonly Person[];
  readonly supported: readonly Person[];
}

/** Un acord (`ConsentOut`): ce semnal poate pleca despre mine către cine. */
export interface Consent {
  readonly id: string;
  readonly recipientId: string;
  readonly signalType: string;
  readonly autoSend: boolean;
  readonly expiresAt: string | null;
  readonly revokedAt: string | null;
}

export type Risk = 'none' | 'medium' | 'high';

export interface CheckResult {
  readonly checkId: string;
  readonly risk: Risk;
  readonly patterns: readonly string[];
  readonly headline: string;
  readonly detail: string;
  readonly buttonLabel: string;
}

export interface HelpResult {
  readonly incidentId: string | null;
  readonly allowed: boolean;
}

export interface JournalEntry {
  readonly id: string;
  readonly signalType: string;
  readonly recipientName: string | null;
  readonly fields: readonly string[];
  readonly grantVersion: number | null;
  readonly sent: boolean;
  readonly reason: string | null;
  readonly createdAt: string;
}

const KINDS: ReadonlySet<string> = new Set(['HELP_REQUEST', 'HELP_NOW', 'SHIELD_STATUS', 'PROPOSAL', 'ALL_GOOD']);
// PROPOSAL și ALL_GOOD nu au incident: se recunosc după `signal_id`.
const SIGNAL_KINDS: ReadonlySet<string> = new Set(['PROPOSAL', 'ALL_GOOD']);
const STATES: ReadonlySet<string> = new Set(['HELP_REQUESTED', 'ACCEPTED', 'CLOSED']);
const MAX_COUNT = 10000;
const ID_PATTERN = /^[A-Za-z0-9_-]{1,80}$/;
const MAX_NAME = 200;

type Raw = Record<string, unknown>;

function asObject(value: unknown): Raw | null {
  return value !== null && typeof value === 'object' && !Array.isArray(value) ? (value as Raw) : null;
}

function isText(value: unknown, max = MAX_NAME): value is string {
  return typeof value === 'string' && value.length > 0 && value.length <= max;
}

function optionalText(value: unknown): string | null {
  return isText(value, 64) ? value : null;
}

export function isValidId(value: unknown): value is string {
  return typeof value === 'string' && ID_PATTERN.test(value);
}

function stateOrNull(value: unknown): IncidentState | null {
  return typeof value === 'string' && STATES.has(value) ? (value as IncidentState) : null;
}

/** Un număr din rezumatul ALL_GOOD (întreg, 0–10000), altfel null. */
function count(value: unknown): number | null {
  return Number.isInteger(value) && (value as number) >= 0 && (value as number) <= MAX_COUNT ? (value as number) : null;
}

/** Un element din `GET /inbox`, sau null dacă nu are forma din contract. */
function parseInboxItem(value: unknown): InboxItem | null {
  const raw = asObject(value);
  if (!raw || typeof raw.kind !== 'string' || !KINDS.has(raw.kind)) return null;
  if (!isText(raw.subject_name) || !isText(raw.created_at, 64)) return null;
  const isShield = raw.kind === 'SHIELD_STATUS';
  const isSignal = SIGNAL_KINDS.has(raw.kind);
  if (isSignal && !isValidId(raw.signal_id)) return null;
  if (!isShield && !isSignal && !isValidId(raw.incident_id)) return null;
  return Object.freeze({
    kind: raw.kind as InboxKind,
    incidentId: isShield || isSignal ? null : (raw.incident_id as string),
    signalId: isSignal ? (raw.signal_id as string) : null,
    subjectName: raw.subject_name,
    situation: optionalText(raw.situation),
    urgency: optionalText(raw.urgency),
    active: typeof raw.active === 'boolean' ? raw.active : null,
    state: stateOrNull(raw.state),
    periodDays: count(raw.period_days),
    messagesChecked: count(raw.messages_checked),
    warnings: count(raw.warnings),
    helpRequests: count(raw.help_requests),
    createdAt: raw.created_at,
  });
}

export function parseInbox(raw: unknown): readonly InboxItem[] {
  if (!Array.isArray(raw)) throw new TypeError('inbox');
  return Object.freeze(raw.map(parseInboxItem).filter((item): item is InboxItem => item !== null));
}

/** `GET /incidents/{id}`; păstrează și `subject_id`, ca să găsim numărul salvat pe telefon. */
export function parseIncident(value: unknown): Incident {
  const raw = asObject(value);
  const state = stateOrNull(raw?.state);
  if (!raw || !isValidId(raw.incident_id) || !state) throw new TypeError('incident');
  return Object.freeze({
    incidentId: raw.incident_id,
    subjectId: isValidId(raw.subject_id) ? raw.subject_id : null,
    state,
    situation: optionalText(raw.situation),
    urgency: optionalText(raw.urgency),
    subjectName: isText(raw.subject_name) ? raw.subject_name : 'Cineva din familie',
    helperName: isText(raw.helper_name) ? raw.helper_name : null,
    deliveryStatus: optionalText(raw.delivery_status),
  });
}

/** `POST /incidents/{id}/accept` și `/close`. */
export function parseState(value: unknown): IncidentState {
  const state = stateOrNull(asObject(value)?.state);
  if (!state) throw new TypeError('state');
  return state;
}

/** `POST /devices/logout`: `{ok: true}`. */
export function parseOk(value: unknown): true {
  if (asObject(value)?.ok !== true) throw new TypeError('ok');
  return true;
}

/** `POST /signals/{id}/talked`: livrarea devine ACKNOWLEDGED. */
export function parseTalked(value: unknown): true {
  if (asObject(value)?.delivery_status !== 'ACKNOWLEDGED') throw new TypeError('talked');
  return true;
}

/** `[{id, display_name}]`; un element cu altă formă se lasă deoparte. */
function parsePeople(value: unknown): readonly Person[] {
  if (!Array.isArray(value)) return Object.freeze([]);
  const people: Person[] = [];
  for (const item of value) {
    const raw = asObject(item);
    if (raw && isValidId(raw.id) && isText(raw.display_name)) {
      people.push(Object.freeze({ id: raw.id, name: raw.display_name }));
    }
  }
  return Object.freeze(people);
}

/** `POST /invites/{code}/accept`: doar ce păstrează aplicația. */
export function parseAccept(value: unknown): AcceptResult {
  const raw = asObject(value);
  const member = asObject(raw?.member);
  if (!raw || !isText(raw.device_token, 512) || !member || !isValidId(member.id) || !isText(member.display_name)) {
    throw new TypeError('accept');
  }
  const family = asObject(raw.family);
  return Object.freeze({
    token: raw.device_token,
    memberId: member.id,
    name: member.display_name,
    role: typeof member.role === 'string' ? member.role : '',
    family: isText(family?.name) ? family.name : '',
    helpers: parsePeople(raw.helpers),
    supported: parsePeople(raw.supported),
  });
}

/** `GET /me/family`: legăturile mele active (oamenii mei de sprijin și cei pe care îi sprijin). */
export function parseFamily(value: unknown): FamilyLinks {
  const raw = asObject(value);
  if (!raw || !Array.isArray(raw.helpers) || !Array.isArray(raw.supported)) throw new TypeError('family');
  const members: Member[] = [];
  for (const item of Array.isArray(raw.members) ? raw.members : []) {
    const member = asObject(item);
    if (!member || !isValidId(member.id) || !isText(member.display_name)) continue;
    members.push(Object.freeze({
      id: member.id,
      name: member.display_name,
      role: typeof member.role === 'string' ? member.role : '',
      isMinor: member.is_minor === true,
      hasPhone: member.has_phone !== false,
    }));
  }
  return Object.freeze({ members, helpers: parsePeople(raw.helpers), supported: parsePeople(raw.supported) });
}

/** `PUT /me/helpers`: oamenii mei de sprijin activi, în ordinea priorității. */
export function parsePeopleList(value: unknown): readonly Person[] {
  if (!Array.isArray(value)) throw new TypeError('people');
  return parsePeople(value);
}

export function parseConsent(value: unknown): Consent {
  const raw = asObject(value);
  if (!raw || !isText(raw.id) || !isText(raw.recipient_id) || !isText(raw.signal_type, 64)
      || typeof raw.auto_send !== 'boolean') {
    throw new TypeError('consent');
  }
  return Object.freeze({
    id: raw.id,
    recipientId: raw.recipient_id,
    signalType: raw.signal_type,
    autoSend: raw.auto_send,
    expiresAt: isText(raw.expires_at, 64) ? raw.expires_at : null,
    revokedAt: isText(raw.revoked_at, 64) ? raw.revoked_at : null,
  });
}

export function parseConsents(value: unknown): readonly Consent[] {
  if (!Array.isArray(value)) throw new TypeError('consents');
  return Object.freeze(value.flatMap((item) => {
    try {
      return [parseConsent(item)];
    } catch {
      return [];
    }
  }));
}

const RISKS: ReadonlySet<string> = new Set(['none', 'medium', 'high']);

/** `POST /companion/check`: verdictul și explicația, în forma `CheckResponse`. */
export function parseCheck(value: unknown): CheckResult {
  const raw = asObject(value);
  if (!raw || !isText(raw.check_id, 200) || typeof raw.risk !== 'string' || !RISKS.has(raw.risk)) {
    throw new TypeError('check');
  }
  const text = (field: unknown) => (typeof field === 'string' ? field.slice(0, 2000) : '');
  return Object.freeze({
    checkId: raw.check_id,
    risk: raw.risk as Risk,
    patterns: Array.isArray(raw.patterns) ? raw.patterns.filter((p): p is string => typeof p === 'string') : [],
    headline: text(raw.headline),
    detail: text(raw.detail),
    buttonLabel: text(raw.button_label),
  });
}

/** `POST /companion/help`: incidentul deschis și decizia porții. */
export function parseHelp(value: unknown): HelpResult {
  const raw = asObject(value);
  if (!raw || (raw.decision !== 'ALLOW' && raw.decision !== 'REJECT')) throw new TypeError('help');
  return Object.freeze({
    incidentId: isValidId(raw.incident_id) ? raw.incident_id : null,
    allowed: raw.decision === 'ALLOW',
  });
}

/** `GET /me/journal`: o intrare cu altă formă se lasă deoparte. */
export function parseJournal(value: unknown): readonly JournalEntry[] {
  if (!Array.isArray(value)) throw new TypeError('journal');
  const entries: JournalEntry[] = [];
  for (const item of value) {
    const raw = asObject(item);
    if (!raw || !isText(raw.id) || !isText(raw.signal_type, 64) || !isText(raw.created_at, 64)) continue;
    if (raw.decision !== 'ALLOW' && raw.decision !== 'REJECT') continue;
    entries.push(Object.freeze({
      id: raw.id,
      signalType: raw.signal_type,
      recipientName: isText(raw.recipient_name) ? raw.recipient_name : null,
      fields: Array.isArray(raw.fields) ? raw.fields.filter((f): f is string => typeof f === 'string') : [],
      grantVersion: Number.isInteger(raw.grant_version) ? (raw.grant_version as number) : null,
      sent: raw.decision === 'ALLOW',
      reason: optionalText(raw.reason),
      createdAt: raw.created_at,
    }));
  }
  return Object.freeze(entries);
}
