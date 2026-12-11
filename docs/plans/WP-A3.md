# WP-A3 · Scutul pe server

- **Etapa:** Etapa 5 · Scutul dinamic, F3 (H9–H16)
- **Val:** 3
- **Banda:** A · Backend-core
- **Planul complet:** `docs/plans/00-MASTER.md` (convenții în §2, contracte în §3, promptul în §6)

## Fișiere deținute de bandă

| Bandă | Om | Deține |
| --- | --- | --- |
| **A · Backend-core** | Reguli și date | `backend/app/{api (fără routes_companion.py), family, gate, worker, shield, main.py, db.py, contracts.py, config.py}`, `backend/seed/seed.py`, `backend/seed/shield/`, `infra/` |

## Pași

(banda A, branch `wp-a3-shield`):


1. `seed/shield/onjn.txt`, `gambling_test.txt` și `adult_test.txt`, încărcate de `seed.py` în `domain_verdicts`, cu `source=LIST`. Aceleași fișiere se copiază în `android/app/src/main/assets/shield/`.
2. `shield/fetch.py`: deschide pagina cu httpx (4 s, cel mult 3 redirecționări) și extrage titlul, primele 4.000 de caractere de text vizibil și lanțul de redirecționări.
3. `shield/content_agent.py`: agentul Conținut, prin `app/llm.py`. Rezerva este regula implicită: permis.
4. `shield/classify.py`:
   - mai întâi caută în cache un verdict neexpirat;
   - altfel ia un lock pentru acel domeniu, ca o a doua cerere să aștepte aceeași clasificare (punctul 9);
   - salvează verdictul pentru 30 de zile;
   - la încredere între 0,5 și 0,85 întoarce `WARN` și pune domeniul în `domain_appeals`;
   - nu salvează și nu loghează identitatea membrului.
5. `shield/lists.py`: versiunea listei este momentul ultimei schimbări; `GET /shield/lists?since` întoarce verdictele AI cu încredere peste 0,85.
6. `api/routes_shield.py`: `lists`, `classify`, `appeals` și `status`. Ruta `status` trimite `SHIELD_STATUS` prin `gate.submit`, către Ioana.
7. Opțional: `infra/nginx/casino-test.conf` și o pagină statică pe `casino-test.solemtrix.ro`.

## Verificare de mână (a etapei)

(criteriul: domeniul de test este blocat, un domeniu nou este clasificat o singură dată, oprirea VPN-ului trimite doar starea):

```bash
TA_C(){ curl -s -XPOST $B/shield/classify -H "authorization: Bearer $TA" -H "$J" -d "{\"domain\":\"$1\"}"; }
TA_C casino-test.solemtrix.ro; TA_C casino-test.solemtrix.ro   # a doua oară source=AI din cache; un singur fetch în log
docker compose exec postgres psql -U vatra -c "select domain,category,source from domain_verdicts where domain='casino-test.solemtrix.ro'"
```

Pe telefonul lui Andrei:

1. Oprești „DNS privat” din setări și pornești scutul din Vatra.
2. Deschizi în Chrome un domeniu din `gambling_test.txt`: pagina nu se încarcă, iar notificarea spune „Am blocat · jocuri de noroc”.
3. „Cred că e o greșeală” creează o contestație.
4. Deschizi `casino-test.solemtrix.ro`: prima dată se deschide, a doua oară este blocat.
5. Din setări, oprești VPN-ul: Ioana primește doar „O protecție s-a oprit” (punctul 10).

## Ce trebuie de la echipă

copia listei ONJN, lista de test pentru adulți și subdomeniul `casino-test` (opțional).

## Ce se taie primul

- Contestațiile; butonul doar confirmă.
- Sincronizarea listei dinamice; telefonul își actualizează lista doar din răspunsul la `classify`.
- Avertizarea la încredere mică.
- Toată etapa, dacă la H18 nu trece.

## Estimare

WP-A3 durează 3 h, WP-C3 6 h.

---

## Note de la agent

_Aici agentul notează ce lipsește din contracte, ce a rămas de verificat pe telefon și orice abatere._
