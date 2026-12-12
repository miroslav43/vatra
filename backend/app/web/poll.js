// Reîmprospătare la interval doar cât fila e vizibilă (document.visibilityState). Fără notificări,
// fără sunete: când fila e ascunsă, pagina nu mai cere nimic (principiul 9).

/**
 * `task` își tratează singur erorile. `start()` rulează imediat, apoi la `intervalMs`;
 * o cerere nouă venită cât una e în curs se face imediat după ea, nu în paralel.
 */
export function createPoller(task, intervalMs) {
  let running = false;
  let inFlight = false;
  let again = false;
  let timer = null;

  const visible = () => document.visibilityState === 'visible';

  function clear() {
    if (timer !== null) {
      clearTimeout(timer);
      timer = null;
    }
  }

  async function run() {
    clear();
    if (!running || !visible()) return;
    if (inFlight) {
      again = true;
      return;
    }
    inFlight = true;
    try {
      await task();
    } finally {
      inFlight = false;
    }
    if (again) {
      again = false;
      run();
    } else if (running && visible()) {
      timer = setTimeout(run, intervalMs);
    }
  }

  function onVisibilityChange() {
    if (visible()) run();
    else clear();
  }

  function start() {
    if (!running) {
      running = true;
      document.addEventListener('visibilitychange', onVisibilityChange);
    }
    run();
  }

  function stop() {
    running = false;
    again = false;
    clear();
    document.removeEventListener('visibilitychange', onVisibilityChange);
  }

  return Object.freeze({ start, stop });
}
