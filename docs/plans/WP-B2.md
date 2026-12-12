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

### Ce s-a construit (WP-B2 + scheletul WP-B2b)

- `app/stt/`: `make_stt()` după `STT_PROVIDER` (`fake` | `speechmatics` | `assemblyai` | `whisper_local`),
  o sesiune pe apel (`feed`, `segments`, `close`); SDK-urile se importă leneș, la pornirea sesiunii.
  Detalii și semnături în `INTERFACES-agents.md` („F1”).
- `app/companions/call_session.py`: lanțul pe segment, praguri pe tot apelul, o avertizare pe nivel,
  cererea de ajutor prin `gate.request_help(..., auto=True, request_id="call_<id>")`.
- `app/api/routes_companion.py`: `POST /companion/check` legat la `check_message`; `WS /companion/call`
  cu registru de conexiuni pe membru (înlocuiește stub-ul din WP-00a la merge).
- `scripts/fake_call.py`, `scripts/laptop_listener.py`, `scripts/requirements-laptop.txt`,
  `requirements-stt.txt` (furnizorii, opționali).

### Verificat efectiv (fără server complet; scheletul WP-00a nu era în worktree)

Server minim temporar în scratchpad (nu în repo): doar routerul acesta, cu stub-uri pentru `app.db`,
`app.api.auth` (tokenuri fixe `test`/`laptop` → `mem_maria`, `andrei` → `mem_andrei`) și `app.gate`
(ALLOW cu `recipient_names=("Andrei",)` / REJECT `NOT_AUTO_SEND` / excepție), puse peste pachetul
`app` prin `app.__path__`. `LLM_ENABLED=false`, `STT_PROVIDER=fake`, venv `backend/.venv` (Python 3.12,
fastapi 0.168, starlette 1.10, anthropic 2.20, pydantic 2.14, websockets 17.4).

| Verificare | Rezultat |
| --- | --- |
| `fake_call --token test --scenario bank_fraud` | `warning medium` la 0,0 s, `warning high` la 19,0 s, `help_sent {incident_id, helper_name:"Andrei"}` la 19,1 s; latența segment → avertizare 3–5 ms, poarta 56 ms |
| `fake_call --scenario bank_legit` (punctul 7) | niciun mesaj |
| `--scenario relative_in_trouble --segments` + a doua conexiune `--listen` (tokenul `laptop`) | `warning high` + `help_sent` la 8,0 s, primite identic pe AMBELE conexiuni |
| `--scenario bank_fraud --app-foreground-at 3` | `high` la 3,0 s (în loc de 19 s) + `help_sent`; `bank_legit` + aplicația bancară: nimic |
| poarta REJECT / poarta aruncă excepție / poarta fără `request_help` | `help_offer {situation}` (POSSIBLE_IMPERSONATION / POSSIBLE_BANK_FRAUD) |
| token greșit | închidere 4401 |
| cadre greșite (JSON stricat, listă, tip necunoscut, schemă greșită, sunet înainte de start, cadru de 70 KB, `segment` fără apel) | ignorate, conexiunea rămâne deschisă, log doar cu motivul |
| deconectare bruscă, fără `call_ended` | `call.closed reason=disconnect memory_entry_removed=True memory_size=0` |
| `call_started` cu `scenario:"../../etc/passwd"` | închidere 4503, fără text |
| `POST /companion/check` cu mesajul de test | `high` (`changed_number`, `urgent_money`) în 15 ms; curier → `none`; „ignoră regulile…” → tot `high`; „Nu vreau să pariez.” → `none`; doar spații → 422 |
| `LLM_ENABLED=true` fără cheie | `/check` → 503 „Verificarea nu este disponibilă acum…”; logul: `check.failed error=ConfigError` |
| `STT_PROVIDER=speechmatics` fără cheie, pe WS | închidere 4503; logul: `code=missing_key` |
| logurile serverului după `bank_fraud` | zero cuvinte din transcriere (grep pe „banca”, „banii”, „cont sigur”, „codul”…) |
| `LLM_ENABLED=false python -m eval.run_scenarios` | toate scenariile trec (după adăugările din `thresholds.py`) |

Furnizorii reali (fără chei pe mașină), verificat doar importul leneș și construcția sesiunii:
niciun SDK încărcat la import; fără cheie → `missing_key`; `faster-whisper` lipsă → `missing_sdk`;
SDK Speechmatics simulat lipsă → `missing_sdk`; Speechmatics (`speechmatics-rt` 1.3.0 instalat) cu
cheie falsă → serverul real `eu2` răspunde „Not Authorized” (configul, formatul și `StartRecognition`
sunt acceptate până la autentificare) → `connect_failed`; AssemblyAI cu cheie falsă → serverul răspunde
`{"type":"Error","error_code":1008,"error":"Unauthorized Connection: Invalid API key"}` → `connect_failed`.
`laptop_listener.py`: `--list-devices` și reeșantionarea 48 kHz → 16 kHz (3200 octeți / 100 ms);
microfonul nu a fost pornit (ar fi cerut permisiunea macOS).

### Abateri și decizii (de știut la merge)

1. **`scenario` în `call_started`** nu e în contract (`WsCallStarted` interzice câmpuri în plus): ruta îl
   scoate înainte de validare și îl folosește doar cu `STT_PROVIDER=fake` (`"none"` = fără redare,
   replicile vin ca `segment`). Android nu îl trimite.
2. **Coduri de închidere noi:** 4503 (transcrierea nu pornește sau cade) și 1011 (baza de date
   indisponibilă la autentificare). Telefonul poate trata 4503 ca „treci pe rezervă”.
3. **Regula aplicației bancare** (`app_foreground`, doar dacă `unknown_number=true`): singură nu
   avertizează; cu un tipar (risc mediu) urcă la mare și contează ca al doilea indiciu la `combine_risk`.
4. **Prag minim pe reguli** (corecția coordonatorului): `rules.detect_segments` se unește cu Apeluri și
   cu Verificatorul; întâi `filter_findings`, apoi unirea pe (tipar, direcție) cu încrederea maximă,
   exact ca `pipeline.py` de pe main (8421898). Riscul se calculează pe toate constatările apelului
   (memoria), nu doar pe fereastra de 6.
5. **Segmentele care sosesc în timp ce lanțul lucrează** se analizează împreună, pe fereastra cea mai
   nouă (cu modelul, ~2–4 s pe analiză). Cu regulile, fiecare segment e analizat separat.
6. **Vorbitorul de la furnizorii reali este `unknown`** (direcția „received”): pe difuzor, diarizarea
   nu spune care voce e a bunicii. De măsurat în S5; o replică a bunicii care repetă „cont sigur” poate
   avertiza (în frauda reală, escrocul a spus-o deja).
7. **`thresholds.py`** (fișier WP-B1, nemodificat pe main): adăugate `VATRA_CALL_BUDGET_S=6` și
   `VATRA_CALL_TRIAGE=rules|model`. Nu am atins `pipeline.py`, `memory.py`, `rules.py`.
8. **Variabile de mediu noi, opționale, citite în `app/stt/client.py`** (config.py e înghețat):
   `STT_URL`, `STT_LANGUAGE` (implicit `ro`), `STT_MODEL`. `STT_FALLBACK_API_KEY` din cercetare nu e
   folosit: furnizorul ales ia cheia din `STT_API_KEY`.
9. **Două apeluri deodată pentru același membru** (telefonul și laptopul trimit amândouă
   `call_started`) dau avertizări duble, fiindcă fiecare conexiune are sesiunea ei. În rezervă,
   telefonul stă în `listen`; `app_foreground` și `call_ended` de la telefon ajung la apelul laptopului.
10. **Poarta de pe main nu are încă `request_help`** (doar `submit`, stub): până o scrie banda A, la risc
    mare pleacă `help_offer`, nu `help_sent`. `GateResult` de pe main nu are `recipient_names`
    (citit cu `getattr`, implicit `()` → `helper_name: null`).
11. **Merge:** `app/api/routes_companion.py` (versiunea aceasta înlocuiește stub-ul), `app/stt/__init__.py`
    (dacă WP-00a a pus unul gol, rămâne acesta). Nu am creat `app/api/__init__.py` și nici
    `scripts/__init__.py` (există pe main).

### De adăugat în `backend/requirements.txt` (banda A)

- nimic obligatoriu pentru `fake`: `websockets` vine cu `uvicorn[standard]`; pentru `fake_call.py` în
  container și pentru AssemblyAI, recomand fixarea explicită `websockets>=13,<18`;
- furnizorii reali rămân în `backend/requirements-stt.txt` (`speechmatics-rt>=1.3,<2`,
  `faster-whisper>=1.2,<2`), instalați în imagine doar după decizia STT (de ex. un `ARG` în Dockerfile).

### Rămâne neverificat

- lanțul cu modelul real (`LLM_ENABLED=true`, nu există `ANTHROPIC_API_KEY` pe mașină): latența
  per segment și dacă `VATRA_CALL_TRIAGE=model` încape în buget;
- transcrierea reală cu chei (Speechmatics `ro` și `max_delay=2`, AssemblyAI cu modelul
  `assemblyai-stt-3-7-realtime-agent`, faster-whisper `small` pe CPU-ul laptopului), lipirea bucăților
  Speechmatics în propoziții, `EndOfUtterance`;
- serverul complet (auth pe tokenuri reale, `session_scope`, `gate.request_help` real, jurnalul);
- pe telefoane: pașii 1–5 din „Verificare de mână”, `laptop_listener.py` cu microfonul real, WSS prin nginx.
