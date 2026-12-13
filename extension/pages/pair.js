/* Conectarea: codul mare → părintele îl scrie în „Copiii mei” → informarea copilului → gata.
   A doua cale: copilul intră singur cu numele și parola lui (login.js), apoi drumul e același. */

let attempt = 0;      // un cod nou oprește întrebările pentru cel vechi

const sheet = (...children) => render(el("div", { class: "sheet" }, ...children));

async function start() {
  const view = await call("fresh");
  if (view.link === "CONNECTED") return view.policy ? afterPair(view) : waiting();
  showIntro(view.link === "DISCONNECTED");
}

function showIntro(disconnected) {
  sheet(
    el("h1", {}, disconnected ? "Extensia a fost deconectată" : "Conectează browserul la Vatra"),
    el("p", {}, disconnected
      ? "Un părinte a scos browserul acesta din Vatra. Acum nu mai filtrează nimic și nu mai trimite nimic."
      : "Părintele are nevoie de telefonul lui, cu aplicația Vatra. Până la conectare, extensia nu blochează nimic."),
    el("div", { class: "actions" },
      el("button", { onclick: newCode }, disconnected ? "Conectează din nou" : "Arată codul"),
      withAccount()),
  );
  if (!disconnected) newCode();
}

async function newCode() {
  const mine = ++attempt;
  try {
    const pair = await call("pair-start", { label: deviceLabel() });
    if (mine !== attempt) return;
    showCode(pair);
    poll(mine, pair);
  } catch (error) {
    showProblem(error.message);
  }
}

function showCode(pair) {
  const until = new Date(pair.expires_at).toLocaleTimeString("ro-RO", { hour: "2-digit", minute: "2-digit" });
  sheet(
    el("h1", {}, "Scanează codul cu aplicația Vatra"),
    el("p", {}, "Pe telefonul părintelui: „Copiii mei” → copilul tău → „Televizor și browser” → „Scanează codul QR”. Sau scrie codul de sub el. Dacă nu e încă un copil în listă, se adaugă întâi."),
    qrCanvas(pair.code),
    el("div", { class: "code", "aria-live": "polite" }, pair.code),
    el("p", { class: "soft" }, `Codul merge până la ${until}. Pagina continuă singură după ce îl scanezi sau îl scrii.`),
    el("div", { class: "actions" }, withAccount()),
  );
}

/** Codul QR al codului de conectare, desenat pe un canvas (vendor/qrcode.js). Fără bibliotecă: nimic, rămâne codul. */
function qrCanvas(code) {
  if (typeof qrcode !== "function") return null;
  const qr = qrcode(0, "M");
  qr.addData(code);
  qr.make();
  const cells = qr.getModuleCount() + 4;   // marginea liniștită: două pătrățele de fiecare parte
  const scale = 8;
  const canvas = el("canvas", { class: "qr", width: cells * scale, height: cells * scale, role: "img", "aria-label": "Codul QR de conectare" });
  const draw = canvas.getContext("2d");
  draw.fillStyle = "#ffffff";
  draw.fillRect(0, 0, canvas.width, canvas.height);
  draw.fillStyle = "#000000";
  for (let row = 0; row < qr.getModuleCount(); row += 1) {
    for (let col = 0; col < qr.getModuleCount(); col += 1) {
      if (qr.isDark(row, col)) draw.fillRect((col + 2) * scale, (row + 2) * scale, scale, scale);
    }
  }
  return canvas;
}

/** A doua cale. Cât e deschis formularul nu mai întrebăm serverul despre cod (`attempt` crește). */
function withAccount() {
  return el("button", { class: "quiet", onclick: openLogin }, "Intră cu contul copilului");
}

function openLogin() {
  attempt += 1;
  showLogin({ back: newCode, done: (view) => (view.policy ? afterPair(view) : waiting()) });
}

function showProblem(text) {
  sheet(
    el("h1", {}, "Codul nu mai merge"),
    el("p", { class: "error" }, text),
    el("div", { class: "actions" }, el("button", { onclick: newCode }, "Cod nou"), withAccount()),
  );
}

function poll(mine, pair) {
  setTimeout(async () => {
    if (mine !== attempt) return;
    try {
      const { state, view } = await call("pair-poll", { secret: pair.poll_secret });
      // Conectat: mergem mai departe și dacă între timp s-a deschis formularul cu cont.
      if (state === "READY") return view.policy ? afterPair(view) : waiting();
    } catch (error) {
      if (error.status === 404 || error.status === 410) return showProblem("Codul a expirat. Cere unul nou.");
      // Fără rețea: întrebăm în continuare, codul e încă bun.
    }
    poll(mine, pair);
  }, pair.poll_seconds * 1000);
}

/** Conectat, dar fără reguli încă: fără rețea sau zona copilului nu e pornită. */
function waiting() {
  sheet(
    el("h1", {}, "Browserul e conectat"),
    el("p", {}, "Încă nu am primit regulile de la server. Încearcă din nou în câteva clipe."),
    el("div", { class: "actions" }, el("button", { onclick: () => location.reload() }, "Încearcă din nou")),
  );
}

const afterPair = (view) => {
  if (view.policy.notice_seen) showDone(view);
  else if (view.policy.notice_version > NOTICE_VERSION) showOutdated();
  else showNotice(view);
};

/** Serverul cere o informare mai nouă decât textul din extensia asta: nu avem ce să-i dăm copilului să confirme. */
function showOutdated() {
  sheet(
    el("h1", {}, "Actualizează Vatra ca să continui"),
    el("p", {}, "S-a schimbat textul despre ce se vede, iar extensia de aici e veche și nu îl are. Roagă un om mare să o actualizeze."),
    el("p", { class: "soft" }, "Până atunci, din browserul acesta nu se trimite nimic despre tine."),
  );
}

function showNotice(view) {
  const problem = el("p", { class: "error", role: "alert" });
  const button = el("button", {
    onclick: async () => {
      button.disabled = true;
      try {
        showDone(await call("notice", { version: NOTICE_VERSION, tier: view.policy.tier }));
      } catch (error) {
        problem.textContent = error.message;
        button.disabled = false;
      }
    },
  }, "Am înțeles");
  sheet(
    el("h1", {}, NOTICE_TITLE),
    el("p", {}, `Salut, ${view.name}! Citește asta înainte să continui. Până nu apeși „Am înțeles”, de aici nu se trimite nimic.`),
    ...noticeBlocks(view.policy.tier),
    problem,
    el("div", { class: "actions" }, button),
  );
}

function showDone(view) {
  const teen = view.policy.tier === 3;
  sheet(
    el("h1", {}, "Gata, poți începe"),
    el("p", {}, teen
      ? "YouTube merge cu filtru strict, fără ce e blocat pentru tine."
      : "Video-urile și canalele aprobate sunt pe pagina ta."),
    el("div", { class: "actions" },
      el("a", { class: "button", href: teen ? "https://www.youtube.com/" : "home.html" },
        teen ? "Deschide YouTube" : "Deschide pagina mea"),
      el("button", { class: "quiet", onclick: () => showRead(view) }, "Recitește ce se vede")),
  );
}

function showRead(view) {
  sheet(
    el("h1", {}, NOTICE_TITLE),
    ...noticeBlocks(view.policy.tier),
    el("div", { class: "actions" }, el("button", { onclick: () => showDone(view) }, "Înapoi")),
  );
}

start().catch((error) => showProblem(error.message));
