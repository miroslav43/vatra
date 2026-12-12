/* Starea extensiei: sesiunea, politica, coada. Singurul loc care scrie în storage și care cheamă serverul.
   Tokenul nu iese din service worker; paginile și youtube.js primesc doar `view()`. */

const STALE_FALLBACK_S = 10;
const LINK = Object.freeze({ NEW: "NEW", CONNECTED: "CONNECTED", DISCONNECTED: "DISCONNECTED" });

// Rămâne după închiderea browserului.
const S = {
  link: LINK.NEW,
  session: null,        // { token, name }
  policy: null,         // ultima KidPolicy, bună și fără rețea
  noZone: false,        // serverul a spus 409: niciun tutore nu a pornit zona, deci nu sunt reguli
  policyAt: 0,          // când a venit
  noticeShown: null,    // { version, tier }: informarea citită în browserul ACESTA
  clockOffset: 0,       // ora serverului minus ceasul calculatorului
  serverAt: 0,          // ultima oră primită de la server; ceasul nostru nu coboară sub ea
  queue: [],            // KidEventIn netrimise
  shield: { version: 0, entries: {}, at: 0 },   // schimbările față de fișierele din shield/
};
// Se șterge la închiderea browserului.
const T = {
  seen: {},             // „SITE:domeniu” → când a plecat ultima dată
  lastSearch: null,
  classified: [],
  help: null,
  mode: "",
};
let online = true;

const ready = (async () => {
  // Scripturile din pagini nu au ce căuta în storage: acolo e tokenul.
  await chrome.storage.local.setAccessLevel?.({ accessLevel: "TRUSTED_CONTEXTS" }).catch(() => {});
  const [local, session] = await Promise.all([
    chrome.storage.local.get(Object.keys(S)),
    chrome.storage.session.get(Object.keys(T)),
  ]);
  Object.assign(S, local);
  Object.assign(T, session);
})();

/** Ora serverului: ceasul calculatorului poate fi mutat, iar de oră depind limita și pauza. */
const serverNow = () => Math.max(Date.now() + S.clockOffset, S.serverAt);

async function setClock(header) {
  const at = Date.parse(header ?? "");
  if (Number.isNaN(at)) return;
  const moved = Math.abs(at - Date.now() - S.clockOffset) > 2000;   // antetul are doar secunde
  if (moved) S.clockOffset = at - Date.now();
  S.serverAt = at;
  await save("clockOffset", "serverAt");
}

const pick = (from, keys) => Object.fromEntries(keys.map((key) => [key, from[key]]));
const save = (...keys) => chrome.storage.local.set(pick(S, keys));
const saveSession = (...keys) => chrome.storage.session.set(pick(T, keys));

// ------------------------------------------------------------- serverul

class ApiError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;   // 0 = fără legătură
  }
}

async function api(method, path, body, { auth = true, timeoutMs = VATRA_CONFIG.timeoutMs } = {}) {
  const token = S.session?.token;
  if (auth && !token) throw new ApiError(401, "Extensia nu e conectată.");
  const headers = { Accept: "application/json" };
  if (auth) headers.Authorization = `Bearer ${token}`;
  if (body !== undefined) headers["Content-Type"] = "application/json";
  let response;
  try {
    response = await fetch(VATRA_CONFIG.api + path, {
      method, headers, body: body === undefined ? undefined : JSON.stringify(body),
      credentials: "omit", cache: "no-store", signal: AbortSignal.timeout(timeoutMs),
    });
  } catch {
    online = false;
    throw new ApiError(0, "Nu am legătură cu serverul Vatra. Încearcă din nou puțin mai târziu.");
  }
  online = true;
  await setClock(response.headers.get("Date"));
  const data = await response.json().catch(() => null);
  if (response.ok) return data;
  if (response.status === 401 && auth && S.session?.token === token) await disconnect();
  const detail = typeof data?.detail === "string" ? data.detail : "Nu a mers. Încearcă din nou.";
  throw new ApiError(response.status, detail);
}

// ------------------------------------------------------------- conectarea

async function connect(session) {
  S.link = LINK.CONNECTED;
  S.session = { token: session.device_token, name: session.member.display_name };
  S.policy = null;
  S.noZone = false;
  S.noticeShown = null;
  S.queue = [];
  S.shield = { version: 0, entries: {}, at: 0 };
  Object.assign(T, { seen: {}, lastSearch: null, classified: [] });
  await Promise.all([
    save("link", "session", "policy", "noZone", "noticeShown", "queue", "shield"), saveSession("seen", "lastSearch", "classified"),
  ]);
  await refreshPolicy();
  syncShield();
  // Filele YouTube deschise înainte nu au încă scriptul paznic.
  const tabs = await chrome.tabs.query({ url: ["*://*.youtube.com/*", "*://*.youtube-nocookie.com/*", "*://youtube.googleapis.com/*"] });
  for (const tab of tabs) chrome.tabs.reload(tab.id).catch(() => {});
}

/** 401: părintele a deconectat extensia. Ștergem tot și arătăm asta; nu mai blocăm nimic. */
async function disconnect() {
  S.link = LINK.DISCONNECTED;
  S.session = null;
  S.policy = null;
  S.noticeShown = null;
  S.queue = [];
  Object.assign(T, { seen: {}, lastSearch: null });
  await Promise.all([save("link", "session", "policy", "noticeShown", "queue"), saveSession("seen", "lastSearch")]);
  await applyMode();
  chrome.tabs.create({ url: page("pair") }).catch(() => {});
}

// ------------------------------------------------------------- politica

let refreshing = null;

function refreshPolicy() {
  refreshing ??= loadPolicy().finally(() => { refreshing = null; });
  return refreshing;
}

/** Regulile de după o hotărâre: o citire pornită înaintea ei ar putea aduce încă lista veche. */
async function refreshPolicyAfter() {
  await refreshing;
  await refreshPolicy();
}

async function loadPolicy() {
  if (!S.session) return;
  const token = S.session.token;
  try {
    const policy = await api("GET", "/me/kid/policy");
    if (S.session?.token !== token) return;
    S.policy = policy;
    S.noZone = false;
    S.policyAt = Date.now();
    await save("policy", "noZone", "policyAt");
  } catch (error) {
    // 409: niciun tutore nu a pornit zona copilului, deci nu avem ce reguli aplica.
    if (error.status !== 409) return;
    S.policy = null;
    S.noZone = true;
    S.noticeShown = null;
    await save("policy", "noZone", "noticeShown");
  }
  await applyMode();
}

/** Nu ține pe loc pe cine întreabă: răspunsul de acum e din copia locală, reîmprospătarea vine în urmă. */
function refreshIfStale() {
  const maxAge = (S.policy?.poll_seconds ?? STALE_FALLBACK_S) * 1000;
  // Marja mică: cine întreabă la fix `poll_seconds` nu așteaptă încă o tură.
  const age = Date.now() - S.policyAt;
  if (S.session && (age < 0 || age >= maxAge - 500)) refreshPolicy();   // age < 0: ceasul a fost dat înapoi
}

// ------------------------------------------------------------- ce văd ceilalți

/** Secundele de YouTube de azi: ce știe serverul plus ce e încă în coadă. O zi nouă o începe doar serverul. */
function spentToday() {
  if (!S.policy) return 0;
  const start = Date.parse(S.policy.day_start ?? "") || 0;
  return S.queue
    .filter((event) => event.kind === "WATCH" && Date.parse(event.at) >= start)
    .reduce((sum, event) => sum + event.seconds, S.policy.minutes_today * 60);
}

/** Confirmarea de pe televizor sau de la o treaptă mai mică nu ajunge: aici nu s-a arătat încă ce se vede acum. */
const noticeRead = (policy) => policy.notice_seen
  && (S.noticeShown?.version ?? 0) >= policy.notice_version && (S.noticeShown?.tier ?? 0) >= policy.tier;

/** `policy.notice_seen` spune aici dacă informarea a fost citită în browserul acesta, la treapta de acum. */
function view() {
  const policy = S.policy && { ...S.policy, notice_seen: noticeRead(S.policy) };
  const paused = Boolean(policy) && VatraRules.isPaused(policy, serverNow());
  return {
    link: S.link,
    name: policy?.display_name ?? S.session?.name ?? null,
    active: S.link === LINK.CONNECTED && Boolean(policy) && !paused,
    // Conectată, dar regulile n-au ajuns încă niciodată (rețea căzută chiar atunci): nu se deschide nimic.
    waiting: S.link === LINK.CONNECTED && !policy && !S.noZone,
    paused, policy, online,
    policyAt: S.policyAt,
    spent: spentToday(),
  };
}

/** Putem trimite? Nu în pauză și nu înainte ca informarea să fie văzută. */
const canRecord = () => { const now = view(); return now.active && now.policy.notice_seen; };

const page = (name, params) =>
  chrome.runtime.getURL(`pages/${name}.html`) + (params ? `#${new URLSearchParams(params)}` : "");

// ------------------------------------------------------------- urmările unei schimbări

/** Se cheamă după fiecare politică și la fiecare alarmă; lucrează doar dacă s-a schimbat ceva. */
async function applyMode() {
  const now = view();
  const policy = now.policy;
  showBadge(now);
  const mode = JSON.stringify([
    now.link, now.active, now.waiting, policy?.tier, policy?.sites_allowed, policy?.sites_denied, policy?.uninstall_url,
  ]);
  if (mode === T.mode) return;
  T.mode = mode;
  await saveSession("mode");
  chrome.runtime.setUninstallURL(policy?.uninstall_url ?? "").catch(() => {});
  await setStrictSearch(now.active && policy.tier === 3);
  await recheckTabs();
}

function showBadge(now) {
  const [text, color, title] =
    now.link === LINK.NEW ? ["?", "#c25e00", "Vatra: extensia nu e conectată"]
    : now.link === LINK.DISCONNECTED ? ["!", "#d70015", "Vatra: extensia a fost deconectată"]
    : now.paused ? ["II", "#0071e3", "Vatra: pauză pentru adulți"]
    : now.policy && !now.policy.notice_seen ? ["i", "#0071e3", "Vatra: citește ce se vede"]
    : ["", "#1f7a35", "Vatra"];
  chrome.action.setBadgeText({ text });
  chrome.action.setBadgeBackgroundColor({ color });
  chrome.action.setTitle({ title });
}
