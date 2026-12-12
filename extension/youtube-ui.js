/* Ce se vede din pagina YouTube: adresa pe înțelesul nostru, ascunderea, bara, mesajul din iframe. */
globalThis.VatraYouTubeUi = (() => {
  const VIDEO = /^[A-Za-z0-9_-]{11}$/;
  // Au 11 litere, dar nu sunt video-uri: liste și transmisiuni pornite din iframe.
  const NOT_VIDEOS = new Set(["videoseries", "live_stream"]);
  const TILES = [
    "ytd-video-renderer", "ytd-rich-item-renderer", "ytd-compact-video-renderer", "ytd-grid-video-renderer",
    "ytd-channel-renderer", "ytd-playlist-video-renderer", "ytd-reel-item-renderer", "yt-lockup-view-model",
    "ytm-shorts-lockup-view-model", "ytm-video-with-context-renderer", "ytm-compact-channel-renderer",
    "ytmusic-responsive-list-item-renderer", "ytmusic-two-row-item-renderer",
  ].join(",");

  const videoIdOf = (raw) => (VIDEO.test(raw ?? "") && !NOT_VIDEOS.has(raw) ? raw : null);

  /** @returns {{page: "video"|"shorts"|"embed"|"search"|"other", videoId: string|null, query?: string}} */
  function route(url = location) {
    const params = new URLSearchParams(url.search);
    const [, first, second] = url.pathname.split("/");
    if (first === "watch") {
      const videoId = videoIdOf(params.get("v"));
      return { page: videoId ? "video" : "other", videoId };
    }
    if (first === "live" && videoIdOf(second)) return { page: "video", videoId: second };
    if (first === "shorts" && videoIdOf(second)) return { page: "shorts", videoId: second };
    if (["embed", "v", "e"].includes(first)) return { page: "embed", videoId: videoIdOf(second) };
    const query = first === "results" ? params.get("search_query") : first === "search" ? params.get("q") : null;
    return query ? { page: "search", videoId: null, query } : { page: "other", videoId: null };
  }

  const hide = () => document.documentElement?.removeAttribute("data-vatra");

  /** @param mode „full”: toată pagina; „player”: doar playerul și bara noastră. */
  function show(mode, onBack) {
    const html = document.documentElement;
    if (!html) return;
    if (html.getAttribute("data-vatra") !== mode) html.setAttribute("data-vatra", mode);
    if (mode === "player" && !document.getElementById("vatra-bar")) {
      const bar = document.createElement("div");
      bar.id = "vatra-bar";
      bar.append(button("‹ Video-urile mele", onBack));
      html.append(bar);
    }
  }

  function button(text, onClick) {
    const node = document.createElement("button");
    node.type = "button";
    node.textContent = text;
    node.addEventListener("click", onClick);
    return node;
  }

  /** Într-un iframe de pe alt site nu putem schimba pagina: scoatem playerul și punem un mesaj. */
  function note(text, action) {
    document.body?.replaceChildren();
    let box = document.getElementById("vatra-note");
    if (box?.dataset.text === text) return;
    box?.remove();
    box = document.createElement("div");
    box.id = "vatra-note";
    box.dataset.text = text;
    const line = document.createElement("p");
    line.textContent = text;
    box.append(line);
    if (action) box.append(button(action.label, action.run));
    document.documentElement?.append(box);
  }

  /** Treapta 3: ce a blocat părintele nu apare nici în rezultate. `paths`: adresele canalelor. */
  function hideTiles(videoIds, paths) {
    const links = [
      ...videoIds.flatMap((id) => [`a[href*="=${id}"]`, `a[href*="/shorts/${id}"]`]),
      ...paths.map((path) => `a[href="${CSS.escape(path)}"]`),
    ];
    const css = links.length ? `:is(${TILES}):has(${links.join(",")}){display:none!important}` : "";
    let style = document.getElementById("vatra-hidden");
    if (!style) {
      if (!css) return;
      style = document.createElement("style");
      style.id = "vatra-hidden";
      document.documentElement.append(style);
    }
    if (style.textContent !== css) style.textContent = css;
  }

  return Object.freeze({ route, hide, show, note, hideTiles });
})();
