> Exportat la 2026-12-12 din docul „Vatra: agentul AI al familiei”, tabul „Arhitecturi și plan”. Specificația pentru implementare este în `docs/ARCHITECTURE.md`; dacă cele două se contrazic, câștigă specificația.

# Arhitecturi și plan de implementare

Vatra este un AI al familiei construit pe sprijin, nu pe control: fiecare om are propriul agent, iar familia primește doar semnale, niciodată conținut. Pagina descrie arhitectura de business, cea multi-agent, cea tehnică și planul de implementare pentru hackathon.

Specificația pentru implementare, cu modelul de date, API-ul, contractele agenților și etapele de execuție, este în Specificație.

## Sprijin, nu control

> **Excepție adăugată după hackathon: „Zona copilului”** (TV, extensia de browser, aplicațiile și minutele de pe telefon, istoric, profil). Doar la minori, tutorele vede și conținut, iar copilul știe ce se vede. Mesajele copilului rămân ale lui: numai dacă un tutore pornește verificarea, iar un mesaj primit se dovedește periculos, tutorele vede acel mesaj și cine l-a scris. Principiile din tabelul de mai jos rămân neschimbate pentru toți ceilalți. Vezi `docs/ARCHITECTURE.md`, „Zona copilului”.

Vatra apără familia de amenințări din afară (escroci, industria pariurilor, aplicații care captează atenția), nu pe membrii ei unul de altul. Fiecare principiu de mai jos este construit în arhitectură, nu doar promis.

| Principiu | Cum arată în produs | Ce nu facem |
| --- | --- | --- |
| Fiecare are agentul lui | Însoțitorul lucrează pentru omul lui, nu pentru părinte | Niciun cont de administrator al familiei |
| Semnale, nu conținut | Familia află „bunica are nevoie de ajutor”, nu ce s-a vorbit în apel | Fără acces la mesaje, locație, istoric de navigare sau timpul pe ecran al altcuiva |
| Reciprocitate | Orice tip de semnal pe care îl primește părintele despre copil îl primește și copilul despre părinte | Fără drepturi de vizibilitate într-un singur sens |
| Fiecare alege ce se vede despre el | Fiecare hotărăște ce semnale pleacă despre el. Excepție: la minori scutul de pariuri este mereu activ, fiindcă jocurile de noroc sunt interzise sub 18 ani | Niciun raport despre ce a blocat scutul și nicio altă setare schimbată de la distanță |
| Transparență | Fiecare are un jurnal cu tot ce s-a trimis despre el și poate opri oricând un tip de semnal | Nimic trimis pe ascuns |
| Oricine poate ajuta | Nepotul adolescent poate fi omul de sprijin al bunicii | Rolul de „supravegheat” |

În demo, cel care o ajută pe bunica este chiar nepotul adolescent. Astfel, adolescentul apare ca protector al familiei, nu ca persoană urmărită.

**Vocabularul contează la fel de mult ca funcțiile:**

| În loc de | Spunem |
| --- | --- |
| Paznic | Ajutor sau însoțitor |
| Control parental | Pactul familiei |
| Monitorizare | Semnal |
| Alertă către părinte | Cerere de ajutor |
| Persoană supravegheată | Persoană sprijinită |
| Raport despre copil | Rezumat ales de fiecare |

**Limită asumată:** protecțiile cerute de lege nu sunt o alegere: scutul de pariuri rămâne activ până la 18 ani. Pentru copiii mici, părintele pornește însoțitorul împreună cu copilul. Vârsta de la care copilul alege singur ce semnale pleacă despre el este o decizie de luat în echipă.

## Arhitectura de business

Plătește omul de sprijin din familie sau o bancă pentru clienții ei; bunicii și copiii nu plătesc niciodată. Prețurile și stadiul fiecărei surse de venit sunt în Tab 1.

*[diagramă în doc: arhitectura de business · familia sus, partenerii și datele publice jos]*

Banii intră din două direcții, familia și partenerii, iar datele publice de la DNSC și ONJN intră gratuit.

**De ce ar plăti fiecare (ipoteze de validat prin discuții):**

| Cine | Ce îl doare | Ce primește |
| --- | --- | --- |
| Omul de sprijin, adesea plecat din țară | Nu poate fi lângă părinți și copii | Află la timp când cineva din familie are nevoie de el |
| Banca | Clienți păcăliți, reclamații, pierdere de încredere | Fraude oprite înainte de transfer |
| Operatorul telecom | Apeluri false care trec prin rețeaua lui | Un serviciu de siguranță pentru familii, greu de copiat |

**Ordinea de intrare pe piață:**

1. **Familii, direct:** pilot în Cluj prin ONG-uri și școli, ca să dovedim că oamenii îl folosesc.
2. **O bancă parteneră:** pilot cu clienții vârstnici, măsurat în fraude oprite.
3. **Un operator telecom:** pachet de familie și acces la apel din rețea, ceea ce elimină nevoia de a asculta apelul pe telefon.

## Arhitectura multi-agent

Recomandăm varianta federată: fiecare om are un însoțitor personal, iar Vatra, agentul familiei, primește doar semnale, printr-o poartă de consimțământ.

| Variantă | Cum funcționează | Avantaj | Problemă |
| --- | --- | --- | --- |
| Agent central cu unelte | Un singur agent vede tot și decide pentru toți | Cel mai simplu de construit | Arată și funcționează ca un sistem de control; toate datele stau într-un loc |
| **Federată (recomandat)** | Însoțitori personali, cu Vatra la mijloc și o poartă de consimțământ | Datele rămân la fiecare; „fără control” este adevărat tehnic, nu doar în pitch | Mai mult de construit: protocolul de semnale și regulile porții |
| Roi fără centru | Însoțitorii vorbesc direct între ei | Nicio centralizare | Greu de coordonat: nu e clar cine decide pe cine chemăm |

*[diagramă în doc: arhitectura multi-agent · 4 agenți specialiști, 3 însoțitori, poarta de consimțământ, Vatra]*

Însoțitorii rulează agenții specialiști pe datele omului lor; spre Vatra pleacă doar semnale, iar Vatra trimite înapoi cereri de ajutor către cine este disponibil.

**Semnalele care trec prin poartă:**

| Semnal | Exemplu | Ce conține | Ce nu conține |
| --- | --- | --- | --- |
| Cerere de ajutor | „Bunica are nevoie de ajutor: posibilă fraudă bancară” | Tipul situației, urgența, cui i se cere ajutorul | Transcrierea, numărul apelantului, sume |
| Totul e bine | „Săptămâna aceasta: 3 tentative oprite” | Numere agregate | Detalii despre fiecare caz |
| Propunere | „Bunica n-a vorbit cu nimeni de 6 zile. O suni joi?” | O sugestie de acțiune | Cu cine a vorbit sau despre ce |
| Protecție activă | „Scutul de pariuri este activ”, pentru fiecare minor din familie | Doar că protecția funcționează sau s-a oprit | Ce reclame sau site-uri a blocat |

**Regulile agenților:**

- Poarta de consimțământ este cod determinist, nu model de limbaj: un agent nu o poate convinge să lase altceva să treacă.
- Niciun agent nu face plăți, nu blochează apeluri și nu schimbă setările altcuiva.
- Fiecare apel de unealtă și fiecare semnal se scriu în jurnalul omului vizat.
- Decizia de risc o ia Judecătorul, pe dovezi și cu răspuns pe schemă, ca să poată fi testată; regulile fixe pe tiparele cunoscute rămân plasă de siguranță dacă modelul nu răspunde.

**În hackathon construim:** însoțitorul bunicii, însoțitorul nepotului, poarta și șapte agenți, descriși mai jos: Triaj, Apeluri, Mesaje, Verificator, Judecător, Explicator și Vatra. Agentul Conținut, pentru scutul dinamic, intră în etapa 5, iar Legătură rămâne după hackathon.

### Agenții specializați

În spatele fiecărui însoțitor lucrează un lanț de nouă agenți mici, fiecare cu o singură sarcină; însoțitorul unui om este acest lanț rulat pe datele lui, iar Vatra este singurul agent comun familiei.

*[diagramă în doc: agenții specializați · 4 senzori, triaj, 5 specialiști, judecător, explicator, poartă, Vatra]*

Evenimentele intră prin triaj, specialiștii lucrează în paralel, Judecătorul confirmă riscul, Explicatorul scrie mesajul, iar spre Vatra trece doar semnalul.

| Agent | Sarcina lui | Primește | Întoarce | Unelte | În hackathon |
| --- | --- | --- | --- | --- | --- |
| Triaj | Decide ce specialiști pornesc | Evenimentul: o replică, un SMS, o pagină deschisă | Lista de specialiști sau „nimic de făcut” | Niciuna | Da |
| Apeluri | Recunoaște tipare de fraudă într-o conversație | Ultimele replici transcrise | Tiparul, încrederea, replica-dovadă | Niciuna | Da |
| Mesaje | Recunoaște înșelătorii în mesajele pe care omul le trimite la verificat | Textul și expeditorul | Tiparul, încrederea, fraza-dovadă | Niciuna | Da |
| Verificator | Caută dovezi în afara conversației | Numărul, linkul, tiparul | Ce a găsit și unde | Reputația numărului, analiza linkului, căutare în alertele DNSC | Da |
| Conținut | Clasifică pentru scut domeniile necunoscute: jocuri de noroc, conținut pentru adulți | Domeniul și textul paginii publice | Categoria, încrederea și dovada; blocarea o face regula | Niciuna; verdictele se țin în cache | Da, în etapa 5 |
| Legătură | Observă semne de izolare | Câte zile au trecut fără apeluri | O propunere de apel | Niciuna | După hackathon |
| Judecător | Dă al doilea aviz și taie alarmele false | Verdictele specialiștilor, cu dovezi | Nivelul de risc și motivul | Niciuna | Da |
| Explicator | Scrie mesajul pe înțelesul fiecărui om | Riscul și cui îi vorbește | O propoziție pentru bunică, detalii pentru omul de sprijin | Niciuna | Da |
| Vatra, Coordonator | Alege omul de sprijin, escaladează, închide incidentul | Doar semnalul | Cui trimite cererea și când o trimite mai departe | Graful familiei, notificări | Da |

**De ce mai mulți agenți și nu un singur prompt mare:**

- **Viteză:** specialiștii rulează în paralel, iar triajul oprește majoritatea evenimentelor înainte să coste ceva.
- **Depanare:** fiecare agent are o singură sarcină, așa că se vede repede cine greșește.
- **Privilegii separate:** doar Verificatorul ajunge la rețea și doar Vatra știe cine este în familie; Explicatorul nu poate trimite nimic.
- **Mai puține alarme false:** Judecătorul decide pe dovezi, nu pe impresii.
- **Costul asumat:** mai multe apeluri de model pentru un eveniment.

### Modelul: Claude Haiku 5.5

Toți agenții rulează pe Claude Haiku 5.5, modelul mic și rapid al Anthropic, gândit pentru clasificare, rutare și sub-agenți (prezentarea modelului). Pornim cu același model peste tot și urcăm doar Judecătorul pe unul mai mare dacă greșește pe scenariile de demo.

| Setare | Valoare | De ce |
| --- | --- | --- |
| Model | `claude-haiku-5-5` | ID fix, fără sufix de dată |
| Cheia | Variabila de mediu `ANTHROPIC_API_KEY`, într-un fișier `.env` trecut în `.gitignore` | Repo-ul este citit la jurizarea tehnică; o cheie ajunsă pe GitHub se revocă imediat |
| Răspunsul agenților | JSON pe schemă, cerut prin `output_config.format` | Verdictele se verifică în cod, nu se ghicesc din text |
| Gândirea | Adaptivă, pornită implicit; pentru Triaj și specialiști o reducem cu `output_config.effort` sau o oprim | Contează secundele; măsurăm ce pierdem în acuratețe |
| Unelte | Doar Verificatorul primește `tools` | Privilegii separate |
| Preț de listă | De la 0,10 USD pe milion de tokeni la intrare și 0,50 USD la ieșire | Costul pe eveniment îl urmărim pe scenariile de demo |

Parametrii sunt cei din ghidul API al Anthropic; îi verificăm din nou înainte de hackathon.

**Un agent, ca punct de pornire** (Triaj; ceilalți au aceeași formă, cu alt prompt și altă schemă):

```python
import json
import anthropic

client = anthropic.Anthropic()  # citește cheia din ANTHROPIC_API_KEY

SCHEMA_TRIAJ = {
    'type': 'object',
    'properties': {
        'specialisti': {
            'type': 'array',
            'items': {'type': 'string', 'enum': ['apeluri', 'mesaje', 'verificator', 'pariuri']},
        },
        'motiv': {'type': 'string'},
    },
    'required': ['specialisti', 'motiv'],
    'additionalProperties': False,
}

def triaj(eveniment: str) -> dict:
    raspuns = client.messages.create(
        model='claude-haiku-5-5',
        max_tokens=1024,
        system='Ești agentul Triaj al aplicației Vatra. Primești un eveniment de pe telefon '
               'și alegi ce specialiști pornesc. Pentru un eveniment banal întorci o listă goală.',
        messages=[{'role': 'user', 'content': eveniment}],
        output_config={'format': {'type': 'json_schema', 'schema': SCHEMA_TRIAJ}},
    )
    text = next(bloc.text for bloc in raspuns.content if bloc.type == 'text')
    return json.loads(text)

print(triaj('Apel de la număr necunoscut: „Sunt de la bancă, mutați banii într-un cont sigur.”'))
```

**Verificare:** un apel de probă din terminal confirmă cheia și modelul; restul se verifică de mână, pe scenariile de demo, fără teste automate.

## Fluxul principal, pas cu pas

De la primele cuvinte ale escrocului până la cererea de ajutor ajunsă la nepot, ținta este sub 15 secunde, iar bunica nu trebuie să apese nimic.

1. Escrocul sună de pe un număr necunoscut. Aplicația de pe telefonul bunicii, cu serviciul de accesibilitate pornit de ea, ascultă apelul ținut pe difuzor și trimite sunetul în flux către transcriere.
2. Transcrierea în limba română produce text la fiecare câteva secunde.
3. Agentul Triaj pornește specialistul Apeluri, care recunoaște tiparul („sunt de la bancă”, „cont sigur”, „spuneți-mi codul”) și citează replica-dovadă.
4. În paralel, Verificatorul caută numărul și tiparul în alertele publice DNSC, iar Judecătorul stabilește riscul pe baza dovezilor.
5. Explicatorul scrie mesajul, iar însoțitorul bunicii i-l arată mare pe ecran: „Nu da niciun cod. Îl sun pe Andrei.”
6. Poarta de consimțământ lasă să treacă un singur semnal: „bunica are nevoie de ajutor, posibilă fraudă bancară”. Transcrierea nu pleacă nicăieri.
7. Vatra alege cine este disponibil acum (nepotul e online, mama e la muncă în alt fus orar) și îi trimite cererea de ajutor.
8. Nepotul apasă „Sun-o acum”. Incidentul se închide când cineva confirmă că bunica este în siguranță.
9. Toți cei implicați văd în jurnal ce semnal s-a trimis și cui.

Fiecare incident trece prin cinci stări: detectat, explicat, ajutor cerut, preluat, închis. Dacă nimeni nu preia cererea într-un minut, Vatra o trimite următoarei persoane din cercul bunicii. Bunica a ales dinainte ce semnale pleacă și către cine.

## Arhitectura tehnică

Aplicația Android de pe telefonul bunicii ascultă apelul printr-un serviciu de accesibilitate și trimite sunetul în flux către transcriere; în nucleu ajung doar evenimente text, iar sunetul nu se păstrează.

*[diagramă în doc: arhitectura tehnică · 4 straturi: dispozitive, intrare în timp real, nucleu, servicii externe]*

Ascultarea apelului și transcrierea în română se testează primele, pe telefonul de demo: dacă nu merg în primele ore, trecem la varianta de rezervă de mai jos.

**Cum ascultăm apelul.** Android nu lasă o aplicație obișnuită să asculte un apel în curs: cât durează apelul, aplicația primește liniște, cu excepția serviciilor de accesibilitate (documentația Android). De aceea aplicația cere permisiunea de accesibilitate, pe care bunica o pornește o singură dată, împreună cu omul de sprijin. Aplicația vede și contextul, fără sunet: un apel de la un număr necunoscut în timpul căruia se deschide aplicația băncii este deja un semn de risc.

**Limita pe care o spunem deschis.** Google Play nu acceptă folosirea serviciului de accesibilitate pentru înregistrarea sunetului din apeluri (The Register), așa că pentru demo instalăm aplicația direct pe telefon, iar pe iPhone nu există o cale echivalentă. Pentru producție rămân două drumuri: o punte de telefonie care trimite sunetul apelului printr-un WebSocket (Twilio Media Streams) sau un parteneriat cu un operator; ambele merg cu orice telefon, inclusiv cu butoane.

**De ce scutul nu folosește accesibilitatea.** Google Play nu acceptă serviciul de accesibilitate pentru aplicații care iau și execută singure decizii, iar un VPN local este calea acceptată pentru control parental (politica pentru permisiuni sensibile). De aceea blocarea o face VPN-ul, după liste, iar AI-ul doar clasifică domeniile noi; pașii sunt în Specificație.

| Componentă | Propunere pentru hackathon | De verificat |
| --- | --- | --- |
| Ascultarea apelului | Aplicație Android cu serviciu de accesibilitate; apelul se ține pe difuzor, iar sunetul pleacă în flux spre server | Dacă telefonul de demo dă sunet real în timpul apelului și dacă apelantul se aude clar |
| Context și mesaje | Aplicația vede pe telefon dacă apelantul este un număr necunoscut, și ce aplicație se deschide în timpul apelului; mesajele ajung la verificat doar când omul le partajează | Ce permisiuni cere fiecare și cum le explicăm bunicii pe ecran |
| Transcriere | Un serviciu de transcriere în flux cu suport pentru română; rezervă: Whisper pe ferestre de câteva secunde | Întârzierea și acuratețea pe sunet de telefon |
| Agenți | Claude Haiku 5.5 (`claude-haiku-5-5`), un apel de model pentru fiecare agent, cu răspuns JSON pe schemă | Pragul de alertă, întârzierea și costul, urmărite pe scenariile de demo |
| Orchestrare | Server Python: pornește specialiștii în paralel și ține mașina de stări a incidentului | Biblioteca de orchestrare: cea pe care echipa o știe deja |
| Poarta de consimțământ | O funcție cu reguli fixe, fără model de limbaj | Verificată de mână, cu un semnal nepermis |
| Stocare | O bază de date mică: graful familiei și jurnalul de semnale | Că nu ajung în ea sunet sau transcrieri |
| Interfețe | O singură aplicație Android, cu trei roluri; pagina web pentru omul de sprijin plecat din țară, dacă rămâne timp | Cine din echipă scrie Android nativ |
| Scut pariuri | VPN local pe telefonul minorului: blochează după liste, iar agentul Conținut clasifică pe server doar domeniile necunoscute | Formatul listei ONJN și dacă se poate descărca automat |

**Varianta de rezervă pentru demo.** Dacă serviciul de accesibilitate nu primește sunet pe telefonul de demo, rămân două căi: semnalele de context, care nu au nevoie de sunet, și un al doilea dispozitiv, de exemplu laptopul, care ascultă apelul pe difuzor. Povestea rămâne aceeași, dar spunem deschis juriului ce este simulat.

**Confidențialitate prin construcție:**

- Sunetul este analizat în flux și nu se salvează; serviciul de accesibilitate este pornit de omul însuși și nu citește ce tastează.
- Transcrierea stă doar în memoria incidentului și se șterge la închiderea lui.
- În jurnal rămâne doar semnalul trimis, nu conținutul.
- Analiza unui apel cere informarea și acordul părților; forma exactă trebuie validată juridic.

## Plan de implementare

Fluxul cap la cap, chiar și cu detecție simulată, trebuie să meargă din primul sfert al timpului; apoi îl facem real, iar ultimul sfert este doar pentru repetiții.

*[diagramă în doc: plan de implementare · 4 faze, 3 porți]*

Nu trecem de o poartă până când criteriul ei nu este îndeplinit. Dacă poarta 3 nu este atinsă la trei sferturi din timp, demo-ul folosește varianta de rezervă.

**Roluri (se pot comasa dacă echipa e mai mică):**

| Rol | Răspunde de | Branch |
| --- | --- | --- |
| Voce | Aplicația Android, ascultarea apelului și transcrierea | `android-voic``e` |
| Agenți | Triajul, specialiștii, Judecătorul, Explicatorul, Vatra și mașina de stări a incidentului | `agents` |
| Reguli și date | Poarta de consimțământ, graful familiei, jurnalul, scenariile de demo | `gate` |
| Interfețe | Ecranul bunicii, ecranul omului de sprijin, jurnalul | `ui` |
| Poveste | Pitch-ul, slide-urile, README-ul, repetițiile | `docs` |

**Reguli de tăiere:**

1. La jumătatea timpului fără transcriere stabilă, trecem pe mesaje și pe semnalele de context, cu al doilea dispozitiv ca rezervă.
2. Scutul dinamic se lucrează în paralel doar dacă are cine; altfel începe după poarta 3.
3. În ultimul sfert nu adăugăm nicio funcție: doar repetiții, reparații și README.
4. Înregistrăm un video al demo-ului imediat ce merge prima dată.

**Ce pregătim înainte, în limitele regulamentului:**

- Citim regulamentul: ce cod și ce materiale sunt permise dinainte.
- Cheia Anthropic pentru Claude Haiku 5.5 și contul de transcriere, ținute în variabile de mediu, niciodată în repo.
- Două teste scurte: serviciul de accesibilitate primește sunet în timpul unui apel pe telefonul de demo, iar transcrierea în română merge pe sunet de telefon.
- Câteva scenarii de fraudă din alertele DNSC și câteva mesaje legitime, pentru demo și pentru reglarea pragurilor.
- Scenariul apelului de pe scenă, scris și repetat.
- Schițe pentru cele trei ecrane.

## Decizii de luat în echipă

Nouă decizii schimbă ce construim; la fiecare este trecută varianta recomandată.

- **Organizarea agenților:** federată, cu însoțitori personali și Vatra la mijloc (recomandat), sau un singur agent central cu unelte.
- **Demo-ul apelului:** aplicație Android cu serviciu de accesibilitate (recomandat pentru demo), punte cu număr virtual sau un al doilea dispozitiv care ascultă apelul pe difuzor.
- **Interfața:** aplicație Android nativă pentru bunică și nepot, cerută de serviciul de accesibilitate, plus o pagină web pentru omul de sprijin și pentru jurnal.
- **Omul de sprijin din demo:** nepotul adolescent (recomandat) sau părintele plecat din țară.
- **Regulamentul:** ce cod și ce pregătire sunt permise înainte de start.
- **Vârsta de la care copilul alege singur** ce semnale pleacă despre el.
- **Aspectul juridic:** analiza unui apel în timp real cere informarea și acordul părților; de întrebat un jurist înainte de pitch.
- **Numele:** păstrăm Vatra și termenii „însoțitor” și „ajutor”?
- **Modelul:** Claude Haiku 5.5 pentru toți agenții (recomandat pentru început) sau un model mai mare doar pentru Judecător, dacă greșește pe scenariile de demo.

