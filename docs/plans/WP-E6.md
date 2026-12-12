# WP-E6 · Demo-ul

- **Etapa:** Etapa 6 · Demo și robustețe (H16–H24)
- **Val:** 4
- **Banda:** toate benzile
- **Planul complet:** `docs/plans/00-MASTER.md` (convenții în §2, contracte în §3, promptul în §6)

## Pași

(toți):
- lista de verificare cu cele 12 puncte, parcursă de mână;
- README: problema, arhitectura, cum rulează, ce este simulat;
- un video înregistrat imediat ce demo-ul merge prima dată;
- scenariul de 3 minute, repetat de două ori la rând.

**Scenariul de 3 minute:**

| Timp | Ce arătăm | Flux |
| --- | --- | --- |
| 0:00–1:15 | Escrocul o sună pe Maria → avertizarea pe ecranul ei → Andrei primește cererea și apasă „Sun-o acum” | F1 (rezervă: F2) |
| 1:15–1:50 | Un jurat dictează un mesaj suspect pe telefonul Mariei și îl partajează către Vatra | F2 |
| 1:50–2:30 | Scutul lui Andrei blochează un cazino; Andrei oprește VPN-ul, iar Ioana află doar că „protecția s-a oprit” | F3 |
| 2:30–3:00 | Jurnalul Mariei: ce semnal a plecat, către cine și când, fără conținut | Jurnal |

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

- README completat (problema, arhitectura, rularea, ce e simulat, măsurile) și `docs/DEMO.md` (ce e verificat din terminal, cele 12 puncte pe telefoane, apelul de pe scenă, rezervele, scenariul de 3 minute).
- Revizie finală pe backend și Android: reparate bucla de reconectare a WebSocket-ului pe telefon (4401/4503/1011) și ordinea blocărilor în bază (revocare/preluare față de worker).
- Rămân pentru echipă: lista de 12 puncte pe telefoane, video-ul, repetițiile scenariului de 3 minute.
