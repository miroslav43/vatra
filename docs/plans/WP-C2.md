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

**Ce s-a făcut** (în același branch cu WP-C1):
- `ui/consents/ConsentsScreen.kt` și `ConsentCard.kt` (`GET /me/consents`) arată:
  - explicația „Tu alegi ce semnale pleacă despre tine. Conținutul nu pleacă niciodată.”, plus „„Ajutor acum” ajunge mereu la toți oamenii tăi de sprijin.”;
  - câte un card pentru fiecare consimțământ, de forma „Cerere de ajutor → Andrei”;
  - comutatorul „Trimite automat la risc mare”, doar pentru `HELP_REQUEST` (`PUT` cu `auto_send`), cu un rând întreg apăsabil;
  - butonul „Oprește”, care cere confirmare, apoi trimite `PUT` cu `revoked=true`. Un consimțământ oprit arată „Oprit”, fără comenzi;
  - data `expires_at`, dacă există.

  Lista se actualizează imutabil, cu răspunsul serverului.
- `ui/journal/JournalScreen.kt`, `JournalEntryCard.kt` și `JournalTexts.kt`: copia din Room (`VatraDb.journal().observeAll()`) apare imediat. La intrare, `GET /me/journal` o înlocuiește prin `replaceAll`. Fără rețea apare „… Arăt ultima copie de pe telefon.”. Fiecare intrare are:
  - tipul în română și destinatarul („→ nimeni” dacă lipsește);
  - ora locală („azi, 14:05”);
  - „Trimis” (verde) sau „Respins: <motiv>” (roșu);
  - „Ce a aflat: tipul, situația, urgența”, iar la o respingere „Ce ar fi aflat: …”;
  - câmpurile tehnice (coduri, oră, versiunea acordului), separat, cu litere mai mici;
  - un câmp necunoscut între ghilimele, de exemplu „transcript” la EXTRA_FIELD, ca omul să vadă exact ce s-a încercat.
- Motivele în română: NO_CONSENT „fără acordul tău”, EXPIRED, REVOKED, EXTRA_FIELD „conținea date nepermise”, MISSING_FIELD, BAD_SITUATION, NOT_AUTO_SEND, UNKNOWN_TYPE, NO_RECIPIENT; orice alt motiv devine „motiv necunoscut”.
- Intrările în meniu: bunica le are pe ecranul principal, omul de sprijin în inbox; jurnalul și consimțămintele au legături între ele. **Minorul:** intrările stau în `MinorHomeScreen`, care e fișierul WP-C3 (vezi nota 8 din WP-C1).

**Semnături noi:** `ConsentCard(consent, busy, onAutoSendChange, onStop)`, `JournalEntryCard(entry)` și, în `JournalTexts.kt`, `mainFieldLabels`, `technicalFieldLabels`, `rejectionReasonText`, `decisionText`. Etichetele tipurilor de semnal sunt în `ui/theme/Texts.kt` (`signalTypeLabel`). Nu s-au schimbat DAO-uri sau entități: `JournalDao` avea deja tot ce trebuia.

**Abateri:** după „Oprește” nu există „Pornește din nou”, fiindcă nu știm dacă `revoked=false` are efect pe server.

**Verificat efectiv:** `./gradlew assembleDebug lintDebug` → BUILD SUCCESSFUL, lint „No issues found”. Niciun dispozitiv conectat.

**De verificat pe telefon** (după WP-A2):
- Pe telefonul Mariei, „Ce se trimite despre mine” arată două carduri. Comutatorul schimbă `auto_send` (de verificat cu `curl $B/me/consents`). „Oprește” cere confirmare, apoi cardul arată „Oprit”.
- După `seed.gate_probe` și o cerere de ajutor, jurnalul arată „Cerere de ajutor → Andrei · azi, HH:MM · Trimis · Ce a aflat: tipul, situația, urgența”, iar respingerile apar cu motivul în română.
- În mod avion, jurnalul arată ultima copie și mesajul de eroare.
