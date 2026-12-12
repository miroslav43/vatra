/* Profilul copilului, la treapta 3: același pe care îl vede tutorele (`GET /me/kid/profile`), cu răspuns. */

const TEEN = 3;
const REPLY_MAX = 300;
const day = (value) => new Date(`${value}T12:00:00`).toLocaleDateString("ro-RO", { day: "numeric", month: "long" });
const list = (lines) => el("ul", {}, ...lines.map((line) => el("li", {}, line)));

async function start() {
  const view = await call("state");
  if (view.link !== "CONNECTED" || !view.policy?.notice_seen) return location.replace("pair.html");
  if (view.policy.tier < TEEN) return location.replace("home.html");
  await load("");
}

async function load(done) {
  draw(await call("profile"), done);
}

function draw({ explanation, profile }, done) {
  render(el("div", { class: "sheet" },
    el("p", {}, el("a", { href: "home.html" }, "‹ Pagina mea")),
    el("h1", {}, "Profilul meu"),
    explanation.length ? list(explanation) : null,
    ...(profile ? content(profile) : [el("p", {}, "Încă nu e un profil. Se face o dată pe săptămână.")]),
    profile ? replyForm(profile.kid_reply, done) : null));
}

/** Fiecare observație arată cifrele din care vine, ca pe telefonul tutorelui. */
function content({ week_start, source, content: { summary, interests, changes, talk_about, facts }, suggestions }) {
  const numbers = new Map(facts.map((fact) => [fact.id, fact.text]));
  const note = ({ text, facts: ids }) => {
    const basis = ids.filter((id) => numbers.has(id)).map((id) => numbers.get(id));
    return el("li", {}, text, basis.length ? el("div", { class: "soft small" }, `Din: ${basis.join("; ")}`) : null);
  };
  const notes = (title, items) => (items.length ? [el("h2", {}, title), el("ul", {}, ...items.map(note))] : []);
  return [
    el("h2", {}, `Săptămâna din ${day(week_start)}`),
    el("p", {}, summary),
    el("p", { class: "soft small" }, source === "RULES"
      ? "Făcut doar din cifre. Nu e un diagnostic și nu e o notă."
      : "Scris de un model AI, din cifrele de mai jos. Poate greși. Nu e un diagnostic și nu e o notă."),
    ...notes("Interese", interests),
    ...notes("Ce s-a schimbat", changes),
    ...notes("Idei de discuție", talk_about),
    ...(facts.length ? [el("h2", {}, "Cifrele"), list([...numbers.values()])] : []),
    ...(suggestions.length ? [el("h2", {}, "Canale propuse tutorelui"), list(suggestions.map(({ item }) => item.title))] : []),
  ];
}

function replyForm(sent, done) {
  const text = el("textarea", { maxlength: String(REPLY_MAX), rows: "3", required: true, "aria-label": "Răspunsul tău" });
  const button = el("button", {}, "Trimite");
  const problem = el("p", { class: "error", role: "alert" });
  return el("form", {
    onsubmit: async (event) => {
      event.preventDefault();
      const reply = text.value.trim();
      if (!reply) return;
      button.disabled = true;
      problem.textContent = "";
      try {
        await call("profile-reply", { text: reply });
        await load("Am trimis răspunsul.");
      } catch (error) {
        problem.textContent = error.message;
        button.disabled = false;
      }
    },
  },
  el("h2", {}, "Ce crezi despre profil?"),
  sent ? el("p", {}, `Ai răspuns: „${sent}”`) : null,
  el("p", { class: "soft" }, "Dacă ceva nu e adevărat, spune. Răspunsul îl vede tutorele."),
  text, problem,
  done ? el("p", { role: "status" }, done) : null,
  el("div", { class: "actions" }, button));
}

start().catch((error) => render(el("div", { class: "sheet" },
  el("h1", {}, "Profilul nu se poate arăta acum"), el("p", {}, error.message),
  el("a", { class: "button", href: "home.html" }, "Pagina mea"))));
