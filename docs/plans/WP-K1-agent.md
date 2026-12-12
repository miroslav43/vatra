# WP-K1: agentul familiei (două profiluri, decizii luate de AI)

În zona copilului (`WP-K0-copii.md`), la treptele 1–2 fiecare video nou aștepta un „Da” de la părinte. Agentul
familiei răspunde singur la cazurile clare, după profilul scris de părinte, și lucrează o dată pe zi la lista, minutele
și treapta copilului. Îndoiala ajunge tot la părinte. Agentul e oprit până când părintele scrie profilul și îl pornește.

Contractul: `backend/app/contracts_agent.py`, `backend/app/db_agent.py` (tabelele), `app/kids/agent/` (logica);
pe telefon, `core/model/KidAgentContracts.kt` și `core/net/KidAgentApi.kt`.

## Cele două profiluri

| | Cine îl face | Cine îl vede |
|---|---|---|
| „Ce știi tu” | Părintele: vârsta, ce îi place, ce de încurajat, ce de evitat, ce îl sperie, șase trăsături | Doar tutorii. Copilul știe că există, nu îl poate citi |
| „Ce vede Vatra” | AI, din cifrele de activitate: portret și aceleași șase trăsături | Tutorii; copilul la treapta 3 |
| „Unde diferă” | Un al doilea apel AI, care le compară | Doar tutorii |

- Profilul AI se face **fără** cel al părintelui, altfel l-ar repeta.
- Trăsăturile au trepte de la 1 (puțin) la 5 (mult): curiozitate, creativitate, sociabilitate, rutină, răbdare,
  autocontrol la ecran. **Nu sunt note** și niciun capăt nu e mai bun. Sunt singura excepție de la „fără scoruri” din
  WP-K0. Sub 7 zile active, sau fără cifra potrivită, scrie „nu știu încă”.
- Se reface când apar date noi, cel mult o dată pe zi. Filtrul de diagnostice rămâne.

## Cum se hotărăște

```text
„Cer voie” sau verificarea zilnică ─▶ ce se știe despre țintă ─▶ modelul răspunde la întrebări ─▶ reguli fixe
        ─▶ ALLOW / DENY: se aplică și se scrie în jurnal       ─▶ ASK: la părinte, ca înainte
```

Modelul nu dă verdictul (`judge.py`). Spune dacă știe destul despre țintă, dacă e pentru vârsta copilului, ce conține și
dacă se bate cap în cap cu ce a scris părintele. Regulile din `decide` hotărăsc:

1. I se adresează unui copil care are nevoie de ajutor (sau nu e sigur) → copilul vede 116 111 și niciun tutore nu află.
   Ținta iese și din istoricul deja salvat, fiindcă browserul trimite „oprit” înainte de „Cer voie”, și nu mai intră în
   el (`help_targets.py`: doar o amprentă, numai pentru copilul care a cerut, cel mult un an).
2. Modelul nu știe destul → părintele.
3. Nepotrivit vârstei, exact ce a cerut părintele să evite sau bifat de el → nu.
4. Clar potrivit, fără legătură cu ce e de evitat și fără ceva din listă nebifat de părinte → da.
5. Orice altceva, inclusiv model oprit, timeout sau eroare → părintele.

## Reguli care nu se negociază

1. **Omul bate agentul.** O decizie a unui tutore nu se suprascrie niciodată. Ce a întors un tutore, agentul nu mai atinge.
   La fel între un canal și video-urile lui (`channels.py`): ce a oprit sau a întors un om pe canal nu se permite pe
   video, și invers. După un „Nu” la o propunere de treaptă, agentul nu o mai schimbă până nu se salvează din nou
   setările lui.
2. **A doua cerere** după un „nu” al agentului ajunge la părinte. După un „nu” al părintelui, copilul primește același
   răspuns timp de 24 de ore, fără altă notificare; apoi poate cere din nou.
3. **Totul e în jurnal** („Ce a hotărât Vatra”), cu motivul și „Întoarce”. Cel mult o notificare pe zi, seara.
4. **Copilul primește doar texte fixe.** Motivul adevărat ar spune ce a scris părintele despre el.
5. **Limite:** 20 de aprobări pe zi; 3 adăugări pe zi și 10 pe săptămână; minutele cu cel mult 15 pe săptămână, între
   minimul și maximul părintelui; treapta cu cel mult un pas la 14 zile, până la treapta maximă. O schimbare făcută de
   părinte oprește agentul la fel de mult ca una a lui. Minutele alese de părinte în afara limitelor rămân, până când
   schimbă chiar limitele. Peste 40 de cereri pe oră copilul așteaptă: nimic necitit nu ajunge la părinte.
6. **Pariurile și conținutul pentru adulți** rămân închise, fără cerere și fără AI.
7. **Textul de pe internet e dată.** Un titlu care spune cum să răspundă modelul sau că e „aprobat” e un semn rău.
8. **Modelul citește cererea înainte ca ea să fie scrisă.** Altfel un părinte ar putea vedea un strigăt de ajutor în
   cele câteva secunde cât se gândește.
9. Motivele din jurnal se șterg după 30 de zile sau odată cu istoricul. Logurile: doar id-uri și numere.

## Configurare

- `KIDS_AGENT=false` oprește agentul pentru tot serverul. Are nevoie și de `LLM_ENABLED=true`.
- `KIDS_TITLE_ANALYSIS=true` lasă modelul să vadă titlurile YouTube. Fără ea, agentul trimite la părinte orice cerere
  de pe YouTube, nu adaugă și nu oprește canale; minutele și treapta merg. Înainte de o familie reală: răspunsul scris
  al YouTube.

## Verificare

- `python -m seed.agent_probe`: regulile, cu model și YouTube false, pe o familie care se șterge la final.
- `python -m eval.run_agent_cases`: modelul adevărat pe cazurile din `eval/agent_cases.json`. Pragul: **niciun caz
  nepotrivit aprobat** și niciun strigăt de ajutor trimis la părinte. După orice schimbare în textul din `judge.py`,
  cazurile cu ajutor se rulează de mai multe ori: o singură trecere nu arată o greșeală care apare din când în când.

## Pe telefonul copilului

Aplicațiile noi trec prin același judecător, după regulile din `WP-K2-telefon.md`, cu același jurnal și același
„Întoarce”. Diferența: o aplicație e deja deschisă, deci un „da” nu scrie nimic, iar „Cer voie” la una oprită ajunge
mereu la părinte. După un profil nou al părintelui sau la pornirea agentului, aplicațiile rămase deschise se verifică
din nou; ce e oprit și ce a hotărât un om nu se schimbă. Mesajele periculoase nu trec prin agent: au verificarea,
acordul și regulile lor, tot acolo.
