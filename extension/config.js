/* Adresa serverului Vatra: singurul loc în care se schimbă.
   Pe serverul public: "https://cluj.solemtrix.ro" (e deja în host_permissions din manifest.json). */
const VATRA_SERVER = "http://localhost:9340";

globalThis.VATRA_CONFIG = Object.freeze({
  server: VATRA_SERVER,
  api: `${VATRA_SERVER}/v1`,
  timeoutMs: 15000,
});
