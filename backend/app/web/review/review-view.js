// Afișarea cozii de contestații și a statisticilor. Totul se construiește cu createElement și
// textContent (../web/dom.js): domeniile și motivele de la server nu devin niciodată HTML.

import { button, el } from '../web/dom.js';

const CATEGORY_TEXT = Object.freeze({
  gambling: 'pariuri și jocuri de noroc',
  adult: 'conținut pentru adulți',
  drugs: 'droguri',
  weapons: 'arme',
  self_harm: 'autovătămare',
  violence: 'violență',
  none: 'nimic de blocat',
});
const SOURCE_TEXT = Object.freeze({ LIST: 'listă', AI: 'agentul Conținut (AI)', REVIEW: 'decizia unui om' });
const ACTION_TEXT = Object.freeze({ BLOCK: 'Blocat', WARN: 'Avertizare', ALLOW: 'Permis' });
const BLOCK_CATEGORIES = Object.freeze(['gambling', 'adult']);
const DATE_FORMAT = new Intl.DateTimeFormat('ro-RO', { dateStyle: 'short', timeStyle: 'short' });
const NUMBER_FORMAT = new Intl.NumberFormat('ro-RO', { maximumFractionDigits: 2 });

function when(iso) {
  const date = new Date(iso);
  return Number.isNaN(date.getTime()) ? iso : DATE_FORMAT.format(date);
}

function plural(count, one, many) {
  return count === 1 ? `1 ${one}` : `${count} ${many}`;
}

// ------------------------------------------------------------------ statistici

function countsLine(title, counts) {
  const pct = counts.pct === null ? '—' : `${NUMBER_FORMAT.format(counts.pct)}%`;
  return el('p', { className: 'stats-line' }, [
    el('strong', { text: `${title}: ${counts.total}` }),
    el('span', { text: ` · acceptate ${counts.accepted} · respinse ${counts.rejected} · deschise ${counts.open} · acceptate din total ${pct}` }),
  ]);
}

export function renderStats(container, stats) {
  if (!stats) {
    container.replaceChildren();
    return;
  }
  container.replaceChildren(
    countsLine('Contestații de la minori', stats.appeals),
    countsLine('Verificări automate (avertizări AI)', stats.auto),
  );
}

// ------------------------------------------------------------------ coada

function verdictLine(verdict) {
  if (!verdict) return el('p', { className: 'card-meta', text: 'Acum: niciun verdict salvat (domeniul e permis).' });
  const parts = [
    `Acum: ${ACTION_TEXT[verdict.action] ?? verdict.action}`,
    CATEGORY_TEXT[verdict.category] ?? verdict.category,
    `sursa: ${SOURCE_TEXT[verdict.source] ?? verdict.source}`,
    verdict.lists.length ? `liste: ${verdict.lists.join(', ')}` : null,
    `încredere ${NUMBER_FORMAT.format(verdict.confidence)}`,
    when(verdict.decidedAt),
  ].filter(Boolean);
  return el('p', { className: 'card-meta strong', text: parts.join(' · ') });
}

function parentLine(group) {
  if (!group.verdict || group.verdict.domain === group.domain) return null;
  return el('p', { className: 'card-meta', text: `Verdictul vine de la domeniul-părinte ${group.verdict.domain}.` });
}

function reasonsList(reasons) {
  if (!reasons.length) return el('p', { className: 'card-meta', text: 'Fără motiv scris.' });
  return el('ul', { className: 'reasons' }, reasons.map((reason) => el('li', { text: reason })));
}

function categorySelect(group, selectId) {
  const current = group.verdict?.action === 'BLOCK' ? group.verdict.category : 'gambling';
  const select = el('select', { attrs: { id: selectId } }, BLOCK_CATEGORIES.map((value) => {
    const option = el('option', { text: CATEGORY_TEXT[value] });
    option.value = value;
    option.selected = value === current;
    return option;
  }));
  return el('div', { className: 'category' }, [
    el('label', { text: 'Categoria, dacă rămâne blocat', attrs: { for: selectId } }),
    select,
  ]);
}

function actions(group, index, view, handlers) {
  if (!group.open) return null;
  const busy = view.busy === group.domain;
  const selectId = `category-${index}`;
  const allow = button(busy ? 'Se trimite…' : 'Deblochează', 'safe', () => handlers.onAllow(group.domain), busy || group.onjn);
  const block = button(busy ? 'Se trimite…' : 'Rămâne blocat', 'primary', () => {
    handlers.onBlock(group.domain, document.getElementById(selectId)?.value ?? 'gambling');
  }, busy);
  return el('div', { className: 'actions' }, [
    group.onjn ? el('p', { className: 'onjn', text: 'E în lista oficială ONJN; nu se poate debloca aici.' }) : null,
    categorySelect(group, selectId),
    el('div', { className: 'buttons' }, [allow, block]),
  ]);
}

function card(group, index, view, handlers) {
  const counts = group.open === group.appeals
    ? plural(group.appeals, 'contestație deschisă', 'contestații deschise')
    : `${plural(group.appeals, 'contestație', 'contestații')}, ${group.open} deschise`;
  const dates = group.firstAt === group.lastAt
    ? when(group.firstAt)
    : `prima ${when(group.firstAt)}, ultima ${when(group.lastAt)}`;
  const notice = view.notices[group.domain];
  return el('article', { className: group.open ? 'card attention' : 'card closed' }, [
    el('h2', { className: 'card-title domain', text: group.domain }),
    el('p', { className: 'card-meta', text: `${counts} · ${dates}` }),
    verdictLine(group.verdict),
    parentLine(group),
    reasonsList(group.reasons),
    notice ? el('p', { className: `message ${notice.kind}`, text: notice.text, attrs: { role: notice.kind === 'error' ? 'alert' : 'status' } }) : null,
    actions(group, index, view, handlers),
  ]);
}

/** view: {queue, busy, notices: {domeniu: {kind, text}}}; handlers: {onAllow, onBlock}. */
export function renderQueue(container, view, handlers) {
  if (!view.queue) {
    container.replaceChildren(el('p', { className: 'loading', text: 'Se încarcă contestațiile…' }));
    return;
  }
  if (!view.queue.domains.length) {
    container.replaceChildren(el('div', { className: 'empty' }, [
      el('p', { className: 'empty-title', text: 'Nicio contestație aici.' }),
      el('p', { text: 'Când un minor apasă „Cred că e o greșeală” sau agentul dă o avertizare, domeniul apare în listă.' }),
    ]));
    return;
  }
  const cards = view.queue.domains.map((group, index) => card(group, index, view, handlers));
  const more = view.queue.truncated
    ? el('p', { className: 'note', text: 'Sunt mai multe domenii decât se arată; rezolvă-le pe acestea și reîncarcă.' })
    : null;
  container.replaceChildren(...cards, ...(more ? [more] : []));
}
