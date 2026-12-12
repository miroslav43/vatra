// Pagina omului de sprijin: intrarea cu codul de invitație, lista cererilor și o cerere.
// Navigarea e în fragment (#/ și #/cerere/<id>), care nu ajunge la server și nici în loguri.

import * as api from './api.js';
import { loadAvailability, resetAvailability, setupAvailability } from './availability.js';
import { showMessage } from './dom.js';
import { mountHearth } from './hearth.js';
import { inboxStatus, renderInbox, renderInboxLoading } from './inbox.js';
import { isValidId } from './model.js';
import { renderPlans } from './plans.js';
import { createPoller } from './poll.js';
import { renderRequest } from './request.js';

const POLL_MS = 5000;
const CODE_PATTERN = /^[A-Z0-9]{4,32}$/;
const REQUEST_ROUTE = /^#\/cerere\/([^/]+)$/;
const SIGNED_OUT = 'Nu mai ești conectat. Intră din nou cu codul de invitație.';
const LOGGED_OUT = 'Ai ieșit. Pagina nu mai ține minte intrarea pe acest calculator.';
const LOGOUT_UNCONFIRMED = 'Ai ieșit de pe acest calculator, dar serverul nu a putut fi anunțat. '
  + 'Intrarea acestei pagini poate rămâne activă pe server.';
const SIGNED_OUT_ELSEWHERE = 'Ai ieșit din altă filă. Intră din nou cu codul de invitație.';
const BAD_CODE = 'Codul are doar litere și cifre (între 4 și 32), ca pe telefon.';
const NOT_A_HELPER = 'Codul acesta nu e al unui om de sprijin. Pagina arată doar cererile primite de cei care ajută.';
const STORAGE_BLOCKED = 'Browserul nu lasă pagina să țină minte intrarea. Încearcă într-o fereastră obișnuită, nu privată.';
const EMPTY_REQUEST = Object.freeze({
  id: null, incident: null, busy: false, loadError: '', actionError: '', notice: '',
});
const EMPTY_PLANS = Object.freeze({ plans: null, busy: false, error: '', notice: '' });

const $ = (id) => document.getElementById(id);
const views = Object.freeze({ login: $('view-login'), inbox: $('view-inbox'), request: $('view-request') });

let session = api.loadSession();
let inboxSignature = null;
let current = EMPTY_REQUEST;
let requestSignature = null;
let plansView = EMPTY_PLANS;
const hearths = {};

const inboxPoller = createPoller(refreshInbox, POLL_MS);
const requestPoller = createPoller(refreshRequest, POLL_MS);

// ------------------------------------------------------------------ vederi

function showView(name) {
  Object.entries(views).forEach(([key, node]) => { node.hidden = key !== name; });
  $('who').hidden = !session;
  $('who-name').textContent = session ? [session.name, session.family].filter(Boolean).join(' · ') : '';
  views[name].querySelector('h1')?.focus({ preventScroll: true });
  // Focul pornește doar pe vederea afișată; pe cerere nu există (fără 3D acolo).
  const hearthNode = views[name].querySelector('.hearth');
  if (hearthNode && !hearths[name]) hearths[name] = mountHearth(hearthNode, { mood: 'calm' });
}

/** Propoziția mare și focul spun același lucru: câte cereri sunt deschise și cât de urgente. */
function showStatus(items) {
  const status = inboxStatus(items);
  if ($('status-line').textContent !== status.sentence) $('status-line').textContent = status.sentence;
  $('status-detail').textContent = status.detail;
  hearths.inbox?.setState(status.state);
}

function route() {
  if (!session) {
    showLogin();
    return;
  }
  const id = requestIdFromHash();
  if (id) showRequest(id);
  else showInbox();
}

function requestIdFromHash() {
  const match = REQUEST_ROUTE.exec(window.location.hash);
  if (!match) return null;
  try {
    const id = decodeURIComponent(match[1]);
    return isValidId(id) ? id : null;
  } catch {
    return null;
  }
}

function goTo(hash) {
  if (window.location.hash === hash) route();
  else window.location.hash = hash;
}

// ------------------------------------------------------------------ intrarea

function showLogin(errorText = '', infoText = '') {
  inboxPoller.stop();
  requestPoller.stop();
  showMessage($('login-error'), errorText);
  showMessage($('login-info'), infoText);
  showView('login');
}

function setLoginBusy(busy) {
  $('login-submit').disabled = busy;
  $('login-submit').textContent = busy ? 'Se verifică…' : 'Intră';
}

async function onLoginSubmit(event) {
  event.preventDefault();
  const code = $('code').value.trim().toUpperCase();
  showMessage($('login-info'), '');
  if (!CODE_PATTERN.test(code)) {
    showMessage($('login-error'), BAD_CODE);
    return;
  }
  setLoginBusy(true);
  try {
    const result = await api.acceptInvite(code);
    if (!result.supportsSomeone && result.role !== 'ADULT') {
      showMessage($('login-error'), NOT_A_HELPER);
      return;
    }
    signIn(Object.freeze({ token: result.token, name: result.name, family: result.family }));
  } catch (error) {
    showMessage($('login-error'), error.message);
  } finally {
    setLoginBusy(false);
  }
}

function signIn(next) {
  try {
    api.saveSession(next);
  } catch {
    showMessage($('login-error'), STORAGE_BLOCKED);
    return;
  }
  session = next;
  $('code').value = '';
  showMessage($('login-error'), '');
  window.history.replaceState(null, '', '#/');
  route();
}

/** Șterge sesiunea salvată (doar dacă e tot a noastră) și golește pagina. */
function signOut(errorText, infoText = '') {
  api.clearSession(session?.token);
  resetLocal(errorText, infoText);
}

/** „Ieși”: întâi serverul revocă dispozitivul, apoi pagina uită tokenul, chiar dacă serverul n-a răspuns. */
async function onLogout() {
  const token = session?.token;
  if (!token) return;
  inboxPoller.stop();
  requestPoller.stop();
  setLogoutBusy(true);
  try {
    await api.logoutDevice(token);
    signOut('', LOGGED_OUT);
  } catch (error) {
    // 401: tokenul nu mai era valid, deci pe server nu a rămas nimic activ.
    if (error.status === 401) signOut('', LOGGED_OUT);
    else signOut(LOGOUT_UNCONFIRMED);
  } finally {
    setLogoutBusy(false);
  }
}

function setLogoutBusy(busy) {
  $('logout').disabled = busy;
  $('logout').textContent = busy ? 'Se iese…' : 'Ieși';
}

/** Altă filă a ieșit sau a intrat cu alt cod (sau localStorage a fost golit): ieșim și aici. */
function onStorageChange(event) {
  if (event.key !== null && event.key !== api.STORAGE_KEY) return;
  if (session && api.loadSession()?.token !== session.token) resetLocal('', SIGNED_OUT_ELSEWHERE);
}

function resetLocal(errorText, infoText) {
  session = null;
  inboxSignature = null;
  current = EMPTY_REQUEST;
  requestSignature = null;
  plansView = EMPTY_PLANS;
  $('inbox-list').replaceChildren();
  $('request-body').replaceChildren();
  $('plans-list').replaceChildren();
  resetAvailability();
  window.history.replaceState(null, '', window.location.pathname);
  showLogin(errorText, infoText);
}

// ------------------------------------------------------------------ lista

function showInbox() {
  requestPoller.stop();
  current = EMPTY_REQUEST;
  requestSignature = null;
  if (inboxSignature === null) renderInboxLoading($('inbox-list'));
  $('inbox-title').textContent = session?.name ? `Bună, ${session.name.split(' ')[0]}.` : 'Cereri de ajutor';
  showView('inbox');
  inboxPoller.start();
  // Planurile: o citire la intrarea în listă și după fiecare acțiune, fără polling (principiul 9).
  drawPlans();
  loadPlans();
  loadAvailability(session?.token);
}

async function refreshInbox() {
  const token = session?.token;
  if (!token) return;
  try {
    const items = await api.getInbox(token);
    if (session?.token !== token) return;
    showMessage($('inbox-error'), '');
    // Ziua intră în semnătură: „azi” devine „ieri” după miezul nopții.
    const signature = new Date().toDateString() + JSON.stringify(items);
    if (signature !== inboxSignature) {
      inboxSignature = signature;
      renderInbox($('inbox-list'), items, (id) => goTo(`#/cerere/${encodeURIComponent(id)}`), onTalked);
      showStatus(items);
    }
  } catch (error) {
    if (session?.token !== token) return;
    if (error.status === 401) signOut(SIGNED_OUT);
    else showMessage($('inbox-error'), error.message);
  }
}

// ------------------------------------------------------------------ planurile

function updatePlans(changes) {
  plansView = { ...plansView, ...changes };
  drawPlans();
}

function answerNotice(planId, answer) {
  if (answer === 'SKIPPED') return 'Bine. Nu te mai întreb.';
  const plan = plansView.plans?.find((item) => item.id === planId);
  return `Mulțumesc. Răspunsul tău îl vede și ${plan?.partnerName ?? 'celălalt om'}.`;
}

function drawPlans() {
  renderPlans($('plans-list'), plansView, {
    onAccept: (id) => runPlanAction((token) => api.acceptPlan(token, id), 'Planul a pornit pentru amândoi.'),
    onDecline: (id) => runPlanAction((token) => api.declinePlan(token, id), 'Am șters propunerea.'),
    onAnswer: (id, answer) => runPlanAction(
      (token) => api.answerPlan(token, id, answer),
      answerNotice(id, answer),
    ),
  });
}

async function loadPlans() {
  const token = session?.token;
  if (!token) return;
  try {
    const plans = await api.getPlans(token);
    if (session?.token !== token) return;
    updatePlans({ plans, error: '' });
  } catch (error) {
    if (session?.token !== token) return;
    if (error.status === 401) signOut(SIGNED_OUT);
    else updatePlans({ error: error.message });
  }
}

async function runPlanAction(action, notice) {
  const token = session?.token;
  if (!token || plansView.busy) return;
  updatePlans({ busy: true, error: '', notice: '' });
  try {
    await action(token);
    if (session?.token !== token) return;
    updatePlans({ busy: false, notice });
  } catch (error) {
    if (session?.token !== token) return;
    if (error.status === 401) {
      signOut(SIGNED_OUT);
      return;
    }
    updatePlans({ busy: false, error: error.message });
  }
  await loadPlans();
}

/** „Am vorbit” pe o propunere: serverul înregistrează contactul, iar propunerea dispare din listă. */
async function onTalked(signalId) {
  const token = session?.token;
  if (!token || !isValidId(signalId)) return;
  try {
    await api.confirmTalked(token, signalId);
    if (session?.token !== token) return;
    inboxSignature = null;
    await refreshInbox();
  } catch (error) {
    if (session?.token !== token) return;
    if (error.status === 401) signOut(SIGNED_OUT);
    else {
      showMessage($('inbox-error'), error.message);
      inboxSignature = null;  // butonul dezactivat revine la următoarea reîmprospătare
    }
  }
}

// ------------------------------------------------------------------ o cerere

function showRequest(id) {
  inboxPoller.stop();
  if (current.id !== id) {
    current = { ...EMPTY_REQUEST, id };
    requestSignature = null;
  }
  drawRequest();
  showView('request');
  requestPoller.start();
}

function updateRequest(changes) {
  current = { ...current, ...changes };
  drawRequest();
}

function drawRequest() {
  const signature = JSON.stringify(current);
  if (signature === requestSignature) return;
  requestSignature = signature;
  renderRequest($('request-body'), current, session?.name, {
    onAccept: () => runAction(api.acceptIncident, 'Ai preluat cererea.'),
    onClose: () => runAction(api.closeIncident, 'Gata: cererea e închisă.'),
    onBack: () => goTo('#/'),
  });
}

async function refreshRequest() {
  const { id } = current;
  const token = session?.token;
  if (!id || !token) return;
  try {
    const incident = await api.getIncident(token, id);
    if (current.id !== id) return;
    updateRequest({ incident, loadError: '' });
    if (incident.state === 'CLOSED') requestPoller.stop();
  } catch (error) {
    if (current.id !== id) return;
    if (error.status === 401) {
      signOut(SIGNED_OUT);
      return;
    }
    updateRequest({ loadError: error.message });
    if (error.status === 403 || error.status === 404) requestPoller.stop();
  }
}

async function runAction(action, notice) {
  const { id } = current;
  const token = session?.token;
  if (!id || !token || current.busy) return;
  updateRequest({ busy: true, actionError: '', notice: '' });
  try {
    const state = await action(token, id);
    if (current.id !== id) return;
    updateRequest({ busy: false, notice, incident: { ...current.incident, state } });
    await refreshRequest();
  } catch (error) {
    if (current.id !== id) return;
    if (error.status === 401) signOut(SIGNED_OUT);
    else updateRequest({ busy: false, actionError: error.message });
  }
}

// ------------------------------------------------------------------ pornire

$('login-form').addEventListener('submit', onLoginSubmit);
$('logout').addEventListener('click', onLogout);
setupAvailability(() => session?.token, () => signOut(SIGNED_OUT));
window.addEventListener('hashchange', route);
window.addEventListener('storage', onStorageChange);
route();
