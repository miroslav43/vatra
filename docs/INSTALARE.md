# Vatra: instalarea, pas cu pas

Pentru o familie care încearcă Vatra și pentru juriu. Toate merg cu serverul public `https://cluj.solemtrix.ro`.

## Ce primești

| Fișier | Pentru | Unde |
| --- | --- | --- |
| `Vatra-phone.apk` | telefoanele familiei (Android 10 sau mai nou): bunica, părinții, copilul | se instalează direct |
| `Vatra-tv.apk` | televizorul copilului (Android TV / Google TV) | pașii din [`INSTALARE-TV.md`](INSTALARE-TV.md) |
| `Vatra-extensie.zip` | Chrome sau Edge pe laptopul copilului | pașii de mai jos |
| pagina `cluj.solemtrix.ro` | oricine vrea să verifice un mesaj, fără instalare | browserul, sau QR-ul din [`qr-incearca.svg`](qr-incearca.svg) |

Fișierele le face un om din echipă cu comenzile din „Pentru echipă”, la final. Sunt semnate pentru instalare directă,
nu pentru Google Play.

## Pentru juriu: fără nimic de instalat

Deschide `cluj.solemtrix.ro` (sau scanează QR-ul), lipește un SMS sau un mesaj și apasă „Verifică”. În câteva secunde
afli dacă seamănă cu o țeapă și ce să faci. Merge și cu exemplele de pe pagină. Mesajul nu se scrie nicăieri.

## Telefonul

1. Copiază `Vatra-phone.apk` pe telefon (cablu, e-mail sau link) și deschide-l.
2. Telefonul cere voie pentru „aplicații din surse necunoscute”: dă-o aplicației din care l-ai deschis, instalează, apoi
   ia-o înapoi din setări.
3. Deschide Vatra:
   - **Primul om din familie** (de obicei un părinte): „Creez o familie nouă”, apoi face câte un cod de invitație pentru
     fiecare om, din „Invită-ți familia”.
   - **Ceilalți:** „Am un cod de invitație” și scriu codul primit. Rolul (bunica, adult, copil) vine din cod.
   - **Cine are deja cont:** „Am cont”, cu numele și parola.
4. Pașii de după depind de rol și se fac **împreună cu omul care folosește telefonul**:
   - **bunica:** microfonul, „Vatra · ajutor în timpul apelului” (accesibilitate) și filtrarea apelurilor, ca Vatra să
     poată asculta apelurile de la numere necunoscute, puse pe difuzor;
   - **copilul:** pornește scutul (un VPN local, doar pentru numele site-urilor) și citește ce vede părintele;
   - **toată lumea:** oamenii de sprijin și numerele lor, care rămân doar pe telefon.

## Laptopul copilului: extensia

1. Fă copilului un cont Windows separat, fără drepturi de administrator, și intră în el.
2. Dezarhivează `Vatra-extensie.zip` într-un loc din care nu se șterge, de exemplu `C:\Vatra\`.
3. În Chrome: `chrome://extensions` (în Edge: `edge://extensions`) → pornește „Mod dezvoltator” → „Încarcă extensia
   neîmpachetată” → alege folderul `Vatra-extensie`.
4. Se deschide o pagină cu un cod QR. Pe telefonul tău: „Copiii mei” → copilul → „Televizor și browser” → „Scanează codul
   QR” (sau scrie codul de sub el). Confirmă dispozitivul.
5. Copilul citește ce se vede și apasă „Am înțeles”.

Ce nu acoperă extensia (Incognito, alte browsere) și cum le închizi: [`extension/README.md`](../extension/README.md).

## Bine de știut

- **Notificările:** dacă fișierele au fost făcute fără `google-services.json` (Firebase), aplicația merge, dar
  notificările vin doar cât e deschisă. Pentru notificări cu aplicația închisă, refă APK-urile cu fișierul pus în
  `android/app/`.
- **Informarea copilului** e la versiunea 3: după o actualizare a serverului, copilul apasă din nou „Am înțeles” pe
  fiecare dispozitiv, iar până atunci nu pleacă nimic de pe el.
- **Ce vede familia și ce nu:** [`PITCH.md`](PITCH.md), „Confidențialitate și etică, pe o pagină”.

## Pentru echipă: refacerea fișierelor

Din `android/`, cu JDK 17 și Android SDK 36:

```bash
./gradlew assemblePhoneRelease assembleTvRelease -Pvatra.baseUrl=https://cluj.solemtrix.ro
# APK-urile ies nesemnate în app/build/outputs/apk/{phone,tv}/release/; se aliniază și se semnează (build-tools 36):
zipalign -f -p 4 app-phone-release-unsigned.apk aliniat.apk
apksigner sign --ks <cheia> --out Vatra-phone.apk aliniat.apk   # cheia de debug merge pentru instalare directă
```

Extensia: arhiva folderului `extension/` așa cum e în git (`config.js` duce deja la `cluj.solemtrix.ro`).
Serverul se actualizează cu `infra/update.sh` (vezi [`infra/DEPLOY.md`](../infra/DEPLOY.md), §7).
