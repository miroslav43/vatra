# WP-K0: zona copilului (TV, extensie de browser, telefon, istoric, profil)

Vatra de azi trimite familiei semnale, fără conținut. Zona copilului e **excepția declarată**, doar pentru
`is_minor`: părintele vede ce a văzut copilul pe YouTube, ce a căutat, ce aplicații are pe telefon și câte minute le
folosește, plus un profil făcut din cifre. Un mesaj primit de copil îl vede doar dacă a pornit verificarea mesajelor și
doar dacă se confirmă că e periculos. Copilul știe tot ce se colectează și nimic nu pornește înainte să vadă
informarea. Pentru bunică și adulți nu se schimbă nimic.

Contractul: `backend/app/contracts_kids.py` (modelele, cu ruta în docstring), `backend/app/db_kids.py`
(tabelele), `android/.../core/model/KidsContracts.kt` și `core/net/KidsApi.kt` (oglinda și toate rutele).

AI-ul poate hotărî singur cazurile clare, în limitele puse de părinte: `WP-K1-agent.md`. Aplicațiile, minutele și
mesajele de pe telefonul copilului: `WP-K2-telefon.md`. Contul copilului, telefonul lui și al doilea tutore:
`WP-K3-conturi.md`.

## Treptele

| | 1 (de la 3–8 ani) | 2 (de la 9–12 ani) | 3 (de la 13–17 ani) |
|---|---|---|---|
| YouTube | Doar video-uri și canale aprobate, fără căutare | La fel, plus căutare cu „Cer voie” | Căutare cu filtru strict, minus ce e blocat |
| Site-uri (extensie) | Doar lista aprobată, cu „Cer voie” | Scutul; „Cer voie” la ce a blocat tutorele | Scutul |
| Aplicațiile de pe telefon | Deschise, minus ce e oprit; „Cer voie” la ce e oprit | La fel | La fel |
| Pariuri, adulți (scut) | Închise, fără cerere | Închise, fără cerere | Închise, fără cerere |
| Ce vede copilul din profil | Explicație simplă | Ce se colectează și de ce | Același profil ca părintele, cu răspuns |

Serverul ține doar treapta, nu data nașterii. Limita zilnică se măsoară în minute de YouTube, adunate pe TV
și browser, pe ziua din fusul familiei.

**Cine hotărăște dacă un video pornește** (aceeași regulă pe server, TV și extensie):
1. DENY pe video → nu. 2. ALLOW pe video → da. 3. DENY pe canal → nu. 4. ALLOW pe canal → da.
5. Canal necunoscut, dar există canale blocate → nu. 6. Altfel: treapta 3 → da, treptele 1–2 → nu. Peste limita de minute → nu, la nicio treaptă.
În „Pauză pentru adulți” nu se aplică nimic și nu se trimite nimic. Clienții iau ora și ziua din răspunsurile
serverului, nu din ceasul aparatului, pe care copilul îl poate muta.

## Reguli care nu se negociază

1. **Tutorii, nu rolul.** Accesul îl dă `kid_guardians`. Alt adult din familie: 403. Alt copil/familie: 404.
   Primul tutore: cel mai vechi ADULT al familiei (cel care a creat-o) preia un minor existent, sau orice
   ADULT adaugă un copil nou. Apoi doar un tutore propune alt tutore, care citește acordul și acceptă singur.
   Ultimul tutore nu se poate scoate (409): șterge zona copilului.
2. **Informarea întâi.** `POST /me/kid/events`, `/search`, `/requests`, `/messages` și `PUT /me/kid/phone` → 409 până la
   `notice`. Textele sunt aceleași pe telefon, pe TV (`core/KidNotice.kt`) și în extensie (`pages/notice.js`). O
   schimbare de sens cere un `NOTICE_VERSION` nou, iar copilul o citește din nou.
3. **Pericol** (`kids/danger.py`), la fiecare căutare, înainte de salvare:
   - caută o linie de ajutor (116 111, Telefonul Copilului, „cu cine pot vorbi”) → nu se salvează nimic;
   - abuz în familie → copilul vede 116 111 și 112, **nu se salvează nimic și nu află niciun tutore**,
     `guardian_told=false`; nici în log nu apare categoria;
   - ceva grav (`KidAlertCategory`, inclusiv EXTREMISM: vrea să se alăture unei grupări sau să facă un atentat,
     nu curiozitatea) → copilul vede ajutorul, tutorele primește categoria și ora, textul
     căutării nu se salvează, `guardian_told=true`;
   - la îndoială între abuz și altceva grav → se tratează ca abuz. Îndoială înseamnă: o rudă sau „acasă” într-o
     căutare gravă, ori „sunt bătută” fără să spună de cine (bullying doar când cel care lovește e un copil: „colegii mă bat”);
   - vizitele pe site-uri de ajutor (DGASPC, ANAIS, 116111.ro…) și video-urile cu un titlu de felul „tata mă
     bate” nu se văd în istoric: de la video rămân doar minutele;
   - un mesaj primit, confirmat ca periculos (doar cu verificarea pornită de un tutore) → aici tutorele vede și
     textul, cu aplicația și numele celui care a scris. Dacă acela pare din familie, nu află niciun tutore și nu se
     salvează nimic;
   - restul → istoric, cu text doar dacă modelul a apucat să verifice căutarea. Model oprit, timeout sau eroare:
     în istoric rămâne „O căutare”, fără text, ca o căutare despre abuz nerecunoscută de reguli să nu ajungă la
     tutore. Cu `LLM_ENABLED=false` părintele nu vede deci textul niciunei căutări.
   - o căutare care trece are și o **temă grea**, dacă e cazul (`SearchTheme`: violență, arme, terorism și
     extremism, droguri, pariuri, sex): o dă modelul, regulile din `danger_rules.THEMES` sunt pragul minim, iar
     jocurile, temele de școală și istoria nu se numără. Tema stă în `kid_events.topic` al rândului SEARCH și
     ajunge la tutore doar ca număr în profil, nu ca alertă. Ca textul, doar pentru căutările verificate de model.
   - căutările vin de pe YouTube (TV, extensie) și, în extensie, de pe Google, Bing, DuckDuckGo, Yahoo, Ecosia,
     Brave, Yandex și Startpage (`SEARCH_ENGINES` din `extension/background/sites.js`). Mesajele nu se citesc.
4. **Fără diagnostice, scoruri sau note** în profil. Fiecare observație trimite la cifrele din care vine. Singura
   excepție: cele șase trăsături pe o scală puțin–mult din `WP-K1-agent.md`, care nu sunt note.
   Temele grele apar ca cifre („Căutări despre violență: 7, față de 2”) și, pentru cele din ultimele 7 zile,
   cu o idee de discuție fixă, pusă de cod și când modelul nu o pune. Notificarea „Profilul săptămânii are ceva de
   discutat” e oprită implicit și o pornește fiecare tutore pentru el (`kid_theme_notify`): pleacă doar din profilul
   făcut de worker, cel mult o dată la 7 zile pe tutore, când o temă grea cel puțin se dublează (3 căutări, 15
   minute de video), după orele de liniște.
5. **YouTube:** fără elemente peste player, fără blocarea reclamelor, cu `Referer` corect. Nu spunem că un
   video e „sigur” și nu-i deducem categoria; tema o alege părintele. Agentul spune doar dacă se potrivește unui copil. Datele din API: cel mult 30 de zile.
   `made_for_kids` True sau necunoscut → în istoric doar minutele și tema, fără video. Titlurile nu intră în
   analiza AI cât `KIDS_TITLE_ANALYSIS=false`. Cu el pornit, titlurile săptămânii dau și minutele pe teme grele din
   profil („Video-uri despre violență: 40 de minute”, `kids/title_themes.py`): modelul, cu regulile ca prag minim.
6. **Logurile** au doar id-uri interne, numere și durate. Niciodată titluri, căutări, domenii, ID-uri YouTube,
   aplicații, pachete, expeditori, mesaje, coduri sau categoria unei alerte.
   Răspunsul copilului la profil trece prin același filtru și ajunge la tutore doar dacă modelul l-a
   verificat. Altfel nu se salvează, iar copilul primește numerele de ajutor.
7. Istoricul, minutele din aplicații, alertele (cu tot cu mesajul din ele), profilurile și cererile cu răspuns: 30 de
   zile, șterse oricând de tutore. Deciziile și lista aplicațiilor instalate rămân până la ștergerea zonei; o aplicație
   dezinstalată, despre care n-a hotărât nimeni, dispare după 30 de zile fără folosire. După ștergere nu se
   mai scrie nimic, nici dintr-o cerere aflată pe drum (`access.still_open`). Notificările: generice, fără nume.
8. Granița: `app/kids/` nu importă `app.gate` și `app.companions`; `app/family/` nu importă `app.kids`.

## Conectarea unui TV sau a extensiei

Dispozitivul: `POST /pair/start` → arată codul de 6 caractere și întreabă `POST /pair/poll` la 3 s.
Părintele scrie codul în „Copiii mei” → `POST /kids/{id}/devices`. Următorul `poll` creează dispozitivul și
întoarce `READY` cu `session` (forma `AcceptResponse`), o singură dată. Codul ține 10 minute.

A doua cale, și singura pentru telefonul copilului: contul lui, `POST /account/login` (`WP-K3-conturi.md`). Tutorii sunt
anunțați la fiecare dispozitiv nou.

## Cum se lucrează

- Repo-ul de lucru e `~/vatra-copii`. **`/srv/apps/vatra/vatra` și containerele `vatra-*` fără `-dev` sunt
  Vatra live: nu se ating.** Fără push și fără deploy.
- Server de dezvoltare: proiectul Docker `vatra-dev`, `http://localhost:9340`, `LLM_ENABLED=false`.
- Fără teste automate (decizia echipei): verificare de mână și prin probe rulabile, ca `seed.kids_probe` și `seed.family_probe`.
- Comentariile, docstring-urile și textele sunt în română, cu diacritice, în stilul fișierelor vecine.
  Fișiere sub 400 de linii. Textele pentru copil: scurte, calde, fără amenințări.
