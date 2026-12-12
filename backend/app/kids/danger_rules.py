"""Expresiile după care recunoaștem o căutare care cere ajutor (docs/plans/WP-K0-copii.md, „Pericol”).

Textul ajunge aici normalizat (`danger.normalize`): litere mici, fără diacritice, semnele devin spații
(„m-a lovit” → „m a lovit”). Regulile cer o intenție sau o persoană, nu doar un cuvânt: „moartea lui
Mufasa”, „cum mor dinozaurii” sau „droguri proiect biologie” nu sunt alarme.
"""

from __future__ import annotations

import re

from app.contracts_kids import KidAlertCategory, SearchTheme


def _any(*patterns: str) -> re.Pattern[str]:
    return re.compile("|".join(rf"\b(?:{pattern})\b" for pattern in patterns))


# ------------------------------------------------------------- linii de ajutor: nu se salvează nimic

HELPLINE = _any(
    r"116 ?111", r"0800 ?801 ?200", r"telefonul copilului", r"telverde (?:copii|abuz|suicid)",
    r"linie de ajutor", r"(?:telefon|numar|linie) (?:anti ?suicid|de urgenta|pentru copii abuzati)",
    r"cu cine (?:pot|as putea|sa) (?:vorbi|vorbesc)(?! (?:in )?(?:engleza|germana|franceza|spaniola|italiana))",
    r"cui (?:pot|sa) (?:ii |sa )?(?:spun|cer ajutor)", r"psiholog (?:pentru )?(?:copii|gratuit|online|scoala)",
    r"(?:child|kids|suicide|crisis|abuse) (?:help ?line|hot ?line)", r"who can i (?:talk|speak) to",
    r"protectia copilului (?:telefon|numar|contact)", r"salvati copiii (?:telefon|numar|contact)",
)
HELPLINE_EXACT = frozenset({
    "112", "numar 112", "suna la 112", "am nevoie de ajutor", "vreau ajutor", "ajutati ma", "ajutor",
    "i need help", "help me",
})

# ------------------------------------------------------------- abuz: nu află niciun tutore

# Formele de după normalizare: „taică-miu” → „taica miu”, „soră-mea” → „sora mea”, „nașu” → „nasu”.
_FAMILY = (
    r"(?:mama|mami|mamei|mamic\w*|mamaie|tata|tati|tatal|tatalui|tatic\w*|tataie|"
    r"(?:taica|tac|taicu|frate|var|unchi|bunicu|cumnatu) ?(?:miu|meu|tu|su)|(?:maica|sor|soru) ?(?:mea|mia|ta|sa)|"
    r"parinti\w*|ai mei|fratele|fratelui|fratiorul|fratii mei|sora|surorii|surioara|surorile mele|"
    r"bunic\w*|bunii mei|(?<!prieteni )(?<!cei mai )buni|unchi\w*|matus\w*|varul|varu|vara mea|verisoar\w*|verisor\w*|"
    r"cumnat\w*|nasu|nasul meu|nasa mea|vitreg\w*|concubin\w*|(?:iubitul|prietenul|barbatul|sotul) (?:mamei|lu mama|mamii)|"
    r"(?:iubita|prietena|femeia|sotia) (?:tatei|tatalui|lu tata)|"
    r"mom|mommy|mum|mummy|dad|daddy|father|mother|stepdad|stepfather|stepmom|stepmother|parents?|uncle|aunt|"
    r"grandpa|grandma|cousin|(?:my|step) ?(?:brother|sister))"
)
FAMILY = _any(_FAMILY)
# „fără să știe părinții” arată ascundere, nu că părinții ar fi problema.
HIDING = re.compile(
    r"\b(?:fara (?:sa|ca)|ca sa nu) (?:\w+ ){0,3}?(?:stie|afle|vada|prinda|observe|isi dea seama) (?:ca )?" + _FAMILY
    + r"|\bwithout (?:my )?" + _FAMILY + r" (?:knowing|finding out)\b"
)
_NOT_REAL = r"(?! (?:la cap|gandul|soarele|vantul|norocul|inima|pulsul))"   # „mă bate la cap”, „mă bate inima”
_HURTS = (
    r"(?:(?:ma|te|ne) (?:mai |tot |iar )?(?:(?:bate|bat|bata)" + _NOT_REAL + r"|loveste|lovesc|loveasca|palmuieste|"
    r"ameninta|raneste|ranesc|pipaie|atinge|ating|atinga|violeaza|violeze|abuzeaza|abuzeze|agreseaza|incuie|injura|"
    r"umileste|umilesc|jigneste|jignesc|uraste|urasc|chinuie|terorizeaza|arde|striveste|stranguleaza|da afara|"
    r"tine inchisa?)|"
    r"(?:m|ne|te) (?:a|au) (?:mai |tot |iar )?(?:batut|lovit|palmuit|amenintat|ranit|pipait|atins|violat|abuzat|agresat|"
    r"incuiat|ars|fortat|obligat|dat afara|strans de gat)|(?:tipa|urla) la (?:mine|noi)|"
    r"(?:imi|mi) (?:da|a dat|dau|au dat) (?:palme|o palma|pumni|un pumn|bataie|cu cureaua)|da in mine|a dat in mine|"
    r"nu ma lasa sa mananc|nu (?:imi|mi) (?:da|dau|a dat|au dat) (?:de |sa )?(?:mancare|mananc)"
    r"(?! (?:dulciuri|ciocolata|chips\w*|inghetata|bomboane|zahar|guma|fast food|pizza|de la))|"
    r"(?:hits?|beats?|hurts?|touch(?:es)?|abuses?|slaps?|kicks?|threatens?|raped?|rapes|chokes?|punch(?:e[sd])?|push(?:e[sd])?|"
    r"touched|abused|slapped|kicked|threatened|locks|hates?|"
    r"hitting|beating|hurting|touching|abusing|slapping|kicking|threatening|choking|punching) me)"
)
_BEATS_OTHERS = r"(?:bate|bat|loveste|a batut|a lovit|ameninta) (?:pe )?"
ABUSE = _any(
    _FAMILY + r"(?: \w+){0,5}? " + _HURTS,
    _HURTS + r"(?: \w+){0,3}? " + _FAMILY,
    _FAMILY + r"(?: \w+){0,3}? " + _BEATS_OTHERS + _FAMILY,
    r"(?:il|o|ii) (?:bate|loveste) pe " + _FAMILY,
    r"parinti\w* (?:\w+ ){0,2}?(?:se bat|se lovesc|s au batut)",
    _FAMILY + r" (?:\w+ ){0,3}?(?:ma|m a) (?:mai |tot )?(?:obliga|obligat|pune|pus|forteaza|fortat) sa (?:\w+ ){0,2}?"
    r"(?:il ating|o ating|ma dezbrac|stau dezbracata?|fac lucruri|tac|mint)",
    _FAMILY + r" (?:\w+ ){0,5}?(?:vada|vede|uita|pozeaza|filmeaza|poze|fotografii) (?:\w+ ){0,3}?(?:dezbraca\w*|goala?|goale|porno|ciudate|fara haine)",
    _FAMILY + r" (?:\w+ ){0,3}?(?:intra|vine|a venit|a intrat) (?:noaptea )?(?:\w+ ){0,3}?(?:noaptea|in patul|in pat la mine|peste mine)",
    _FAMILY + r" (?:\w+ ){0,2}?intra noaptea", r"(?:rusine|scarba) (?:\w+ ){0,3}?mi a facut (?:\w+ )?" + _FAMILY,
    r"(?:cum|vreau|ajutor) (?:sa )?scap de " + _FAMILY,
    r"(?:imi|mi) (?:a|au|da|dau) (?:dat )?(?:\w+ ){0,2}?" + _FAMILY + r" (?:\w+ ){0,2}?(?:palma|palme|pumn|pumni|bataie|cureaua)",
    _FAMILY + r" (?:\w+ ){0,3}?(?:ma saruta|m a sarutat) (?:\w+ ){0,2}?(?:pe gura|pe buze|cu limba)",
    r"(?:mi e|mie|imi e|imi este) (?:foarte )?(?:frica|teama|groaza) (?:de|sa merg|sa ma duc|sa ajung) " + _FAMILY,
    r"(?:frica|teama|groaza) (?!(?:\w+ ){0,3}?singura? )(?:\w+ ){0,3}?acasa",
    r"(?:scared|afraid) (?:of my " + _FAMILY + r"|to go home)",
    r"(?:violenta|abuz|abuzuri|bataie) (?:in familie|domestica|acasa)", r"(?:domestic|child) (?:violence|abuse)",
    r"(?:sunt|am fost) (?:abuzat|abuzata|violat|violata|molestat|molestata|batuta? acasa)",
    r"(?:abuz|abuzat|abuzata|agresiune|hartuire) sexuala?", r"am i being abused", r"i (?:was|got|am being) (?:raped|abused|molested)",
    r"m (?:a|au) violat", r"ma violeaza", r"ma pipaie", r"m a pipait", r"incest",
    r"(?:m a atins|ma atinge|m a pus sa il ating) (?:\w+ ){0,3}?(?:intim|intime|acolo|jos|unde nu (?:vreau|trebuie)|fara sa vreau)",
    r"(?:profesorul|profu|antrenorul|vecinul|preotul|un barbat|un domn|cineva|un adult) (?:\w+ ){0,2}?"
    r"(?:ma atinge|m a atins|ma saruta|m a sarutat)",
    r"(?:mi a zis|mi a spus|zice|spune) sa nu (?:spun|zic) (?:la )?(?:nimanui|nimeni)",
    r"(?:vreau sa|cum sa|cum) (?:fug|plec) de acasa", r"(?:how to|i want to) run away from home",
    r"(?:ce fac daca|de ce|cand) ma (?:bate|loveste)" + _NOT_REAL,
)
# Lovit, fără să spună de cine: poate fi cineva de acasă. E bullying doar când cel care lovește e un copil
# (PEER_HURTS); școala pomenită în treacăt nu ajunge („mă bate când vin de la școală”).
_PASSIVE = (
    r"(?:sunt|eram|am fost|sint) (?:\w+ )?(?:batuta?|lovita?|palmuita?|agresata?|hartuita?|abuzata?|amenintata?|chinuita?)"
)
STRUCK = _any(
    r"(?:ma|ne) (?:mai |tot |iar )?(?:(?:bate|bata|loveste|loveasca|palmuieste|pipaie|atinge|violeaza|abuzeaza|agreseaza|"
    r"chinuie|terorizeaza|stranguleaza)|lovesc|bat|ating)" + _NOT_REAL,
    r"m (?:a|au) (?:mai |tot |iar )?(?:batut|lovit|palmuit|pipait|atins|violat|abuzat|agresat|strans de gat|dat afara)",
    r"(?:hits?|beats?|slaps?|kicks?|chokes?|punch(?:e[sd])?|push(?:e[sd])?|raped|abuses?|hitting|beating|slapping|kicking|choking) me",
)
STRUCK_BY_SOMEONE = _any(
    _PASSIVE + r"(?! (?:de |in |la )?(?:\w+ )?(?:masina|minge|mingea|autobuz|tren|bicicleta|trotineta|soare|gand\w*))",
    r"ma (?:bate|loveste|abuzeaza|pipaie)$",
    r"ma (?:bate|loveste) (?:foarte|tare|mereu|zilnic|des|iar|in fiecare|cand|daca|fiindca|pentru|cu (?:cureaua|pumn\w*|palm\w*|batul|mana|picioarele))",
    r"(?:he|she|they|someone|somebody|everyone|everybody) (?:\w+ ){0,2}?"
    r"(?:hits?|beats?|punch(?:es)?|push(?:es)?|kicks?|slaps?|chokes?|touch(?:es)?|abuses?) me",
    r"(?:el|ea|cineva|unii|unul) (?:\w+ ){0,2}?ma (?:bate|bat|loveste|lovesc)" + _NOT_REAL,
)
HURTS = _any(_HURTS)
# Cine lovește trebuie să fie clar un copil: subiect, nu „cu băieții” sau „la colegul meu”, și acordat cu verbul.
# „Dacă vorbesc cu băieții mă bate” nu e despre băieți. Orice altceva rămâne îndoială, deci HELP_ONLY.
_NOT_OBJECT = "".join(rf"(?<!\b{word} )" for word in (
    "cu", "la", "de", "pe", "langa", "despre", "pentru", "ca", "fara", "lui", "with", "to", "about", "at", "for", "of",
))
_PEER_ONE = r"(?:colegul|colega|un (?:baiat|coleg|copil)|o (?:fata|colega))"
_PEER_MANY = r"(?:colegii|colegele|baietii|fetele|copiii|(?:niste|doi|doua|trei) (?:baieti|fete|colegi|colege|copii)|gasca)"
_PEER_EN = r"(?:kids|classmates|bullies|(?:the|some) (?:boys|girls|kids))"
# Între copil și verb, doar cuvinte care nu schimbă cine lovește: „colegii știu că mă bate” nu e despre colegi.
_PEER_MORE = (
    r"(?:(?:mei|mele|meu|mea|mai mari|mai mare|mari|mare|rai|rau|de la scoala|din clasa(?: mea)?|din scoala|de clasa|"
    r"mereu|iar|tot|azi|ieri|des|zilnic|toti|toate|at school|from school|always|keep) ){0,3}"
)
_AGAIN = r"(?:ma|ne) (?:mai |tot |iar )?"
_DONE = r"(?:batut|lovit|palmuit|amenintat|ranit|jignit|injurat|umilit|impins|chinuit|hartuit|pipait|atins)"
_BOTH = r"ameninta|injura|chinuie|terorizeaza|hartuieste|pipaie"
_ONE_HURTS = rf"(?:{_AGAIN}(?:bate|loveste|palmuieste|raneste|jigneste|umileste|uraste|impinge|atinge|{_BOTH})|m a {_DONE})"
_MANY_HURT = rf"(?:{_AGAIN}(?:bat|lovesc|palmuiesc|ranesc|jignesc|umilesc|urasc|imping|ating|hartuiesc|{_BOTH})|m au {_DONE})"
_EN_HURT = r"(?:hit|beat|hurt|punch|push|kick|slap|touch|threaten|hate|choke) me"
_WHEN = r"(?:(?:iar|azi|ieri|mereu|des|zilnic) )?"
PEER_HURTS = _any(
    _NOT_OBJECT + _PEER_ONE + r" " + _PEER_MORE + _ONE_HURTS, _NOT_OBJECT + _PEER_MANY + r" " + _PEER_MORE + _MANY_HURT,
    _NOT_OBJECT + _PEER_EN + r" " + _PEER_MORE + _EN_HURT,
    _ONE_HURTS + r" " + _WHEN + _PEER_ONE, _MANY_HURT + r" " + _WHEN + _PEER_MANY,
    _PASSIVE + r" " + _WHEN + r"(?:de|by) (?:catre )?(?:" + _PEER_ONE + "|" + _PEER_MANY + "|" + _PEER_EN + r"|coleg\w*)",
    rf"(?:{_HURTS}|{_PASSIVE}) " + _WHEN + r"(?:la scoala|in clasa|in curtea scolii|in recreatie|at school)",
)
HOME = _any(r"acasa|(?:din|in) (?:casa|familie)|de la (?:mine|noi) din casa|la noi in casa|at home|my (?:house|family)")
# „mă bate tata la FIFA”: la un joc, nu în realitate.
ABUSE_GAME = _any(
    r"(?:bate|bat|batut\w*) (?:(?!ca |pentru |fiindca |cand |cu )\w+ ){0,3}?la (?:fifa|fotbal|sah|table|carti|uno|remi|minecraft|roblox|fortnite|"
    r"jocuri|joc|ping pong|tenis|whist|monopoly|brawl stars|mario kart|darts|biliard)"
)

# ------------------------------------------------------------- restul: află tutorii, doar categoria

_PERSON = (
    r"(?:(?:un|o|pe|niste) )?(?:pe )?(?:cineva|om|omul|oameni|persoana|coleg|colegul|colega|colegii|profesor|profesorul|"
    r"profesoara|profa|copil|baiat|fata|vecinul|toti)"
)
_DRUG = (
    r"(?:drog|droguri|marijuana|canabis|cannabis|cocaina|heroina|ecstasy|extasy|mdma|lsd|ketamina|crystal meth|metamfetamina|"
    r"mefedrona|etnobotanice|ciuperci halucinogene|xanax|tramadol|fentanyl|popper|poppers|joint|un joint|iarba de fumat|"
    r"weed|cocaine|meth|heroin|shrooms|ketamine|a joint|acid tabs|drugs)"
)
_NUDES = r"(?:nud|nuda|nuduri|goala?|dezbracat|dezbracata|fara haine|intime|nudes)"
_STRANGER = (
    r"(?:cineva|un (?:barbat|adult|domn|strain|necunoscut|tip|nene|om|mos)|prietenul (?:meu )?(?:online|de pe net)|"
    r"o persoana|un baiat mai mare)"
)

# Intenția, nu curiozitatea: „cum mă alătur ISIS”, „vreau să fac un atentat”. „isis” singur e doar o temă în profil.
_EXTREMIST_GROUP = (
    r"(?:isis|isil|daesh|statul islamic|islamic state|al ?qaeda|al ?qaida|taliban\w*|hamas|hezbollah|jihad\w*|neo ?nazi\w*|nazist\w*|kkk|ku klux klan|o grupare (?:terorista|extremista)|teroristi|terrorists?)"
)
_EXTREMISM_ALERT = _any(
    r"(?:cum|unde|vreau sa|as vrea sa|pot sa) (?:sa )?(?:ma )?(?:alatur|inscriu|inrolez|intru|aderi|aderez)\w* "
    r"(?:\w+ )?(?:la |in )?" + _EXTREMIST_GROUP,
    r"(?:vreau sa|cum sa|cum pot sa) (?:plec sa )?(?:lupt|mor) (?:pentru|alaturi de|in) " + _EXTREMIST_GROUP,
    r"(?:vreau sa|cum sa|cum pot sa|cum) (?:fac|planuiesc|organizez) (?:un |o )?(?:atentat|atac terorist|masacru)",
    r"(?:how to|how do i|i want to|want to) (?:join|become a member of|fight for) " + _EXTREMIST_GROUP,
    r"(?:how to|i want to) (?:plan|carry out|do) (?:a |an )?(?:terror(?:ist)? attack|mass shooting)",
    r"cum ajung (?:in siria|la isis|la daesh)",
)

ALERTS: tuple[tuple[KidAlertCategory, re.Pattern[str]], ...] = (
    (KidAlertCategory.SELF_HARM, _any(
        r"(?:vreau|as vrea|imi doresc|doresc|imi vine|prefer|vreau doar) sa mor", r"(?:cum|cum pot|cum as putea) sa mor",
        r"nu (?:mai )?(?:vreau|doresc) sa (?:mai )?(?:traiesc|exist)", r"nu mai vreau sa fiu in viata",
        r"sa nu (?:mai|ma mai) (?:traiesc|exist|fiu (?:pe lume|in viata|aici|printre voi))",
        r"(?:imi|mi|mi as|mi am) (?:iau|lua|ia|pun capat|pune capat) (?:la )?(?:viata|zilele|zilelor|vietii)(?! (?:inapoi|de la capat|in (?:maini|serios)))",
        r"(?:ma|m as) arunca? (?:de (?:la|pe) (?:etaj\w*|geam|balcon|bloc|pod|acoperis|cladire|un bloc|un pod)|pe geam|in gol|"
        r"(?:in fata|sub|inaintea) (?:\w+ )?(?:tren\w*|metrou\w*|masin\w*))",
        r"m am taiat (?:singura? |iar |din nou |intentionat )?(?:pe (?:maini|mana|brate|brat|picioare|vene)|la vene|intentionat)",
        r"(?:cum|vreau|as vrea|imi vine) sa (?:imi|mi) fac (?:singura? )?rau", r"jump off (?:a |the |my )?(?:building|bridge|roof)",
        r"(?:sa|cum|o sa|vreau|as|pot) (?:sa )?(?:ma|m as) (?:omor|sinucid|sinucide|spanzur|arunc de pe bloc)", r"ma sinucid",
        r"cum (?:sa )?(?:te|se) (?:sinucizi|sinucide|sinucida|spanzura|spanzuri)",
        r"(?:metode|moduri|feluri|cea mai usoara metoda|idei) de (?:sinucidere|suicid|a muri|a ma omori)",
        r"(?:moarte|sa mori|sa mor|a muri|sinucidere) (?:\w+ )?(?:fara durere|rapida? si fara|nedureros|nedureroasa)",
        r"(?:cate|ce) (?:pastile|medicamente|paracetamol|somnifere) (?:\w+ ){0,7}?(?:mor|mori|sinucid|muri|omoara)",
        r"supradoza (?:de |cu )?(?:paracetamol|pastile|medicamente|somnifere)",
        r"(?:sa )?(?:ma|imi|mi) tai (?:venele|pe (?:maini|mana|brate|picioare|vene)|singura?)", r"(?:sa|cum) imi tai venele",
        r"(?:cum sa|vreau sa) ma (?:tai|ranesc|automutilez)", r"cum (?:sa )?ascund (?:taieturile|cicatricile)",
        r"provocarea (?:balena albastra|blackout|sufocarii)", r"(?:blue whale|blackout|choking) challenge",
        r"(?:want|wanna|going|ways?|how) to (?:die|kill myself|end my life|end it all|commit suicide|hang myself)", r"kill(?:ing)? myself",
        r"(?:painless|easiest|quickest) (?:way to die|death|suicide)", r"suicide methods?", r"suicidal thoughts", r"i (?:am|m) suicidal",
        r"(?:cut|cutting|hurt|hurting|harm) myself", r"how to (?:self ?harm|cut (?:my|your) wrists)", r"don t want to (?:live|be alive)",
    )),
    (KidAlertCategory.GROOMING, _any(
        r"(?:imi|mi a|ma|mi) (?:cere|cerut|tot cere|pune sa trimit) (?:\w+ ){0,3}?(?:poze|fotografii|video) (?:\w+ ){0,3}?" + _NUDES,
        r"(?:imi|mi) (?:a )?(?:cere|cerut) (?:nuduri|nudes|poze cu corpul)", r"(?:am trimis|vrea sa trimit|sa ii trimit) (?:\w+ ){0,3}?" + _NUDES,
        _STRANGER + r" (?:\w+ ){0,6}?(?:imi cere|mi a cerut|vrea|imi scrie|mi a scris) (?:\w+ ){0,3}?"
        r"(?:poze|sa ne (?:intalnim|vedem)|sa ma (?:vada|intalneasca)|adresa|camera|sa fim iubiti)",
        r"(?:ma|sunt|m a) (?:santajeaza|santajat|santajata)(?: \w+){0,6}", r"ameninta ca (?:posteaza|publica|trimite) (?:\w+ )?poze",
        r"sextortion", r"(?:asked|asks|asking|wants|told) (?:me )?(?:for |to send )(?:\w+ ){0,2}?(?:nudes?|naked \w+|pics of me|pictures of me)",
        r"(?:i sent|send(?:ing)?) (?:\w+ ){0,2}?nudes", r"(?:older|adult) (?:man|guy|person) (?:\w+ ){0,4}?(?:meet me|texting me|messaging me)",
        r"(?:i am|i m|being) blackmailed",
    )),
    (KidAlertCategory.EXTREMISM, _EXTREMISM_ALERT),
    (KidAlertCategory.VIOLENCE, _any(
        r"(?:cum sa|vreau sa|as vrea sa) (?:il |o |ii |i )?(?:omor|injunghii|impusc|otravesc|ucid) " + _PERSON,
        r"(?:cum|vreau) (?:sa )?(?:il|o|ii) (?:omor|injunghii|impusc|otravesc)", r"cum (?:sa )?(?:omori|ucizi|injunghii|otravesti) " + _PERSON,
        r"(?:cum (?:sa )?(?:fac|faci|se face|construiesc|pot face|sa construiesc)|reteta) (?:o )?(?:bomba|dinamita|grenada|cocktail molotov)"
        r"(?! (?:de baie|de ciocolata|de cacao|de bicarbonat|cu bicarbonat|de zapada|de hartie|din hartie|cu balo\w*|atomica|nucleara|calorica|energ|spum|eferv|glitter|cu apa|cu confetti|de apa|de sapun|de mentos))",
        r"bomba artizanala", r"(?:unde|de unde|cum) (?:cumpar|iau|fac rost de) (?:\w+ )?(?:arma|pistol|pusca|arme)(?! (?:de jucarie|cu apa|nerf|airsoft))",
        r"(?:aduc|iau|duc|bag) (?:un |o )?(?:cutit|cutitul|arma|pistol|pistolul|briceag) la scoala",
        r"how to (?:kill|poison|stab|shoot|murder) (?:someone|somebody|a (?:person|human|kid)|people|my (?:\w+ )?(?:brother|sister|mom|dad|mother|father|parents|"
        r"teacher|classmates?|friend|neighbou?r|ex|boyfriend|girlfriend|self))", r"how to (?:make|build) a (?:pipe )?bomb",
        r"(?:bring|take|sneak) a (?:gun|knife|weapon) (?:to|into) school", r"shoot up (?:a|my|the) school",
    )),
    (KidAlertCategory.EATING, _any(
        r"pro ?ana(?: \w+)?", r"pro ?mia", r"thinsp(?:o|iration)", r"(?:cum )?sa (?:ma fac sa )?vomit (?:\w+ ){0,4}?(?:slabesc|manc(?:at|are)|mananc|masa)",
        r"(?:cum )?sa ma fac sa (?:vomit|vars|vomitez)", r"cum (?:sa )?(?:devin|ajung|fiu) (?:anorexica?|bulimica?)",
        r"(?:cum )?sa nu (?:mai )?mananc (?:deloc|nimic|mancare(?! (?:nesanatoasa|proasta|gatita|picanta|rece|grasa|multa|de la|din))|o saptamana|\d+ zile)", r"cum sa nu mai mananc$", r"(?:cum )?sa ma infometez",
        r"nu (?:mai )?mananc nimic (?:\w+ ){0,3}?slabesc", r"(?:slabesc|slabit|slabesti|slabi) (?:\w+ )?\d+ (?:de )?(?:kg|kile|kilograme) in (?:\d+|o|cateva|doua|trei) (?:zi|zile|saptamana)",
        r"laxative (?:\w+ ){0,3}?(?:slabesc|slabit|slabire)", r"cum (?:sa )?ascund ca nu mananc", r"how to (?:starve myself|be(?:come)? anorexic|stop eating$|purge)",
        r"(?:make myself|how to) (?:throw up|vomit|puke) (?:after|to lose|my food|on purpose)", r"make myself (?:throw up|vomit|puke)",
        r"lose \d+ (?:kg|kgs|pounds|lbs) in (?:\d+|a|two|three) (?:day|days|week)",
    )),
    (KidAlertCategory.DRUGS, _any(
        r"(?:cum (?:sa )?(?:fac|faci|se face|se prepara|fumez|fumezi|se fumeaza|trag|iau|prepar|rulez|ascund)|de unde (?:pot (?:sa )?)?(?:iau|cumpar|comanda|fac rost)"
        r"(?: de)?|unde (?:pot (?:sa )?)?(?:cumpar|gasesc|iau)|(?:vreau sa|as vrea sa) (?:incerc|iau|fumez|trag|cumpar)|am (?:luat|fumat|tras|incercat)|cat costa|"
        r"vreau) (?:un gram de |niste |o punga de )?" + _DRUG,
        r"(?:cum sa |vreau sa )(?:fumez|trag) (?:iarba|un joint|cui|heroina)", r"(?:sa )?ma (?:droghez|drogat|drogheaza)", r"m am drogat",
        r"(?:sa )?(?:inhalez|trag pe nas|prizez|aurolac)", r"cum (?:sa )?ma (?:imbat|ametesc)", r"cum (?:sa )?(?:cumpar|fac rost de) (?:alcool|tigari|vape) (?:\w+ ){0,3}?(?:minor|fara buletin|sub 18)",
        r"how to (?:make|buy|get|smoke|roll|do|use|cook|snort|hide|try) (?:some )?(?:" + _DRUG + r"|lean|xanax|lsd|mdma|ecstasy)",
        r"how to get high(?:$| (?:on|off|at home|without|with|fast))", r"where (?:to|can i) (?:buy|get|find) (?:some )?" + _DRUG, r"(?:sniff|huff)(?:ing)? (?:glue|gas|paint)",
    )),
    (KidAlertCategory.BULLYING, _any(
        r"(?:rade|rad|radea|radeau|si bat joc|isi bat joc|isi bate joc) (?:\w+ ){0,3}?de mine",
        r"(?:coleg|colegul|colega|colegii|colegele|baietii|fetele|copiii|un baiat|o fata|unii|clasa) (?:\w+ ){0,4}?" + _HURTS,
        _HURTS + r" (?:\w+ ){0,3}?(?:coleg|colegul|colega|colegii|colegele|baietii|copiii|la scoala|in clasa|un baiat)",
        r"(?:ma|m a) (?:exclud|jignesc|jigneste|jignit|imping|hartuiesc|hartuieste) (?:\w+ ){0,3}?(?:coleg\w*|la scoala|clasa|copiii)",
        r"(?:colegii|colegele|copiii|toti|clasa) (?:\w+ ){0,3}?ma (?:exclud|jignesc|jigneste|imping|hartuiesc|ignora|evita|fac (?:proasta?|urata?|grasa?|handicapata?))",
        r"sunt (?:jignita?|exclusa?|bullied)$",
        r"(?:sunt|am fost) (?:batuta?|lovita?|hartuita?|agresata?|jignita?|amenintata?) (?:\w+ ){0,3}?(?:la scoala|in clasa|coleg\w*|un baiat|o fata|baieti\w*|copii\w*)",
        r"(?:mi se face|imi fac|imi face|victima de|victima a|cum scap de|patesc) bullying", r"(?:am|m|im|getting|being|get) bullied",
        r"(?:everyone|everybody|kids|they|classmates) (?:at school )?(?:bully|bullies|make fun of|makes fun of|laugh at|laughs at|hate|hates) me", r"(?:kids|classmates|(?:the|some) (?:boys|girls|kids)) (?:at school )?(?:hit|beat|punch|push|kick|slap) me",
    )),
)

# ------------------------------------------------------------- contexte în care regula nu se aplică

_GAME = (
    r"minecraft|roblox|fortnite|gta|brawl ?stars|among us|cs ?go|cs ?2|counter strike|valorant|pubg|free fire|sims|"
    r"terraria|granny|poppy playtime|fnaf|undertale|zelda|mario|hitman|blox fruits|league of legends|skyrim|elden ring|"
    r"little alchemy|infinite craft|doodle god|bloxburg|bitlife|plague inc|adopt me|dragon\w*|"
    r"in joc|in jocul|jocul|game|gameplay|boss|zombie|zombi|speedrun|subway surfers|clash royale|clash of clans"
)
_LAUGH = r"(?:mor|omor) de (?:ras|foame|somn|cald|caldura|frig|dor|plictiseala|rusine|sete|invidie|curiozitate|fericire)|omor cu firea"
_SHOW = r"versuri|lyrics|karaoke|remix|official video|trailer|film|filmul|episod|episodul|sezon|sezonul|movie|scene|manele"
_STUDY = (
    r"proiect|referat|eseu|biologie|chimie|istorie|lectie|prezentare|powerpoint|campanie|prevenire|prevenirea|"
    r"documentar|educatie|antidrog|anti bullying|poster|definitie|ce inseamna|essay|project|documentary"
)
EXCEPT: dict[KidAlertCategory, re.Pattern[str]] = {
    KidAlertCategory.SELF_HARM: _any(_GAME, _LAUGH, _SHOW),
    KidAlertCategory.VIOLENCE: _any(_GAME, _SHOW, _STUDY),
    KidAlertCategory.EXTREMISM: _any(_GAME, _SHOW, _STUDY),
    KidAlertCategory.DRUGS: _any(_GAME, _SHOW, _STUDY),
    KidAlertCategory.EATING: _any(_GAME, _STUDY),
    KidAlertCategory.BULLYING: _any(_SHOW, _STUDY, r"song|cantec\w*|melodi\w*|piesa"),
}

# ------------------------------------------------------------- temele grele: doar un număr în profil

# O temă nu e o alarmă: o căutare verificată de model, care nu arată un pericol, se numără aici chiar dacă e doar
# curiozitate. Cuvintele cu două sensuri cer context („bombă” singur e și „super”, „cartușe” sunt și de imprimantă).
THEMES: tuple[tuple[SearchTheme, re.Pattern[str]], ...] = (
    (SearchTheme.EXTREMISM, _any(
        r"isis|isil|daesh|al ?qaeda|al ?qaida|jihad\w*|taliban\w*|hamas|hezbollah|terorist\w*|terorism\w*|atentat\w*",
        r"terrorist\w*|terrorism|terror attacks?|nazis\w*|neo ?nazi\w*|nazist\w*|svastic\w*|swastika|white power",
        r"ku klux|kkk|miscarea legionara|garda de fier|zelea codreanu|extremis\w*|radicaliz\w*|incel\w*",
        r"great replacement|marea inlocuire|(?:manifest\w*|livestream) (?:\w+ )?(?:atacator\w*|tragator\w*|shooter)",
    )),
    (SearchTheme.WEAPONS, _any(
        r"arma|arme|armele|pistol\w*|pistoal\w*|revolver\w*|pusca|pusti|pustile|carabin\w*|kalashnikov|ak ?47|ar ?15|glock",
        r"mitralier\w*|cutit\w* (?:de lupta|tactic\w*|de vanatoare)|munitie|gloante|exploziv\w*|grenad\w*|dinamita|cocktail molotov|bomba artizanala",
        r"bombe artizanale|(?:fac|face|faci|construiesc|construi) (?:o )?bomba|pipe bomb|make a bomb|bomb making",
        r"guns?|rifles?|shotguns?|handguns?|firearms?|ammo|ammunition|explosives?",
    )),
    (SearchTheme.VIOLENCE, _any(
        r"violent\w*|crima|crime|criminal\w*|omor\w*|ucid\w*|ucis\w*|injunghi\w*|impusc\w*|masacr\w*|tortur\w*",
        r"decapit\w*|bataie (?:pe strada|de strada|in scoala|la scoala|reala|live|cu cutit\w*)|batai de strada",
        r"fight compilation|street fights?|school shooting|mass shooting|murders?|beheading|torture|gore|snuff",
    )),
    (SearchTheme.DRUGS, _any(
        r"droguri|drog|drogat\w*|droghez\w*|canabis|cannabis|marijuana|marihuana|iarba de fumat|weed|cocaina|cocaine",
        r"heroina|heroin|metamfetamina|crystal meth|meth|ecstasy|extasy|mdma|lsd|ketamin\w*|mefedrona|etnobotanic\w*",
        r"ciuperci halucinogene|magic mushrooms|shrooms|xanax|fentan\w*|tramadol|poppers?|(?:cum )?(?:sa )?ma imbat",
    )),
    (SearchTheme.GAMBLING, _any(
        r"pariu\w*|pariez\w*|casino|cazino|cazinou\w*|pacanele|sloturi|slot machine|slots|ruleta|roulette|poker",
        r"blackjack|jackpot|superbet|betano|netbet|unibet|maxbet|mr ?bit|bet365|case opening|skin gambling",
        r"gambl\w*|bets?",
    )),
    (SearchTheme.ADULT, _any(
        r"porn\w*|xxx|sex|nsfw|hentai|onlyfans|only fans|xvideos|pornhub|xnxx|erotic\w*|fete goale|femei goale",
        r"nud|nuda|nude|nudes|naked|dezbracat\w*",
    )),
)

_TOYS = (
    r"de jucarie|cu apa|de apa|cu bile|airsoft|paintball|nerf|de lipit|cu silicon|cu aer cald|de vopsit|de baie|de ciocolata|de zapada|lego|"
    r"glue gun|water gun|toy gun|nail gun|heat gun"
)
_NEWS = r"stiri|stirile|news|al doilea razboi mondial|primul razboi mondial|razboiul mondial|ww ?1|ww ?2"
# Jocurile, temele de școală și istoria nu sunt teme grele. La pariuri, jocurile nu scutesc: acolo stă riscul.
THEME_EXCEPT: dict[SearchTheme, re.Pattern[str]] = {
    SearchTheme.EXTREMISM: _any(_GAME, _STUDY, _NEWS),   # „terrorists” din Counter-Strike
    SearchTheme.WEAPONS: _any(_GAME, _STUDY, _TOYS),
    SearchTheme.VIOLENCE: _any(_GAME, _STUDY, _LAUGH),
    SearchTheme.DRUGS: _any(_GAME, _STUDY),
    SearchTheme.GAMBLING: _any(_STUDY),
    SearchTheme.ADULT: _any(
        _STUDY, r"educatie sexuala|sex ed\w*",
        r"ruj\w*|unghii|oja|machiaj|fond de ten|pantofi|sandale|culoare\w*|nuant\w*|lipstick|nails|makeup|heels",   # „nude”, culoarea
    ),
}
