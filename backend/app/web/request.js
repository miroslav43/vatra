// O cerere (`GET /incidents/{id}`): situația, urgența, starea și acțiunile „Preiau cererea” și
// „E în siguranță”. Pagina nu știe numărul de telefon, deci apelul pleacă de pe telefon.

import { button, el } from './dom.js';
import {
  callFromPhone, helpHeadline, incidentStateText, urgencyText,
} from './texts.js';

const PRIVACY_NOTE = 'Vatra nu trimite conversația sau mesajul, doar situația.';

function stateLine(incident, me) {
  const state = incidentStateText(incident.state);
  if (incident.state !== 'ACCEPTED' || !incident.helperName) return state;
  return incident.helperName === me ? `${state} de tine` : `${state} de ${incident.helperName}`;
}

function summary(incident, me) {
  const kind = incident.situation ? 'HELP_REQUEST' : 'HELP_NOW';
  const cardClass = incident.state === 'CLOSED' ? 'card closed' : 'card urgent';
  return el('article', { className: cardClass }, [
    el('h2', { className: 'card-title', text: helpHeadline(incident.subjectName, kind, incident.situation) }),
    el('p', { className: 'card-meta strong', text: urgencyText(incident.urgency) }),
    el('p', { className: 'card-meta', text: stateLine(incident, me) }),
    el('p', { className: 'note', text: PRIVACY_NOTE }),
  ]);
}

function callBox(subjectName) {
  const call = callFromPhone(subjectName);
  return el('section', { className: 'call-box', attrs: { 'aria-label': call.title } }, [
    el('h3', { text: call.title }),
    el('p', { text: call.detail }),
  ]);
}

function message(text, kind) {
  if (!text) return null;
  const role = kind === 'error' ? 'alert' : 'status';
  return el('p', { className: `message ${kind}`, text, attrs: { role } });
}

function actions(view, handlers) {
  const { incident, busy, notice } = view;
  if (incident.state === 'CLOSED') {
    return [
      // Imediat după „E în siguranță” confirmarea e deja în `notice`.
      notice ? null : el('p', { className: 'closed-text', text: 'Cererea e închisă.' }),
      button('Înapoi la cereri', 'secondary', handlers.onBack),
    ];
  }
  return [
    incident.state === 'HELP_REQUESTED'
      ? button(busy ? 'Se trimite…' : 'Preiau cererea', 'primary', handlers.onAccept, busy)
      : null,
    callBox(incident.subjectName),
    button('E în siguranță', 'safe', handlers.onClose, busy),
  ];
}

/**
 * view: {incident, busy, loadError, actionError, notice}; handlers: {onAccept, onClose, onBack}.
 */
export function renderRequest(container, view, me, handlers) {
  if (!view.incident) {
    const loading = view.loadError ? null : el('p', { className: 'loading', text: 'Se încarcă cererea…' });
    container.replaceChildren(...[message(view.loadError, 'error'), loading].filter(Boolean));
    return;
  }
  const nodes = [
    message(view.loadError, 'error'),
    summary(view.incident, me),
    message(view.notice, 'ok'),
    message(view.actionError, 'error'),
    ...actions(view, handlers),
  ];
  container.replaceChildren(...nodes.filter(Boolean));
}
