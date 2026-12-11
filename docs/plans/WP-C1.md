# WP-C1 · Onboarding, ecranul bunicii, ecranul omului de sprijin, coada

- **Etapa:** Etapa 1 · Familia și cererea de ajutor, fără AI (H2–H6)
- **Val:** 1
- **Banda:** C · Android-core
- **Planul complet:** `docs/plans/00-MASTER.md` (convenții în §2, contracte în §3, promptul în §6)

## Fișiere deținute de bandă

| Bandă | Om | Deține |
| --- | --- | --- |
| **C · Android-core** | Interfețe | `android/` fără `sensors/`: `app`, `core`, `ui/*`, `shield` |

## Pași

(banda C, branch `wp-c1-ui`):


1. `app/onboarding/OnboardingScreen.kt`: codul de invitație → `accept` → `Session` (token, membru, oameni de sprijin). Cere permisiunea de notificări. Salvează local numerele de telefon ale contactelor de încredere.
2. `core/push/VatraMessagingService.kt`: un token nou → `POST /devices/push-token`; un mesaj primit → notificarea generică.
3. `core/queue/HelpQueue.kt` și `HelpSendWorker.kt`: un `OutboxItem` în Room, cu `request_id` UUID; WorkManager trimite când există rețea. Stările se citesc prin `GET /incidents/{id}`: în așteptare, trimisă, primită, preluată.
4. `ui/elder/ElderHome.kt` și `ui/elder/HelpNowScreen.kt`: „Ajutor acum” arată imediat contactele cu apel direct (`ACTION_DIAL`), apoi pune cererea în coadă.
5. `ui/helper/InboxScreen.kt` (polling la 3 s cât ecranul e deschis, plus reîmprospătare la notificare) și `ui/helper/RequestScreen.kt`: „Sun-o acum” face `accept` și `ACTION_DIAL`; „E în siguranță” face `close`.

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
