# WP-A1 · Familia, ajutorul și worker-ul

- **Etapa:** Etapa 1 · Familia și cererea de ajutor, fără AI (H2–H6)
- **Val:** 1
- **Banda:** A · Backend-core
- **Planul complet:** `docs/plans/00-MASTER.md` (convenții în §2, contracte în §3, promptul în §6)

## Fișiere deținute de bandă

| Bandă | Om | Deține |
| --- | --- | --- |
| **A · Backend-core** | Reguli și date | `backend/app/{api (fără routes_companion.py), family, gate, worker, shield, main.py, db.py, contracts.py, config.py}`, `backend/seed/seed.py`, `backend/seed/shield/`, `infra/` |

## Pași

(banda A, branch `wp-a1-family`):


1. `api/auth.py` complet: dependența `current_member` actualizează și `last_seen_at`. `api/routes_family.py`: `POST /families`, `POST /families/{id}/invites`, `POST /invites/{code}/accept`, `POST /devices/push-token`.
2. `family/helpers.py`: candidații sunt legăturile active, ordonate după prioritate.
3. `family/incidents.py` cu `open_incident()`, într-o singură tranzacție:
   - în `signals`, `signal_id` este `sig_`+`request_id`; la conflict se întoarce incidentul existent;
   - în `incidents`, starea `HELP_REQUESTED`, atribuit primului om de sprijin;
   - în `deliveries`, o livrare `PENDING`;
   - în `outbox`, un rând `PUSH` pentru fiecare livrare și, pentru `HELP_REQUEST`, un rând `ESCALATE` la `now + ESCALATION_SECONDS`.
4. `gate/submit.py`, versiunea minimă: `HELP_NOW` merge la toți oamenii de sprijin activi, `HELP_REQUEST` merge la cei cu consimțământ activ, decizia se scrie în jurnal, apoi se cheamă `open_incident`. Regulile complete vin în E2.
5. `api/routes_help.py`: `POST /companion/help` primește `HELP_NOW`, sau `HELP_REQUEST` cu `situation`. Ruta este idempotentă prin `request_id`.
6. `api/routes_incidents.py`: `GET /inbox` (marchează livrările ca `DELIVERED`), `accept`, `close` și `GET /incidents/{id}`.
7. `worker/fcm.py`: trimite prin firebase-admin; fără credențiale, doar loghează, iar livrarea rămâne pe polling. `worker/main.py`: o buclă la fiecare secundă, cu `FOR UPDATE SKIP LOCKED`; `PUSH` se reîncearcă de 3 ori; `ESCALATE` trimite cererea următorului om de sprijin dacă incidentul este încă `HELP_REQUESTED`.
8. Primul deploy pe VM, după S2.

## Verificare de mână (a etapei)

(criteriul: cererea ajunge în sub 3 s, merge cu modelul oprit, aceeași cerere nu se dublează):

```bash
B=http://localhost:8000/v1; J='content-type: application/json'
TM=$(curl -s -XPOST $B/invites/MARIA1/accept -H "$J" -d '{}' | jq -r .device_token)
TA=$(curl -s -XPOST $B/invites/ANDREI1/accept -H "$J" -d '{}' | jq -r .device_token)
TI=$(curl -s -XPOST $B/invites/IOANA1/accept -H "$J" -d '{}' | jq -r .device_token)
R=$(uuidgen)
curl -s -XPOST $B/companion/help -H "authorization: Bearer $TM" -H "$J" -d "{\"request_id\":\"$R\",\"kind\":\"HELP_NOW\"}"
curl -s -XPOST $B/companion/help -H "authorization: Bearer $TM" -H "$J" -d "{\"request_id\":\"$R\",\"kind\":\"HELP_NOW\"}"   # același incident_id
curl -s $B/inbox -H "authorization: Bearer $TA"          # cererea apare, fără conținut
# escaladarea: un HELP_REQUEST pe care nimeni nu îl preia 60 s apare în inbox-ul Ioanei
curl -s -XPOST $B/companion/help -H "authorization: Bearer $TM" -H "$J" -d "{\"request_id\":\"$(uuidgen)\",\"kind\":\"HELP_REQUEST\",\"situation\":\"URGENT\"}"
sleep 65; curl -s $B/inbox -H "authorization: Bearer $TI"
```

Pe telefoane:

1. Conectezi ambele telefoane la laptop prin USB și rulezi `adb -s <serial> reverse tcp:8000 tcp:8000` pentru fiecare. Altfel, faci build cu `-Pvatra.baseUrl=https://cluj.solemtrix.ro`.
2. Pe telefonul bunicii introduci `MARIA1`, pe al nepotului `ANDREI1`, iar pe emulator `IOANA1`.
3. Bunica apasă „Ajutor acum”. Contactele apar imediat, iar notificarea ajunge la nepot în sub 3 s (cronometrat).
4. Nepotul apasă „Sun-o acum” și se deschide formarea numărului bunicii. Apoi apasă „E în siguranță”, iar la bunica starea trece prin „preluată” și apoi „închisă”.
5. Repeți cu `LLM_ENABLED=false`: fluxul merge identic, fiindcă nu folosește AI.
6. Pui telefonul bunicii în mod avion și apeși „Ajutor acum”: cererea apare „în așteptare”. Oprești modul avion: cererea pleacă o singură dată (`select count(*) from incidents` crește cu 1).

Aici trec punctele 3 și 8 din lista de verificare.

## Ce trebuie de la echipă

`google-services.json`, contul de serviciu FCM pus pe VM și numerele de telefon ale telefoanelor de demo, pentru contactele locale.

## Ce se taie primul

FCM, înlocuit cu polling cât aplicația e deschisă; escaladarea o arătăm din curl; starea „primită”.

## Estimare

4 h. WP-A1 durează 3 h, WP-C1 4 h.

---

## Note de la agent

Făcut împreună cu WP-A2, pe același branch. Interfețele sunt în `docs/plans/INTERFACES-backend.md`.

**Decizii, documentate aici:**

- `api/auth.py` era deja complet din WP-00a (`last_seen_at` cel mult o dată pe minut), deci a rămas neschimbat.
- `POST /families` nu cere Bearer, fiindcă cine creează familia nu are încă un dispozitiv. Creează familia, primul membru `ADULT` și dispozitivul lui, verifică fusul orar (422 dacă e greșit) și întoarce `AcceptResponse` (201). Nu are limită de cereri: oricine poate crea familii. În demo familia vine din seed.
- `POST /families/{id}/invites` merge doar pentru membrii `ADULT` ai acelei familii. Pentru o familie străină răspunsul e tot 403, ca să nu se afle dacă familia există. Codul are 10 caractere (fără 0/O, 1/I), e de unică folosință și valabil 7 zile. Membrul nou se creează la `accept`, **fără legături de sprijin și fără consimțăminte**: contractul nu are rute pentru ele (lipsă din contract; în demo le dă seed-ul).
- `POST /companion/help`:
  - `HELP_NOW` cu `situation` → 422; `HELP_REQUEST` fără `situation` → 422.
  - Respingerea se scrie în jurnal (commit), nu se deschide niciun incident, iar răspunsul e o eroare cu mesaj în română: **403** pentru `NO_CONSENT`, `REVOKED`, `EXPIRED`, `NOT_AUTO_SEND`; **409** pentru `NO_RECIPIENT` (de exemplu Andrei, care nu are oameni de sprijin) și `DUPLICATE_SIGNAL`; **422** în rest.
  - `urgency` este mereu `high`, ca în interfața `request_help` cerută de banda B.
- `HELP_REQUEST` pleacă doar la **primul** om de sprijin cu consimțământ valid: semnalul are un singur `grant_id`. Escaladarea îl trimite la următorul om de sprijin cu consimțământ valid, după `ESCALATION_SECONDS`, pe un singur nivel. Decizia trece tot prin `gate.evaluate`, se scrie în jurnalul titularului, iar incidentul se reasignează.
- `GET /inbox` întoarce cererile deschise și pe cele închise în ultimele 24 h (cu `state`), cel mult 50, cele mai noi primele. Pentru un `ADULT` adaugă cel mai recent `SHIELD_STATUS` al fiecărui minor. Livrările întoarse trec din `PENDING`/`SENT` în `DELIVERED`.
- `accept`: îl poate face doar un destinatar care are încă acces (titularul primește 403, cine n-a primit cererea 404). Pe o cerere deja `ACCEPTED` răspunde tot `ACCEPTED`, iar pe una închisă dă 409. Cine preia devine `assigned_helper_id`, livrarea lui trece în `ACKNOWLEDGED` și `ESCALATE` se anulează. `close` îl pot face titularul sau un destinatar cu acces; e idempotent.
- Worker-ul, când FCM nu are credențiale sau destinatarul nu are token, trece livrarea în `SENT` și rândul `PUSH` în `DONE`. Așa, starea „trimisă” merge și fără FCM, iar cererea se citește prin polling. La o eroare FCM reîncearcă de 3 ori (după 2, 4 și 8 s), apoi trece rândul pe `FAILED`; livrarea rămâne `PENDING` și o găsește polling-ul. `PUSH` nu mai pleacă dacă livrarea nu mai e `PENDING` (revocată sau deja citită) ori dacă cererea s-a închis. Tokenurile FCM respinse ca neînregistrate se șterg.
- `SHIELD_STATUS` cu `active=true` (scutul a repornit) creează livrarea, dar fără notificare: textul notificării există doar pentru oprire. Principiul 9 cere oricum să nu trimitem notificări care aduc omul înapoi în aplicație.

**Verificat efectiv** (postgres:16 în Docker, API pe :8101, worker, `LLM_ENABLED=false`, `ESCALATION_SECONDS=10`, `seed --reset`):

- `accept` pe cele trei coduri întoarce trei tokenuri.
- `HELP_NOW` trimis de două ori cu același `request_id` dă același `incident_id`.
- Inbox-ul lui Andrei și al Ioanei arată `HELP_NOW` fără conținut.
- Un `HELP_REQUEST` nepreluat apare după 10 s în inbox-ul Ioanei, iar la bunica `helper_name` devine „Ioana”.
- `accept` și apoi `close` funcționează. Bunica vede pe rând `PENDING` → `DELIVERED` → `ACKNOWLEDGED` și `HELP_REQUESTED` → `ACCEPTED` → `CLOSED`.
- Codurile de eroare se potrivesc: 403 (bunica dă `accept`), 409 (`accept` după închidere), 404, 401, 422 (validări), 409 (`HELP_NOW` de la Andrei).
- Preluarea imediată anulează `ESCALATE`.
- `POST /families` dă 201, iar un fus orar greșit dă 422. O invitație nouă dă 201, primul `accept` 200, al doilea 410. Invitațiile cerute de un minor sau de un adult din altă familie dau 403.
- Logul worker-ului arată `worker.fcm_disabled fără credențiale`, iar livrarea trece în `SENT`.
- Logurile nu conțin conținut.

**Neverificat:** FCM real (nu avem cont de serviciu; codul de trimitere `send_each_for_multicast` n-a rulat niciodată), telefoanele (pașii 1–6), cronometrarea sub 3 s pe telefon și deploy-ul pe VM (pasul 8).
