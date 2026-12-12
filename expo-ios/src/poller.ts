// Reîmprospătare la interval doar cât aplicația e în prim-plan (portat din backend/app/web/poll.js,
// cu AppState în loc de document.visibilityState). În fundal nu se cere nimic (principiul 9).

import { useEffect, useRef } from 'react';
import { AppState } from 'react-native';
import type { AppStateStatus } from 'react-native';

export interface Poller {
  start(): void;
  stop(): void;
  /** O citire acum (de exemplu după o acțiune), fără să pornească una în paralel. */
  refresh(): void;
}

const isForeground = (state: string | null | undefined) => state === 'active';

/**
 * `task` își tratează singur erorile. `start()` rulează imediat, apoi la `intervalMs`;
 * o cerere nouă venită cât una e în curs se face imediat după ea, nu în paralel.
 */
export function createPoller(task: () => Promise<void>, intervalMs: number): Poller {
  let running = false;
  let inFlight = false;
  let again = false;
  let timer: ReturnType<typeof setTimeout> | null = null;
  let subscription: { remove(): void } | null = null;

  function clear() {
    if (timer !== null) {
      clearTimeout(timer);
      timer = null;
    }
  }

  async function run(): Promise<void> {
    clear();
    if (!running || !isForeground(AppState.currentState)) return;
    if (inFlight) {
      again = true;
      return;
    }
    inFlight = true;
    try {
      await task();
    } catch {
      // `task` își arată singur erorile; aici doar nu lăsăm bucla să se oprească.
    } finally {
      inFlight = false;
    }
    if (again) {
      again = false;
      void run();
    } else if (running && isForeground(AppState.currentState)) {
      timer = setTimeout(() => void run(), intervalMs);
    }
  }

  function onAppStateChange(state: AppStateStatus) {
    if (isForeground(state)) void run();
    else clear();
  }

  return Object.freeze({
    start() {
      if (!running) {
        running = true;
        subscription = AppState.addEventListener('change', onAppStateChange);
      }
      void run();
    },
    stop() {
      running = false;
      again = false;
      clear();
      subscription?.remove();
      subscription = null;
    },
    refresh() {
      void run();
    },
  });
}

/** Poller-ul legat de un ecran: pornește cât `enabled` e adevărat și se oprește la ieșire. */
export function usePoller(task: () => Promise<void>, intervalMs: number, enabled: boolean): Poller {
  const taskRef = useRef(task);
  taskRef.current = task;
  const pollerRef = useRef<Poller | null>(null);
  if (pollerRef.current === null) {
    pollerRef.current = createPoller(() => taskRef.current(), intervalMs);
  }
  const poller = pollerRef.current;

  useEffect(() => {
    if (!enabled) return undefined;
    poller.start();
    return () => poller.stop();
  }, [enabled, poller]);

  return poller;
}
