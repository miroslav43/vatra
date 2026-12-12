// Secțiunea mică „Planurile noastre” (`GET /me/plans`): întrebarea „A ajutat?”, propunerile primite
// (Accept / Nu acum), planurile pornite și propunerile mele. Planurile noi se propun din aplicație.
// Aceleași texte ca pe telefon (android/.../ui/plans/PlanTexts.kt). Fără contoare, fără notificări.

import { button, el } from './dom.js';
import { formatLocalTime, genitive, isFeminine } from './texts.js';

const TITLES = Object.freeze({
  CALL_BEFORE_PAYING: 'Un telefon înainte de bani',
  WEEKLY_CALL: 'Vorbim în fiecare săptămână',
  CHECK_TOGETHER: 'Verificăm împreună',
  SHIELD_TALK: 'Vorbim despre scut',
});

const ANSWER_LABELS = Object.freeze({ HELPED: 'a ajutat', NOT_REALLY: 'nu prea' });

const EMPTY = 'Nu aveți încă niciun plan. Un plan nou se propune din aplicația de pe telefon.';
const DECLINE_NOTE = '„Nu acum” doar șterge propunerea. Nu pleacă niciun mesaj.';

export function planTitle(kind) {
  return TITLES[kind] ?? 'Un plan';
}

/** Angajamentul, la persoana întâi, pentru omul care citește; `partner` este celălalt. */
export function planSentence(kind, partner) {
  switch (kind) {
    case 'CALL_BEFORE_PAYING':
      return `Înainte să trimit bani sau să dau un cod, ${isFeminine(partner) ? 'o' : 'îl'} sun pe ${partner}.`;
    case 'WEEKLY_CALL':
      return `Vorbesc la telefon cu ${partner} o dată pe săptămână.`;
    case 'CHECK_TOGETHER':
      return `Când primesc un mesaj ciudat, îl verific împreună cu ${partner}.`;
    case 'SHIELD_TALK':
      return `Vorbesc cu ${partner} despre ce oprește scutul, fără să ne uităm la istoric.`;
    default:
      return '';
  }
}

function answersLine(plan) {
  const parts = [
    ANSWER_LABELS[plan.myAnswer] ? `Tu: ${ANSWER_LABELS[plan.myAnswer]}` : null,
    ANSWER_LABELS[plan.partnerAnswer] ? `${plan.partnerName}: ${ANSWER_LABELS[plan.partnerAnswer]}` : null,
  ].filter(Boolean);
  return parts.length ? `A ajutat? ${parts.join(' · ')}` : null;
}

function questionCard(plan, busy, handlers) {
  const answer = (value) => () => handlers.onAnswer(plan.id, value);
  return el('article', { className: 'card plan question' }, [
    el('h3', { className: 'card-title', text: `A ajutat planul «${planTitle(plan.kind)}»?` }),
    el('p', { className: 'card-meta strong', text: planSentence(plan.kind, plan.partnerName) }),
    el('p', {
      className: 'note',
      text: `Răspunsul tău îl vede și ${plan.partnerName}. Dacă sari peste, nu află nimeni și nu te mai întreb.`,
    }),
    button('Da, a ajutat', 'safe', answer('HELPED'), busy),
    button('Nu prea', 'secondary', answer('NOT_REALLY'), busy),
    button('Sar peste', 'quiet', answer('SKIPPED'), busy),
  ]);
}

function incomingCard(plan, busy, handlers) {
  return el('article', { className: 'card attention' }, [
    el('p', { className: 'card-meta strong', text: `${plan.partnerName} îți propune un plan:` }),
    el('h3', { className: 'card-title', text: planTitle(plan.kind) }),
    el('p', { text: planSentence(plan.kind, plan.partnerName) }),
    button('Accept', 'primary', () => handlers.onAccept(plan.id), busy),
    button('Nu acum', 'secondary', () => handlers.onDecline(plan.id), busy),
    el('p', { className: 'note', text: DECLINE_NOTE }),
  ]);
}

function activeCard(plan) {
  const since = plan.acceptedAt ? ` · din ${formatLocalTime(plan.acceptedAt)}` : '';
  return el('article', { className: 'card plan' }, [
    el('h3', { className: 'card-title small', text: planTitle(plan.kind) }),
    el('p', { text: planSentence(plan.kind, plan.partnerName) }),
    el('p', { className: 'card-meta', text: `Cu ${plan.partnerName}${since}` }),
    answersLine(plan) ? el('p', { className: 'card-meta', text: answersLine(plan) }) : null,
  ]);
}

function outgoingCard(plan) {
  return el('article', { className: 'card closed' }, [
    el('p', { className: 'card-meta', text: `I-ai propus ${genitive(plan.partnerName)}:` }),
    el('h3', { className: 'card-title small', text: planTitle(plan.kind) }),
    el('p', { className: 'card-meta', text: `Planul pornește când ${plan.partnerName} îl acceptă.` }),
  ]);
}

function message(text, kind) {
  if (!text) return null;
  return el('p', { className: `message ${kind}`, text, attrs: { role: kind === 'error' ? 'alert' : 'status' } });
}

/** view: {plans: [...] | null, busy, error, notice}; handlers: {onAccept, onDecline, onAnswer}. */
export function renderPlans(container, view, handlers) {
  const { plans, busy } = view;
  const head = [message(view.error, 'error'), message(view.notice, 'ok')];
  if (!plans) {
    const loading = view.error ? null : el('p', { className: 'loading', text: 'Se încarcă planurile…' });
    container.replaceChildren(...[...head, loading].filter(Boolean));
    return;
  }
  const open = plans.filter((plan) => plan.state !== 'ENDED');
  const cards = [
    ...open.filter((p) => p.state === 'ACTIVE' && p.questionDue).map((p) => questionCard(p, busy, handlers)),
    ...open.filter((p) => p.state === 'PROPOSED' && !p.proposedByMe).map((p) => incomingCard(p, busy, handlers)),
    ...open.filter((p) => p.state === 'ACTIVE' && !p.questionDue).map(activeCard),
    ...open.filter((p) => p.state === 'PROPOSED' && p.proposedByMe).map(outgoingCard),
  ];
  const body = cards.length ? cards : [el('p', { className: 'note', text: EMPTY })];
  container.replaceChildren(...[...head, ...body].filter(Boolean));
}
