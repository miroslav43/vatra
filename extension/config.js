/* Adresa serverului Vatra: singurul loc în care se schimbă. O altă adresă trebuie pusă și în host_permissions
   din manifest.json (http://localhost e deja acolo, pentru un server pornit local). */
const VATRA_SERVER = "https://cluj.solemtrix.ro";

globalThis.VATRA_CONFIG = Object.freeze({
  server: VATRA_SERVER,
  api: `${VATRA_SERVER}/v1`,
  timeoutMs: 15000,
  askTimeoutMs: 25000,     // „Cer voie”: serverul poate răspunde și după vreo 12 s; Chrome renunță la 30 s
});
