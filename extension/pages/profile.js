/* Profilul copilului, la treapta 3: același pe care îl vede tutorele (`GET /me/kid/profile`), cu răspuns. */

const TEEN = 3;
const REPLY_MAX = 300;
// Pe telefonul tutorelui aceleași titluri sunt la persoana a treia.
const PORTRAIT = {
  ATTRACTS: "Ce te atrage",
  LEARNS: "Cum înveți",
  ROUTINE: "Rutina ta",
  LIMITS: "Cum reacționezi la limite",
  MOOD: "Semne din ultima vreme",
  HELPS: "Ce ar ajuta",
};
const TRAITS = {
  CURIOSITY: "Curiozitate",
  CREATIVITY: "Creativitate",
  SOCIAL: "Sociabilitate",
  ROUTINE: "Nevoie de rutină",
  PATIENCE: "Răbdare",
  SELF_CONTROL: "Autocontrol la ecran",
};
const LEVELS = 5;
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
    ...(profile ? content(profile) : [el("p", {}, "Încă nu e un profil. Se face când apar date noi, cel mult o dată pe zi.")]),
    profile ? replyForm(profile.kid_reply, done) : null));
}

/** Fiecare observație arată cifrele din care vine, ca pe telefonul tutorelui. */
function content({ week_start, source, content: profile, suggestions }) {
  // Profilurile vechi nu au `portrait` și `traits`.
  const { summary, interests, changes, talk_about, facts, portrait = [], traits = [] } = profile;
  const numbers = new Map(facts.map((fact) => [fact.id, fact.text]));
  const basis = (ids = []) => {
    const known = ids.filter((id) => numbers.has(id)).map((id) => numbers.get(id));
    return known.length ? el("div", { class: "soft small" }, `Din: ${known.join("; ")}`) : null;
  };
  const note = ({ text, facts: ids }) => el("li", {}, text, basis(ids));
  const notes = (title, items) => (items.length ? [el("h2", {}, title), el("ul", {}, ...items.map(note))] : []);
  return [
    el("h2", {}, `Săptămâna din ${day(week_start)}`),
    el("p", {}, summary),
    el("p", { class: "soft small" }, source === "RULES"
      ? "Făcut doar din cifre. Nu e un diagnostic și nu e o notă."
      : "Scris de un program (AI), din cifrele de mai jos. Poate greși. Nu e un diagnostic și nu e o notă."),
    ...Object.entries(PORTRAIT).flatMap(([kind, title]) => notes(title, portrait.filter((part) => part.kind === kind))),
    ...traitsPart(traits.filter((part) => part.trait in TRAITS), basis),
    ...notes("Interese", interests),
    ...notes("Ce s-a schimbat", changes),
    ...notes("Idei de discuție", talk_about),
    ...(facts.length ? [el("h2", {}, "Cifrele"), list([...numbers.values()])] : []),
    ...(suggestions.length ? [el("h2", {}, "Canale propuse tutorelui"), list(suggestions.map(({ item }) => item.title))] : []),
  ];
}

function traitsPart(traits, basis) {
  if (!traits.length) return [];
  return [
    el("h2", {}, "Trăsături"),
    el("p", { class: "soft small" }, "De la puțin la mult. Nu sunt note: niciun capăt nu e mai bun decât celălalt."),
    el("ul", {}, ...traits.map(({ trait, level, text, facts }) =>
      el("li", {}, el("strong", {}, TRAITS[trait]), levelPart(level), text ? el("div", {}, text) : null, basis(facts)))),
  ];
}

/** Cinci buline; cititorul de ecran aude cuvintele, nu bulinele. */
function levelPart(level) {
  if (!level) return el("div", {}, "Nu știu încă");
  const dots = Array.from({ length: LEVELS }, (_, index) => el("i", { class: index < level ? "on" : "" }));
  return el("div", { class: "level", role: "img", "aria-label": `${level} din ${LEVELS}, unde 1 e puțin și ${LEVELS} e mult` },
    "puțin", ...dots, "mult");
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
