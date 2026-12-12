// Lista din `GET /inbox`: cererile de ajutor (cine, situația, urgența, ora, starea), starea
// scutului fiecărui minor, propunerile „ar vrea să vorbiți” (PROPOSAL, cu „Am vorbit”) și
// rezumatele săptămânale (ALL_GOOD, doar numere, fără butoane). Fără conținut.

import { button, el } from './dom.js';
import {
  allGoodText, callFromPhone, formatLocalTime, helpHeadline, incidentStateText, proposalHeadline,
  shieldText, statusSentence, STATUS_CALM_DETAIL, urgencyText,
} from './texts.js';

const FAMILY_KINDS = new Set(['PROPOSAL', 'ALL_GOOD']);

function isRequest(item) {
  return item.kind !== 'SHIELD_STATUS' && !FAMILY_KINDS.has(item.kind);
}

/**
 * Starea paginii dintr-o privire: propoziția mare și starea focului. Doar cererile deschise contează;
 * propunerile, rezumatele și scuturile nu schimbă focul (principiul 9).
 * @returns {{sentence: string, detail: string, state: 'calm'|'attention'|'urgent'}}
 */
export function inboxStatus(items) {
  const open = items.filter((item) => isRequest(item) && item.state !== 'CLOSED');
  const urgent = open.some((item) => item.urgency === 'high');
  const first = open[0];
  let detail = STATUS_CALM_DETAIL;
  if (first) detail = [helpHeadline(first.subjectName, first.kind, first.situation), formatLocalTime(first.createdAt)].join(' · ');
  return Object.freeze({
    sentence: statusSentence(open),
    detail,
    state: urgent ? 'urgent' : open.length ? 'attention' : 'calm',
  });
}

const EMPTY_TITLE = 'Nicio cerere acum.';
const EMPTY_DETAIL = 'Cererile noi apar aici singure cât pagina e deschisă. Notificarea vine doar pe telefon.';

function cardClass(item) {
  if (item.state === 'CLOSED') return 'card closed';
  if (item.urgency === 'high') return 'card urgent';
  return 'card attention';
}

function requestCard(item, onOpen) {
  const details = [
    urgencyText(item.urgency),
    formatLocalTime(item.createdAt),
    incidentStateText(item.state),
  ].filter(Boolean);
  return el('article', { className: cardClass(item) }, [
    el('h2', { className: 'card-title', text: helpHeadline(item.subjectName, item.kind, item.situation) }),
    el('p', { className: 'card-meta', text: details.join(' · ') }),
    // O cerere închisă nu mai cere atenție: butonul ei e liniștit.
    button('Deschide cererea', item.state === 'CLOSED' ? 'secondary' : 'primary', () => onOpen(item.incidentId)),
  ]);
}

function shieldCard(item) {
  return el('article', { className: item.active === false ? 'card shield off' : 'card shield' }, [
    el('h3', { className: 'card-title small', text: shieldText(item.subjectName, item.active) }),
    el('p', { className: 'card-meta', text: formatLocalTime(item.createdAt) }),
  ]);
}

function proposalCard(item, onTalked) {
  const call = callFromPhone(item.subjectName);
  return el('article', { className: 'card attention' }, [
    el('h2', { className: 'card-title', text: proposalHeadline(item.subjectName) }),
    el('p', { className: 'card-meta', text: formatLocalTime(item.createdAt) }),
    el('p', { className: 'card-note', text: `${call.title}. ${call.detail}` }),
    button('Am vorbit', 'primary', (event) => {
      event.currentTarget.disabled = true;
      onTalked(item.signalId);
    }),
  ]);
}

function allGoodCard(item) {
  return el('article', { className: 'card shield' }, [
    el('h3', { className: 'card-title small', text: allGoodText(item.subjectName, item) }),
    el('p', { className: 'card-meta', text: formatLocalTime(item.createdAt) }),
  ]);
}

function emptyState() {
  return el('div', { className: 'empty' }, [
    el('p', { className: 'empty-title', text: EMPTY_TITLE }),
    el('p', { text: EMPTY_DETAIL }),
  ]);
}

export function renderInbox(container, items, onOpen, onTalked) {
  const requests = items.filter(isRequest);
  const shields = items.filter((item) => item.kind === 'SHIELD_STATUS');
  const proposals = items.filter((item) => item.kind === 'PROPOSAL');
  const summaries = items.filter((item) => item.kind === 'ALL_GOOD');
  const requestNodes = requests.length || proposals.length
    ? [...proposals.map((item) => proposalCard(item, onTalked)), ...requests.map((item) => requestCard(item, onOpen))]
    : [emptyState()];
  const summaryNodes = summaries.length
    ? [el('h2', { className: 'section-title', text: 'Rezumate săptămânale' }), ...summaries.map(allGoodCard)]
    : [];
  const shieldNodes = shields.length
    ? [el('h2', { className: 'section-title', text: 'Protecții' }), ...shields.map(shieldCard)]
    : [];
  container.replaceChildren(...requestNodes, ...summaryNodes, ...shieldNodes);
}

export function renderInboxLoading(container) {
  container.replaceChildren(el('p', { className: 'loading', text: 'Se încarcă cererile…' }));
}
