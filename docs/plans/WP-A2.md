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

Făcut împreună cu WP-A1, pe același branch. Interfețele sunt în `docs/plans/INTERFACES-backend.md`.

**Abateri și decizii:**

- `evaluate()` are semnătura `evaluate(signal, ctx, now, *, auto=False) -> Evaluation`, nu `-> GateResult`: întoarce decizia pură, iar `submit()` construiește `GateResult` după ce scrie în bază. `auto` e un parametru doar cu nume, pentru că nu ține de context.
- **Ordinea regulilor** urmează specificația, cu o verificare 0 înainte (`type` lipsă → `MISSING_FIELD`, necunoscut → `UNKNOWN_TYPE`), fără de care nu se știe ce reguli se aplică:
  - Regula 1 citește doar câmpurile de care are nevoie: `subject_id`, `grant_id`, `grant_version`.
  - Urmează regula 2 (`EXTRA_FIELD` înaintea `MISSING_FIELD`, apoi tipurile → `BAD_VALUE`), regula 3, regulile 4 și 5 (destinatarii) și regulile 6 și 7.
  - Ordinea schimbă doar motivul raportat când pică mai multe reguli; decizia rămâne `REJECT`.
- **Motive în plus:**
  - `BAD_VALUE`: un câmp are tipul sau forma greșită.
  - `DUPLICATE_SIGNAL`: `signal_id` există deja pentru alt titular; nu se scrie în jurnal.
  - Un `grant_version` diferit de versiunea curentă dă `NO_CONSENT`: titularul a schimbat consimțământul între timp.
- `HELP_NOW` cu `auto=True` → `NOT_AUTO_SEND` (regula 7: „Ajutor acum” pleacă doar apăsat de om). `SHIELD_STATUS` despre cineva care nu e minor → `NO_CONSENT` (regulile 5 și 7).
- **Jurnalul:**
  - `fields` conține doar numele de câmpuri cunoscute (`SIGNAL_FIELDS`), în ordine fixă. Un câmp necunoscut, de exemplu `transcript`, nu i se salvează numele, fiindcă un nume de câmp poate purta el însuși conținut; motivul `EXTRA_FIELD` spune ce s-a întâmplat.
  - Fără titular cunoscut sau fără tip cunoscut nu se poate scrie intrarea (cheie străină, enumerare), deci decizia rămâne doar în log.
- **Retrimiterea** aceluiași `signal_id` de către același titular întoarce rezultatul inițial, fără o nouă evaluare și fără o intrare dublă în jurnal (idempotență, punctul 1).
- **`PUT /me/consents`:**
  - Orice schimbare crește `version`, nu doar revocarea, ci și comutarea `auto_send`.
  - Revocarea trece pe `FAILED` livrările încă nevăzute (`PENDING` **și `SENT`**, către acel destinatar, pentru semnalele de acel tip ale titularului), iar rândurile `PUSH` `PENDING` ale lor trec pe `CANCELLED`.
  - `ESCALATE` rămâne: worker-ul verifică din nou consimțământul și duce cererea la următorul om de sprijin.
  - Un consimțământ revocat nu se mai poate reporni sau modifica (409). Corp fără schimbări → 422; consimțământ străin → 404.
- **`family/access.py`:**
  - `GET /inbox` ascunde cererile la care destinatarul nu mai are acces.
  - `GET /incidents/{id}` dă 403 celui care a primit cererea, dar a pierdut accesul, și 404 celui care n-a primit-o niciodată.
  - `HELP_NOW` nu depinde de consimțământ. `SHIELD_STATUS` cere ca cititorul să fie `ADULT` în aceeași familie.
- **`seed/gate_probe.py`** rulează 6 sonde: `EXTRA_FIELD`, `BAD_SITUATION`, `MISSING_FIELD`, `NO_CONSENT` (Ioana → Andrei), `UNKNOWN_TYPE`, `NOT_AUTO_SEND`. Ieșirea e 0 dacă toate dau motivul așteptat.
  - Singura urmă permanentă sunt intrările `REJECT` din jurnal; `UNKNOWN_TYPE` nu are intrare, vezi mai sus.
  - Pentru `NOT_AUTO_SEND`, sonda oprește `auto_send` într-un savepoint pe care îl anulează, apoi readaugă intrarea din jurnal.
- **`family/coordinator.py`** are `choose_helper(candidates) -> str` (primul candidat) și `validate_choice(candidates, chosen)`, pregătit pentru o variantă cu model: o alegere din afara listei se înlocuiește cu regula. Modelul nu se cheamă.
- **`SHIELD_STATUS`**, trimis prin `gate.submit` de ruta scutului (alt agent): livrări către adulții familiei, notificare generică doar la `active=false`, fără incident și fără consimțământ, plus o intrare în jurnalul minorului pentru fiecare adult.

**Verificat efectiv:**

- `python -m seed.gate_probe` dă 6/6 OK. `auto_send` rămâne `true` și versiunea 1, nu apare niciun semnal `sig_probe`.
- `GET /me/journal` la bunica arată respingerile (cu `recipient_name` „Andrei”, câmpurile fără `transcript`, `grant_version` și `reason`) și trimiterile `ALLOW` către Andrei și Ioana. La Ioana apare `NO_CONSENT`.
- Revocarea cu worker-ul oprit: livrarea lui Andrei trece în `FAILED` și `PUSH` în `CANCELLED`; inbox-ul lui Andrei nu mai arată cererea, iar `incidents/{id}` și `accept` îi dau 403.
- După repornirea worker-ului, `ESCALATE` duce cererea la Ioana, iar jurnalul bunicii arată „→ Ioana”. O cerere nouă după revocare pleacă direct la Ioana.
- Scriptul din scratchpad cu `gate.request_help(..., auto=True, request_id="call_x")`, rulat de două ori, dă același incident, un singur rând în `incidents` și `recipient_names=("Andrei",)`. După `PUT auto_send=false`, `request_help(auto=True)` dă `NOT_AUTO_SEND`.
- `SHIELD_STATUS` pentru Andrei dă `ALLOW` către Ioana și apare în inbox-ul ei cu `active=false`; pentru Maria dă `NO_CONSENT`, iar cu un câmp în plus dă `EXTRA_FIELD`.
- Toate cele de mai sus au rulat cu `LLM_ENABLED=false`.

**Neverificat:** jurnalul și ecranul de consimțăminte pe telefonul bunicii, și ruta `POST /shield/status` cap la cap (o scrie alt agent; am verificat doar `gate.submit` direct).
