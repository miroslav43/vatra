# Vatra pe televizor: instalare, pas cu pas

Merge pe Android TV și Google TV, cu Android 10 sau mai nou. Pe alte televizoare (Samsung, LG) nu merge; acolo se poate
folosi un stick sau o cutie cu Google TV.

## Ce îți trebuie

- telefonul tău, cu Vatra și cu copilul adăugat în „Copiii mei”;
- un laptop în aceeași rețea Wi-Fi cu televizorul, cu `adb` instalat;
- fișierul `app-tv-debug.apk`, făcut cu `./gradlew assembleTvDebug -Pvatra.baseUrl=https://cluj.solemtrix.ro` din
  directorul `android`. Îl găsești în `android/app/build/outputs/apk/tv/debug/`.

## Punerea aplicației pe televizor

1. Pe televizor: Setări → Sistem → Despre, apoi apasă de șapte ori pe „Versiune” (Build). Apare „Opțiuni pentru
   dezvoltatori”.
2. În „Opțiuni pentru dezvoltatori” pornește „Remedierea erorilor prin USB” sau „prin rețea”. Numele diferă puțin de la
   un televizor la altul.
3. Adresa IP a televizorului e la Setări → Rețea.
4. Pe laptop: `adb connect ADRESA-IP`. Pe televizor apare o întrebare; apasă „Permite”.
5. `adb install -r app-tv-debug.apk`. Vatra apare între aplicațiile televizorului.
6. **Oprește la loc „Opțiuni pentru dezvoltatori”.** Altfel, oricine din rețea poate cere acces la televizor.

## Conectarea la copil

Fă pașii ăștia tu, lângă televizor:

1. Deschide Vatra pe televizor. Apare un cod mare, care merge 10 minute.
2. Pe telefonul tău: „Copiii mei” → copilul → „Televizor și browser” → „Conectează cu un cod”. Înainte să confirmi, vezi
   ce dispozitiv e.
   Altfel: „Intră cu contul copilului”, pe televizor, cu numele și parola puse de tine. Primești o notificare.
3. „Închidem YouTube-ul obișnuit?” Alege „Închide-l”, apoi „OK” la întrebarea despre VPN. E un VPN local, care rămâne pe
   televizor. Dacă alegi „Nu acum” și ai pus un PIN, televizorul îl cere.
4. Copilul citește ce se vede despre el și apasă că a înțeles. Până atunci nu pleacă nimic de pe televizor.

## Un stick care deschide Vatra (dacă vrei)

După instalare, un stick USB obișnuit poate fi „cheia”: îl bagi în televizor și se deschide Vatra, îl scoți și se închide.

1. Bagă stickul în televizor. Android întreabă dacă deschide Vatra pentru el.
2. Bifează „mereu” (sau „implicit”), apoi „OK”. De acum se deschide singură, dar numai la stickul acesta.

- Stickul nu instalează aplicația și Vatra nu citește nimic de pe el. Filmele sau pozele de pe el rămân.
- Dacă televizorul îți propune să-l folosească drept „spațiu de stocare al dispozitivului”, refuză: l-ar șterge.
- Când îl scoți, se închide doar Vatra. YouTube-ul obișnuit rămâne închis, iar minutele de azi rămân numărate.
- Deschisă din telecomandă, Vatra nu se închide la scoaterea stickului.
- La orice alt stick sau disc USB, Android pune aceeași întrebare. Apasă „Anulează” dacă nu vrei Vatra.
- Dacă nu apare nicio întrebare, producătorul televizorului a scos funcția. Vatra se deschide ca înainte, din telecomandă.

## Bine de știut

- **„Pauză pentru adulți”** cere PIN-ul tău. Două ore, Vatra nu blochează și nu notează nimic.
- **„Ajutor”** e mereu pe ecran și arată 116 111 și 112. Nu trimite nimic și nu anunță pe nimeni.
- **Ce nu acoperă:** cine ajunge în setările televizorului poate opri VPN-ul sau poate dezinstala aplicația. Dacă
  televizorul are cod pentru setări sau profil de copil, pornește-l. Celelalte aplicații cu filme merg ca înainte.
- **Deconectare:** din „Copiii mei”, de pe telefonul tău, oricând.
