# WP-C2 · Consimțăminte și jurnal pe telefon

- **Etapa:** Etapa 2 · Poarta și jurnalul (H6–H9)
- **Val:** 2
- **Banda:** C · Android-core
- **Planul complet:** `docs/plans/00-MASTER.md` (convenții în §2, contracte în §3, promptul în §6)

## Fișiere deținute de bandă

| Bandă | Om | Deține |
| --- | --- | --- |
| **C · Android-core** | Interfețe | `android/` fără `sensors/`: `app`, `core`, `ui/*`, `shield` |

## Pași

(banda C, branch `wp-c2-journal`):


1. `ui/consents/ConsentsScreen.kt`: comutatorul `auto_send` și butonul „Oprește” pentru fiecare tip de semnal și destinatar.
2. `ui/journal/JournalScreen.kt`, cu copia jurnalului în Room: destinatarul, ora, câmpurile trimise, „trimis” sau „respins”.
3. Intrările în meniul fiecăruia dintre cele trei roluri.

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
