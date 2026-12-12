/* Pagina copilului: video-urile și canalele aprobate; la treapta 2, căutarea cu „Cer voie”. */

const REFRESH_MS = 10000;
let view = null;
let shown = "";           // ce politică e desenată, ca să nu redesenăm degeaba
let place = { name: "start" };

async function refresh() {
  view = await call("state");
  if (view.link !== "CONNECTED" || !view.policy) return renderMessage("Browserul nu e conectat la Vatra.", "pair.html", "Conectează");
  if (!view.policy.notice_seen && !view.paused) return location.replace("pair.html");
  const key = JSON.stringify([view.paused, view.online, view.policy, minutesLeft(view)]);
  if (key === shown || place.name !== "start") return;
  shown = key;
  renderStart();
}

function renderMessage(text, href, label) {
  render(el("div", { class: "sheet" }, el("h1", {}, text), el("a", { class: "button", href }, label)));
}

function header() {
  const left = minutesLeft(view);
  const time = view.paused ? "Pauză pentru adulți"
    : left === null ? `Azi: ${minutes(Math.floor(view.spent / 60))}`
    : left === 0 ? (view.online ? "Gata pe azi" : "Fără legătură") : `Mai ai ${minutes(left)} azi`;
  return el("header", { class: "bar" }, el("strong", {}, `Salut, ${view.name}!`), el("span", {}, time));
}

function renderStart() {
  const { policy } = view;
  const children = [];
  if (minutesLeft(view) === 0) {
    children.push(el("h1", {}, view.online ? "Gata pe azi" : "Nu am legătură cu Vatra"),
      el("p", {}, view.online ? "Video-urile te așteaptă mâine." : LIMIT_OFFLINE));
  } else {
    if (policy.tier === 2) children.push(searchForm(""));
    if (policy.tier === 3) {
      children.push(el("p", {}, el("a", { class: "button", href: "https://www.youtube.com/" }, "Deschide YouTube")));
      children.push(el("p", {}, el("a", { href: "profile.html" }, "Profilul meu")));
    }
    if (policy.channels.length) children.push(el("h2", {}, "Canalele tale"), grid(policy.channels.map(channelTile)));
    if (policy.videos.length) children.push(el("h2", {}, "Video-urile tale"), grid(policy.videos.map(videoTile)));
    if (!policy.channels.length && !policy.videos.length && policy.tier < 3) {
      children.push(el("h1", {}, "Lista ta e goală deocamdată"),
        el("p", {}, "Roagă un părinte să aleagă împreună cu tine primele video-uri, din aplicația Vatra."));
    }
  }
  render(header(), el("div", { class: "wide" }, ...children));
}

const grid = (tiles) => el("div", { class: "grid" }, ...tiles);

function picture(item) {
  const src = httpsImage(item.image_url);
  return src ? el("img", { src, alt: "", loading: "lazy", referrerpolicy: "no-referrer" }) : el("div", { class: "blank" });
}

const labels = (item) => [
  el("span", { class: "name" }, item.title),
  item.channel_title ? el("span", { class: "by" }, item.channel_title) : null,
];

const videoTile = (item) => el("a", { class: "tile", href: watchUrl(item.target) }, picture(item), ...labels(item));

const channelTile = (item) =>
  el("button", { class: "tile channel", onclick: () => openChannel(item) }, picture(item), ...labels(item));

// ------------------------------------------------------------- canalul

async function openChannel(item) {
  const body = subpage("channel", item.title);
  try {
    const { items } = await call("channel", { channelId: item.target });
    body.replaceChildren(items.length ? grid(items.map(videoTile)) : el("p", {}, "Canalul nu are încă video-uri."));
  } catch (error) {
    body.replaceChildren(el("p", { class: "error" }, error.message));
  }
}

/** O pagină din pagina copilului, cu „Înapoi”; întoarce locul în care vine conținutul. */
function subpage(name, title, ...extra) {
  place = { name };
  const body = el("div", {}, el("p", { class: "soft" }, "O clipă…"));
  render(header(), el("div", { class: "wide" },
    el("p", {}, el("button", { class: "quiet", onclick: back }, "‹ Înapoi")), ...extra, title && el("h1", {}, title), body));
  return body;
}

function back() {
  place = { name: "start" };
  shown = "";
  refresh().catch(showFailure);
}

// ------------------------------------------------------------- căutarea (treapta 2)

function searchForm(query) {
  const input = el("input", { type: "search", maxlength: "200", placeholder: "Ce vrei să vezi?", "aria-label": "Caută video-uri", value: query });
  return el("form", { class: "search", onsubmit: (event) => { event.preventDefault(); search(input.value.trim()); } },
    input, el("button", {}, "Caută"));
}

async function search(query) {
  if (!query) return;
  const body = subpage("search", null, searchForm(query));
  try {
    const { items, help } = await call("search", { query });
    if (help) return;        // cardul de ajutor ia locul paginii
    body.replaceChildren(items.length ? grid(items.map(resultTile))
      : el("p", {}, "Nu am găsit nimic. Încearcă alte cuvinte."));
  } catch (error) {
    const text = error.status === 503 ? "Căutarea nu merge acum. Video-urile tale merg în continuare." : error.message;
    body.replaceChildren(el("p", { class: "error" }, text));
  }
}

function resultTile({ item, allowed, pending }) {
  if (allowed) return item.kind === "CHANNEL" ? channelTile(item) : videoTile(item);
  return el("div", { class: `tile off${item.kind === "CHANNEL" ? " channel" : ""}` },
    picture(item), ...labels(item), askPart(item, pending));
}

/** „Cer voie” sub un rezultat; răspunsul, când vine pe loc, se scrie tot acolo. */
function askPart(item, pending) {
  const box = el("div", { "aria-live": "polite" });
  const button = el("button", { class: "quiet", disabled: pending, onclick: async () => {
    button.disabled = true;
    button.textContent = "Întreb…";
    try {
      const { state, answer_text: text } = await askFor(item.kind, item.target);
      if (state === "APPROVED") showApproved(box, item, text);
      else if (state === "DENIED") {
        button.textContent = ASK_PARENT;
        button.disabled = false;
        box.replaceChildren(el("p", { class: "soft small" }, text ?? REFUSED), button);
      }
      else button.textContent = "Cererea a plecat";
    } catch (error) {
      button.textContent = error.status === 0 ? "Fără internet. Mai încearcă." : "N-a mers. Mai încearcă.";
      button.disabled = false;
    }
  } }, pending ? "Cererea a plecat" : "Cer voie");
  box.append(button);
  return box;
}

function showApproved(box, item, text) {
  box.closest(".tile")?.classList.remove("off");
  box.replaceChildren(el("p", { class: "soft small" }, text ?? "Ai primit voie."),
    item.kind === "CHANNEL" ? el("button", { onclick: () => openChannel(item) }, "Deschide")
      : el("a", { class: "button", href: watchUrl(item.target) }, "Deschide"));
}

const showFailure = (error) => render(el("div", { class: "sheet" }, el("h1", {}, "Ceva n-a mers"), el("p", {}, error.message)));

refresh().catch(showFailure);
setInterval(() => { if (!document.hidden) refresh().catch(() => {}); }, REFRESH_MS);
