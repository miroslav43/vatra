// Intrarea: cu contul sau cu codul de invitație. Parola și codul trăiesc doar în câmpuri, cât se scriu.

import * as api from './api.js';
import { showMessage } from './dom.js';

const $ = (id) => document.getElementById(id);

const CODE_PATTERN = /^[A-Z0-9]{4,32}$/;
const BAD_CODE = 'Codul are doar litere și cifre (între 4 și 32), ca pe telefon.';
const NEED_BOTH = 'Scrie numele de utilizator și parola.';
const NOT_A_HELPER = 'Contul sau codul acesta nu e al unui om de sprijin. '
  + 'Pagina arată doar cererile primite de cei care ajută.';

/** Mesajele de sus (ieșire, sesiune pierdută) se arată deasupra ambelor formulare. */
export function showLoginMessages(errorText = '', infoText = '') {
  showMessage($('login-error'), errorText);
  showMessage($('login-info'), infoText);
  showMessage($('account-error'), '');
  showMessage($('code-error'), '');
}

/** După intrare: nimic din ce s-a scris nu rămâne în pagină. */
export function clearLoginFields() {
  $('code').value = '';
  $('account-name').value = '';
  $('account-pass').value = '';
  $('account-show').checked = false;
  $('account-pass').type = 'password';
  showLoginMessages();
}

function setBusy(button, busy, idleText) {
  button.disabled = busy;
  button.textContent = busy ? 'Se verifică…' : idleText;
}

/** Un om de sprijin sau un adult; altfel dispozitivul tocmai creat se închide la loc. */
async function accept(result, onSignedIn, fail) {
  if (!result.supportsSomeone && result.role !== 'ADULT') {
    api.logoutDevice(result.token).catch(() => {});
    fail(NOT_A_HELPER);
    return;
  }
  const problem = onSignedIn(Object.freeze({ token: result.token, name: result.name, family: result.family }));
  if (problem) showMessage($('login-error'), problem);
}

/** `onSignedIn(sesiune)` păstrează sesiunea și întoarce un text dacă n-a reușit (altfel șir gol). */
export function setupLogin(onSignedIn) {
  $('account-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    const username = $('account-name').value.trim();
    const password = $('account-pass').value;
    showLoginMessages();
    if (!username || !password) {
      showMessage($('account-error'), NEED_BOTH);
      return;
    }
    setBusy($('account-submit'), true, 'Intră');
    try {
      const result = await api.loginWithAccount(username, password);
      await accept(result, onSignedIn, (text) => showMessage($('account-error'), text));
    } catch (error) {
      showMessage($('account-error'), error.message);
    } finally {
      $('account-pass').value = '';
      setBusy($('account-submit'), false, 'Intră');
    }
  });

  $('account-show').addEventListener('change', (event) => {
    $('account-pass').type = event.target.checked ? 'text' : 'password';
  });

  $('login-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    const code = $('code').value.trim().toUpperCase();
    showLoginMessages();
    if (!CODE_PATTERN.test(code)) {
      showMessage($('code-error'), BAD_CODE);
      return;
    }
    setBusy($('login-submit'), true, 'Intră cu codul');
    try {
      const result = await api.acceptInvite(code);
      await accept(result, onSignedIn, (text) => showMessage($('code-error'), text));
    } catch (error) {
      showMessage($('code-error'), error.message);
    } finally {
      setBusy($('login-submit'), false, 'Intră cu codul');
    }
  });
}
