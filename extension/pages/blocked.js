/* De ce nu s-a deschis pagina și, la treptele 1–2, „Cer voie”. Datele vin în #, deci nu pleacă nicăieri. */

const params = new URLSearchParams(location.hash.slice(1));
const kind = params.get("kind") === "SITE" ? "SITE" : "VIDEO";
const target = params.get("target");
const why = params.get("why") ?? "NOT_APPROVED";
const CHECK_MS = 10000;
let asked = false;
let drawn = "";

const TEXTS = {
  LIMIT: ["Gata pe azi", "Minutele de YouTube de azi s-au terminat. Video-urile te așteaptă mâine."],
  SHIELD: ["Site-ul acesta rămâne închis", "E un site pentru adulți sau cu jocuri pe bani. Vatra îl oprește pentru toți copiii."],
  YOUTUBE_KIDS: ["YouTube Kids rămâne închis", "Video-urile de acolo nu trec prin lista ta. Cele aprobate sunt pe pagina ta."],
  DENIED: {
    SITE: ["Site-ul acesta e oprit", "Un părinte a ales să rămână închis. Dacă ai nevoie de el, vorbiți împreună."],
    VIDEO: ["Video-ul acesta e oprit", "Un părinte a ales să nu pornească. Dacă vrei să știi de ce, întreabă-l."],
  },
  NOT_APPROVED: {
    SITE: ["Site-ul nu e încă pe lista ta", "Poți să ceri voie. Părintele vede cererea pe telefon."],
    VIDEO: ["Video-ul nu e încă pe lista ta", "Poți să ceri voie. Părintele vede cererea pe telefon."],
  },
};

/** Ce ar hotărî regula acum: după aprobare sau în pauză, pagina se poate deschide. */
function opensNow(view) {
  if (!view.active) return true;
  const { policy } = view;
  if (why === "SHIELD") return false;
  if (kind === "SITE") return VatraRules.decideSite(policy, target, { blocked: false, category: "none" }).allow;
  if (!target) return why === "LIMIT" && !VatraRules.overLimit(policy, view.spent);
  return VatraRules.decideVideo(policy, target, params.get("channel"), view.spent).allow;
}

function openTarget() {
  const url = params.get("url");
  if (kind === "SITE" && /^https?:\/\//.test(url ?? "")) location.replace(url);
  else location.replace(target ? watchUrl(target) : "https://www.youtube.com/");
}

async function refresh(source = "state") {
  const view = await call(source);
  const open = opensNow(view);
  const pending = asked || Boolean(view.policy?.pending.includes(target));
  const key = JSON.stringify([open, pending, view.active, view.online, view.policy?.tier]);
  if (key === drawn) return;
  drawn = key;
  draw(view, open, pending);
}

function draw(view, open, pending) {
  const texts = why === "LIMIT" && !view.online ? ["Nu am legătură cu Vatra", LIMIT_OFFLINE] : TEXTS[why] ?? TEXTS.NOT_APPROVED;
  const [title, text] = open ? ["Acum se poate deschide", ""] : Array.isArray(texts) ? texts : texts[kind];
  const tier = view.policy?.tier ?? 3;
  const canAsk = !open && target && tier < 3 && (why === "NOT_APPROVED" || why === "DENIED");
  const problem = el("p", { class: "error", role: "alert" });
  const home = tier < 3 || why === "YOUTUBE_KIDS" ? ["home.html", "Video-urile mele"] : ["https://www.youtube.com/", "Deschide YouTube"];

  render(el("div", { class: "sheet" },
    el("h1", {}, title),
    kind === "SITE" && target ? el("p", { class: "soft" }, target) : null,
    text && el("p", {}, text),
    pending && !open ? el("p", {}, "Cererea a plecat. Pagina se schimbă singură după ce răspunde părintele.") : null,
    problem,
    el("div", { class: "actions" },
      open ? el("button", { onclick: openTarget }, "Deschide") : null,
      canAsk && !pending ? el("button", { onclick: (event) => ask(event.currentTarget, problem) }, "Cer voie") : null,
      why === "LIMIT" ? null : el("a", { class: "button", href: home[0] }, home[1]))));
}

async function ask(button, problem) {
  button.disabled = true;
  try {
    await call("ask", { kind, target });
    asked = true;
    await refresh();
  } catch (error) {
    problem.textContent = error.message;
    button.disabled = false;
  }
}

const tryRefresh = (source) => refresh(source).catch((error) =>
  render(el("div", { class: "sheet" }, el("h1", {}, "Pagina e oprită"), el("p", {}, error.message))));
tryRefresh().then(() => tryRefresh("fresh"));     // întâi ce știm, apoi ce spune serverul
setInterval(() => { if (!document.hidden) tryRefresh(); }, CHECK_MS);
