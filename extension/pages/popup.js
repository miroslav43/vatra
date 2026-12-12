/* Fereastra mică: starea extensiei și „Pauză pentru adulți”, cu PIN-ul pus de părinte. */

const clock = (value) => new Date(value).toLocaleTimeString("ro-RO", { hour: "2-digit", minute: "2-digit" });
const open = (url) => { chrome.tabs.create({ url }); window.close(); };
const local = (name) => chrome.runtime.getURL(`pages/${name}.html`);

/** Mereu la îndemână, în orice stare. Pagina de ajutor nu trimite nimic și nu anunță pe nimeni. */
const helpButton = () => el("button", { class: "quiet", onclick: () => open(`${local("help")}#popup`) },
  "Ajutor");

function draw(view) {
  render(...parts(view), el("hr"), helpButton());
}

function parts(view) {
  if (view.link !== "CONNECTED") {
    const lost = view.link === "DISCONNECTED";
    return [
      el("h1", {}, lost ? "Extensia a fost deconectată" : "Extensia nu e conectată"),
      el("p", {}, "Acum nu filtrează și nu trimite nimic."),
      el("button", { onclick: () => open(local("pair")) }, "Conectează")];
  }
  const { policy } = view;
  if (!policy) {
    return [
      el("h1", {}, "Conectat"),
      el("p", {}, view.online ? "Un părinte trebuie să pornească zona copilului din aplicația Vatra."
        : "Nu am legătură cu serverul, așa că încă nu am regulile.")];
  }
  const spent = Math.floor(view.spent / 60);
  return [
    el("h1", {}, view.name),
    el("p", {}, `Treapta ${policy.tier}. YouTube azi: ${minutes(spent)}${policy.daily_minutes === null ? ", fără limită." : ` din ${policy.daily_minutes}.`}`),
    view.online ? null : el("p", { class: "soft" }, `Fără legătură cu serverul. Merg regulile primite la ${clock(view.policyAt)}.`),
    policy.notice_seen ? null : el("p", { class: "error" }, "Copilul n-a citit încă ce se vede."),
    el("div", { class: "actions" },
      el("button", { onclick: () => open(local(policy.notice_seen ? "home" : "pair")) },
        policy.notice_seen ? "Pagina mea" : "Citește acum"),
      policy.notice_seen && policy.tier === 3
        ? el("button", { class: "quiet", onclick: () => open(local("profile")) }, "Profilul meu") : null,
      policy.notice_seen ? el("button", { class: "quiet", onclick: () => open(local("pair")) }, "Ce se vede") : null),
    el("hr"),
    ...(view.paused ? pausePart(policy) : pinPart(policy))];
}

function pausePart(policy) {
  return [
    el("h2", {}, "Pauză pentru adulți"),
    el("p", {}, `Până la ${clock(policy.paused_until)} nu se filtrează și nu se notează nimic.`),
    el("button", { onclick: () => act("resume") }, "Oprește pauza"),
    el("p", { class: "error", id: "problem", role: "alert" }),
  ];
}

function pinPart(policy) {
  if (!policy.has_pin) {
    return [el("h2", {}, "Pauză pentru adulți"), el("p", { class: "soft" }, "Părintele pune întâi un PIN, din aplicația Vatra.")];
  }
  const pin = el("input", { type: "password", inputmode: "numeric", pattern: "\\d{4,8}", maxlength: "8", required: true,
    autocomplete: "off", "aria-label": "PIN-ul părintelui", placeholder: "PIN" });
  return [
    el("h2", {}, "Pauză pentru adulți"),
    el("form", { onsubmit: (event) => { event.preventDefault(); act("pause", { pin: pin.value }); } }, pin, el("button", {}, "Pornește")),
    el("p", { class: "error", id: "problem", role: "alert" }),
  ];
}

const PROBLEMS = { 403: "PIN greșit.", 409: "Părintele n-a pus încă un PIN.", 429: "Prea multe încercări. Așteaptă puțin." };

async function act(type, data) {
  try {
    draw(await call(type, data));
  } catch (error) {
    document.getElementById("problem").textContent = PROBLEMS[error.status] ?? error.message;
  }
}

async function start() {
  draw(await call("state"));                       // întâi ce știm, apoi ce spune serverul
  if (!document.querySelector("input")?.value) draw(await call("fresh"));
}
start().catch((error) => render(el("p", { class: "error" }, error.message), el("hr"), helpButton()));
