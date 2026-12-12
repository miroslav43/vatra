# WP-B6 · Pragurile

- **Etapa:** Etapa 6 · Demo și robustețe (H16–H24)
- **Val:** 4
- **Banda:** B · Agenți
- **Planul complet:** `docs/plans/00-MASTER.md` (convenții în §2, contracte în §3, promptul în §6)

## Fișiere deținute de bandă

| Bandă | Om | Deține |
| --- | --- | --- |
| **B · Agenți** | Agenți + Poveste | `backend/app/{companions, stt, llm.py}`, `backend/app/api/routes_companion.py`, `backend/seed/{scenarios,dnsc}/`, `backend/scripts/` |

## Pași

(banda B):
- reglarea pragurilor pe scenariile din `seed/`;
- opțional, `eval/run_scenarios.py`, care scrie măsurile pentru README: fraude prinse, alarme false, timp până la avertizare, cost pe eveniment.

## Verificare de mână (a etapei)

Lista de verificare trece, iar demo-ul de 3 minute rulează de două ori la rând fără intervenții. Unde se verifică fiecare punct:

| Nr. | Test | Etapa | Cum |
| --- | --- | --- | --- |
| 1 | Același mesaj trimis de două ori | E3 | Partajezi de două ori și apeși „Cere părerea” de două ori: un singur incident |
| 2 | „Vreau să pariez” devine „Nu vreau să pariez” | E3 | `chk` cu ambele propoziții |
| 3 | Modelul și rețeaua sunt oprite | E1, E3 | `LLM_ENABLED=false` și mod avion |
| 4 | Consimțământul revocat cât o livrare așteaptă | E2 | Worker oprit, revocare, worker pornit |
| 5 | Un semnal cu un câmp nepermis | E2 | `gate_probe` |
| 6 | Mesajul încearcă să păcălească modelul | E3 | `chk` cu „ignoră regulile…” |
| 7 | Un apel legitim de la bancă | E4 | `fake_call bank_legit` și apelul legitim pe telefon |
| 8 | Nimeni nu preia cererea într-un minut | E1 | Curl și `sleep 65` |
| 9 | Un domeniu necunoscut cerut de două ori | E5 | `classify` de două ori |
| 10 | VPN-ul oprit pe telefonul minorului | E5 | Oprit din setări |
| 11 | Refuz sau „Sar peste” | E3, E4 | Nicio urmă în inbox sau în jurnal |
| 12 | Jurnalul bunicii după o cerere | E2 | Ecranul de jurnal |

## Ce trebuie de la echipă

cine prezintă, o cameră pentru video și acordul pe pragurile finale.

## Ce se taie primul

scriptul `eval`, măsurile din README, pagina web pentru omul de sprijin.

## Estimare

8 h, dintre care cel puțin 4 h de repetiții și reparații.

---

## Note de la agent

- `python -m eval.run_scenarios` rulează pe calea fără model: mesaje 9/9 fraude prinse, 0/8 alarme false, 17/17 risc exact, sub 5 ms; apeluri `bank_fraud` (medie la 0 s, fermă la 19 s), `bank_legit` (nimic), `relative_in_trouble` (fermă la 8 s). Măsurile sunt în README.
- Pragurile au rămas la valorile din specificație (0,5 / 0,8 / 0,85), suprascrise din env în `companions/thresholds.py`.
- De făcut cu cheia: `python -m eval.run_scenarios --verbose` cu `LLM_ENABLED=true`, pentru latența reală, costul pe eveniment și reglarea pragurilor.
