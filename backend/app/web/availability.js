// „Când pot fi anunțat”: fusul orar și orele de liniște ale omului de sprijin (`/me/availability`),
// aceleași ca în aplicație. Cererile de ajutor ajung întâi la cine nu e în orele de liniște;
// „Ajutor acum” anunță oricând. Doar elementele din index.html, fără HTML construit din date.

import * as api from './api.js';
import { el, showMessage } from './dom.js';

// Aceeași listă scurtă ca pe telefon (ui/availability/AvailabilityTexts.kt).
const COMMON_ZONES = Object.freeze([
  ['Europe/Bucharest', 'București'], ['Europe/London', 'Londra'], ['Europe/Madrid', 'Madrid'],
  ['Europe/Rome', 'Roma'], ['Europe/Berlin', 'Berlin'], ['Europe/Paris', 'Paris'],
  ['Europe/Dublin', 'Dublin'], ['America/New_York', 'New York'], ['America/Toronto', 'Toronto'],
  ['America/Chicago', 'Chicago'],
]);
const DEFAULT_FROM = '22:00';
const DEFAULT_TO = '08:00';
const SAVED = 'Am salvat.';
const BOTH_TIMES = 'Alege ambele ore: de la și până la.';
const SAME_TIMES = 'Alege două ore diferite.';

const $ = (id) => document.getElementById(id);
let loadedFor = null;

function browserZone() {
  try {
    return Intl.DateTimeFormat().resolvedOptions().timeZone || null;
  } catch {
    return null;
  }
}

function fillZones(selected) {
  const own = browserZone();
  const options = COMMON_ZONES.map(([zone, city]) => [zone, `${city} (${zone})`]);
  if (own && !COMMON_ZONES.some(([zone]) => zone === own)) options.unshift([own, `Al acestui calculator (${own})`]);
  if (selected && !options.some(([zone]) => zone === selected)) options.unshift([selected, selected]);
  $('av-zone').replaceChildren(...options.map(([zone, label]) => {
    const option = el('option', { text: label });
    option.value = zone;
    return option;
  }));
  $('av-zone').value = selected ?? own ?? COMMON_ZONES[0][0];
}

function render(setting) {
  const quiet = setting.quietFrom !== null;
  fillZones(setting.configured ? setting.timeZone : (browserZone() ?? setting.timeZone));
  $('av-quiet').checked = quiet;
  $('av-from').value = setting.quietFrom ?? DEFAULT_FROM;
  $('av-to').value = setting.quietTo ?? DEFAULT_TO;
  $('av-times').hidden = !quiet;
  const now = setting.localTime ? `Acum la tine e ${setting.localTime}` : '';
  $('av-status').textContent = setting.quietNow ? `${now}: ești în orele de liniște.` : now;
}

function readForm() {
  const setting = { time_zone: $('av-zone').value };
  if (!$('av-quiet').checked) return { setting };
  const from = $('av-from').value;
  const to = $('av-to').value;
  if (!from || !to) return { error: BOTH_TIMES };
  if (from === to) return { error: SAME_TIMES };
  return { setting: { ...setting, quiet_from: from, quiet_to: to } };
}

async function save(event, getToken, onUnauthorized) {
  event.preventDefault();
  const token = getToken();
  if (!token) return;
  const { setting, error } = readForm();
  if (error) {
    showMessage($('av-error'), error);
    return;
  }
  $('av-save').disabled = true;
  showMessage($('av-error'), '');
  showMessage($('av-ok'), '');
  try {
    render(await api.putAvailability(token, setting));
    showMessage($('av-ok'), SAVED);
  } catch (failure) {
    if (failure.status === 401) onUnauthorized();
    else showMessage($('av-error'), failure.message);
  } finally {
    $('av-save').disabled = false;
  }
}

/** Leagă formularul o singură dată; `getToken` dă tokenul sesiunii curente. */
export function setupAvailability(getToken, onUnauthorized) {
  $('av-quiet').addEventListener('change', () => { $('av-times').hidden = !$('av-quiet').checked; });
  $('availability-form').addEventListener('submit', (event) => save(event, getToken, onUnauthorized));
}

/** Citește setarea o dată pe sesiune (la prima afișare a listei). */
export async function loadAvailability(token) {
  if (!token || loadedFor === token) return;
  loadedFor = token;
  try {
    render(await api.getAvailability(token));
    showMessage($('av-error'), '');
  } catch (failure) {
    loadedFor = null;
    showMessage($('av-error'), failure.message);
  }
}

export function resetAvailability() {
  loadedFor = null;
  $('availability').open = false;
  showMessage($('av-error'), '');
  showMessage($('av-ok'), '');
}
