/* Ajutoare comune paginilor extensiei. Textele venite din afară intră doar ca text, niciodată ca HTML. */

/** Un element: `el("p", { class: "soft" }, "text", altElement)`. */
function el(tag, props = {}, ...children) {
  const node = document.createElement(tag);
  for (const [key, value] of Object.entries(props)) {
    if (value === null || value === undefined || value === false) continue;
    if (key.startsWith("on")) node.addEventListener(key.slice(2), value);
    else node.setAttribute(key, value === true ? "" : value);
  }
  node.append(...children.filter((child) => child !== null && child !== undefined && child !== false));
  return node;
}

const root = () => document.getElementById("app");
const render = (...children) => root().replaceChildren(...children.filter(Boolean));

class CallError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

/** Cere ceva de la service worker; aruncă `CallError` cu mesajul gata de arătat. */
async function call(type, data = {}) {
  const reply = await chrome.runtime.sendMessage({ type, ...data }).catch(() => null);
  if (!reply) throw new CallError(-1, "Extensia nu răspunde. Reîncarcă pagina.");
  if (!reply.ok) throw new CallError(reply.status, reply.message);
  return reply.data;
}

/** „Cer voie”: { state, answer_text, view }. Dacă răspunsul s-a pierdut pe drum (service worker oprit, rețea căzută),
    cererea poate a ajuns totuși la server: o căutăm în reguli, iar după un service worker oprit mai întrebăm o dată. */
async function askFor(kind, target, again = true) {
  try {
    return await call("ask", { kind, target });
  } catch (error) {
    if (error.status > 0) throw error;
    const view = await call("fresh").catch(() => null);
    const state = view?.policy && foundState(view.policy, kind, target);
    if (state) return { state, answer_text: null, view };
    if (error.status === 0 || !again) throw error;
    return askFor(kind, target, false);
  }
}

/** Un „Nu” nu se caută aici: poate fi unul vechi, de dinaintea cererii care s-a pierdut. */
function foundState(policy, kind, target) {
  if (policy.pending.includes(target)) return "OPEN";
  const allowed = kind === "SITE" ? policy.sites_allowed
    : (kind === "CHANNEL" ? policy.channels : policy.videos).map((item) => item.target);
  return allowed.includes(target) ? "APPROVED" : null;
}

/** Refuzul, când serverul n-a trimis un text: adevărat și dacă a hotărât un om, și dacă a hotărât programul. */
const REFUSED = "Rămâne închis acum. Dacă ai nevoie de el, vorbiți împreună.";
/** După un „nu” al programului, a doua cerere ajunge la un om: butonul o spune. */
const ASK_PARENT = "Întreabă un părinte";

/** „un minut”, „5 minute”, „25 de minute”. */
function minutes(count) {
  if (count === 1) return "un minut";
  const tail = count % 100;
  return count === 0 || (tail > 0 && tail < 20) ? `${count} minute` : `${count} de minute`;
}

const watchUrl = (videoId) => `https://www.youtube.com/watch?v=${videoId}`;
const httpsImage = (url) => (/^https:\/\//.test(url ?? "") ? url : null);

/** Limita atinsă, dar serverul nu răspunde: poate a început deja altă zi și nu avem de unde ști. */
const LIMIT_OFFLINE = "Ultimele minute știute sunt terminate, dar nu pot afla dacă s-au schimbat. Încerc din nou singur.";

/** Câte minute mai sunt azi; null = fără limită. */
function minutesLeft(view) {
  if (view.policy.daily_minutes === null) return null;
  return Math.max(0, Math.ceil(view.policy.daily_minutes - view.spent / 60));
}
