// Cererile către API (aceleași rute ca aplicația Android) și tokenul păstrat în localStorage.

import {
  isPlanAnswer, parseAccept, parseAvailability, parseInbox, parseIncident, parseOk, parsePlan, parsePlans,
  parseState, parseTalked,
} from './model.js';
import { deviceLabel } from './device.js';

const API = '/v1';
export const STORAGE_KEY = 'vatra.web.session';
const REQUEST_TIMEOUT_MS = 10000;
const NETWORK_MESSAGE = 'Nu am putut ajunge la server. Verifică internetul; încerc din nou.';
const BAD_RESPONSE = 'Serverul a răspuns neașteptat. Încearcă din nou peste câteva secunde.';

export class ApiError extends Error {
  constructor(status, message) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
  }
}

/** Sesiunea salvată: {token, name, family} sau null dacă lipsește ori e stricată. */
export function loadSession() {
  try {
    const raw = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? 'null');
    if (raw && typeof raw.token === 'string' && raw.token && typeof raw.name === 'string') {
      return Object.freeze({ token: raw.token, name: raw.name, family: String(raw.family ?? '') });
    }
  } catch {
    // JSON stricat sau localStorage blocat: se cere din nou codul.
  }
  return null;
}

export function saveSession(session) {
  localStorage.setItem(STORAGE_KEY, JSON.stringify({
    token: session.token, name: session.name, family: session.family,
  }));
}

/**
 * Șterge sesiunea salvată. Cu `token`, doar dacă e tot aceea: o intrare nouă, făcută între timp
 * în altă filă, nu se pierde.
 */
export function clearSession(token) {
  try {
    if (token === undefined || loadSession()?.token === token) localStorage.removeItem(STORAGE_KEY);
  } catch {
    // localStorage indisponibil: nu e nimic de șters.
  }
}

async function readJson(response) {
  try {
    return await response.json();
  } catch {
    return null;
  }
}

/** `body` doar pentru POST/PUT; fără el, POST trimite `{}` (ca aplicația). */
async function send(method, path, token, body) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS);
  const headers = { Accept: 'application/json' };
  if (token) headers.Authorization = `Bearer ${token}`;
  const hasBody = method === 'POST' || method === 'PUT';
  if (hasBody) headers['Content-Type'] = 'application/json';
  try {
    const response = await fetch(API + path, {
      method,
      headers,
      body: hasBody ? JSON.stringify(body ?? {}) : undefined,
      signal: controller.signal,
      cache: 'no-store',
      credentials: 'omit',
      referrerPolicy: 'no-referrer',
    });
    const data = await readJson(response);
    if (!response.ok) {
      const detail = typeof data?.detail === 'string' ? data.detail : null;
      throw new ApiError(response.status, detail ?? BAD_RESPONSE);
    }
    return data;
  } catch (error) {
    if (error instanceof ApiError) throw error;
    throw new ApiError(0, NETWORK_MESSAGE);
  } finally {
    clearTimeout(timer);
  }
}

function parsed(parse, data) {
  try {
    return parse(data);
  } catch {
    throw new ApiError(0, BAD_RESPONSE);
  }
}

export async function acceptInvite(code) {
  return parsed(parseAccept, await send('POST', `/invites/${encodeURIComponent(code)}/accept`));
}

// ------------------------------------------------------- intrarea cu cont

/** „Am cont”: nume și parolă, ca pe telefon, dar pentru pagina web (`kind: WEB`). Parola nu rămâne nicăieri. */
export async function loginWithAccount(username, password) {
  const body = { username, password, kind: 'WEB', label: deviceLabel() };
  return parsed(parseAccept, await send('POST', '/account/login', undefined, body));
}

/** „Ieși”: serverul revocă dispozitivul acestei pagini; tokenul primește apoi 401 peste tot. */
export async function logoutDevice(token) {
  return parsed(parseOk, await send('POST', '/devices/logout', token));
}

export async function getInbox(token) {
  return parsed(parseInbox, await send('GET', '/inbox', token));
}

export async function getIncident(token, incidentId) {
  return parsed(parseIncident, await send('GET', `/incidents/${encodeURIComponent(incidentId)}`, token));
}

export async function acceptIncident(token, incidentId) {
  return parsed(parseState, await send('POST', `/incidents/${encodeURIComponent(incidentId)}/accept`, token));
}

export async function closeIncident(token, incidentId) {
  return parsed(parseState, await send('POST', `/incidents/${encodeURIComponent(incidentId)}/close`, token));
}

// ------------------------------------------------------- planul comun (`/me/plans`)

const planPath = (planId, action) => `/me/plans/${encodeURIComponent(planId)}/${action}`;

export async function getPlans(token) {
  return parsed(parsePlans, await send('GET', '/me/plans', token));
}

export async function acceptPlan(token, planId) {
  return parsed(parsePlan, await send('POST', planPath(planId, 'accept'), token));
}

/** „Nu acum”: propunerea se șterge, fără nicio urmă. */
export async function declinePlan(token, planId) {
  return parsed(parseOk, await send('POST', planPath(planId, 'decline'), token));
}

/** `answer`: HELPED, NOT_REALLY sau SKIPPED (verificat înainte să plece). */
export async function answerPlan(token, planId, answer) {
  if (!isPlanAnswer(answer)) throw new ApiError(0, BAD_RESPONSE);
  return parsed(parsePlan, await send('POST', planPath(planId, 'answer'), token, { answer }));
}

/** „Când pot fi anunțat”: fusul meu orar și orele de liniște. */
export async function getAvailability(token) {
  return parsed(parseAvailability, await send('GET', '/me/availability', token));
}

export async function putAvailability(token, setting) {
  return parsed(parseAvailability, await send('PUT', '/me/availability', token, setting));
}

/** „Am vorbit” pe o propunere PROPOSAL: livrarea devine ACKNOWLEDGED, iar propunerea dispare. */
export async function confirmTalked(token, signalId) {
  return parsed(parseTalked, await send('POST', `/signals/${encodeURIComponent(signalId)}/talked`, token));
}
