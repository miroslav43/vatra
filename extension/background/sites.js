/* Site-urile: listele scutului (aceleași reguli ca android/.../shield/ShieldRules.kt), blocarea
   navigării principale, căutările de pe motoarele de căutare și filtrul strict YouTube de la treapta 3. */

// Fișierele livrate cu extensia, ca pe telefon; `GET /shield/lists` trimite doar ce diferă de ele.
const STATIC_LISTS = [["onjn", "gambling"], ["gambling_test", "gambling"], ["adult_test", "adult"]];
const SUSPICIOUS_WORDS = [
  "bet", "casino", "cazino", "slot", "pariu", "777", "poker", "jackpot", "roulette", "ruleta", "pacanele", "bingo",
  "porn", "xxx", "hentai", "nsfw", "escort",
];
const NEVER_CLASSIFY = [".arpa", ".local", ".lan", ".home", ".internal"];
const SHIELD_SYNC_MS = 60 * 60 * 1000;
const STRICT_RULE_ID = 1;
const SERVER_HOST = VatraRules.normalizeDomain(new URL(VATRA_CONFIG.server).hostname);

// Motoarele de căutare: ce scrie copilul acolo trece pe server prin același filtru de pericol ca o căutare pe YouTube.
const SEARCH_ENGINES = [
  { host: /(^|\.)google\.[a-z]{2,3}(\.[a-z]{2})?$/, path: /^\/search$/, param: "q" },
  { host: /(^|\.)bing\.com$/, path: /^\/(images\/|videos\/|news\/)?search$/, param: "q" },
  { host: /^(html\.)?duckduckgo\.com$/, path: /^\/(html\/?)?$/, param: "q" },
  { host: /^search\.yahoo\.com$/, path: /^\/search/, param: "p" },
  { host: /(^|\.)ecosia\.org$/, path: /^\/(search|images|videos|news)$/, param: "q" },
  { host: /^search\.brave\.com$/, path: /^\/(search|images|videos|news)$/, param: "q" },
  { host: /(^|\.)yandex\.[a-z]{2,3}$/, path: /^\/(search|images\/search)\/?$/, param: "text" },
  { host: /(^|\.)startpage\.com$/, path: /^\/(do\/)?search$|^\/sp\/search$/, param: "query" },
];

// Căutarea sigură: parametrul oficial al fiecărui motor. O pagină de rezultate fără el se redeschide imediat cu
// el, ca pe telefon (scutul impune Google SafeSearch din DNS). Nu în pauză și nu cât extensia nu e activă.
const SAFE_SEARCH = [
  { host: /(^|\.)google\.[a-z]{2,3}(\.[a-z]{2})?$/, key: "safe", value: "active" },
  { host: /(^|\.)bing\.com$/, key: "adlt", value: "strict" },
  { host: /^(html\.)?duckduckgo\.com$/, key: "kp", value: "1" },
  { host: /^search\.yahoo\.com$/, key: "vm", value: "r" },
  { host: /^search\.brave\.com$/, key: "safesearch", value: "strict" },
];

let staticLists = null;

function loadStatic() {
  staticLists ??= readStatic().catch((error) => { staticLists = null; throw error; });
  return staticLists;
}

async function readStatic() {
  const map = new Map();
  for (const [name, category] of STATIC_LISTS) {
    const text = await (await fetch(chrome.runtime.getURL(`shield/${name}.txt`))).text();
    for (const line of text.split("\n")) {
      const domain = VatraRules.normalizeDomain(line);
      if (domain && !domain.startsWith("#") && !map.has(domain)) map.set(domain, category);
    }
  }
  return map;
}

/** Un BLOCK de la server pe orice sufix blochează; o excepție acoperă doar intrarea cu același nume. */
async function shieldDecide(domain) {
  const lists = await loadStatic();
  const entries = S.shield.entries;
  const names = VatraRules.suffixes(domain);
  const blocks = (category) => VatraRules.ALWAYS_BLOCKED.has(category);
  const dynamic = names.find((name) => blocks(entries[name]));
  if (dynamic) return { blocked: true, category: entries[dynamic], classify: false };
  const fixed = names.find((name) => lists.has(name) && entries[name] !== "none");
  if (fixed) return { blocked: true, category: lists.get(fixed), classify: false };
  const listed = names.some((name) => name in entries);
  return { blocked: false, category: "none", classify: !listed && isSuspicious(domain) };
}

const isSuspicious = (domain) =>
  VatraRules.isDomain(domain)
  && !NEVER_CLASSIFY.some((suffix) => domain.endsWith(suffix))
  && SUSPICIOUS_WORDS.some((word) => domain.includes(word));

async function syncShield() {
  if (!S.session || Date.now() - S.shield.at < SHIELD_SYNC_MS) return;
  try {
    const lists = await api("GET", `/shield/lists?since=${S.shield.version}`);
    for (const { domain, category } of lists.add) S.shield.entries[VatraRules.normalizeDomain(domain)] = category;
    for (const domain of lists.remove) S.shield.entries[VatraRules.normalizeDomain(domain)] = "none";
    S.shield.version = lists.version;
    S.shield.at = Date.now();
    await save("shield");
  } catch {
    // Rămân listele de pe disc; încercăm din nou la următoarea alarmă.
  }
}

/** Numele suspect: permis acum, întrebat o dată pe sesiune; blocat dacă vine verdictul. */
async function classify(tabId, domain) {
  if (T.classified.includes(domain)) return;
  T.classified.push(domain);
  await saveSession("classified");
  let verdict;
  try {
    verdict = await api("POST", "/shield/classify", { domain });
  } catch {
    T.classified = T.classified.filter((name) => name !== domain);
    return;
  }
  if (verdict.action !== "BLOCK") return;
  S.shield.entries[domain] = verdict.category;
  await save("shield");
  const tab = await chrome.tabs.get(tabId).catch(() => null);
  if (tab?.url) await checkSite(tabId, tab.url);
}

// ------------------------------------------------------------- navigarea

/** @param visit navigarea s-a încheiat pe adresa asta (nu doar a început): abia atunci e o vizită. */
async function checkSite(tabId, url, visit = false) {
  await ready;
  if (tabId < 0 || !/^https?:/.test(url)) return;
  refreshIfStale();
  const { active, waiting, policy } = view();
  if (!active && !waiting) return;
  const domain = VatraRules.normalizeDomain(new URL(url).hostname);
  if (domain === SERVER_HOST || VatraRules.isYouTube(domain) || VatraRules.isConsent(domain)) return;
  if (waiting) {
    await chrome.tabs.update(tabId, { url: page("pair") }).catch(() => {});
    return;
  }

  const shield = await shieldDecide(domain);
  const verdict = VatraRules.decideSite(policy, domain, shield);
  const nameable = VatraRules.isDomain(domain);      // o adresă IP sau un nume local nu pleacă la server
  if (!verdict.allow) {
    const target = policy.notice_seen ? page("blocked", { kind: "SITE", target: domain, why: verdict.reason, url })
      : page("pair");
    await chrome.tabs.update(tabId, { url: target }).catch(() => {});
    if (nameable) await recordHourly({ kind: "BLOCKED", domain });
    return;
  }
  const query = webSearchQuery(domain, url);
  const safe = query ? safeSearchUrl(domain, url) : null;
  if (safe) {
    await chrome.tabs.update(tabId, { url: safe }).catch(() => {});   // se notează pagina cu căutarea sigură
    return;
  }
  if (visit) {
    if (nameable) await recordHourly({ kind: "SITE", domain });
    if (query) await recordSearch(tabId, query, url);
    if (shield.classify && canRecord()) await classify(tabId, domain);
  }
}

/** Adresa cu parametrul căutării sigure, dacă lipsește; null dacă e deja sigură sau motorul nu e în listă. */
function safeSearchUrl(domain, url) {
  const engine = SAFE_SEARCH.find((item) => item.host.test(domain));
  if (!engine) return null;
  const address = new URL(url);
  if (address.searchParams.get(engine.key) === engine.value) return null;
  address.searchParams.set(engine.key, engine.value);
  return address.toString();
}

/** Termenii căutați, dacă adresa e o pagină de rezultate a unui motor de căutare; altfel null. */
function webSearchQuery(domain, url) {
  const engine = SEARCH_ENGINES.find((item) => item.host.test(domain));
  if (!engine) return null;
  const address = new URL(url);
  if (!engine.path.test(address.pathname)) return null;
  return address.searchParams.get(engine.param)?.trim() || null;
}

/** Regulile s-au schimbat (treaptă, listă, sfârșitul pauzei): verificăm și filele deja deschise. */
async function recheckTabs() {
  for (const tab of await chrome.tabs.query({})) if (tab.url) await checkSite(tab.id, tab.url);
}

/** Treapta 3: modul restricționat al YouTube, cerut prin antet la fiecare pagină și căutare. */
async function setStrictSearch(on) {
  const rule = {
    id: STRICT_RULE_ID,
    action: {
      type: "modifyHeaders",
      requestHeaders: [{ header: "YouTube-Restrict", operation: "set", value: "Strict" }],
    },
    condition: {
      requestDomains: ["youtube.com", "youtube-nocookie.com", "youtubei.googleapis.com", "youtube.googleapis.com"],
      resourceTypes: ["main_frame", "sub_frame", "xmlhttprequest", "other"],
    },
  };
  await chrome.declarativeNetRequest.updateDynamicRules({
    removeRuleIds: [STRICT_RULE_ID], addRules: on ? [rule] : [],
  });
}
