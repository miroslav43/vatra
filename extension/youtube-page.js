/* Rulează în pagina YouTube (world MAIN): citește datele paginii și răspunde lui youtube.js prin
   evenimente DOM. Nu hotărăște și nu schimbă nimic.

   Canalul e legat mereu de id-ul video-ului lui, în aceeași structură: după o navigare internă, datele
   vechi rămân ale video-ului vechi și nu ajung niciodată la cel nou. */
(() => {
  const VIDEO = /^[A-Za-z0-9_-]{11}$/;
  const CHANNEL = /^UC[A-Za-z0-9_-]{22}$/;
  const known = {};              // id de video → id de canal
  let listing = null;            // datele ultimei pagini (rezultate, canal), pentru numele @canalelor

  function learn(details) {
    if (VIDEO.test(details?.videoId ?? "") && CHANNEL.test(details?.channelId ?? "")) {
      known[details.videoId] = details.channelId;
    }
  }

  /** În iframe, înainte de redare, canalul e doar în datele cu care a fost pornit playerul. */
  function learnEmbed() {
    const id = location.pathname.split("/")[2];
    if (!location.pathname.startsWith("/embed/") || known[id]) return;
    const raw = window.ytcfg?.get?.("PLAYER_VARS")?.embedded_player_response;
    const text = typeof raw === "string" ? raw : JSON.stringify(raw ?? "");
    // Linkul din titlu duce la canalul care a pus video-ul.
    learn({ videoId: id, channelId: text.match(/"(?:channelId":"|url":"\/channel\/)(UC[A-Za-z0-9_-]{22})"/)?.[1] });
  }

  /** Playerul care merge acum (sau cel al paginii): pagina poate ține și playerul Shorts, și pe cel mare. */
  function activePlayer() {
    const players = ["movie_player", "shorts-player"].map((id) => document.getElementById(id)).filter(Boolean);
    const playing = players.find((player) => player.querySelector("video")?.paused === false);
    const wanted = location.pathname.startsWith("/shorts/") ? "shorts-player" : "movie_player";
    return playing ?? players.find((player) => player.id === wanted) ?? players[0] ?? null;
  }

  function read() {
    const player = activePlayer();
    const ad = Boolean(player?.classList.contains("ad-showing") || player?.classList.contains("ad-interrupting"));
    let current = null;
    try {
      const details = player?.getPlayerResponse?.()?.videoDetails;
      learn(details);
      if (!ad && VIDEO.test(details?.videoId ?? "")) current = details.videoId;
      learn(window.ytInitialPlayerResponse?.videoDetails);
      learnEmbed();
    } catch {
      // Pagina s-a schimbat: fără date, treptele 1–2 refuză.
    }
    return { current, ad, playerId: player?.id ?? null, known };
  }

  /** Numele de pagină (`/@nume`) ale canalelor blocate, din datele rezultatelor. */
  function handles(channelIds) {
    const text = JSON.stringify(listing ?? window.ytInitialData ?? null);
    return channelIds.flatMap((id) => {
      if (!CHANNEL.test(id)) return [];
      const found = text.matchAll(new RegExp(`"browseId":"${id}"[^{}]*?"canonicalBaseUrl":"(/[^"]+)"`, "g"));
      return [...new Set([...found].map((match) => match[1]))];
    });
  }

  const answer = (name, data) => document.dispatchEvent(new CustomEvent(name, { detail: JSON.stringify(data) }));

  document.addEventListener("vatra:player?", () => answer("vatra:player", read()));
  document.addEventListener("vatra:handles?", (event) => answer("vatra:handles", handles(JSON.parse(event.detail))));
  document.addEventListener("yt-navigate-finish", (event) => {
    const response = event.detail?.response;
    learn(response?.playerResponse?.videoDetails);
    listing = response?.response ?? null;
  }, true);
})();
