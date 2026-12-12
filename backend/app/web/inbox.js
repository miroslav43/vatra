// Lista din `GET /inbox`: cererile de ajutor (cine, situația, urgența, ora, starea) și starea
// scutului fiecărui minor. Fără conținut, fără contoare.

import { button, el } from './dom.js';
import {
  formatLocalTime, helpHeadline, incidentStateText, shieldText, urgencyText,
} from './texts.js';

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

function emptyState() {
  return el('div', { className: 'empty' }, [
    el('p', { className: 'empty-title', text: EMPTY_TITLE }),
    el('p', { text: EMPTY_DETAIL }),
  ]);
}

export function renderInbox(container, items, onOpen) {
  const requests = items.filter((item) => item.kind !== 'SHIELD_STATUS');
  const shields = items.filter((item) => item.kind === 'SHIELD_STATUS');
  const requestNodes = requests.length ? requests.map((item) => requestCard(item, onOpen)) : [emptyState()];
  const shieldNodes = shields.length
    ? [el('h2', { className: 'section-title', text: 'Protecții' }), ...shields.map(shieldCard)]
    : [];
  container.replaceChildren(...requestNodes, ...shieldNodes);
}

export function renderInboxLoading(container) {
  container.replaceChildren(el('p', { className: 'loading', text: 'Se încarcă cererile…' }));
}
