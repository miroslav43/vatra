// Trimiterea cererilor din coada locală (ca core/queue/HelpQueue.kt + HelpSendWorker.kt pe Android):
// `POST /companion/help`, idempotent prin `request_id`. Pleacă la punere, când revine rețeaua (expo-network),
// când aplicația revine în prim-plan și la reîncercări, dar niciodată două trimiteri deodată.
// În Expo Go nu există lucru în fundal: cererea pleacă doar cât aplicația e deschisă.
//
// - 2xx cu ALLOW → SENT + incidentul; 2xx cu REJECT → FAILED;
// - 4xx, în afară de 408 și 429 → FAILED, cu mesajul serverului (n-ar trece nici la reîncercare);
// - fără rețea → rămâne PENDING până revine rețeaua; 408, 429, 5xx → reîncercare, cel mult 30 de ori.

import { AppState } from 'react-native';
import * as Network from 'expo-network';

import { messageOf, statusOf } from './api/client';
import { requestHelp } from './api/vatra';
import { loadQueue, saveQueue } from './storage/queueStore';
import type { QueuedHelp } from './storage/queueStore';

const RETRY_MS = 15000;
const MAX_ATTEMPTS = 30;
const REQUEST_ID = /^[A-Za-z0-9_-]{8,64}$/;
const GATE_REJECTED = 'Cererea nu a trecut de verificare. Sună direct pe cineva.';
const GAVE_UP = 'Nu am putut trimite cererea. Sună direct pe cineva.';

type Listener = (items: readonly QueuedHelp[]) => void;

let items: QueuedHelp[] = [];
let loaded: Promise<void> | null = null;
let token: string | null = null;
let onUnauthorized: (() => void) | null = null;
let sending = false;
let again = false;
let retryTimer: ReturnType<typeof setTimeout> | null = null;
let subscriptions: { remove(): void }[] = [];
const listeners = new Set<Listener>();

function ensureLoaded(): Promise<void> {
  loaded ??= loadQueue().then((saved) => {
    items = saved;
  });
  return loaded;
}

function publish() {
  const snapshot = [...items];
  listeners.forEach((listener) => listener(snapshot));
}

async function update(requestId: string, changes: Partial<QueuedHelp>) {
  items = items.map((item) => (item.requestId === requestId ? { ...item, ...changes } : item));
  publish();
  await saveQueue(items).catch(() => undefined);
}

function scheduleRetry() {
  if (retryTimer !== null) clearTimeout(retryTimer);
  retryTimer = null;
  if (token && items.some((item) => item.status === 'PENDING')) {
    retryTimer = setTimeout(() => void flush(), RETRY_MS);
  }
}

/** Trimite, pe rând, toate cererile în așteptare. */
async function flush(): Promise<void> {
  await ensureLoaded();
  if (!token || AppState.currentState !== 'active') return;
  if (sending) {
    again = true;
    return;
  }
  sending = true;
  try {
    for (const item of items.filter((entry) => entry.status === 'PENDING')) {
      const current = token;
      if (!current) break;
      try {
        const result = await requestHelp(current, item.requestId, item.kind, item.situation);
        await update(item.requestId, result.allowed
          ? { status: 'SENT', incidentId: result.incidentId, failure: null }
          : { status: 'FAILED', failure: GATE_REJECTED });
      } catch (error) {
        const status = statusOf(error) ?? 0;
        if (status === 401) {
          onUnauthorized?.();
          break;
        }
        if (status === 0) break; // fără rețea: așteptăm să revină
        if (status === 408 || status === 429 || status >= 500) {
          const attempts = item.attempts + 1;
          await update(item.requestId, attempts >= MAX_ATTEMPTS ? { status: 'FAILED', attempts, failure: GAVE_UP } : { attempts });
        } else {
          await update(item.requestId, { status: 'FAILED', failure: messageOf(error) });
        }
      }
    }
  } finally {
    sending = false;
  }
  if (again) {
    again = false;
    await flush();
    return;
  }
  scheduleRetry();
}

/** Pornește trimiterea pentru sesiunea curentă (bunica): rețea, prim-plan, reîncercări. */
export function startHelpQueue(sessionToken: string, unauthorized: () => void): void {
  stopHelpQueue();
  token = sessionToken;
  onUnauthorized = unauthorized;
  subscriptions = [
    Network.addNetworkStateListener((state) => {
      if (state.isConnected && state.isInternetReachable !== false) void flush();
    }),
    AppState.addEventListener('change', (state) => {
      if (state === 'active') void flush();
    }),
  ];
  void flush();
}

export function stopHelpQueue(): void {
  token = null;
  onUnauthorized = null;
  subscriptions.forEach((subscription) => subscription.remove());
  subscriptions = [];
  if (retryTimer !== null) clearTimeout(retryTimer);
  retryTimer = null;
}

/** După „Ieși”: coada din memorie se golește (cea de pe disc o șterge `clearAll`). */
export function resetHelpQueue(): void {
  stopHelpQueue();
  items = [];
  loaded = Promise.resolve();
  publish();
}

/**
 * Pune cererea în coadă și încearcă imediat. Același `requestId` pus de două ori rămâne o singură cerere
 * (aici și pe server). Aruncă doar dacă cererea nu poate fi scrisă pe telefon.
 */
export async function enqueueHelp(
  kind: 'HELP_NOW' | 'HELP_REQUEST',
  situation: string | null,
  requestId: string,
): Promise<void> {
  if (!REQUEST_ID.test(requestId)) throw new Error('request_id');
  if (kind === 'HELP_REQUEST' && !situation) throw new Error('situation');
  await ensureLoaded();
  if (!items.some((item) => item.requestId === requestId)) {
    items = [...items, {
      requestId, kind, situation, status: 'PENDING', incidentId: null, attempts: 0, failure: null, createdAt: Date.now(),
    }];
    await saveQueue(items);
    publish();
  }
  void flush();
}

/** Urmărește coada; primește imediat starea de acum. */
export function subscribeHelpQueue(listener: Listener): () => void {
  listeners.add(listener);
  void ensureLoaded().then(() => listener([...items]));
  return () => {
    listeners.delete(listener);
  };
}
