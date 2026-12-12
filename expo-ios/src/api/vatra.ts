// Rutele folosite pe iPhone, exact cele ale aplicației Android și ale paginii web (/v1).

import { parsed, send } from './client';
import {
  parseAccept, parseCheck, parseConsent, parseConsents, parseFamily, parseHelp, parseIncident, parseInbox,
  parseJournal, parseOk, parsePeopleList, parseState, parseTalked,
} from './model';
import type {
  AcceptResult, CheckResult, Consent, FamilyLinks, HelpResult, Incident, IncidentState, InboxItem, JournalEntry,
  Person,
} from './model';

const segment = encodeURIComponent;

export async function acceptInvite(code: string): Promise<AcceptResult> {
  return parsed(parseAccept, await send('POST', `/invites/${segment(code)}/accept`));
}

/** „Ieși”: serverul revocă acest dispozitiv; tokenul primește apoi 401 peste tot. */
export async function logoutDevice(token: string): Promise<true> {
  return parsed(parseOk, await send('POST', '/devices/logout', token));
}

export async function getInbox(token: string): Promise<readonly InboxItem[]> {
  return parsed(parseInbox, await send('GET', '/inbox', token));
}

export async function getIncident(token: string, incidentId: string): Promise<Incident> {
  return parsed(parseIncident, await send('GET', `/incidents/${segment(incidentId)}`, token));
}

export async function acceptIncident(token: string, incidentId: string): Promise<IncidentState> {
  return parsed(parseState, await send('POST', `/incidents/${segment(incidentId)}/accept`, token));
}

export async function closeIncident(token: string, incidentId: string): Promise<IncidentState> {
  return parsed(parseState, await send('POST', `/incidents/${segment(incidentId)}/close`, token));
}

/** „Am vorbit” pe o propunere PROPOSAL: propunerea dispare din listă. */
export async function confirmTalked(token: string, signalId: string): Promise<true> {
  return parsed(parseTalked, await send('POST', `/signals/${segment(signalId)}/talked`, token));
}

/** Legăturile mele de acum (se pot schimba după intrare): oamenii mei de sprijin și cei pe care îi sprijin. */
export async function getFamily(token: string): Promise<FamilyLinks> {
  return parsed(parseFamily, await send('GET', '/me/family', token));
}

/** „Ajutor acum” (HELP_NOW) sau o cerere cu situație; idempotentă prin `request_id`. */
export async function requestHelp(
  token: string,
  requestId: string,
  kind: 'HELP_NOW' | 'HELP_REQUEST',
  situation: string | null,
): Promise<HelpResult> {
  const body = situation ? { request_id: requestId, kind, situation } : { request_id: requestId, kind };
  return parsed(parseHelp, await send('POST', '/companion/help', token, body));
}

/** „Verifică un mesaj” pe server; textul nu se loghează nicăieri pe telefon. */
export async function checkMessage(token: string, text: string): Promise<CheckResult> {
  return parsed(parseCheck, await send('POST', '/companion/check', token, { text, source: 'share_text' }));
}

export async function getJournal(token: string): Promise<readonly JournalEntry[]> {
  return parsed(parseJournal, await send('GET', '/me/journal', token));
}

// ------------------------------------------------- oamenii mei de sprijin și acordurile (principiul 5)

/** Ordinea = prioritatea (primul e anunțat primul); cel mult 5, fără mine, doar din familia mea. */
export async function putHelpers(token: string, helperIds: readonly string[]): Promise<readonly Person[]> {
  return parsed(parsePeopleList, await send('PUT', '/me/helpers', token, { helper_ids: helperIds }));
}

export async function getConsents(token: string): Promise<readonly Consent[]> {
  return parsed(parseConsents, await send('GET', '/me/consents', token));
}

/** Acord nou, cu mine titular, doar către un om de sprijin activ al meu. */
export async function createConsent(
  token: string,
  recipientId: string,
  signalType: 'HELP_REQUEST' | 'ALL_GOOD',
  autoSend: boolean,
): Promise<Consent> {
  return parsed(parseConsent, await send('POST', '/me/consents', token, {
    recipient_id: recipientId, signal_type: signalType, auto_send: autoSend,
  }));
}

/** `auto_send` sau revocarea unui acord al meu. */
export async function updateConsent(
  token: string,
  grantId: string,
  change: { readonly autoSend?: boolean; readonly revoked?: boolean },
): Promise<Consent> {
  const body: Record<string, unknown> = { grant_id: grantId };
  if (change.autoSend !== undefined) body.auto_send = change.autoSend;
  if (change.revoked !== undefined) body.revoked = change.revoked;
  return parsed(parseConsent, await send('PUT', '/me/consents', token, body));
}
