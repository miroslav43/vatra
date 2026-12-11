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

_Aici agentul notează ce lipsește din contracte, ce a rămas de verificat pe telefon și orice abatere._
