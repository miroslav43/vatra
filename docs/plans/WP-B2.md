# WP-B2 · Transcrierea și lanțul pentru apel

- **Etapa:** Etapa 4 · Apelul în timp real, F1 (H8–H16)
- **Val:** 3
- **Banda:** B · Agenți
- **Planul complet:** `docs/plans/00-MASTER.md` (convenții în §2, contracte în §3, promptul în §6)

## Fișiere deținute de bandă

| Bandă | Om | Deține |
| --- | --- | --- |
| **B · Agenți** | Agenți + Poveste | `backend/app/{companions, stt, llm.py}`, `backend/app/api/routes_companion.py`, `backend/seed/{scenarios,dnsc}/`, `backend/scripts/` |

## Pași

(banda B, branch `wp-b2-call`):


1. `stt/client.py`: `make_stt()` alege implementarea după `STT_PROVIDER`. `FakeSTT` redă `seed/scenarios/calls/<scenariu>.json` (`[{t, speaker, text}]`) cu timpii reali și acceptă cadrele text `segment`.
2. `companions/calls.py`: agentul Apeluri, care primește ultimele 6 segmente, cu vorbitorul.
3. `companions/call_session.py`, pentru fiecare segment:
   - segmentul intră în memorie, apoi trece prin Triaj → (Apeluri ∥ Verificator) → Judecător → praguri (două tipare diferite în același apel înseamnă avertizare fermă) → Explicator → `warning`;
   - la risc mare cu `auto_send`, se creează un semnal `HELP_REQUEST` (`POSSIBLE_BANK_FRAUD` sau `POSSIBLE_IMPERSONATION`), care trece prin `gate.submit`, și pleacă `help_sent`; altfel pleacă `help_offer`;
   - se trimite o singură avertizare pentru fiecare nivel de risc.
4. WebSocket-ul `/companion/call`, în `routes_companion.py`:
   - autentificare și un registru de conexiuni pentru fiecare membru (avertizarea ajunge la toate conexiunile bunicii);
   - mesajele `call_started`, `app_foreground` și `call_ended`;
   - memoria incidentului se șterge la final.
5. `scripts/fake_call.py`: un client WebSocket de terminal, ca lanțul să poată fi verificat fără telefon.
6. `scripts/laptop_listener.py` (rezerva din specificație): microfonul laptopului → WebSocket, cu al doilea dispozitiv al bunicii. Telefonul ei stă conectat cu `{"type":"listen"}`. Are fișierul lui de dependențe, `scripts/requirements-laptop.txt`.
7. **WP-B2b**, după decizia STT de la H8: clientul real pentru serviciul ales, în spatele aceleiași funcții `make_stt()`.

## Verificare de mână (a etapei)

(criteriul: apelul regizat produce avertizarea în sub 15 s și cererea la nepot; un apel obișnuit nu produce nimic):

```bash
python -m scripts.fake_call --token $TM --scenario bank_fraud   # warning, apoi help_sent
python -m scripts.fake_call --token $TM --scenario bank_legit   # nimic (punctul 7)
```

Pe telefoane:

1. Un coleg o sună pe bunica de pe un număr care nu este în agendă. Bunica răspunde și pune apelul pe difuzor.
2. Colegul citește scenariul `seed/scenarios/calls/bank_fraud.md`.
3. În sub 15 s de la replica „mutați banii într-un cont sigur”, pe ecranul bunicii apare „Nu da niciun cod. Îl sun pe Andrei.”, iar Andrei primește notificarea (cronometrat).
4. Colegul citește scenariul legitim: nu apare nimic.
5. După ce închideți, logul serverului arată că memoria incidentului s-a șters, fără să conțină conținut.

## Ce trebuie de la echipă

rezultatul S1, decizia STT și cheia până la H8, scenariul apelului de pe scenă și cine îl joacă.

## Ce se taie primul

- `sensor-context` (`CallScreening` și `APP_FOREGROUND`); rămâne butonul „Ascultă apelul”.
- STT-ul real; rămâne `FakeSTT` la sunetul real, spus deschis juriului.
- Overlay-ul; rămâne ecranul bunicii, deschis din notificare.

## Estimare

WP-B2 durează 4 h, plus 2 h pentru WP-B2b; WP-D2 durează 6 h. La H12, fără sunet stabil, trecem pe planul de rezervă (§7).

---

## Note de la agent

_Aici agentul notează ce lipsește din contracte, ce a rămas de verificat pe telefon și orice abatere._
