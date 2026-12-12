/* De ce nu s-a deschis pagina și, la treptele 1–2, „Cer voie”. Datele vin în #, deci nu pleacă nicăieri. */

const params = new URLSearchParams(location.hash.slice(1));
const kind = params.get("kind") === "SITE" ? "SITE" : "VIDEO";
const target = params.get("target");
const why = params.get("why") ?? "NOT_APPROVED";
const CHECK_MS = 10000;
let asking = false;       // cât așteptăm răspunsul, pagina nu se redesenează
let answer = null;        // { state, answer_text }, când s-a hotărât pe loc
let drawn = "";

const ASK_FIRST = "Poți să ceri voie. Uneori afli pe loc, alteori răspunde un părinte, de pe telefon.";
const TEXTS = {
  LIMIT: ["Gata pe azi", "Minutele de YouTube de azi s-au terminat. Video-urile te așteaptă mâine."],
  SHIELD: ["Site-ul acesta rămâne închis", "E un site pentru adulți sau cu jocuri pe bani. Vatra îl oprește pentru toți copiii."],
  YOUTUBE_KIDS: ["YouTube Kids rămâne închis", "Video-urile de acolo nu trec prin lista ta. Cele aprobate sunt pe pagina ta."],
  DENIED: {
    SITE: ["Site-ul acesta e oprit", REFUSED],
    VIDEO: ["Video-ul acesta e oprit", "Rămâne închis acum. Dacă vrei să știi de ce, vorbiți împreună."],
  },
  NOT_APPROVED: {
    SITE: ["Site-ul nu e încă pe lista ta", ASK_FIRST],
    VIDEO: ["Video-ul nu e încă pe lista ta", ASK_FIRST],
  },
  // Aprobat, dar încă nu se deschide: s-au terminat minutele sau regulile noi n-au ajuns.
  APPROVED: ["Ai primit voie", "Pagina se schimbă singură când se poate deschide."],
};

/** Ce ar hotărî regula acum: după aprobare sau în pauză, pagina se poate deschide; după un refuz, se schimbă motivul. */
function judge(view) {
  if (!view.active) return { allow: true, reason: why };
  const { policy } = view;
  if (why === "SHIELD") return { allow: false, reason: why };
  if (kind === "SITE") return VatraRules.decideSite(policy, target, { blocked: false, category: "none" });
  if (!target) return { allow: why === "LIMIT" && !VatraRules.overLimit(policy, view.spent), reason: why };
  return VatraRules.decideVideo(policy, target, params.get("channel"), view.spent);
}

function openTarget() {
  const url = params.get("url");
  if (kind === "SITE" && /^https?:\/\//.test(url ?? "")) location.replace(url);
  else location.replace(target ? watchUrl(target) : "https://www.youtube.com/");
}

async function refresh(source = "state") {
  const view = await call(source);
  if (!asking) show(view);
}

function show(view) {
  const { allow: open, reason } = judge(view);
  const pending = Boolean(view.policy?.pending.includes(target));
  const key = JSON.stringify([open, reason, pending, answer, view.active, view.online, view.policy?.tier]);
  if (key === drawn) return;
  drawn = key;
  draw(view, open, answer?.state ?? reason, pending && !answer);
}

function draw(view, open, reason, pending) {
  const texts = reason === "LIMIT" && !view.online ? ["Nu am legătură cu Vatra", LIMIT_OFFLINE] : TEXTS[reason] ?? TEXTS.NOT_APPROVED;
  const [title, usual] = Array.isArray(texts) ? texts : texts[kind];
  const tier = view.policy?.tier ?? 3;
  const canAsk = !open && answer?.state !== "APPROVED" && !pending && target && tier < 3 && (reason === "NOT_APPROVED" || reason === "DENIED");
  const problem = el("p", { class: "error", role: "alert" });
  const home = tier < 3 || why === "YOUTUBE_KIDS" ? ["home.html", "Video-urile mele"] : ["https://www.youtube.com/", "Deschide YouTube"];
  // Răspunsul primit pe loc ține locul textului obișnuit, cât încă e adevărat.
  const text = open ? answer?.state === "APPROVED" && answer.answer_text : answer?.answer_text ?? usual;

  render(el("div", { class: "sheet" },
    el("h1", { tabindex: "-1" }, open ? "Acum se poate deschide" : title),
    kind === "SITE" && target ? el("p", { class: "soft" }, target) : null,
    text ? el("p", {}, text) : null,
    pending && !open ? el("p", {}, "Cererea a plecat. Pagina se schimbă singură după ce răspunde părintele.") : null,
    problem,
    el("div", { class: "actions" },
      open ? el("button", { onclick: openTarget }, "Deschide") : null,
      canAsk ? el("button", { onclick: (event) => ask(event.currentTarget, problem) }, answer ? ASK_PARENT : "Cer voie") : null,
      why === "LIMIT" ? null : el("a", { class: "button", href: home[0] }, home[1]))));
}

async function ask(button, problem) {
  asking = true;
  button.disabled = true;
  button.textContent = "Întreb…";
  problem.textContent = "";
  try {
    const { view, ...reply } = await askFor(kind, target);
    answer = reply.state === "OPEN" ? null : reply;
    show(view);
    document.querySelector("h1").focus();     // butonul apăsat nu mai e; cititorul de ecran pornește de la răspuns
  } catch (error) {
    problem.textContent = error.message;
    button.textContent = answer ? ASK_PARENT : "Cer voie";
    button.disabled = false;
  } finally {
    asking = false;
  }
}

const tryRefresh = (source) => refresh(source).catch((error) =>
  render(el("div", { class: "sheet" }, el("h1", {}, "Pagina e oprită"), el("p", {}, error.message))));
// Altă pagină oprită, deschisă chiar de aici, schimbă doar ce e după #: fără reîncărcare s-ar cere voie pentru cea veche.
addEventListener("hashchange", () => location.reload());
tryRefresh().then(() => tryRefresh("fresh"));     // întâi ce știm, apoi ce spune serverul
setInterval(() => { if (!document.hidden) tryRefresh(); }, CHECK_MS);
