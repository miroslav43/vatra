# WP-C3 · Scutul pe telefonul minorului

- **Etapa:** Etapa 5 · Scutul dinamic, F3 (H9–H16)
- **Val:** 3
- **Banda:** C · Android-core
- **Planul complet:** `docs/plans/00-MASTER.md` (convenții în §2, contracte în §3, promptul în §6)

## Fișiere deținute de bandă

| Bandă | Om | Deține |
| --- | --- | --- |
| **C · Android-core** | Interfețe | `android/` fără `sensors/`: `app`, `core`, `ui/*`, `shield` |

## Pași

(banda C, branch `wp-c3-shield`):


1. `shield/DnsPacket.kt`: citește și construiește pachete IPv4/UDP/DNS.
2. `shield/ShieldRules.kt`: listele din `assets/shield/`, lista dinamică din Room și filtrul pe numele domeniului (`bet`, `casino`, `slot`, `pariu`, `777`).
3. `shield/ShieldVpnService.kt`:
   - VPN-ul are rută doar spre serverul DNS virtual, deci restul traficului nu trece prin el;
   - un domeniu blocat primește `NXDOMAIN`;
   - restul cererilor DNS merg mai departe printr-un socket protejat cu `protect()`;
   - un domeniu suspect se clasifică în fundal;
   - cât scutul e activ, apare o notificare permanentă.
4. `shield/ShieldSyncWorker.kt`: descarcă `GET /shield/lists` la pornire și apoi la fiecare 15 minute.
5. `ui/minor/MinorScreens.kt`: pornirea scutului (dialogul de acord pentru VPN), starea lui, notificarea de blocare cu categoria și ecranul de blocare cu „Cred că e o greșeală”.
6. Când VPN-ul e revocat sau oprit, aplicația trimite `POST /shield/status {active:false}` prin coada WorkManager.

## Verificare de mână (a etapei)

(criteriul: domeniul de test este blocat, un domeniu nou este clasificat o singură dată, oprirea VPN-ului trimite doar starea):

```bash
TA_C(){ curl -s -XPOST $B/shield/classify -H "authorization: Bearer $TA" -H "$J" -d "{\"domain\":\"$1\"}"; }
TA_C casino-test.solemtrix.ro; TA_C casino-test.solemtrix.ro   # a doua oară source=AI din cache; un singur fetch în log
docker compose exec postgres psql -U vatra -c "select domain,category,source from domain_verdicts where domain='casino-test.solemtrix.ro'"
```

Pe telefonul lui Andrei:

1. Oprești „DNS privat” din setări și pornești scutul din Vatra.
2. Deschizi în Chrome un domeniu din `gambling_test.txt`: pagina nu se încarcă, iar notificarea spune „Am blocat · jocuri de noroc”.
3. „Cred că e o greșeală” creează o contestație.
4. Deschizi `casino-test.solemtrix.ro`: prima dată se deschide, a doua oară este blocat.
5. Din setări, oprești VPN-ul: Ioana primește doar „O protecție s-a oprit” (punctul 10).

## Ce trebuie de la echipă

copia listei ONJN, lista de test pentru adulți și subdomeniul `casino-test` (opțional).

## Ce se taie primul

- Contestațiile; butonul doar confirmă.
- Sincronizarea listei dinamice; telefonul își actualizează lista doar din răspunsul la `classify`.
- Avertizarea la încredere mică.
- Toată etapa, dacă la H18 nu trece.

## Estimare

WP-A3 durează 3 h, WP-C3 6 h.

---

## Note de la agent

_Aici agentul notează ce lipsește din contracte, ce a rămas de verificat pe telefon și orice abatere._

### Ce s-a construit

Fișierele sunt în `android/app/src/main/java/ro/vatra/shield/` și `ui/minor/`. Listele stau în `app/src/main/assets/shield/` (`onjn.txt`, `gambling_test.txt`, `adult_test.txt`) și sunt copiate din `docs/research/`. În memorie intră 3.058 de domenii unice.

| Fișier | Ce face |
| --- | --- |
| `DnsPacket.kt` | Kotlin pur. Citește IPv4/UDP/DNS (id, nume, tip) și construiește NXDOMAIN, SERVFAIL și răspunsul reîmpachetat, cu sumele de control IP și UDP. `clampTtl` limitează TTL-urile |
| `ShieldRules.kt` | Listele din assets plus Room, cu potrivire pe sufix. Decizia: BLOCK doar pentru `MINOR_BLOCKED_CATEGORIES`, altfel ALLOW, cu marcaj „suspect” |
| `DnsTunnel.kt` | Bucla pe un fir dedicat (`Os.poll` 500 ms, apoi `read`). BLOCK primește NXDOMAIN pe loc, ALLOW pleacă la serverul real pe IO |
| `DnsForwarder.kt` | Un `DatagramSocket` cu `protect()`. Întâi DNS-ul rețelei de dedesubt, apoi 1.1.1.1, câte 1,5 s fiecare (≈3 s). Fără răspuns → SERVFAIL |
| `ShieldClassifier.kt` | `classify` în fundal, cu limitele de mai jos („Reparații după revizia de securitate”). BLOCK cu `source` nenul se salvează în Room; WARN dă o notificare |
| `ShieldVpnService.kt` | Configurează Builder-ul și prim-planul, tratează `onRevoke`/`onDestroy` și deduplică blocările (30 s pe domeniu) |
| `ShieldNotifications.kt`, `ShieldTexts.kt`, `ShieldStats.kt` | Notificările, textele în română și contorul zilnic |
| `ShieldStatusWorker.kt`, `ShieldSyncWorker.kt` | Starea scutului (`APPEND_OR_REPLACE`, fără retrimiterea aceleiași stări) și lista dinamică (acum și la fiecare 15 min) |
| `ui/minor/MinorScreens.kt`, `MinorParts.kt` | `MinorHomeScreen` și `BlockScreen`, plus componentele lor |

**Configurația VPN:** `addAddress(10.111.222.1/32)`, `addDnsServer(10.111.222.2)`, `addRoute(10.111.222.2/32)`, `allowFamily(AF_INET6)`, `setMtu(1500)`, `setBlocking(true)`, `setMetered(false)`, `addDisallowedApplication(ro.vatra)`.
- `allowFamily(AF_INET6)`: IPv6-ul telefonului nu e blocat și nu trece prin tunel.
- `setMetered(false)`: VPN-ul moștenește de la rețeaua de dedesubt dacă e „cu date limitate”.
- `addDisallowedApplication(ro.vatra)`: apelurile Vatra la server nu trec prin filtru.

`startForeground(…, SYSTEM_EXEMPTED)` se cheamă doar după `establish()`, în `try/catch`. Dacă sistemul refuză, rămâne o notificare permanentă simplă.

### Convenții noi (pentru integrator)

1. **Extra-ul de rută:** notificarea de blocare deschide `MainActivity` cu extra-ul String `"ro.vatra.route"`, cu valoarea `Routes.block(domain, category.wire)`. Constanta este `ShieldNotifications.EXTRA_ROUTE`. Intent-ul are flagurile `NEW_TASK | CLEAR_TOP | SINGLE_TOP`, iar PendingIntent-ul are `FLAG_IMMUTABLE | FLAG_UPDATE_CURRENT` și un requestCode diferit pe domeniu. MainActivity îl citește în `onCreate` și în `onNewIntent`. Textul notificării nu conține domeniul.
   - Pe main există deja `ro.vatra.app.EXTRA_ROUTE` și `MainActivity.intentFor(context, route)`, cu aceeași valoare; la merge, `ShieldNotifications` poate trece pe ele.
   - Am încercat local un merge al lui main peste acest branch (într-un branch temporar, apoi șters): fără conflicte, iar `assembleDebug lintDebug` trec.
   - Pe main, MainActivity ignoră rutele externe fără sesiune, deci atingerea notificării duce la `BlockScreen` doar pe un telefon intrat în familie.
2. **`ShieldController.lastError`:** `StateFlow<String?>`, adăugat fără să schimbe semnăturile existente. Ține motivul ultimei porniri eșuate, în română.
3. **Chei noi în `ShieldMetaKeys`:**
   - `BLOCKED_TODAY`, cu valoarea `aaaa-ll-zz|n`: contorul zilnic, singura urmă locală, fără domenii;
   - `STATUS_SENT`: ultima stare trimisă cu succes, ca aceeași stare să nu plece de două ori.

   `Daos.kt` nu s-a schimbat.
4. **„Ajutor acum”** pe `MinorHomeScreen`: `nav.navigate(Routes.helpNow) { launchSingleTop = true }`, cu `// TODO(integrare): HelpNowLauncher.open(nav)` (cerut de coordonator).
5. **Intrările de pe `MinorHomeScreen`:** „Ajutor acum”, „Cererile de ajutor” (→ `helperInbox`, doar dacă `Session.supported()` nu e gol), „Jurnal” și „Ce se trimite despre mine” (→ `consents`).
6. **Pornirea automată:** dacă acordul pentru VPN există deja, `MinorHomeScreen` pornește scutul singur, fiindcă la minori scutul e mereu activ. Serviciul primește `START_STICKY` și acceptă și `android.net.VpnService` („VPN permanent” din setări).
7. **Regulile scutului de pe server**, aplicate după mesajul coordonatorului:
   - `since=0` întoarce instantaneul complet: se șterg rândurile AI/REVIEW și se pun cele din `add`;
   - o versiune mai mică decât cea salvată (după `seed --reset`) duce tot la instantaneul complet;
   - workerii nu cheamă serverul dacă `Session.member()?.isMinor != true`, iar un 403 la liste se trece în liniște;
   - un `classify` cu `source: null` nu se salvează și poate fi reîncercat.

### Abateri și decizii

- **Domeniul suspect:** e PERMIS, iar răspunsul lui primește un TTL de cel mult 5 s, ca după verdict cererea următoare să ajungă iar la VPN. Chrome are însă cache-ul lui de nume (în jur de un minut) și refolosește conexiunile deschise. La demo, a doua deschidere se face într-un tab incognito sau după un minut.
- **Fără istoric de domenii:**
  - pe telefon nu rămân verdictele ALLOW sau WARN;
  - în Room ajung doar verdictele BLOCK (din `classify` sau din liste);
  - deduplicarea și harta „clasificat în sesiune” stau doar în memorie;
  - logurile nu conțin domenii, doar tipuri de erori, acțiuni și durate.
- **Ce se aruncă din tunel:** TCP spre portul 53 sau 853 și fragmentele IP. Rezolvatorul Android revine la UDP. Un răspuns mai mare decât MTU-ul se scrie întreg, nefragmentat, în tun (merge cu tun-ul din Linux).
- **Filtrul pe nume:** `bet`, `casino`, `slot`, `pariu`, `777`, plus `cazino`, `poker`, `jackpot`, `roulette`, `ruleta`, `pacanele`, `bingo` și, pentru adulți, `porn`, `xxx`, `hentai`, `nsfw`, `escort`. Numele `.arpa`, `.local`, `.lan`, `.home` și `.internal` nu se clasifică niciodată.
- **Pictograma notificărilor:** `android.R.drawable.ic_lock_lock`, din sistem, fiindcă `res/drawable` nu e al acestui WP.
- **`Session.member()` fără `isMinor`:** pe telefonul pornit cu „Sunt minor, am scutul”, fără invitație, scutul merge local, dar starea și lista dinamică nu pleacă.

### Reparații după revizia de securitate (commit separat „fix: …”)

1. **Nume care nu sunt nume de gazdă.** `DnsQuery.labels` păstrează etichetele exact cum au venit, iar `ShieldRules.decide(labels)` potrivește doar sufixele formate din etichete valide (`DnsPacket.isHostLabel`).
   - Un „.” din interiorul unei etichete nu devine separator, deci `\x01.superbet.ro` e blocat ca `superbet.ro`.
   - Un nume invalid care nu e în liste primește NXDOMAIN și nu mai pleacă la upstream: octeți ciudați, spații, „.” într-o etichetă, peste 253 de caractere.
   - La fel o întrebare trunchiată sau cu compresie.
   - Rădăcina („.”) se trimite mai departe.
2. **Limitele clasificării.**
   - Harta e LRU, cu cel mult 512 intrări, iar intrările expiră: un verdict după 30 min, o eroare după 60 s, o cerere agățată după 60 s.
   - Pe un domeniu înregistrabil (ultimele două etichete) se clasifică cel mult 4 nume; după aceea se clasifică domeniul înregistrabil însuși, iar un BLOCK pe el acoperă toate subdomeniile.
   - Cel mult 4 cereri simultane și o găleată de 10 jetoane (10 pe minut). Peste limită, domeniul rămâne permis până la o interogare ulterioară.
   - Logul spune o dată pe minut câte domenii au fost amânate, fără să le numească.

Verificat pe emulator, cu pachete DNS brute trimise prin `nc` la `10.111.222.2:53`:
- `\x01.superbet.ro`, `a.superbet|ro` (punct în etichetă), `\x01.example.com`, `no.such host.example.com` → NXDOMAIN de la noi (`nscount=0`, nu de la upstream);
- doar primul a numărat ca blocare și a dat notificarea;
- întrebarea trunchiată → NXDOMAIN de 12 octeți;
- `example.com` → răspunsul real;
- `a1`…`a6.casino-zz.example` → 4 cereri pentru nume, una pentru `casino-zz.example`, apoi nimic;
- 9 domenii `bet-qN` → încă 5 cereri până s-a golit găleata, apoi „Limita de clasificări atinsă”.

### Ce am verificat efectiv

- `cd android && ./gradlew assembleDebug lintDebug`: trec, lint fără nicio problemă (din `local.properties` local).
- **`DnsPacket`** pe JVM, într-un proiect separat din scratchpad, nu în repo. Pachetele de test le-a construit Python, iar ieșirea am verificat-o cu dnspython și cu sume de control calculate independent:
  - citirea id/nume/tip/etichete, cu litere mici;
  - respinse: fragment, TCP, portul 853, QR=1, pachet scurt; pointer de compresie → `questionReadable=false`; caractere invalide → nume null, etichetele păstrate;
  - NXDOMAIN și SERVFAIL, cu întrebarea copiată și flagurile RD/RA;
  - sumele de control IP și UDP;
  - un răspuns real de la 1.1.1.1 reîmpachetat identic;
  - `clampTtl` (3452/152 → 5), cu OPT/EDNS neatins.
- **Pe un emulator Android 16 (API 36, arm64, AVD temporar):**
  - scutul pornește: dialogul de acord, „Cancel” afișează mesajul de refuz, „OK” pornește scutul;
  - serviciul e în prim-plan cu tipul `0x400` (`systemExempted`), notificarea permanentă „Scutul este activ”;
  - VPN-ul are doar ruta `10.111.222.2/32` și DNS-ul `10.111.222.2`;
  - `google.com` și `wikipedia.org` se rezolvă; `www.bet365.com`, `m.superbet.ro` și `pornhub.com` dau „unknown host” (sub 50 ms, fără rețea);
  - notificarea „Am blocat un site · conținut pentru adulți / jocuri de noroc”, fără domeniu; contorul de pe ecran: „Azi am blocat 3 site-uri.”;
  - cu un server fals pentru `classify`: `alphabet.com` (suspect, cuvântul „bet”) se deschide prima dată, verdictul BLOCK vine în 96 ms, apoi `alphabet.com` și `abc.alphabet.com` sunt blocate, inclusiv după reinstalare;
  - un BLOCK cu `source: null` nu se salvează și nu blochează;
  - „Uită VPN” din setări: `onRevoke` → „Scutul s-a oprit”, bucla se oprește, starea `false` intră în coadă (sărită aici, fiindcă emulatorul nu avea sesiune), notificarea dispare, internetul merge mai departe fără scut;
  - avertismentul „DNS privat” apare când modul e „nume de server”. Pe emulator, cu `dns.google` setat, blocarea a mers mai departe în primele secunde. Rezultatul nu e concludent, deci pe telefon DNS-ul privat se oprește oricum.

### Ce rămâne de verificat pe telefonul lui Andrei

Pregătire pentru demo:
- Setări → Rețea și internet → **DNS privat → Dezactivat**;
- Chrome → Setări → Confidențialitate și securitate → **„Folosește DNS securizat” dezactivat**, sau cel puțin fără un furnizor ales de mână (android-facts.md, C3).

Nu porniți „Blochează conexiunile fără VPN” pentru Vatra. VPN-ul rutează doar DNS-ul, așa că modul acesta ar tăia tot internetul. „VPN permanent” fără blocare e în regulă.

1. Instalare, invitația `ANDREI1`, „Pornește scutul” (notificări + acord VPN), apoi notificarea permanentă.
2. Chrome → un domeniu din `gambling_test.txt` (de exemplu `superbet.ro`): pagina dă eroare DNS, iar notificarea spune „Am blocat un site · jocuri de noroc”. Atingerea notificării deschide `BlockScreen`, care depinde de MainActivity de pe main (n-am putut-o încerca aici).
3. „Cred că e o greșeală”, cu motiv sau fără: răspunsul e „Am trimis. Până se verifică, regula rămâne activă.”. Verificați rândul din `domain_appeals`.
4. `casino-test.solemtrix.ro`, dacă există (azi nu se rezolvă): prima dată se deschide, a doua oară (tab incognito sau după un minut) e blocat. Pe server ar trebui să apară un singur `classify`.
5. Setări → VPN → Vatra → deconectare sau „Uită”: Ioana primește doar „O protecție s-a oprit”.
6. De confirmat:
   - `startForeground(systemExempted)` pe telefonul real (pe emulator a mers);
   - dacă rețeaua operatorului dă doar DNS IPv6 (forwarder-ul îl folosește direct, cu 1.1.1.1 ca rezervă).
