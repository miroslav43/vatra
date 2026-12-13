// „Verifică un mesaj”, fără cont: trimite textul la POST /v1/try/check și arată verdictul. Nu păstrează nimic
// (nici în pagină, nici în browser). Focul arată verdictul: mocnește la un mesaj obișnuit, arde roșu la o țeapă.

import { mountHearth } from '../web/hearth.js';

const $ = (id) => document.getElementById(id);
const TIMEOUT_MS = 20000;

const RISK = Object.freeze({
  none: { label: 'Nu seamănă cu o înșelătorie', mood: 'calm' },
  medium: { label: 'Atenție', mood: 'attention' },
  high: { label: 'Seamănă cu o înșelătorie', mood: 'urgent' },
});

// Aceleași cuvinte ca în aplicație (android/.../sensors/share/PatternLabels.kt).
const PATTERNS = Object.freeze({
  changed_number: ['număr schimbat'],
  urgent_money: ['urgență', 'cerere de bani'],
  code_request: ['cerere de cod'],
  phishing_link: ['link suspect'],
  safe_account: ['„cont sigur” pentru bani'],
  bank_impersonation: ['se dă drept bancă'],
  remote_access: ['cere acces la telefon'],
  relative_in_trouble: ['rudă la necaz'],
  courier_fee: ['taxă pentru colet'],
  prize: ['premiu prea frumos'],
});

const EXAMPLES = Object.freeze([
  { label: 'Număr schimbat', text: 'Mamă, mi-am schimbat numărul de telefon. Am nevoie urgent de 2.000 de lei, te rog nu spune nimănui.' },
  { label: 'Taxă de colet', text: 'Coletul dvs. este reținut. Achitați taxa de livrare de 4,99 lei aici: https://colet-livrare-ro.top/plata' },
  { label: '„Banca”', sender: '+40 700 000 123', text: 'Sunt de la banca dvs. Contul a fost atacat. Mutați banii într-un cont sigur și spuneți-mi codul primit prin SMS.' },
  { label: 'Curier obișnuit', text: 'Coletul dvs. ajunge azi între 14 și 16. Curierul vă sună înainte.' },
]);

const hearth = mountHearth($('hearth'), { mood: 'calm' });

function showError(text) {
  $('error').textContent = text;
  $('error').hidden = !text;
}

function labels(patterns) {
  return [...new Set(patterns.flatMap((pattern) => PATTERNS[pattern] ?? []))];
}

function render(result, ms) {
  const risk = RISK[result.risk] ?? RISK.medium;
  $('verdict-line').textContent = risk.label;
  $('verdict-detail').textContent = result.headline;
  hearth.setState(risk.mood);
  $('result').dataset.risk = result.risk;
  $('risk').textContent = risk.label;
  $('headline').textContent = result.headline;
  $('detail').textContent = result.detail;
  const list = $('patterns');
  list.replaceChildren(...labels(result.patterns).map((label) => {
    const item = document.createElement('li');
    item.textContent = label;
    return item;
  }));
  $('timing').textContent = `Verificat în ${(ms / 1000).toLocaleString('ro-RO', { maximumFractionDigits: 1 })} secunde. Mesajul nu s-a scris nicăieri.`;
  $('result').hidden = false;
  $('result').scrollIntoView({ behavior: 'smooth', block: 'nearest' });
}

async function check(event) {
  event.preventDefault();
  const text = $('text').value.trim();
  const sender = $('sender').value.trim();
  if (!text) {
    showError('Lipește întâi mesajul.');
    $('text').focus();
    return;
  }
  showError('');
  const button = $('submit');
  button.disabled = true;
  button.textContent = 'Verific…';
  const started = performance.now();
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), TIMEOUT_MS);
  try {
    const response = await fetch('check', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(sender ? { text, sender } : { text }),
      signal: controller.signal,
    });
    const data = await response.json().catch(() => null);
    if (!response.ok) {
      showError(typeof data?.detail === 'string' ? data.detail : 'Verificarea nu a mers. Mai încearcă o dată.');
      return;
    }
    render(data, performance.now() - started);
  } catch {
    showError('Nu am putut ajunge la Vatra. Verifică internetul și mai încearcă o dată.');
  } finally {
    clearTimeout(timer);
    button.disabled = false;
    button.textContent = 'Verifică';
  }
}

function setupExamples() {
  $('examples').replaceChildren(...EXAMPLES.map((example) => {
    const button = document.createElement('button');
    button.type = 'button';
    button.className = 'button secondary';
    button.textContent = example.label;
    button.addEventListener('click', () => {
      $('text').value = example.text;
      $('sender').value = example.sender ?? '';
      $('check-form').requestSubmit();
    });
    return button;
  }));
}

$('check-form').addEventListener('submit', check);
setupExamples();
