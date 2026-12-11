# WP-A2 · Poarta de consimțământ

- **Etapa:** Etapa 2 · Poarta și jurnalul (H6–H9)
- **Val:** 2
- **Banda:** A · Backend-core
- **Planul complet:** `docs/plans/00-MASTER.md` (convenții în §2, contracte în §3, promptul în §6)

## Fișiere deținute de bandă

| Bandă | Om | Deține |
| --- | --- | --- |
| **A · Backend-core** | Reguli și date | `backend/app/{api (fără routes_companion.py), family, gate, worker, shield, main.py, db.py, contracts.py, config.py}`, `backend/seed/seed.py`, `backend/seed/shield/`, `infra/` |

## Pași

(banda A, branch `wp-a2-gate`):


1. `gate/evaluate.py`: o funcție pură, fără model și fără rețea, `evaluate(signal: dict, ctx, now) -> GateResult`. Aplică regulile 1–10 din specificație, în ordine. Motivele de respingere sunt: `NO_CONSENT`, `EXPIRED`, `REVOKED`, `EXTRA_FIELD`, `MISSING_FIELD`, `BAD_SITUATION`, `NOT_AUTO_SEND`, `UNKNOWN_TYPE`, `NO_RECIPIENT`.
2. `gate/context.py`: încarcă din zona familiei doar consimțămintele, legăturile și rolurile.
3. `gate/submit.py`, versiunea completă:
   - evaluează semnalul;
   - scrie jurnalul: o intrare pentru fiecare destinatar și o intrare pentru fiecare respingere;
   - pentru `HELP_*` cheamă `open_incident`, iar pentru `SHIELD_STATUS` face doar livrări și notificări către membrii `ADULT`;
   - un semnal pornit automat trece doar dacă titularul are `auto_send` în consimțământ.
4. `family/access.py`: verifică din nou consimțământul la fiecare citire. O folosesc `/inbox` și `/incidents/{id}`.
5. `api/routes_me.py`: `GET` și `PUT /me/consents`. Revocarea setează `revoked_at`, crește `version` și trece pe `FAILED` livrările `PENDING` și rândurile din outbox ale acelui consimțământ. Tot aici, `GET /me/journal`.
6. `seed/gate_probe.py`: trimite direct prin poartă semnale greșite (un câmp `transcript`, `situation` cu text liber, un semnal fără consimțământ, un semnal automat fără `auto_send`) și afișează decizia pentru fiecare.

## Verificare de mână (a etapei)

(criteriul: un câmp în plus este respins și apare în jurnal; fără consimțământ, semnalul nu ajunge):

```bash
docker compose exec api python -m seed.gate_probe
# EXTRA_FIELD → REJECT · BAD_SITUATION → REJECT · NO_CONSENT → REJECT · NOT_AUTO_SEND → REJECT
curl -s $B/me/journal -H "authorization: Bearer $TM" | jq   # respingerile apar, fără conținut
# punctul 4: revocarea cât timp o livrare așteaptă
docker compose stop worker
curl -s -XPOST $B/companion/help -H "authorization: Bearer $TM" -H "$J" -d "{\"request_id\":\"$(uuidgen)\",\"kind\":\"HELP_REQUEST\",\"situation\":\"URGENT\"}"
curl -s -XPUT $B/me/consents -H "authorization: Bearer $TM" -H "$J" -d '{"grant_id":"grt_maria_andrei","revoked":true}'
docker compose start worker
curl -s $B/inbox -H "authorization: Bearer $TA"             # gol; livrarea este FAILED
curl -s $B/incidents/<id> -H "authorization: Bearer $TA"    # 403
```

Pe telefonul bunicii, jurnalul arată „Cerere de ajutor → Andrei · ora · tip, situație, urgență”, fără conținut. Ecranul de consimțăminte schimbă `auto_send`.

Aici trec punctele 4, 5 și 12.

## Ce trebuie de la echipă

nimic. Decizia `auto_send` e deja luată.

## Ce se taie primul

copia jurnalului în Room (jurnalul se citește direct de pe server); în ecranul de consimțăminte rămâne doar „Oprește”.

## Estimare

2,5 h.

---

## Note de la agent

_Aici agentul notează ce lipsește din contracte, ce a rămas de verificat pe telefon și orice abatere._
