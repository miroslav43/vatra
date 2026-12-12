// Pagina recenzentului: intrarea cu tokenul (ținut doar în sessionStorage), coada de contestații
// pe domenii, „Deblochează” / „Rămâne blocat” și statisticile.

import * as api from './review-api.js';
import { showMessage } from '../web/dom.js';
import { renderQueue, renderStats } from './review-view.js';

const BAD_TOKEN = 'Tokenul are între 32 și 256 de caractere, fără spații.';
const SIGNED_OUT = 'Tokenul nu mai e bun. Scrie-l din nou.';
const LOGGED_OUT = 'Ai ieșit. Fila nu mai ține minte tokenul.';
const STORAGE_BLOCKED = 'Browserul nu lasă pagina să țină tokenul în această filă.';
const ALLOWED = 'Deblocat: nu mai blochează; contestațiile sunt acceptate.';
const KEPT = 'Rămâne blocat; contestațiile sunt respinse.';

const $ = (id) => document.getElementById(id);
const views = Object.freeze({ login: $('view-login'), queue: $('view-queue') });

let token = api.loadToken();
let state = Object.freeze({ filter: 'OPEN', queue: null, stats: null, busy: null, notices: Object.freeze({}) });

function update(changes) {
  state = Object.freeze({ ...state, ...changes });
  renderQueue($('queue-list'), state, { onAllow, onBlock });
  renderStats($('stats'), state.stats);
  $('filter-open').setAttribute('aria-pressed', String(state.filter === 'OPEN'));
  $('filter-all').setAttribute('aria-pressed', String(state.filter === 'ALL'));
}

function showView(name) {
  Object.entries(views).forEach(([key, node]) => { node.hidden = key !== name; });
  $('who').hidden = !token;
  views[name].querySelector('h1')?.focus({ preventScroll: true });
}

// ------------------------------------------------------------------ intrarea

function showLogin(errorText = '', infoText = '') {
  showMessage($('login-error'), errorText);
  showMessage($('login-info'), infoText);
  showView('login');
}

function signOut(errorText = '', infoText = '') {
  api.clearToken();
  token = null;
  state = Object.freeze({ ...state, queue: null, stats: null, busy: null, notices: Object.freeze({}) });
  $('queue-list').replaceChildren();
  $('stats').replaceChildren();
  showLogin(errorText, infoText);
}

function setLoginBusy(busy) {
  $('login-submit').disabled = busy;
  $('login-submit').textContent = busy ? 'Se verifică…' : 'Intră';
}

async function onLoginSubmit(event) {
  event.preventDefault();
  const candidate = $('token').value.trim();
  showMessage($('login-info'), '');
  if (!api.isValidToken(candidate)) {
    showMessage($('login-error'), BAD_TOKEN);
    return;
  }
  setLoginBusy(true);
  try {
    const stats = await api.getStats(candidate);  // verifică tokenul înainte să-l păstrăm
    try {
      api.saveToken(candidate);
    } catch {
      showMessage($('login-error'), STORAGE_BLOCKED);
      return;
    }
    token = candidate;
    $('token').value = '';
    showMessage($('login-error'), '');
    showQueue(stats);
  } catch (error) {
    showMessage($('login-error'), error.message);
  } finally {
    setLoginBusy(false);
  }
}

// ------------------------------------------------------------------ coada

function showQueue(stats = null) {
  showView('queue');
  update({ queue: null, stats, notices: Object.freeze({}) });
  refresh();
}

function handleError(error, target) {
  if (error.status === 401) signOut(SIGNED_OUT);
  else if (error.status === 404) signOut(error.message);
  else showMessage(target, error.message);
}

async function refresh() {
  const current = token;
  if (!current) return;
  try {
    const [queue, stats] = await Promise.all([api.getQueue(current, state.filter), api.getStats(current)]);
    if (token !== current) return;
    showMessage($('queue-error'), '');
    update({ queue, stats });
  } catch (error) {
    if (token === current) handleError(error, $('queue-error'));
  }
}

async function apply(domain, decision, category) {
  const current = token;
  if (!current || state.busy) return;
  showMessage($('queue-info'), '');
  update({ busy: domain, notices: Object.freeze({ ...state.notices, [domain]: undefined }) });
  try {
    await api.decide(current, domain, decision, category);
    if (token !== current) return;
    showMessage($('queue-info'), `${domain}: ${decision === 'ALLOW' ? ALLOWED : KEPT}`);
    update({ busy: null });
    await refresh();
  } catch (error) {
    if (token !== current) return;
    if (error.status === 401 || error.status === 404) {
      handleError(error, $('queue-error'));
      return;
    }
    update({ busy: null, notices: Object.freeze({ ...state.notices, [domain]: { kind: 'error', text: error.message } }) });
  }
}

function onAllow(domain) {
  apply(domain, 'ALLOW');
}

function onBlock(domain, category) {
  apply(domain, 'BLOCK', category);
}

function setFilter(filter) {
  if (state.filter === filter) return;
  update({ filter, queue: null });
  refresh();
}

// ------------------------------------------------------------------ pornirea

$('login-form').addEventListener('submit', onLoginSubmit);
$('logout').addEventListener('click', () => signOut('', LOGGED_OUT));
$('filter-open').addEventListener('click', () => setFilter('OPEN'));
$('filter-all').addEventListener('click', () => setFilter('ALL'));
$('reload').addEventListener('click', () => refresh());

if (token) showQueue();
else showLogin();
