/* Vatra, zona copilului: pornirea, alarmele, navigarea și mesajele de la pagini. Fără loguri. */

importScripts("config.js", "rules.js", "background/state.js", "background/events.js", "background/sites.js");

const ALARM = "vatra";

chrome.runtime.onInstalled.addListener(({ reason }) => {
  if (reason === "install") chrome.tabs.create({ url: page("pair") });
  chrome.alarms.create(ALARM, { periodInMinutes: 0.5 });   // minimul Chrome; restul, la navigare și din pagini
});
chrome.runtime.onStartup.addListener(() => chrome.alarms.create(ALARM, { periodInMinutes: 0.5 }));

chrome.alarms.onAlarm.addListener(async () => {
  await ready;
  await refreshPolicy();
  await applyMode();        // și fără rețea: pauza se poate termina între timp
  await syncShield();
  await flush();
});

chrome.webNavigation.onBeforeNavigate.addListener(({ frameId, tabId, url }) => {
  if (frameId === 0) checkSite(tabId, url);
});
// Adresa finală, după redirecționări.
chrome.webNavigation.onCommitted.addListener(({ frameId, tabId, url }) => {
  if (frameId === 0) checkSite(tabId, url, true);
});
// O pagină care își schimbă adresa fără să se reîncarce (o căutare nouă din pagina de rezultate).
chrome.webNavigation.onHistoryStateUpdated.addListener(({ frameId, tabId, url }) => {
  if (frameId === 0) checkSite(tabId, url, true);
});
// Paginile pregătite dinainte de browser (prerender) ajung doar aici.
chrome.tabs.onUpdated.addListener((tabId, change) => {
  if (change.url) checkSite(tabId, change.url);
});

ready.then(applyMode);

/** Chrome oprește un service worker după 30 s fără nicio mișcare; un apel chrome.* îl ține treaz cât așteptăm. */
async function awake(work) {
  const timer = setInterval(() => chrome.runtime.getPlatformInfo(), 10000);
  try {
    return await work();
  } finally {
    clearInterval(timer);
  }
}

// ------------------------------------------------------------- mesajele

const HANDLERS = {
  state: () => { refreshIfStale(); return view(); },
  fresh: async () => { await refreshPolicy(); return view(); },

  // youtube.js
  watch: async (message) => { await recordWatch(message); refreshIfStale(); return view(); },
  searched: (message, tabId) => recordSearch(tabId, message.query),
  blocked: (message) => recordHourly({
    kind: "BLOCKED", video_id: message.videoId, ...(message.channelId && { channel_id: message.channelId }),
  }),
  go: (message, tabId) => chrome.tabs.update(tabId, { url: page(message.page, message.params) }),

  // pair.html
  "pair-start": (message) =>
    api("POST", "/pair/start", { kind: "BROWSER", label: message.label }, { auth: false }),
  // Intrarea cu contul: parola trece doar prin acest apel; nu o păstrăm și nu o scriem nicăieri.
  login: async ({ username, password, label }) => {
    const session = await api("POST", "/account/login", { username, password, kind: "BROWSER", label }, { auth: false });
    await connect(session);
    return view();
  },
  "pair-poll": async (message) => {
    const result = await api("POST", "/pair/poll", { poll_secret: message.secret }, { auth: false });
    if (result.state === "READY") await connect(result.session);
    return { state: result.state, view: view() };
  },
  notice: async ({ version, tier }) => {
    await api("POST", "/me/kid/notice", { version, text_version: version });
    S.noticeShown = { version, tier };     // treapta citită; dacă a crescut între timp, o arătăm din nou
    await save("noticeShown");
    await refreshPolicy();
    return view();
  },

  // home.html și blocked.html
  ask: ({ kind, target }) => awake(async () => {
    const answer = await api("POST", "/me/kid/requests", { kind, target }, { timeoutMs: VATRA_CONFIG.askTimeoutMs });
    if (answer.state === "OPEN") {
      await refreshing;         // o citire pornită înaintea cererii n-o are încă în `pending`
      if (S.policy && !S.policy.pending.includes(target)) S.policy.pending.push(target);
      await save("policy");
    } else {
      await refreshPolicyAfter();
    }
    return { state: answer.state, answer_text: answer.answer_text ?? null, view: view() };
  }),
  search: async (message, tabId) => {
    if (!view().policy?.notice_seen) throw new ApiError(409, "Citește întâi ce se vede, apoi poți căuta.");
    const result = await api("POST", "/me/kid/search", { query: message.query.trim().slice(0, 200) });
    if (result.help) await showHelp(tabId, result.help);
    return result;
  },
  channel: (message) => api("POST", "/me/kid/channel", { channel_id: message.channelId }),

  // profile.html
  profile: () => api("GET", "/me/kid/profile"),
  "profile-reply": (message) => api("POST", "/me/kid/profile/reply", { text: message.text }),

  // help.html
  help: () => T.help,   // cu `back`: pagina de rezultate a căutării de pe web, dacă de acolo a venit
  "help-done": async () => { T.help = null; await saveSession("help"); return view(); },

  // popup.html
  pause: async (message) => {
    const result = await api("POST", "/me/kid/pause", { pin: message.pin });
    if (S.policy) S.policy.paused_until = result.paused_until;
    await save("policy");
    await applyMode();
    return view();
  },
  resume: async () => {
    await api("DELETE", "/me/kid/pause");
    if (S.policy) S.policy.paused_until = null;
    await save("policy");
    await applyMode();
    return view();
  },
};

chrome.runtime.onMessage.addListener((message, sender, respond) => {
  const handler = HANDLERS[message?.type];
  if (!handler) return false;
  ready
    .then(() => handler(message, sender.tab?.id ?? null))
    .then((data) => respond({ ok: true, data: data ?? null }))
    .catch((error) => respond({ ok: false, status: error.status ?? -1, message: error.message }));
  return true;   // răspunsul vine mai târziu
});
