# Vatra: design nou „O privire”, cu vatra 3D, pe telefon și pe web

> **Revizie, 12.12.2026: direcția aprobată e runda 3 de pe canvas**
> (https://claude.ai/artifact/F16NJKwPeKAbAsTf4aXLeJ). Ea înlocuiește culorile și forma vetrei de mai jos. Rămân valabile principiile, propozițiile de stare, ecranele fără 3D, regulile de mișcare și verificarea.
>
> **Aspectul: după aplicații Apple reale.**
> - **Fundalul:** gri `#F2F2F7`, cu liste albe grupate (colțuri de 12 px, separatoare de 0,5 px) și titluri mari de 34 px.
> - **Culorile:** albastru `#0071E3`, roșu `#E5281C`, text secundar `#6C6C70`.
> - **Iconițele:** în pătrate colorate, ca în Setări.
> - **Bara de jos:** translucidă.
>
> **Ecranele:**
> - **Părintele:** ca Sănătate. Focul e imaginea principală, cu propoziția de stare peste el. Cererea apare ca un card de rezumat, cu butoanele „Sun-o acum” și „Preiau cererea”.
> - **Bunica:** ca Assistive Access. Focul e nemișcat, cu „Ești protejată”. Sub el, butonul roșu „Ajutor acum” și o grilă de 2×2 cu plăci mari și iconițe colorate.
> - **Copilul:** ca Timp de utilizare. Focul stă sub un clopot de sticlă cât e pornit scutul.
> - **Pagina web:** ca iCloud.com. Focul e mare, în stânga, iar cardurile sunt în dreapta și dedesubt.
>
> **Focul realist.** Sursele și imaginile sunt în `design/vatra3d/`.
> - **O dată, în `bake.html`:** se calculează scena (pietre, lemne, cenușă, umbre) în două imagini, `lit.webp` și `mask.webp`, de ~30 KB în total.
> - **La fiecare cadru, în `foc2.js`:** un shader ieftin, sub 1 ms pe un GPU AMD integrat, desenează lumina care pâlpâie, jarul din crăpături, flăcările, scânteile și clopotul.
> - **Stările:** liniște = jar care mocnește; atenție = flacără; urgent = flacără mai mare și mai roșie; scut oprit = aproape stins.
> - **Când se mișcă:** trecerea între stări ține 1,5 s. Arde doar cât e vizibil, cu 30 de cadre pe secundă. Rămâne nemișcat la bunica și la reducerea mișcării.
> - **Decizie:** scena întreagă calculată la fiecare cadru (ray-marching) a blocat GPU-ul integrat, așa că s-a ales varianta calculată o dată.
> - **Pe Android:** AGSL cu cele două imagini ca `BitmapShader`. Pe Android 10–12, rezerva e imaginea `lit` cu o strălucire, fără mișcare.

## Context

**De ce.** Vrei un design nou pentru Vatra care să impresioneze juriul și să rămână ușor de folosit de copil, părinte și bunic. Pe telefon designul trebuie să fie mai simplu, pentru că ecranul e mic.

**Ce cere designul:**
- minimalist: omul nu trebuie să stea mult în aplicație și să-și piardă timpul;
- totuși atrăgător, cu câteva elemente 3D și mișcare lină.

**Cum e acum:**
- **Telefonul** (Android, Compose) a fost refăcut de curând: carduri albe, un accent pe rol, la bunica text mare și contrast foarte bun. Nu are 3D și aproape deloc mișcare.
  - Tema: `android/app/src/main/java/ro/vatra/ui/theme/Theme.kt`;
  - componentele: `Components.kt` și `GroupedList.kt`.
- **Pagina web** a omului de sprijin (`backend/app/web/`) și **extensia** (`extension/pages/ui.css`) au încă culorile vechi, maro-portocaliu.

**Rezultatul dorit:**
- un singur limbaj vizual pe telefon, pe web și în extensie;
- fiecare ecran principal spune într-o singură propoziție mare cum stau lucrurile;
- o **vatră 3D**, desenată din cod, stă lângă propoziție ca o lumină de veghe.

## Ce ai hotărât

- **Pentru cine:** juriul și familiile, deopotrivă. Pe telefon designul e mai simplu decât pe web.
- **Cum se face 3D-ul:** vatra e desenată de un mic program grafic, fără biblioteci: WebGL pe web, AGSL pe Android 13+.
- **Direcția: „O privire”**, cu culorile calde și deschise din direcția „Lumină caldă”. Deschizi, citești o propoziție, închizi.

## Variante luate în calcul

**Cum facem 3D-ul:**

| Varianta | Avantaje și dezavantaje | Decizia |
| --- | --- | --- |
| Vatra din cod (shader de ~5 KB) | Ușoară, fără biblioteci, merge cu CSP-ul `'self'` al paginii web. | **Aleasă** |
| Model 3D adevărat (three.js) | Cea mai spectaculoasă, dar ~150 KB și un model de făcut separat. | Respinsă |
| Ilustrații 3D gata făcute | Imagini grele și fără mișcare reală. | Respinsă |

**Cum arată:**

| Direcția | Avantaje și dezavantaje | Decizia |
| --- | --- | --- |
| 1. Lumină caldă (carduri albe, vatra în antet) | Sigură, dar seamănă cu multe alte aplicații. | Păstrăm doar culorile |
| 2. Vatra în noapte (fundal închis) | Spectaculoasă, dar neobișnuită pentru bunici ziua și cu mai mult de lucru. | Respinsă |
| 3. O privire (o propoziție mare și vatra) | Cea mai aerisită și arată singură ideea „sub 2 minute pe zi”. | **Aleasă** |

## Obiective, ce nu facem, ce nu trebuie să se întâmple

- **Obiective:**
  - Pe fiecare ecran principal, propoziția de stare și vatra, iar dedesubt doar ce se poate face.
  - Culori, litere, linii și mișcare comune pe telefon, web și extensie.
- **Ce nu facem acum:**
  - tema întunecată;
  - funcții noi;
  - aplicația de televizor și iOS.

  Singurele texte noi sunt propozițiile de stare.
- **Ce nu trebuie să se întâmple:**
  - O animație care se repetă la nesfârșit sau care trage privirea. Ar încălca principiul 9 din `docs/ARCHITECTURE.md`.
  - O propoziție de stare care spune ceva ce aplicația nu știe. De exemplu, „Toți ai tăi sunt bine” încalcă principiul 5: adulții nu sunt urmăriți.
  - 3D sau întârziere pe avertizarea din apel și pe „Ajutor acum”.
  - Contrast mai mic decât acum.

## Designul

### Propoziția de stare

Text foarte mare: Inter Bold, 34–40 sp pe telefon și `clamp(2.5rem, 6vw, 4.5rem)` pe web. Spune doar ce știe aplicația.

| Unde | Propoziția | De unde vine |
| --- | --- | --- |
| Părinte, telefon și web | „Nicio cerere de ajutor.” / „Maria te cheamă.” / „Două cereri așteaptă.” | cererile deschise și `urgency` |
| Copil | „Scutul e pornit.” / „Scutul e oprit.” | `MinorHomeState.running` |
| Bunica | „Ești protejată.” / „Bună, Maria” | există deja în `RomanianNames.youAreProtected` |

Detaliile despre cereri vin din:
- pe telefon, `InboxItem.isOpenRequest`;
- pe web, `model.js` și `inbox.js`.

Despre copii, poate apărea și un rând de tipul „Scutul lui Andrei e pornit”. E permis de principiul 6.

### Vatra (3D)

**Forma.** Un vas rotunjit de piatră cu o flacără moale. La copil, peste vatră stă un clopot de sticlă cât timp scutul e pornit.

**Stările:**

| Starea | Când apare | Cum arată |
| --- | --- | --- |
| `calm` | totul e bine | flacără chihlimbar |
| `attention` | o cerere deschisă | flacără mai vie |
| `urgent` | o cerere cu urgență mare | flacără roșie, adică roșul de pericol |
| `shieldOff` | doar la copil | fără clopot, vatra mai stinsă |

**Mișcarea.** Vatra se aprinde ~1 s când se deschide ecranul sau când se schimbă starea, apoi rămâne pe un cadru fix, fără buclă.
- Excepție: „Ascult apelul” este o activitate în curs, deci flacăra poate „respira” lent cât ascultă.
- Pe web, vatra se înclină câteva grade după mouse doar cât stă mouse-ul pe ea. Pe telefon nu se înclină (mai simplu, fără senzori).
- La bunica, vatra e mereu fixă. Trecerea între stări se face prin estompare de 300 ms.

**Rezerva:**
- Cu reducerea mișcării pornită, nu se mișcă nimic:
  - pe web, prin `prefers-reduced-motion`;
  - pe telefon, prin `ANIMATOR_DURATION_SCALE = 0`.
- Pe web fără WebGL: un gradient CSS.
- Pe Android 10–12: gradienți Compose, fără mișcare.

### Pe telefon (simplu)

- **Acasă la părinte** (`ui/helper/ParentHome.kt`):
  - propoziția și vatra mică (~64 dp);
  - cererile deschise sunt singurele carduri;
  - familia și „Ce poți face” rămân liste cu linii fine (`GroupedList`).
- **Acasă la copil** (`ui/minor/MinorHome.kt`):
  - `ShieldHero` devine propoziția și vatra cu clopot (~96 dp);
  - „Ajutor acum” și lista rămân.
- **Acasă la bunica** (`ui/elder/ElderHomeContent.kt`):
  - titlul existent, cu vatra fixă lângă el;
  - „Ajutor acum” și cele patru plăci rămân la fel, doar cu răspuns la apăsare.
- **Primul ecran** (`app/onboarding/WelcomeStep.kt`): vatra mare și o propoziție.
- **Toate ecranele, prin temă:**
  - `Canvas` cald (~`#F6F4F1`);
  - listele și cardurile au margine de 1 px (~8% din culoarea textului) și umbre foarte fine (sub 0,08);
  - la apăsare, `Modifier.pressLift()`: scalare 0,98 în 100 ms, fără săritură;
  - între ecrane, estompare cu un glisaj de 8 px în 200 ms (`app/Nav.kt`);
  - stările se schimbă cu `AnimatedContent`.
- **Fără 3D:** `sensors/call/WarningOverlay.kt`, `ui/elder/HelpNowScreen.kt`, `ui/minor/BlockScreen.kt`. Pe ele, doar o intrare de 200 ms.

### Pe web (mai mult 3D)

- **Intrarea:** propoziția mare („Cereri de ajutor din familie”) și vatra mare (~280 px) alături pe ecran lat, deasupra pe telefon; formularul sub ele.
- **Cererile:**
  - sus, propoziția de stare și vatra, ~200 px;
  - dedesubt, cererile deschise sunt carduri, iar planurile și „Când pot fi anunțat” sunt liste cu linii fine;
  - totul într-o coloană de ~44rem, ca ochiul să nu caute.
- **Cererea deschisă:** fără 3D.
- **Culorile și literele:**
  - jetoanele din `Theme.kt` trec în `app.css`, care pierde culorile maro (`--ember`);
  - fontul Inter e găzduit pe server ca un singur woff2 (latin + latin-ext).

### Extensia și pagina de recenzie

Primesc doar culorile și literele noi: `extension/pages/ui.css` și `backend/app/web/review/review.css`.

### Reguli din pluginuri

Din `vectorlab-ux-skills`, fixate în `.ux-profile.md`:
- **Durate:** 100, 150, 200 sau 300 ms.
- **Curbe:** la intrare `cubic-bezier(0.16,1,0.3,1)`, la ieșire `cubic-bezier(0.7,0,0.84,0)`.
- **Ce se animă:** doar `transform` și `opacity`.
- **Interzise:** buclele decorative, efectul de sticlă, degradeurile pe butoane și emoji folosite ca pictograme.
- **Culori:** fundal 60%, liste și carduri 30%, accent 10%.

## Cum se face

**Fișiere noi:**
- `.ux-profile.md` în rădăcina repo-ului, după șablonul din `vectorlab`:
  - stil: Custom, adică „O privire” pe baza Apple Native;
  - lista de interdicții;
  - contrast AAA la bunica și AA în rest;
  - ton cald, în română;
  - pictogramele din `res/drawable/ic_*`.
- `backend/app/web/hearth.js`, shaderul WebGL1 cu ray-marching pe SDF, care:
  - desenează doar cât se aprinde sau cât e mouse-ul pe vatră;
  - folosește DPR limitat la 1,5;
  - pornește cu `requestIdleCallback`.
- `backend/app/web/fonts/inter.woff2`.
- `android/.../ui/theme/Hearth.kt`:
  - `HearthEmblem(state, size, still)`;
  - pe API 33+, `RuntimeShader` cu `ShaderBrush` și timpul din `withFrameNanos`, doar cât se aprinde;
  - pe API 29–32, gradienți.
- `android/.../ui/theme/Motion.kt`: duratele, curbele și `pressLift()`.
- `StatusLine` în `Components.kt`: propoziția de stare.

**Fișiere modificate:**
- **Web:**
  - `routes_web.py`: în `WEB_FILES` intră fișierele noi, iar `.woff2` primește tipul `font/woff2`; CSP-ul rămâne `'self'`;
  - `index.html`, `app.css`, `app.js`, `inbox.js`, unde se calculează starea vetrei și propoziția, și `texts.js`.
- **Telefon:** `Theme.kt`, `Components.kt`, `GroupedList.kt`, `Nav.kt`, cele trei ecrane „Acasă” și `WelcomeStep.kt`. Propozițiile de stare intră în fișierele de texte existente (`ui/*/…Texts.kt`).
- **Fără dependențe noi.** `minSdk` rămâne 29.

**Limite de greutate:**

| Ce | Limita |
| --- | --- |
| JS nou pe web | ≤ 8 KB comprimat |
| Fontul pe web | ≤ 100 KB, păstrat în cache |
| Aplicația Android | + < 50 KB |
| Lighthouse pe mobil | performanță ≥ 90, accesibilitate ≥ 95 |

## Ordinea lucrului

Fiecare pas se poate opri dacă nu mai e timp.

0. Ramura `design-3d`. Salvez acest design în `docs/superpowers/specs/2026-12-12-o-privire-design.md` și fac planul detaliat cu skillul `superpowers:writing-plans`. Commit fac doar când îmi spui.
1. Scriu `.ux-profile.md`. Fac o recenzie scurtă a ecranelor de acum după `ui-review` din `ui-design-review`, cu capturile Roborazzi din `src/test/java/ro/vatra/capturi/` și pagina web în `chrome-devtools`, și trag ce trebuie reparat în lucrul de mai jos.
2. **Prototip:** o singură pagină HTML cu vatra reală și machetele „O privire”. Pe telefon: bunica, părinte, copil. Pe web: intrarea și cererile. Folosesc `hallmark` și `frontend-design` pentru direcție. O public ca artefact privat, iar tu alegi aspectul vetrei și culorile.
3. **Web:** `hearth.js`, culori, font, propoziția de stare, liste cu linii fine.
4. **Telefon:** `Motion.kt` și tema, apoi `Hearth.kt` (GLSL → AGSL), `StatusLine`, cele trei ecrane „Acasă”, `WelcomeStep` și trecerile.
5. Culorile în extensie și în pagina de recenzie.
6. Verificarea finală după `ux-audit` din `vectorlab` și `ui-review` pe ecranele terminate.

## Ce am hotărât eu

Le poți schimba:
- **Pe telefon, vatra nu se înclină.** Rămâne mai simplu, fără senzori și fără consum de baterie.
- **Vatra se aprinde ~1 s, apoi stă pe loc.** Așa cere regula „fără bucle” din `vectorlab` și ideea ca omul să nu stea în aplicație.
- **Clopotul de sticlă la copil**, pentru scut.
- **Pe web, o singură coloană îngustă**, nu două. E mai liniștit.
- **Web înaintea telefonului.** Vatra se reglează mai repede în browser.
- **Fără `vengeance-ui`.** E pentru React, iar pagina web e JS simplu.

## Verificare

- **Web:**
  - `docker compose up`, apoi `seed --reset`, apoi `/v1/web/` cu `IOANA1`;
  - cu `chrome-devtools`: Lighthouse pe mobil și desktop;
  - în înregistrarea de performanță: după aprindere, niciun cadru nou cât nu atingi vatra;
  - nicio eroare de CSP în consolă;
  - `a11y-debugging` pentru contrast;
  - reducerea mișcării pornită, ca să văd cadrul fix;
  - WebGL oprit, ca să văd gradientul de rezervă.
- **Starea pe web:** cu `curl`, creez o cerere „Ajutor acum”, apoi o cerere obișnuită. Propoziția și vatra trec `calm` → `urgent` → `attention` → `calm` după preluare și închidere.
- **Telefon:**
  - `./gradlew assemblePhoneDebug`;
  - capturile Roborazzi pentru cele trei roluri și scara de text mărită;
  - pe API 33+: aprinderea, apoi cadrul fix;
  - pe API 29–32: rezerva;
  - „Elimină animațiile” pornit: nicio mișcare.
- **Principiul 5:** nicio propoziție de stare nu spune ceva despre un adult, în afară de cererile lui de ajutor.
- **Ecrane critice:** avertizarea din apel (`scripts.fake_call --scenario bank_fraud`) și „Ajutor acum” apar imediat, fără 3D.
- **La final:** `ux-audit` și `ui-review` pe ecranele terminate, cu ce trebuie reparat rezolvat.
