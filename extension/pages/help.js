/* Cardul de ajutor, pe tot ecranul. Textul serverului spune singur dacă a fost anunțat un adult.
   Dacă nu mai avem cardul (pagina redeschisă), rămân numerele de bază. */

const FALLBACK = {
  title: "Nu ești singur",
  text: "Poți vorbi cu cineva chiar acum. Sunt oameni care ascultă copii și adolescenți în fiecare zi.",
  lines: [{ name: "Telefonul Copilului", number: "116 111" }, { name: "Urgențe", number: "112" }],
  guardian_told: false,
};

const line = ({ name, number }) =>
  el("div", { class: "line" }, el("span", {}, name), el("a", { href: `tel:${number.replace(/[^\d+]/g, "")}` }, number));

/** Deschis din iconița extensiei (`#popup`): numerele de bază, fără cardul de la o căutare și fără să trimită ceva. */
const fromPopup = location.hash === "#popup";
let back = null;   // căutare pe web: „Închide” duce înapoi la rezultate, ca să poată deschide și site-urile de ajutor

async function start() {
  const card = fromPopup ? FALLBACK : (await call("help").catch(() => null)) ?? FALLBACK;
  back = card.back ?? null;
  render(el("div", { class: "sheet" },
    el("h1", {}, card.title),
    el("p", {}, card.text),
    ...card.lines.map(line),
    fromPopup
      ? el("p", { class: "soft small" }, "Apăsarea pe „Ajutor” nu trimite nimic și nu anunță pe nimeni.") : null,
    el("div", { class: "actions" },
      el("button", { class: "quiet", onclick: fromPopup ? closeTab : close }, "Închide"))));
}

/** Fila a fost deschisă doar pentru ajutor: o închidem și gata. */
async function closeTab() {
  const tab = await chrome.tabs.getCurrent();
  if (tab) chrome.tabs.remove(tab.id);
  else window.close();
}

async function close() {
  const view = await call("help-done").catch(() => null);
  if (back) location.replace(back);
  else location.replace(view?.policy?.tier === 3 ? "https://www.youtube.com/" : "home.html");
}

start();
