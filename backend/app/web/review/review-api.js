// Cererile pagina recenzentului către `/v1/review/*`, cu tokenul în antet, și verificarea
// răspunsurilor (contracts_review.py). Tokenul stă doar în sessionStorage: se uită la închiderea filei.

const API = '/v1/review';
const TOKEN_KEY = 'vatra.review.token';
const REQUEST_TIMEOUT_MS = 10000;
const DOMAIN_PATTERN = /^([a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}$/;
const TOKEN_PATTERN = /^[\x21-\x7e]{32,256}$/;
const NETWORK_MESSAGE = 'Nu am putut ajunge la server. Verifică internetul și încearcă din nou.';
const BAD_RESPONSE = 'Serverul a răspuns neașteptat. Încearcă din nou.';
const DISABLED = 'Recenzia e oprită pe acest server (REVIEW_TOKEN nu e setat).';
const ACTIONS = new Set(['ALLOW', 'BLOCK', 'WARN']);
const SOURCES = new Set(['LIST', 'AI', 'REVIEW']);

export class ApiError extends Error {
  constructor(status, message) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
  }
}

export function isValidToken(value) {
  return typeof value === 'string' && TOKEN_PATTERN.test(value);
}

export function loadToken() {
  try {
    const token = sessionStorage.getItem(TOKEN_KEY);
    return isValidToken(token) ? token : null;
  } catch {
    return null;
  }
}

export function saveToken(token) {
  sessionStorage.setItem(TOKEN_KEY, token);
}

export function clearToken() {
  try {
    sessionStorage.removeItem(TOKEN_KEY);
  } catch {
    // sessionStorage indisponibil: nu e nimic de șters.
  }
}

async function readJson(response) {
  try {
    return await response.json();
  } catch {
    return null;
  }
}

function errorText(status, data) {
  if (status === 404) return DISABLED;
  if (typeof data?.detail === 'string') return data.detail;
  if (Array.isArray(data?.detail) && typeof data.detail[0]?.msg === 'string') return data.detail[0].msg;
  return BAD_RESPONSE;
}

async function send(method, path, token, body) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS);
  const headers = { Accept: 'application/json', Authorization: `Bearer ${token}` };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  try {
    const response = await fetch(API + path, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
      signal: controller.signal,
      cache: 'no-store',
      credentials: 'omit',
      referrerPolicy: 'no-referrer',
    });
    const data = await readJson(response);
    if (!response.ok) throw new ApiError(response.status, errorText(response.status, data));
    return data;
  } catch (error) {
    if (error instanceof ApiError) throw error;
    throw new ApiError(0, NETWORK_MESSAGE);
  } finally {
    clearTimeout(timer);
  }
}

// ------------------------------------------------------------------ verificarea răspunsurilor

const isText = (value, max = 600) => typeof value === 'string' && value.length > 0 && value.length <= max;
const isCount = (value) => Number.isInteger(value) && value >= 0;
const isDomain = (value) => isText(value, 253) && DOMAIN_PATTERN.test(value);

function parseVerdict(raw) {
  if (raw === null) return null;
  if (!raw || !isDomain(raw.domain) || !isText(raw.category, 32) || !SOURCES.has(raw.source)
      || !ACTIONS.has(raw.action) || typeof raw.confidence !== 'number' || !isText(raw.decided_at, 64)
      || !Array.isArray(raw.lists)) {
    throw new TypeError('verdict');
  }
  return Object.freeze({
    domain: raw.domain,
    category: raw.category,
    source: raw.source,
    action: raw.action,
    confidence: raw.confidence,
    decidedAt: raw.decided_at,
    lists: Object.freeze(raw.lists.filter((name) => isText(name, 32))),
  });
}

function parseGroup(raw) {
  if (!raw || !isDomain(raw.domain) || !isCount(raw.appeals) || !isCount(raw.open)
      || !isText(raw.first_at, 64) || !isText(raw.last_at, 64) || !Array.isArray(raw.reasons)
      || typeof raw.onjn !== 'boolean') {
    throw new TypeError('group');
  }
  return Object.freeze({
    domain: raw.domain,
    appeals: raw.appeals,
    open: raw.open,
    firstAt: raw.first_at,
    lastAt: raw.last_at,
    reasons: Object.freeze(raw.reasons.filter((reason) => isText(reason))),
    verdict: parseVerdict(raw.verdict ?? null),
    onjn: raw.onjn,
  });
}

function parseQueue(raw) {
  if (!raw || !Array.isArray(raw.domains)) throw new TypeError('queue');
  return Object.freeze({ domains: Object.freeze(raw.domains.map(parseGroup)), truncated: raw.truncated === true });
}

function parseCounts(raw) {
  if (!raw || !isCount(raw.total) || !isCount(raw.accepted) || !isCount(raw.rejected) || !isCount(raw.open)) {
    throw new TypeError('counts');
  }
  const pct = typeof raw.accepted_pct === 'number' ? raw.accepted_pct : null;
  return Object.freeze({ total: raw.total, accepted: raw.accepted, rejected: raw.rejected, open: raw.open, pct });
}

function parseStats(raw) {
  return Object.freeze({ appeals: parseCounts(raw?.appeals), auto: parseCounts(raw?.auto_reviews) });
}

function parseDecision(raw) {
  if (!raw || !isDomain(raw.domain) || !ACTIONS.has(raw.action) || !isCount(raw.appeals_closed)) {
    throw new TypeError('decision');
  }
  return Object.freeze({ domain: raw.domain, action: raw.action, category: raw.category, closed: raw.appeals_closed });
}

function parsed(parse, data) {
  try {
    return parse(data);
  } catch {
    throw new ApiError(0, BAD_RESPONSE);
  }
}

// ------------------------------------------------------------------ rutele

export async function getQueue(token, status) {
  const query = status === 'ALL' ? 'ALL' : 'OPEN';
  return parsed(parseQueue, await send('GET', `/appeals?status=${query}`, token));
}

export async function getStats(token) {
  return parsed(parseStats, await send('GET', '/stats', token));
}

/** decision: 'ALLOW' | 'BLOCK'; category doar la BLOCK ('gambling' | 'adult'). */
export async function decide(token, domain, decision, category) {
  if (!isDomain(domain)) throw new ApiError(0, BAD_RESPONSE);
  const body = decision === 'BLOCK' ? { decision, category } : { decision };
  return parsed(parseDecision, await send('POST', `/domains/${encodeURIComponent(domain)}`, token, body));
}
