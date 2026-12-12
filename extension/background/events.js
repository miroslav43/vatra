/* Evenimentele copilului (`POST /me/kid/events`): coada din storage, retrimiterea, cardul de ajutor. */

const BATCH = 50;                       // EVENTS_PER_BATCH
const MAX_QUEUE = 3000;                 // câteva zile fără rețea; apoi cad cele mai vechi
const HOUR_MS = 60 * 60 * 1000;
const SAME_SEARCH_MS = 10 * 60 * 1000;

let searchTab = null;                   // fila în care arătăm ajutorul, dacă vine

async function record(event) {
  if (!canRecord()) return;
  S.queue.push({ event_id: crypto.randomUUID(), at: new Date(serverNow()).toISOString(), ...event });
  if (S.queue.length > MAX_QUEUE) S.queue.splice(0, S.queue.length - MAX_QUEUE);
  await save("queue");
  flush();
}

/** SITE și BLOCKED: o dată pe țintă, pe oră. */
async function recordHourly(event) {
  if (!canRecord()) return;
  const now = Date.now();
  const key = `${event.kind}:${event.domain ?? event.video_id}`;
  if (now - (T.seen[key] ?? 0) < HOUR_MS) return;
  T.seen = Object.fromEntries(Object.entries(T.seen).filter(([, at]) => now - at < HOUR_MS));
  T.seen[key] = now;
  await saveSession("seen");
  await record(event);
}

async function recordWatch({ videoId, channelId, seconds }) {
  const whole = Math.min(Math.floor(seconds), 60);
  if (whole < 1) return;
  await record({ kind: "WATCH", seconds: whole, video_id: videoId, ...(channelId && { channel_id: channelId }) });
}

/**
 * Căutarea de pe YouTube (treapta 3) sau de pe un motor de căutare. Aceeași căutare, reîncărcată, filtrată sau
 * răsfoită pe pagina a doua, pleacă o dată. `back`: pagina de rezultate, la care duce „Închide” de pe cardul de ajutor.
 */
async function recordSearch(tabId, rawQuery, back = null) {
  const query = rawQuery.trim().replace(/\s+/g, " ").slice(0, 200);
  if (!query || !canRecord()) return;
  const now = Date.now();
  if (T.lastSearch?.query === query && now - T.lastSearch.at < SAME_SEARCH_MS) return;
  T.lastSearch = { query, at: now, back };
  await saveSession("lastSearch");
  searchTab = tabId;
  await record({ kind: "SEARCH", query });
}

// ------------------------------------------------------------- trimiterea

let flushing = null;

function flush() {
  flushing ??= sendQueue().finally(() => { flushing = null; });
  return flushing;
}

async function sendQueue() {
  let size = BATCH;
  while (S.queue.length && canRecord()) {
    // Serverul refuză orele din viitor: un ceas dat înainte fără rețea nu pierde minutele.
    const now = new Date(serverNow()).toISOString();
    const events = S.queue.slice(0, size).map((event) => (event.at > now ? { ...event, at: now } : event));
    try {
      const result = await api("POST", "/me/kid/events", { events });
      await drop(events);
      if (S.policy) {
        S.policy.minutes_today = result.minutes_today;
        await save("policy");
      }
      if (result.help) await showHelp(searchTab, result.help);
    } catch (error) {
      if (error.status === 422 && size > 1) {
        size = 1;              // un eveniment stricat nu le ține pe loc pe celelalte
      } else if (error.status === 422) {
        await drop(events);
      } else {
        if (error.status === 409) refreshPolicy();   // s-a schimbat informarea: o arătăm din nou
        return;                // rămân în coadă; reluăm la următoarea alarmă
      }
    }
  }
}

async function drop(events) {
  const sent = new Set(events.map((event) => event.event_id));
  S.queue = S.queue.filter((event) => !sent.has(event.event_id));
  await save("queue");
}

// ------------------------------------------------------------- ajutorul

/** Cardul acoperă toată fila în care a căutat copilul; dacă fila nu mai e, deschidem una nouă. */
async function showHelp(tabId, card) {
  const back = T.lastSearch?.back;
  T.help = { ...card, back: /^https:\/\//.test(back ?? "") ? back : null };
  // Întoarsă la rezultate, pagina nu trebuie să trimită din nou aceeași căutare (și să aducă din nou cardul).
  if (!T.help.back) T.lastSearch = null;
  await saveSession("help", "lastSearch");
  const url = page("help");
  try {
    if (tabId === null) throw new Error("fără filă");
    await chrome.tabs.update(tabId, { url, active: true });
  } catch {
    await chrome.tabs.create({ url });
  }
}
