# Vatra: extensia pentru browserul copilului

Merge în Chrome și Edge (versiunea 111 sau mai nouă). Arată copilului video-urile aprobate, oprește site-urile
nepotrivite și ține minutele de YouTube, după treapta copilului din aplicația Vatra. Căutările de pe YouTube și
de pe Google, Bing și celelalte motoare de căutare trec prin filtrul de pericol; în profil vezi câte au fost despre
teme grele (violență, arme, extremism, droguri, pariuri, sex). Mesajele nu se citesc. Căutarea sigură e impusă pe
Google, Bing, DuckDuckGo, Yahoo și Brave: rezultatele explicite nu apar.

## Instalare, pas cu pas, pentru părinte

1. Fă copilului un **cont Windows separat**, de tip standard, fără drepturi de administrator. Intră în el și fă pașii de
   mai jos acolo. Contul tău rămâne neatins.
2. Extensia merge doar în profilul de browser în care e instalată. Un alt profil deschis de copil nu o are, de aceea
   în „Ce nu acoperă” de mai jos e și cum se închide adăugarea de profiluri.
3. Copiază directorul `extension` pe laptop, într-un loc de unde nu se șterge (de exemplu `C:\Vatra\extension`).
   Dacă se mută sau se șterge, extensia nu mai merge.
4. Deschide `chrome://extensions` (în Edge: `edge://extensions`) și pornește „Mod dezvoltator”.
5. Apasă „Încarcă extensia neîmpachetată” și alege directorul.
6. Se deschide o pagină cu un cod QR și un cod mare. Sunt două feluri de a conecta browserul:
   - **Cu cod (cel obișnuit):** pe telefonul tău, în Vatra, la „Copiii mei”, alege copilul, apoi „Televizor și browser”
     → „Scanează codul QR” (sau scrie codul de sub el). Codul merge 10 minute.
   - **Cu contul copilului:** dacă i-ai făcut copilului nume de utilizator și parolă în Vatra, apasă „Intră cu contul
     copilului” și scrie-le. Parola nu se salvează în browser. Tu primești o notificare că a intrat un dispozitiv nou
     și îl poți scoate oricând din „Copiii mei”. Un adult nu intră aici: contul unui adult merge doar pe telefon și pe
     pagina web a omului de sprijin.
7. Browserul apare în „Copiii mei” cu numele lui real, de exemplu „Chrome pe Windows”, „Edge pe Mac” sau „Chrome pe
   Chromebook”.
8. Copilul citește ce se vede și apasă „Am înțeles”. Până atunci nu pleacă nimic din browserul acesta, chiar dacă a
   citit deja pe televizor. Textul e același peste tot, deci spune și ce se vede de pe telefon. Când crește treapta sau se schimbă textul, informarea apare din nou.

**Ajutor.** În fereastra mică a extensiei (iconița Vatra) e mereu butonul „Ajutor”: arată 116 111 (Telefonul Copilului,
gratuit) și 112. Nu trimite nimic și nu anunță pe nimeni.

Dacă scrie „Actualizează Vatra ca să continui”, copiază directorul nou peste cel vechi și apasă „Reîncarcă” la Vatra, în
`chrome://extensions`.

Cât nu e conectată, extensia nu blochează nimic. Semnul de pe iconiță spune starea: `?` neconectată,
`!` deconectată de un părinte, `i` informarea necitită, `II` pauză pentru adulți.

## Ce nu acoperă

| Ce rămâne neacoperit | Cum îl oprești |
| --- | --- |
| Fereastra Incognito (InPrivate în Edge): extensiile nu merg acolo | Din contul de administrator, în Registry: `HKLM\SOFTWARE\Policies\Google\Chrome`, valoarea DWORD `IncognitoModeAvailability` = 1. Pentru Edge: `HKLM\SOFTWARE\Policies\Microsoft\Edge`, `InPrivateModeAvailability` = 1 |
| Alte browsere (Firefox, Opera și altele) | Dezinstalează-le și lasă contul copilului fără drepturi de administrator. Microsoft Family Safety poate bloca și aplicațiile care nu cer drepturi la instalare |
| Alt profil în același browser | `HKLM\SOFTWARE\Policies\Google\Chrome`, DWORD `BrowserAddPersonEnabled` = 0 și `BrowserGuestModeEnabled` = 0 |
| Aplicații și jocuri instalate pe laptop | Microsoft Family Safety |
| YouTube Kids în browser | Nimic de făcut: extensia îl ține închis, fiindcă playerul lui nu trece prin lista ta |
| Telefonul și televizorul | Au propriile aplicații Vatra. Aplicațiile și minutele de pe telefon se văd doar dacă Vatra e și acolo |

## Dacă extensia e oprită sau scoasă

Un copil care știe unde să caute o poate opri din `chrome://extensions`. Atunci nu mai filtrează și nu mai notează nimic.

- **Dezinstalată:** browserul anunță serverul, iar în „Copiii mei” dispozitivul apare ca scos.
- **Doar oprită:** browserul nu anunță nimic. După două zile fără semn, dispozitivul apare ca tăcut.
- **Deconectată de tine, din aplicație:** șterge regulile și coada de pe laptop și arată `!`.

Fără internet merg ultimele reguli primite, iar minutele se trimit când revine legătura.

„Pauză pentru adulți” se pornește din iconița extensiei, cu PIN-ul pus de tine în aplicație. În pauză nu se filtrează și
nu se notează nimic.

## Pentru echipă

- Adresa serverului e doar în `config.js`. Pentru alt server, adaugă-l și în `host_permissions` din `manifest.json`.
- Regula de decizie e doar în `rules.js` (ordinea din `docs/plans/WP-K0-copii.md`).
- `shield/*.txt` sunt copii ale listelor din `android/app/src/main/assets/shield/`. Când se schimbă acolo, se copiază și aici.
