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

let back = null;   // căutare pe web: „Închide” duce înapoi la rezultate, ca să poată deschide și site-urile de ajutor

async function start() {
  const card = (await call("help").catch(() => null)) ?? FALLBACK;
  back = card.back ?? null;
  render(el("div", { class: "sheet" },
    el("h1", {}, card.title),
    el("p", {}, card.text),
    ...card.lines.map(line),
    el("div", { class: "actions" }, el("button", { class: "quiet", onclick: close }, "Închide"))));
}

async function close() {
  const view = await call("help-done").catch(() => null);
  if (back) location.replace(back);
  else location.replace(view?.policy?.tier === 3 ? "https://www.youtube.com/" : "home.html");
}

start();
