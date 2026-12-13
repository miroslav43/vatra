# WP-K2: telefonul copilului (aplicații, jocuri, mesaje periculoase)

Continuă `WP-K1-agent.md`. Vatra de pe telefonul copilului trimite ce aplicații are și cât le folosește. Agentul oprește
jocurile clar nepotrivite și întreabă părintele când nu e sigur. Separat, și doar dacă un tutore pornește asta, caută
mesaje periculoase în notificări.

Contractul: `backend/app/contracts_phone.py`, `backend/app/db_phone.py`, logica în `app/kids/phone/`, rutele în
`app/api/routes_kid_phone.py`, verificarea în `app/worker/kids_phone_job.py`. Pe Android: `core/model/KidPhoneContracts.kt`,
`core/net/KidPhoneApi.kt`, pachetul `guard/` (telefonul copilului) și `ui/kids/KidPhone*.kt` (tutorele).

## Cum circulă

```text
telefonul copilului ── PUT /me/kid/phone (aplicații, minute, permisiuni) ─▶ kid_apps, kid_app_usage, kid_phone_state
        ◀── PhonePolicy: ce e oprit, dacă se verifică mesajele
worker, în fiecare minut ─▶ aplicațiile noi: pagina Google Play ─▶ reguli ─▶ (la nevoie) judecătorul ─▶ decizie + jurnal
„Cer voie” pe ecranul „oprit” ─▶ POST /me/kid/requests, kind APP ─▶ tutorele
notificare suspectă după regulile de pe telefon ─▶ POST /me/kid/messages ─▶ Claude ─▶ alertă sau doar ajutor
```

## Aplicațiile

1. **O aplicație e deschisă până când cineva o oprește.** Cât se verifică, sau dacă verificarea nu reușește, rămâne
   deschisă. Oprit = o decizie DENY în `kid_approvals`, cu `kind=APP` și numele pachetului.
2. **Nu se opresc niciodată:** telefonul, setările, ecranul de pornire, mesajele SMS, ceasul, camera, Vatra și celelalte
   aplicații ale sistemului. Serverul refuză decizia (422), iar telefonul le sare oricum.
3. **Reguli înainte de AI:** PEGI 18 → oprit. Fără pagină în Google Play → părintele. Unelte, muzică sau învățare cu
   PEGI 3 sau 7 → în regulă, fără AI.
4. **Judecătorul** (același din `judge.py`) vede numele, felul, PEGI și descrierea. „Nu” → oprit, cu motiv în jurnal și
   „Întoarce”. Nesigur → „De verificat”, la părinte. „Da” → nu se scrie nicio decizie, aplicația era deja deschisă.
5. **Rețelele sociale și aplicațiile de mesaje nu se opresc singure**, oricât de sigur e AI-ul: copilul poate vorbi acolo
   cu familia. Ajung la „De verificat”. Excepția e tot PEGI 18.
6. **Aplicațiile de ajutor** (Telefonul Copilului, violență în familie) nu apar nicăieri la părinte, nici cu minute.
7. Omul bate agentul, ca la WP-K1: ce a hotărât sau a întors un tutore nu mai atinge nimeni.

## Mesajele

1. **Oprit la început.** Îl pornește un tutore, cu acordul lui, iar copilul citește întâi informarea.
2. Se citesc doar **notificările** aplicațiilor de mesaje. Textul rămâne pe telefon. Doar dacă o regulă de pe telefon
   recunoaște ceva (cere poze, secrete, o întâlnire, bani, amenință, șantajează) pleacă mesajul și cel mult cinci
   dinaintea lui, de la același om. Mesajele copilului nu pleacă niciodată.
3. Claude verifică. **Doar ce confirmă el** ajunge la tutore: aplicația, numele celui care a scris și fragmentul.
   Copilul vede pe loc un avertisment cu 116 111.
4. **Dacă cel care scrie pare din familie, tutorele nu e anunțat** și nu se salvează nimic: poate fi chiar el. Copilul vede
   ajutorul. Îndoiala se tratează la fel.
5. Model oprit sau eroare → nu se salvează și nu se trimite nimic; telefonul mai încearcă. Niciodată alertă fără verificare.
6. Fragmentul se șterge după 30 de zile, odată cu istoricul sau cu zona. Nu intră în log, în notificare sau în profil.
7. **Ce nu poate:** nu vede ce scrie copilul, pozele, conversația deja deschisă pe ecran și notificările cu textul ascuns.
   Scrie asta și la părinte.

## Căutările din Chrome (demo)

1. **Oprit implicit**, pentru tot serverul: `KIDS_CHROME_SEARCH=false`. Pornit, telefonul primește `search_enabled` în
   `PhonePolicy` și cere încă o permisiune: serviciul de accesibilitate `guard/search/ChromeSearchService`.
2. E separat de serviciul pentru apeluri, care nu poate citi ecranul. Apare în setări doar pe telefonul unui copil.
3. Citește bara de adresă și, pe o pagină de rezultate Google, titlul ei. Nu citește restul paginii și nici ce se scrie în
   bară înainte de căutare. Motoarele sunt cele din extensie, plus YouTube deschis în Chrome.
4. Căutarea pleacă la `POST /me/kid/events` și trece prin `danger.py`, ca una din browser: strigătele de ajutor nu se
   salvează și nu ajung la tutore, iar copilul vede cardul cu 116 111.
5. **Ce nu poate:** nu vede aplicația Google și bara de căutare de pe ecranul de pornire, alte browsere, aplicația YouTube.
   Dacă Chrome își schimbă bara de adresă (`com.android.chrome:id/url_bar`), nu mai vede nimic.
6. **Înainte de prima familie reală:** informarea copilului (`KidNotice.kt`, `notice.js`) încă spune că pe telefon nu se
   vede ce face în aplicații și ce site-uri deschide. Cu serviciul pornit nu mai e adevărat. Deocamdată o spune doar
   pasul de permisiune de pe telefonul lui. Trebuie text nou și `NOTICE_VERSION` nou.

## Pe telefon

- `AppGate` lucrează în `ShieldVpnService`, care rulează mereu. Se uită ce aplicație e în față doar cât e ecranul aprins.
- Permisiuni, date de om din setări: acces la utilizare, afișare peste alte aplicații și, pentru mesaje, acces la notificări.
  Ecranul de pe telefonul copilului le explică pe rând. Dacă una lipsește, tutorele vede ce nu merge.
- Pe telefonul unui adult nu pornește nimic din `guard/`, iar serviciul de notificări nici nu apare în setări.
- Din varianta de televizor toate acestea sunt scoase din manifest.
- Nimic nu pleacă înainte ca un copil să citească informarea (`NOTICE_VERSION = 3`).

## Loguri

Fără nume de aplicații, expeditori, texte sau pachete. Doar id-uri, numere și felul erorii.
