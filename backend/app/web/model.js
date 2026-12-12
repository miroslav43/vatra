// Răspunsurile serverului, verificate înainte de afișare (contracts.py: InboxItem, IncidentOut,
// AcceptResponse; contracts_signals.py: TalkedResponse). Ce nu are forma așteptată se aruncă; nimic nu se afișează altfel decât ca text.

const KINDS = new Set(['HELP_REQUEST', 'HELP_NOW', 'SHIELD_STATUS', 'PROPOSAL', 'ALL_GOOD']);
// PROPOSAL și ALL_GOOD nu au incident: se recunosc după `signal_id`.
const SIGNAL_KINDS = new Set(['PROPOSAL', 'ALL_GOOD']);
const PROPOSAL_KINDS = new Set(['CALL_ME']);
const STATES = new Set(['HELP_REQUESTED', 'ACCEPTED', 'CLOSED']);
const MAX_COUNT = 10000;
const ID_PATTERN = /^[A-Za-z0-9_-]{1,80}$/;
const MAX_NAME = 200;

function isText(value, max = MAX_NAME) {
  return typeof value === 'string' && value.length > 0 && value.length <= max;
}

function optionalText(value) {
  return isText(value, 64) ? value : null;
}

export function isValidId(value) {
  return typeof value === 'string' && ID_PATTERN.test(value);
}

/** Un număr din rezumatul ALL_GOOD (întreg, 0–10000), altfel null. */
function count(value) {
  return Number.isInteger(value) && value >= 0 && value <= MAX_COUNT ? value : null;
}

/** Un element din `GET /inbox`, sau null dacă nu are forma din contract. */
export function parseInboxItem(raw) {
  if (!raw || typeof raw !== 'object' || !KINDS.has(raw.kind)) return null;
  if (!isText(raw.subject_name) || !isText(raw.created_at, 64)) return null;
  const isShield = raw.kind === 'SHIELD_STATUS';
  const isSignal = SIGNAL_KINDS.has(raw.kind);
  if (isSignal && !isValidId(raw.signal_id)) return null;
  if (!isShield && !isSignal && !isValidId(raw.incident_id)) return null;
  return Object.freeze({
    kind: raw.kind,
    incidentId: isShield || isSignal ? null : raw.incident_id,
    signalId: isSignal ? raw.signal_id : null,
    subjectName: raw.subject_name,
    situation: optionalText(raw.situation),
    urgency: optionalText(raw.urgency),
    active: typeof raw.active === 'boolean' ? raw.active : null,
    state: STATES.has(raw.state) ? raw.state : null,
    proposalKind: PROPOSAL_KINDS.has(raw.proposal_kind) ? raw.proposal_kind : null,
    periodDays: count(raw.period_days),
    messagesChecked: count(raw.messages_checked),
    warnings: count(raw.warnings),
    helpRequests: count(raw.help_requests),
    createdAt: raw.created_at,
  });
}

/** `POST /signals/{id}/talked`: starea livrării (ACKNOWLEDGED). */
export function parseTalked(raw) {
  if (raw?.delivery_status !== 'ACKNOWLEDGED') throw new TypeError('talked');
  return raw.delivery_status;
}

export function parseInbox(raw) {
  if (!Array.isArray(raw)) throw new TypeError('inbox');
  return Object.freeze(raw.map(parseInboxItem).filter(Boolean));
}

/** `GET /incidents/{id}`. */
export function parseIncident(raw) {
  if (!raw || typeof raw !== 'object' || !isValidId(raw.incident_id) || !STATES.has(raw.state)) {
    throw new TypeError('incident');
  }
  return Object.freeze({
    incidentId: raw.incident_id,
    state: raw.state,
    situation: optionalText(raw.situation),
    urgency: optionalText(raw.urgency),
    subjectName: isText(raw.subject_name) ? raw.subject_name : 'Cineva din familie',
    helperName: isText(raw.helper_name) ? raw.helper_name : null,
  });
}

/** `POST /incidents/{id}/accept` și `/close`. */
export function parseState(raw) {
  if (!raw || !STATES.has(raw.state)) throw new TypeError('state');
  return raw.state;
}

/** `POST /devices/logout`: `{ok: true}`. */
export function parseOk(raw) {
  if (raw?.ok !== true) throw new TypeError('ok');
  return true;
}

// ------------------------------------------------------- planul comun (contracts_plans.py: PlanOut)

const PLAN_KINDS = new Set(['CALL_BEFORE_PAYING', 'WEEKLY_CALL', 'CHECK_TOGETHER', 'SHIELD_TALK']);
const PLAN_STATES = new Set(['PROPOSED', 'ACTIVE', 'ENDED']);
const PLAN_ANSWERS = new Set(['HELPED', 'NOT_REALLY', 'SKIPPED']);
// „Sar peste” nu se arată nimănui: chiar dacă ar veni de la server, pagina nu îl afișează.
const VISIBLE_ANSWERS = new Set(['HELPED', 'NOT_REALLY']);

export function isPlanAnswer(value) {
  return PLAN_ANSWERS.has(value);
}

function visibleAnswer(value) {
  return VISIBLE_ANSWERS.has(value) ? value : null;
}

/** Un plan din `GET /me/plans` sau din răspunsul unei acțiuni. */
export function parsePlan(raw) {
  if (!raw || typeof raw !== 'object' || !isValidId(raw.id)
      || !PLAN_KINDS.has(raw.kind) || !PLAN_STATES.has(raw.state)) {
    throw new TypeError('plan');
  }
  return Object.freeze({
    id: raw.id,
    kind: raw.kind,
    state: raw.state,
    proposedByMe: raw.proposed_by_me === true,
    partnerName: isText(raw.partner?.display_name) ? raw.partner.display_name : 'Cineva din familie',
    acceptedAt: isText(raw.accepted_at, 64) ? raw.accepted_at : null,
    questionDue: raw.question_due === true,
    myAnswer: visibleAnswer(raw.my_answer),
    partnerAnswer: visibleAnswer(raw.partner_answer),
  });
}

/** `GET /me/plans`; un element cu altă formă se lasă deoparte, nu strică lista. */
export function parsePlans(raw) {
  if (!Array.isArray(raw)) throw new TypeError('plans');
  return Object.freeze(raw.map((item) => {
    try {
      return parsePlan(item);
    } catch {
      return null;
    }
  }).filter(Boolean));
}

/** `POST /invites/{code}/accept`: doar ce păstrează pagina. */
export function parseAccept(raw) {
  const member = raw?.member;
  if (!raw || !isText(raw.device_token, 512) || !member || !isText(member.display_name)) {
    throw new TypeError('accept');
  }
  return Object.freeze({
    token: raw.device_token,
    name: member.display_name,
    role: typeof member.role === 'string' ? member.role : '',
    family: isText(raw.family?.name) ? raw.family.name : '',
    supportsSomeone: Array.isArray(raw.supported) && raw.supported.length > 0,
  });
}

const CLOCK = /^([01]\d|2[0-3]):[0-5]\d$/;

function clockOrNull(value) {
  return typeof value === 'string' && CLOCK.test(value) ? value : null;
}

/** `GET`/`PUT /me/availability`: fusul ales, orele de liniște (ambele sau niciuna), ora de acum. */
export function parseAvailability(raw) {
  if (!raw || !isText(raw.time_zone, 64) || typeof raw.configured !== 'boolean') {
    throw new TypeError('availability');
  }
  const quietFrom = clockOrNull(raw.quiet_from);
  const quietTo = clockOrNull(raw.quiet_to);
  const both = quietFrom !== null && quietTo !== null;
  return Object.freeze({
    timeZone: raw.time_zone,
    quietFrom: both ? quietFrom : null,
    quietTo: both ? quietTo : null,
    configured: raw.configured,
    localTime: clockOrNull(raw.local_time),
    quietNow: raw.quiet_now === true,
  });
}
