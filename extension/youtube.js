/* Paznicul paginilor YouTube (și al video-urilor încorporate pe alte site-uri). Regula e în rules.js.

   Pagina stă ascunsă și video-ul oprit până vine decizia. La fiecare jumătate de secundă se uită la
   adresa și la video-ul care merge, deci prinde și navigarea internă, și redarea automată.
   Nu pune nimic peste player și nu atinge reclamele. */
(() => {
  const Rules = globalThis.VatraRules;
  const Ui = globalThis.VatraYouTubeUi;
  const TICK_MS = 500;
  const CHANNEL_WAIT_MS = 6000;       // cât așteptăm canalul după ce s-a încărcat pagina
  const CONFIRM_MS = 3000;            // cât așteptăm politica proaspătă înainte de un refuz
  const CHUNK_S = 60;                 // WATCH_CHUNK_SECONDS
  const isTop = window === window.top;

  let state = null;                   // view() din service worker
  let askedAt = 0;
  let href = "";
  let since = 0;                      // de când așteptăm canalul pentru adresa de acum
  let gate = "WAIT";                  // WAIT | OPEN | CLOSED
  let resume = null;                  // <video> oprit de noi cât așteptam
  let left = false;                   // am cerut deja altă pagină în filă
  let confirmed = "";                 // adresa pentru care am cerut politica proaspătă înainte de refuz
  let rechecking = false;
  let closedBy = "";                  // listele cu care am refuzat un iframe
  let refused = null;                 // { videoId, text }: „Cer voie” din iframe, refuzat pe loc
  let reported = null;
  let searched = null;
  let hiddenFor = "";
  let watch = { id: null, channel: null, seconds: 0, wall: 0, position: 0 };

  // ------------------------------------------------------------- legăturile

  async function send(message) {
    try {
      const reply = await chrome.runtime.sendMessage(message);
      return reply?.ok ? reply.data : null;
    } catch {
      return null;
    }
  }

  async function pull() {
    askedAt = Date.now();
    const fresh = await send({ type: "state" });
    if (fresh) { state = fresh; tick(); }
  }

  /** Întreabă youtube-page.js; evenimentele DOM sunt sincrone, răspunsul e gata la întoarcere. */
  function ask(name, data) {
    let reply = null;
    const listen = (event) => { reply = JSON.parse(event.detail); };
    document.addEventListener(name, listen, { once: true });
    document.dispatchEvent(new CustomEvent(`${name}?`, { detail: JSON.stringify(data ?? null) }));
    document.removeEventListener(name, listen);
    return reply;
  }

  const readPlayer = () => ask("vatra:player") ?? { current: null, ad: false, playerId: null, known: {} };
  const videoOf = (player) => (player.playerId ? document.querySelector(`#${player.playerId} video`) : null);

  function go(page, params) {
    if (left) return;
    left = true;
    stopAll();
    send({ type: "go", page, params });
    // Dacă fila nu s-a schimbat (ex. mesaj pierdut), încercăm din nou.
    setTimeout(() => { left = false; }, 3000);
  }

  // ------------------------------------------------------------- decizia

  function judge(route, player) {
    const { policy } = state;
    if (!policy.notice_seen) return { to: "pair", text: "Deschide Vatra și citește întâi ce se vede." };
    if (Rules.overLimit(policy, state.spent + watch.seconds)) {
      return { to: "blocked", params: { kind: "VIDEO", why: "LIMIT" }, text: state.online
        ? "Gata pe azi. Video-urile te așteaptă mâine." : "Nu am legătură cu Vatra și nu știu încă minutele de azi." };
    }
    const ids = route.page === "embed"
      ? [player.current ?? route.videoId]
      : [route.videoId, videoOf(player)?.paused === false ? player.current : null];
    const wanted = [...new Set(ids.filter(Boolean))];
    const waiting = document.readyState === "loading" || Date.now() - since < CHANNEL_WAIT_MS;

    if (!wanted.length) {
      if (policy.tier >= 3) return { open: "full" };
      if (route.page === "embed") return waiting ? { wait: true } : refuse(null, null, "NOT_APPROVED");
      return isTop ? { to: "home" } : { wait: true };
    }
    for (const id of wanted) {
      const channel = player.known[id] ?? null;
      if (!channel && Rules.needsChannel(policy, id) && waiting) return { wait: true };
      const verdict = Rules.decideVideo(policy, id, channel, state.spent + watch.seconds);
      if (!verdict.allow) return refuse(id, channel, verdict.reason);
    }
    return { open: policy.tier < 3 && isTop ? "player" : "full" };
  }

  function refuse(videoId, channelId, why) {
    const text = refused?.videoId === videoId && videoId ? refused.text
      : why === "DENIED" ? "Video-ul acesta rămâne închis acum." : "Video-ul acesta nu e pe lista ta.";
    return {
      to: "blocked", videoId, channelId, text, why,
      params: { kind: "VIDEO", why, ...(videoId && { target: videoId }), ...(channelId && { channel: channelId }) },
    };
  }

  function apply(verdict, player) {
    if (verdict.open) {
      const wasClosed = gate === "CLOSED";
      gate = "OPEN";
      if (wasClosed && !isTop) return location.reload();     // s-a aprobat între timp: readucem playerul
      Ui.show(verdict.open, () => go("home"));
      if (resume) { resume.play().catch(() => {}); resume = null; }
      return;
    }
    if (verdict.wait) {
      if (gate !== "CLOSED") gate = "WAIT";
      if (gate === "WAIT") Ui.hide();
      pauseVideos(true);
      return;
    }
    if (confirmed !== href) return recheck();
    gate = "CLOSED";
    stopAll();
    if (verdict.videoId && reported !== verdict.videoId) {
      reported = verdict.videoId;
      send({ type: "blocked", videoId: verdict.videoId, channelId: verdict.channelId });
    }
    if (isTop) {
      Ui.hide();
      go(verdict.to, verdict.params);
    } else {
      closedBy = lists(state.policy);
      Ui.note(verdict.text, askAction(verdict));
    }
  }

  /** Înainte de un refuz, o politică proaspătă: poate tocmai s-a aprobat. Fără rețea, rămâne cea veche. */
  async function recheck() {
    if (gate === "OPEN") gate = "WAIT";
    Ui.hide();
    pauseVideos(true);
    if (rechecking) return;
    rechecking = true;
    const asked = href;
    const fresh = await Promise.race([send({ type: "fresh" }), new Promise((done) => setTimeout(done, CONFIRM_MS))]);
    rechecking = false;
    if (fresh) state = fresh;
    confirmed = asked;
    tick();
  }

  const lists = (policy) => JSON.stringify([
    policy.tier, policy.videos, policy.channels, policy.denied_videos, policy.denied_channels, policy.notice_seen,
  ]);

  function askAction({ why, videoId }) {
    const again = refused?.videoId === videoId;      // după un „nu” al programului, cererea ajunge la un părinte
    if (state.policy.tier >= 3 || !videoId || (why !== "NOT_APPROVED" && !again)) return null;
    if (state.policy.pending.includes(videoId)) return { label: "Cererea a plecat", run: () => {} };
    return {
      label: again ? "Întreabă un părinte" : "Cer voie",
      run: async (event) => {
        const button = event.currentTarget;
        button.disabled = true;
        button.textContent = "Întreb…";
        const reply = await send({ type: "ask", kind: "VIDEO", target: videoId });
        button.textContent = reply ? "Cererea a plecat" : "N-a mers. Mai încearcă.";
        button.disabled = Boolean(reply);
        if (!reply?.view.policy || reply.state === "OPEN") return;
        state = reply.view;
        if (reply.state === "DENIED") {
          refused = { videoId, text: reply.answer_text ?? "Video-ul acesta rămâne închis acum." };
          closedBy = lists(state.policy);      // doar refuzul e nou: mesajul rămâne, fără reîncărcare
        }
        tick();                                // aprobat: s-au schimbat listele, deci iframe-ul se reîncarcă
      },
    };
  }

  // ------------------------------------------------------------- video-ul

  function pauseVideos(remember) {
    for (const video of document.querySelectorAll("video")) {
      if (video.paused) continue;
      video.pause();
      if (remember) resume = video;
    }
  }

  function stopAll() {
    flushWatch();
    resume = null;
    pauseVideos(false);
  }

  document.addEventListener("play", (event) => {
    if (gate === "OPEN" || !(event.target instanceof HTMLVideoElement)) return;
    event.target.pause();
    if (gate === "WAIT") resume = event.target;
  }, true);

  // Treptele 1–2: la final ne întoarcem la pagina noastră, nu la recomandările YouTube.
  document.addEventListener("ended", () => {
    if (!isTop || !state?.active || state.policy.tier >= 3) return;
    setTimeout(() => {
      const player = readPlayer();
      if (!player.ad && videoOf(player)?.ended) go("home");
    }, 1500);
  }, true);

  // ------------------------------------------------------------- minutele

  /** Numără doar cât video-ul chiar înaintează: nu în pauză, nu la reclamă, nu cu laptopul adormit. */
  function measure(route, player) {
    const video = videoOf(player);
    const id = player.current ?? route.videoId;
    const now = performance.now();
    const running = gate === "OPEN" && id && video && !player.ad && !video.paused && !video.ended;
    if (watch.id && (watch.id !== id || !running) && watch.seconds >= 1) flushWatch();
    if (!running) { watch.wall = 0; return; }
    if (watch.wall && watch.id === id) {
      const wall = (now - watch.wall) / 1000;
      const moved = (video.currentTime - watch.position) / (video.playbackRate || 1);
      watch.seconds += moved < 0 ? Math.min(wall, 1) : Math.min(wall, moved);
    }
    if (watch.id !== id) watch.seconds = 0;
    Object.assign(watch, { id, channel: player.known[id] ?? null, wall: now, position: video.currentTime });
    if (watch.seconds >= CHUNK_S) flushWatch();
  }

  /** Bucăți de cel mult 60 s; restul sub o secundă rămâne pentru bucata următoare. */
  function flushWatch() {
    while (watch.id && watch.seconds >= 1) {
      const seconds = Math.min(Math.floor(watch.seconds), CHUNK_S);
      watch.seconds -= seconds;
      if (state) state.spent += seconds;
      send({ type: "watch", videoId: watch.id, channelId: watch.channel, seconds }).then((fresh) => {
        if (fresh) state = fresh;
      });
    }
  }

  // ------------------------------------------------------------- bătaia

  function onAddress() {
    if (href) flushWatch();
    href = location.href;
    since = Date.now();
    hiddenFor = "";
    confirmed = "";
    pull();
  }

  function hideDenied(policy) {
    const key = `${policy.denied_videos}|${policy.denied_channels}`;
    if (key === "|" && !hiddenFor) return;
    if (key === hiddenFor && document.readyState === "complete") return;
    hiddenFor = key;
    const handles = policy.denied_channels.length ? ask("vatra:handles", policy.denied_channels) ?? [] : [];
    Ui.hideTiles(policy.denied_videos, [...policy.denied_channels.map((id) => `/channel/${id}`), ...handles]);
  }

  function tick() {
    if (!chrome.runtime?.id) {            // extensia a fost oprită sau reîncărcată
      clearInterval(timer);
      if (gate !== "OPEN") location.reload();
      return;
    }
    if (location.href !== href) onAddress();
    if (document.readyState === "loading") since = Date.now();
    const pollMs = (state?.policy?.poll_seconds ?? 10) * 1000;
    if (Date.now() - askedAt >= (state ? pollMs : 1000) && (!document.hidden || watch.wall)) pull();
    if (!state || left) return;

    if (state.waiting) return apply({ wait: true }, null);   // conectată, dar regulile n-au venit încă
    if (!state.active) {                  // neconectată sau „Pauză pentru adulți”
      Object.assign(watch, { id: null, seconds: 0, wall: 0 });
      Ui.hideTiles([], []);
      return apply({ open: "full" }, null);
    }
    const { policy } = state;
    const route = Ui.route();
    if (route.page === "shorts" && policy.tier < 3 && isTop) {
      left = true;                        // pagina obișnuită a video-ului, fără șirul de Shorts
      return location.replace(`/watch?v=${route.videoId}`);
    }
    // Playerul din iframe nu mai e: dacă listele s-au schimbat, hotărâm din nou cu el la loc.
    if (gate === "CLOSED" && !isTop && closedBy !== lists(policy)) return location.reload();
    const player = readPlayer();
    const verdict = judge(route, player);
    apply(verdict, player);
    if (!verdict.open) return;
    measure(route, player);
    if (policy.tier < 3) return;
    hideDenied(policy);
    if (route.page === "search" && route.query !== searched) {
      searched = route.query;
      send({ type: "searched", query: route.query });
    }
  }

  // La plecarea spre altă pagină internă ascundem deja ce urmează, dacă nu e treapta 3.
  document.addEventListener("yt-navigate-start", () => {
    if (!state?.active || state.policy.tier >= 3) return;
    flushWatch();
    gate = "WAIT";
    Ui.hide();
    pauseVideos(true);
  }, true);
  // O clipă mai târziu, ca youtube-page.js să fi citit deja datele paginii noi.
  document.addEventListener("yt-navigate-finish", () => setTimeout(() => { hiddenFor = ""; tick(); }, 0), true);
  window.addEventListener("pagehide", flushWatch);
  window.addEventListener("pageshow", (event) => { if (event.persisted) { left = false; href = ""; tick(); } });

  const timer = setInterval(tick, TICK_MS);
  tick();
})();
