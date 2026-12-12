/* Regula de decizie a zonei copilului (docs/plans/WP-K0-copii.md), aceeași ca pe server și pe TV.
   Funcții pure: primesc politica (`KidPolicy`) și răspund, și fără rețea. Merg în service worker,
   în paginile YouTube și în paginile extensiei. */
globalThis.VatraRules = (() => {
  // Paginile pe care le hotărăște youtube.js, nu regula site-urilor (youtu.be doar trimite la ele).
  const YOUTUBE_HOSTS = new Set([
    "youtube.com", "m.youtube.com", "music.youtube.com", "youtube-nocookie.com", "youtube.googleapis.com", "youtu.be",
  ]);
  // YouTube Kids are alt player, pe care paznicul nu-l vede: închis la orice treaptă, chiar dacă e pe o listă.
  const YOUTUBE_KIDS = "youtubekids.com";
  // Pagina de acord pentru cookie-uri: fără ea YouTube nu se deschide deloc.
  const CONSENT_HOSTS = new Set(["consent.youtube.com", "consent.google.com"]);
  // Categoriile pe care nici lista aprobată nu le deschide.
  const ALWAYS_BLOCKED = new Set(["gambling", "adult"]);
  const DOMAIN = /^(?=.{3,253}$)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z][a-z0-9-]{0,61}[a-z0-9]$/;

  const allow = (reason) => ({ allow: true, reason });
  const deny = (reason) => ({ allow: false, reason });
  const hasId = (items, id) => items.some((item) => item.target === id);

  function isPaused(policy, now) {
    return Boolean(policy.paused_until) && Date.parse(policy.paused_until) > now;
  }

  function overLimit(policy, spentSeconds) {
    return policy.daily_minutes !== null && spentSeconds >= policy.daily_minutes * 60;
  }

  /** Pornește video-ul? `channelId` null = nu știm canalul; treptele 1–2 refuză atunci. */
  function decideVideo(policy, videoId, channelId, spentSeconds) {
    const verdict = decideTarget(policy, videoId, channelId);
    if (verdict.allow && overLimit(policy, spentSeconds)) return deny("LIMIT");
    return verdict;
  }

  function decideTarget(policy, videoId, channelId) {
    if (policy.denied_videos.includes(videoId)) return deny("DENIED");                    // 1
    if (hasId(policy.videos, videoId)) return allow("VIDEO");                             // 2
    if (channelId && policy.denied_channels.includes(channelId)) return deny("DENIED");   // 3
    if (channelId && hasId(policy.channels, channelId)) return allow("CHANNEL");          // 4
    if (!channelId && policy.denied_channels.length > 0) return deny("NOT_APPROVED");     // 5: poate fi unul blocat
    return policy.tier >= 3 ? allow("TIER") : deny("NOT_APPROVED");                       // 6
  }

  /** Canalul poate schimba răspunsul? Dacă nu, nu are rost să-l mai așteptăm. */
  function needsChannel(policy, videoId) {
    if (policy.denied_videos.includes(videoId) || hasId(policy.videos, videoId)) return false;
    return policy.tier >= 3 ? policy.denied_channels.length > 0 : policy.channels.length > 0;
  }

  /** Litere mici, fără punct final și fără `www.` (ca ShieldRules.normalize de pe telefon). */
  function normalizeDomain(raw) {
    const name = raw.trim().toLowerCase().replace(/\.+$/, "");
    return name.startsWith("www.") && name.split(".").length > 2 ? name.slice(4) : name;
  }

  /** `a.b.exemplu.ro` → [`a.b.exemplu.ro`, `b.exemplu.ro`, `exemplu.ro`], fără TLD-ul singur. */
  function suffixes(domain) {
    const labels = domain.split(".");
    return labels.slice(0, Math.max(labels.length - 1, 1)).map((_, i) => labels.slice(i).join("."));
  }

  function inList(domain, list) {
    const names = new Set(list.map(normalizeDomain));
    return suffixes(domain).some((name) => names.has(name));
  }

  const isDomain = (domain) => DOMAIN.test(domain);
  const isYouTube = (domain) => YOUTUBE_HOSTS.has(domain);
  const isConsent = (domain) => CONSENT_HOSTS.has(domain);

  /** Se deschide site-ul? `shield` = { blocked, category }, din listele scutului. */
  function decideSite(policy, domain, shield) {
    if (suffixes(domain).includes(YOUTUBE_KIDS)) return deny("YOUTUBE_KIDS");
    if (shield.blocked && ALWAYS_BLOCKED.has(shield.category)) return deny("SHIELD");
    if (inList(domain, policy.sites_denied)) return deny("DENIED");
    if (inList(domain, policy.sites_allowed)) return allow("SITE");
    if (shield.blocked) return deny("SHIELD");
    return policy.tier === 1 ? deny("NOT_APPROVED") : allow("TIER");
  }

  return Object.freeze({
    ALWAYS_BLOCKED, isPaused, overLimit, decideVideo, needsChannel,
    normalizeDomain, suffixes, isDomain, isYouTube, isConsent, decideSite,
  });
})();
