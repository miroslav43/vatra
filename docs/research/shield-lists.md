# Listele scutului: surse, format și încărcare

Lista neagră ONJN este publică, este un fișier TXT cu un domeniu pe linie, la un URL stabil, și se descarcă automat fără autentificare; am extras-o în `onjn-domains.txt` (3.012 domenii), iar listele de test pentru pariuri și adulți vin din Block List Project, care are licența Unlicense.

Fișierele din acest director:

| Fișier | Ce conține | Sursa |
| --- | --- | --- |
| `onjn-domains.txt` | 3.012 domenii, lista neagră ONJN completă | ONJN, actualizată la 08.12.2026 |
| `test-gambling.txt` | 25 de domenii de pariuri și cazinouri: 15 operatori `.ro` licențiați și 10 internaționali | Block List Project, `gambling.txt` |
| `test-adult.txt` | 25 de domenii cu conținut pentru adulți, dintre cele mai cunoscute | Block List Project, `porn.txt` |

Formatul este același în toate trei: prima linie e `# sursa: <url>, extras la <data>`, apoi câte un domeniu pe linie, cu litere mici, fără `www.`, fără duplicate, în ordine alfabetică.

## A. Lista neagră ONJN

**Concluzie:** lista se poate descărca automat, iar ONJN publică chiar el un script pentru furnizorii de internet care o descarcă de la același URL.

| Întrebare | Răspuns verificat pe 12.12.2026 |
| --- | --- |
| Pagina oficială | https://onjn.gov.ro/lista-neagra/ („Site-uri care desfășoară jocuri de noroc neautorizate”) |
| Fișierul | https://onjn.gov.ro/wp-content/uploads/Onjn.gov.ro/Acasa/BlackList/Lista-neagra.txt (butonul „Descarcă lista (TXT)”) |
| Format | `text/plain`, ASCII, terminații de linie CRLF, un domeniu pe linie, fără antet, fără `www.`, deja cu litere mici; ultima linie nu are terminator |
| Conținut | 3.012 intrări unice; câteva sunt subdomenii, de exemplu `1.bet.winzigzag777.com`; cele mai noi sunt primele în fișier |
| Ultima actualizare | Pagina afișează „Data ultimei actualizări – 08.12.2026”; antetul HTTP `Last-Modified: Tue, 08 Dec 2026 11:34:01 GMT` |
| Cât de des | După fiecare decizie a Comitetului de Supraveghere. În 2026 au fost 16 decizii, între 30.01 și 26.11, adică una sau două pe lună. Decizia 901 din 26.11.2026 a apărut pe site și în TXT pe 08.12.2026. |
| Descărcare automată | Da: un GET simplu, fără autentificare; `robots.txt` blochează doar `/wp-admin/`. Răspunsul are `ETag` și `Last-Modified`, deci se poate verifica dacă lista s-a schimbat fără s-o descarci din nou. |
| Script oficial | „Script DNS”: `onjn_dns.zip`, care conține `onjn_dns.php` (v0.2, 22.06.2023, Asociația Interlan). Descarcă același TXT și generează zone BIND care redirecționează domeniile. Deci URL-ul este stabil cel puțin din 2023. |
| Deciziile | Fiecare decizie are o pagină cu trei PDF-uri: decizia, Anexa 1 cu domeniile noi și Anexa 2 cu furnizorii de comunicații obligați să blocheze accesul „în termen de 15 zile de la data comunicării”. Primele 92 de linii din TXT sunt exact cele 92 de domenii din Anexa 1 a Deciziei 901. |
| Licență | Pagina nu menționează nicio licență; subsolul site-ului spune „© Oficiul National pentru Jocuri de Noroc 2015. All Rights Reserved.” Lista este publicată ca să fie preluată automat de furnizori. Pentru demo ajunge; pentru produs trebuie confirmat juridic. |

**Ce nu acoperă lista ONJN:** ea conține doar operatorii **neautorizați**. Operatorii licențiați în România, de exemplu `betano.ro`, `superbet.ro`, `netbet.ro` sau `casapariurilor.ro`, nu sunt în ea. Regula noastră pentru minor blochează pariurile „inclusiv operatorii licențiați”, deci avem nevoie de a doua listă (punctul B).

**Lista operatorilor licențiați** de la ONJN (https://onjn.gov.ro/structura-organizatorica/autorizare/lista-organizatorilor-de-jocuri-de-noroc-licentiati/) are PDF-uri pe categorii, actualizate în decembrie 2026: pariuri în cotă fixă, slot-machine, cazinouri, poker. Linkul „Operatori licențiați clasa I” este însă stricat: indică `httpss://onjn.gov.ro/approved/`, iar varianta corectată dă 404. Nu am extras domenii din aceste liste.

## B. Liste publice pentru pariuri și adulți

**Concluzie:** pentru test am ales Block List Project, care are licența Unlicense (domeniu public). Lista lui de pariuri este singura dintre cele permisive care conține și operatorii licențiați din România. Pe telefon, în producție, merg mai bine extensiile StevenBlack, care sunt mici.

| Listă | URL | Format | Licență | Dimensiune pe 12.12.2026 | Observații |
| --- | --- | --- | --- | --- | --- |
| Block List Project, pariuri | https://blocklistproject.github.io/Lists/gambling.txt | hosts (`0.0.0.0 domeniu`) | Unlicense | 342.623 intrări, 8,4 MB | Conține operatorii `.ro` licențiați; antetul spune `Date: 2026-07-20` |
| Block List Project, adulți | https://blocklistproject.github.io/Lists/porn.txt | hosts | Unlicense | 953.393 intrări, 26 MB | Prea mare pentru telefon, bună pentru extras teste |
| StevenBlack, doar pariuri | https://raw.githubusercontent.com/StevenBlack/hosts/master/alternates/gambling-only/hosts | hosts | Depozitul e MIT; sursele sunt Sinfonietta și BigDargon hostsVN, ambele MIT | 6.753 intrări (5.195 domenii fără `www.`), 149 KB | Actualizată pe 09.12.2026; **nu** conține `betano.ro`, `superbet.ro` și alți operatori licențiați din România |
| StevenBlack, doar adulți | https://raw.githubusercontent.com/StevenBlack/hosts/master/alternates/porn-only/hosts | hosts | Depozitul e MIT; sursele sunt sub MIT (Sinfonietta, Clefspeare13, BigDargon) și CC BY 4.0 (Tiuxo, brijrajparmar27) | 76.843 intrări (64.341 domenii fără `www.`), 2 MB | Actualizată pe 09.12.2026; CC BY 4.0 cere atribuire |
| HaGeZi, pariuri | https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/wildcard/gambling-onlydomains.txt | domenii, fiecare acoperă și subdomeniile | GPL-3.0, plus termeni de utilizare în README | 704.242 intrări, 12,4 MB | Licență copyleft, nu permisivă; folosită doar pentru verificare încrucișată |
| HaGeZi, NSFW | https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/wildcard/nsfw-onlydomains.txt | domenii, ca mai sus | GPL-3.0 | 105.352 intrări, 1,7 MB | Ca mai sus |
| OISD, NSFW | https://nsfw.oisd.nl/ | Adblock Plus (`\|\|domeniu^`) | GPL-3.0 (antetul trimite la `sjhgvr/oisd/LICENSE`) | 445.487 intrări, 9,1 MB | OISD nu are o listă separată de pariuri: pariurile sunt în lista „big” |
| UT1 Toulouse | https://dsi.ut-capitole.fr/blacklists/index_en.php | un director pe categorie, cu fișierele `domains` și `urls` | CC BY-SA 4.0 (spune oglinda de pe GitHub) | `adult` 4.600.371, `gambling` 47.823 | Site-ul oficial dădea HTTP 503 („Site en maintenance”) pe 12.12.2026; am citit oglinda `olbat/ut1-blacklists`, sincronizată zilnic. Are și categoria `doh` (3.016 domenii). |

**Cum am ales domeniile de test (fără să deschid site-urile):**

- `test-gambling.txt`: 15 operatori `.ro` licențiați, absenți din ONJN și din StevenBlack, plus 10 mărci internaționale. Toate 25 apar și în HaGeZi. Patru sunt și în lista ONJN (`1xbet.com`, `bet365.com`, `stake.com`, `williamhill.com`), așa că testul acoperă și cazul în care un domeniu e în două liste.
- `test-adult.txt`: 25 de domenii foarte cunoscute, prezente în toate trei listele: Block List Project, StevenBlack porn-only și HaGeZi NSFW.

## Cum se încarcă în `backend/seed/shield/*.txt`

Planul (WP-A3) cere `backend/seed/shield/onjn.txt`, `gambling_test.txt` și `adult_test.txt`, încărcate de `seed.py` în `domain_verdicts` cu `source=LIST` și copiate în `android/app/src/main/assets/shield/`.

| Din `docs/research/` | În `backend/seed/shield/` | Categoria |
| --- | --- | --- |
| `onjn-domains.txt` | `onjn.txt` | `gambling` |
| `test-gambling.txt` | `gambling_test.txt` | `gambling` |
| `test-adult.txt` | `adult_test.txt` | `adult` |

Reguli pentru cine scrie cititorul de liste:

- Ignoră liniile goale și liniile care încep cu `#`.
- Elimină spațiile și `\r`, trece totul la litere mici și scoate `www.` de la început.
- Potrivirea se face pe sufix: `m.casino.example.com` se potrivește cu `example.com`. Așa merg și intrările-subdomeniu din ONJN, și listele scrise fără subdomenii.

Lista ONJN se reîmprospătează de mână, în același format, așa:

```bash
curl -sS -o Lista-neagra.txt https://onjn.gov.ro/wp-content/uploads/Onjn.gov.ro/Acasa/BlackList/Lista-neagra.txt
{ echo "# sursa: https://onjn.gov.ro/wp-content/uploads/Onjn.gov.ro/Acasa/BlackList/Lista-neagra.txt, extras la $(date +%F)"
  tr -d '\r' < Lista-neagra.txt | tr 'A-Z' 'a-z' | sed 's/^www\.//' | grep -v '^$' | sort -u; } > onjn.txt
```

Dacă rămâne timp, pe telefon se pot adăuga extensiile StevenBlack (5.195 de domenii de pariuri și 64.341 pentru adulți, după aceeași curățare). CC BY 4.0 cere o linie de atribuire în README. Listele Block List Project și HaGeZi întregi, de sute de mii de intrări, sunt prea mari pentru un set în memorie pe telefon; dacă le vrem, locul lor e pe server.

## Ce rămâne manual

1. Descarci din nou lista ONJN în ziua demo-ului și verifici data de pe pagină.
2. Completezi operatorii licențiați din România dacă vrem mai mult decât cei 15 din `test-gambling.txt`: din PDF-urile ONJN sau din Block List Project, filtrat pe `.ro`.
3. Verifici pe telefonul de demo că domeniile de test se rezolvă și sunt blocate; eu nu le-am deschis.
4. Pentru produs: clarifici juridic dacă lista ONJN se poate redistribui și verifici din nou site-ul UT1, care azi este în mentenanță.

## Surse (consultate pe 12.12.2026)

- ONJN, Lista neagră: https://onjn.gov.ro/lista-neagra/
- ONJN, fișierul TXT: https://onjn.gov.ro/wp-content/uploads/Onjn.gov.ro/Acasa/BlackList/Lista-neagra.txt
- ONJN, scriptul DNS: https://onjn.gov.ro/wp-content/uploads/Onjn.gov.ro/Acasa/Diverse/onjn_dns.zip
- ONJN, Decizia nr. 901 din 26.11.2026, cu Anexele 1 și 2: https://onjn.gov.ro/decizia-nr-901-din-26-11-2026/
- ONJN, Lista organizatorilor licențiați: https://onjn.gov.ro/structura-organizatorica/autorizare/lista-organizatorilor-de-jocuri-de-noroc-licentiati/
- ONJN, `robots.txt`: https://onjn.gov.ro/robots.txt
- Block List Project, README și LICENSE: https://github.com/blocklistproject/Lists ; listele `gambling.txt` și `porn.txt`: https://blocklistproject.github.io/Lists/
- StevenBlack hosts, readme, `license.txt` și readme-urile `gambling-only` și `porn-only`: https://github.com/StevenBlack/hosts
- Sinfonietta hostfiles, LICENSE: https://github.com/Sinfonietta/hostfiles
- HaGeZi DNS blocklists, README și LICENSE: https://github.com/hagezi/dns-blocklists
- OISD: https://oisd.nl/ ; https://nsfw.oisd.nl/ ; LICENSE: https://github.com/sjhgvr/oisd/blob/main/LICENSE
- UT1: https://dsi.ut-capitole.fr/blacklists/index_en.php (HTTP 503); oglinda: https://github.com/olbat/ut1-blacklists
