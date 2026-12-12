# Vatra pe iPhone (demo, Expo Go)

Clientul iOS pentru demo, făcut cu Expo (SDK 58, React Native + TypeScript). Rulează doar în aplicația **Expo Go** de pe iPhone, fără cont Apple plătit, fără Mac și fără cod nativ. Folosește backend-ul existent (`https://cluj.solemtrix.ro/v1`), cu aceleași rute ca aplicația Android și pagina web a omului de sprijin.

Aplicația alege ecranele după codul cu care intri:

- **Omul de sprijin** (de exemplu Ioana): vede cererile și primește o notificare locală și o vibrație la o cerere nouă. Apoi o preia („Preiau cererea”) și o închide („E în siguranță”).
- **Bunica** (Maria):
  - „Ajutor acum” arată imediat pe cine poate suna și anunță familia. Fără internet, cererea așteaptă pe telefon și pleacă o singură dată când revine rețeaua.
  - „Trimite SMS familiei” deschide Mesaje cu textul gata scris.
  - „Verifică un mesaj” verifică textul lipit, pe server sau doar pe telefon.
  - Jurnalul arată ce semnal a plecat, către cine și când.
  - „Cine te ajută”: își alege singură oamenii de sprijin și ordinea lor. Pentru fiecare hotărăște dacă cererea pleacă automat la risc mare și dacă primește rezumatul săptămânal.
  - Numerele oamenilor de sprijin se aleg din agendă sau se scriu de mână.

Codul unui copil nu intră: zona copilului nu e disponibilă pe iPhone în demo.

Aspectul e același ca pe telefonul Android, în stilul Apple aprobat:
- culorile și regulile sunt în `../.ux-profile.md`;
- focul („vatra”) e desenat cu `@shopify/react-native-skia`, inclus în Expo Go, cu același shader și aceleași două imagini ca pe Android, în `assets/vatra/`;
- iconițele sunt din `@expo/vector-icons`.

Orice schimbare de interfață făcută pe Android se face și aici (regula 6 din `.ux-profile.md`).

## Cum rulează (Windows)

```powershell
cd expo-ios
npm install                 # o singură dată
npx expo login              # contul Expo al echipei
npx expo start              # sau: npx expo start --tunnel, dacă rețeaua blochează legătura laptop–telefon
```

Pe iPhone:

1. Instalezi **Expo Go** din App Store și intri în **același cont Expo**.
2. Proiectul apare în Expo Go, la „Development servers”. Altfel, scanezi codul QR din terminal cu aplicația Cameră.
3. Când apare întrebarea despre notificări, apeși „Permite”.
4. Introduci codul de invitație: al Ioanei (omul de sprijin) sau al Mariei (bunica).

Laptopul cu `npx expo start` trebuie să rămână pornit cât durează demo-ul.

Adresa serverului se schimbă cu `EXPO_PUBLIC_API_URL` (vezi `.env.example`), **fără `/v1`**. API-ul din docker-ul local e legat de `127.0.0.1`, deci iPhone-ul nu îl vede: pentru demo se folosește serverul.

## Confidențialitate

- Tokenul dispozitivului și numerele de telefon stau în Keychain (`expo-secure-store`), doar pe acest telefon. Nu ajung în backup.
- Numerele nu pleacă la server.
- Nimic nu se scrie în log.
- Notificarea are doar „Vatra” / „Ai o cerere de ajutor”, fără nume și fără situație.
- Textul unui mesaj verificat nu se salvează și nu ajunge la familie. „Cere părerea” trimite doar semnalul.
- Cu „Verific mesajele doar pe telefon” pornit, textul nu mai pleacă deloc. Regulile sunt cele de pe server (`assets/rules/rules.json`, copiat neschimbat din aplicația Android).
- „Ieși” revocă dispozitivul pe server și șterge tot de pe telefon.

## Limite

- Fără push: cu aplicația în fundal sau închisă nu vine nimic. La revenire, lista se actualizează imediat.
- Notificarea apare ca venind de la Expo Go.
- Coada cererilor de ajutor trimite doar cât Vatra e deschisă: în Expo Go nu există lucru în fundal.
- Verificarea doar pe telefon nu are Verificatorul serverului (alertele DNSC, numerele raportate). De aceea un mesaj cu un număr raportat primește „atenție”, nu „risc mare”. Pe cele 17 scenarii din `backend/seed/scenarios/messages.json`, 16 dau exact riscul așteptat. Diferența e `card_numar_raportat`, ca pe Android (`docs/DEMO.md`).
- Lipsesc: ascultarea apelului, scutul, „Partajează → Vatra”, OCR, zona copilului, varianta TV.

## Fișierele

| Fișier | Ce face |
| --- | --- |
| `App.tsx` | Alege ecranul, ține sesiunea și citește inbox-ul la 5 s cât aplicația e deschisă. Anunță o singură dată fiecare cerere nouă. |
| `src/config.ts` | Adresa serverului, la care adaugă `/v1`. |
| `src/api/client.ts` | Cererea HTTP comună (timeout, token, mesaje în română), portată din `backend/app/web/api.js`. |
| `src/api/model.ts` | Verifică răspunsurile serverului (portat din `model.js`). |
| `src/api/vatra.ts` | Rutele: intrarea, ieșirea, inbox-ul, cererea, preluarea, închiderea, „Am vorbit”, familia, „Ajutor acum”, verificarea, jurnalul. |
| `src/storage/session.ts` | Sesiunea în Keychain. |
| `src/storage/phones.ts` | Numerele de telefon, cu aceeași validare ca pe Android. |
| `src/storage/announced.ts` | Cererile deja anunțate (doar id-uri). |
| `src/storage/queueStore.ts` | Coada cererilor de ajutor pe telefon (doar id, tip, stare). |
| `src/storage/settings.ts` | Setarea „Verific mesajele doar pe telefon”. |
| `src/helpQueue.ts` | Trimite cererile din coadă o singură dată: la punere, la revenirea rețelei și în prim-plan. Reîncercările urmează regulile din `HelpSendWorker.kt`. |
| `src/opinionIds.ts` | Același id pentru „Cere părerea” pe același mesaj, timp de 10 minute (ca pe Android). |
| `src/ondevice/` | Motorul de reguli de pe telefon, portat din `sensors/share/ondevice` (normalizarea, linkurile, regulile, riscul, mesajele fixe). |
| `assets/rules/rules.json` | Regulile serverului, copiate neschimbate din aplicația Android. |
| `src/poller.ts` | Reîmprospătarea doar în prim-plan, fără cereri în paralel (portat din `poll.js`). |
| `src/alerts.ts` | Notificarea locală și vibrația. |
| `src/texts.ts` | Textele în română, aceleași ca pe web și pe Android. |
| `src/ui/` | Culorile Vatra și piesele comune ale ecranelor. |
| `src/screens/` | Intrarea, cererile, o cerere, numerele de telefon (cu agenda). |
| `src/screens/elder/` | Bunica: ecranul principal, „Ajutor acum”, „Verifică un mesaj”, jurnalul, setările, „Cine te ajută” (`PUT /me/helpers`, `POST`/`PUT /me/consents`). |
