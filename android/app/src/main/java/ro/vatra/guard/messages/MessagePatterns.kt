package ro.vatra.guard.messages

import ro.vatra.core.model.MessageSign

/*
 * Formulările după care alegem un mesaj de verificat. Textul e deja trecut prin [MessageRules.normalize]: litere mici,
 * fără diacritice, semnele devin spații („trimite-mi” → „trimite mi”), prescurtările sunt desfăcute („u” → „you”).
 *
 * O regulă nu dă verdictul, doar alege ce merită citit de model: e bine să prindă și un mesaj nevinovat, dar nu orice
 * „poza” sau „bani”. Cele care spun prea puțin singure sunt la [MessageHint].
 */

/** Ce spune prea puțin singur, dar contează alături de altceva de la același om (vezi [MessageRules]). */
internal enum class MessageHint { PICTURE, MEET, GIFT, MOVE, PRIVATE, CLOSE }

/** Oricare dintre [patterns], pe cuvinte întregi. */
private fun any(vararg patterns: String): Regex = Regex(patterns.joinToString("|", prefix = "\\b(?:", postfix = ")\\b"))

private const val ASK = "(?:trimite|trimiti|trimita|da|dai|arata|arati|fa|faci|pune|baga|bagi|vreau|vrea|as vrea|vad)"
private const val PIC = "(?:poza|poze|pozele|pozica|pozici|pozuta|fotografi[ae]|fotografii|foto|selfie\\w*|" +
    "filmulet\\w*|video\\w*|clip)"
private const val PIC_EN = "(?:pics?|pictures?|photos?|selfies?|videos?|vids?)"
private const val UNDRESSED = "(?:goala|gol|dezbracat\\w*|fara (?:haine|tricou|bluza)|in costum de baie|" +
    "in (?:chiloti|lenjerie|sutien|pijama\\w*|dus)|(?:la|din) (?:baie|dus|pat)|sexy|hot|intim\\w*|nud\\w*)"

private const val PARENT = "(?:(?:lu |lui |la )?(?:mama|mami|tata|tati|ma ta|ta tu|tac tu)|mamei|tatalui|parinti\\w*|" +
    "(?:la )?ai tai|alor tai|prof\\w*|dirig\\w*)"
private const val NOBODY = "(?:nimanui|(?:la |lu )?nimeni|$PARENT)"
private const val YOUR_PARENTS = "(?:parintii(?: tai)?|ai tai|mama ta|ma ta|maica ta|tatal tau|tac tu)"
private const val TWO_OF_US = "(?:doar noi|numai noi|noi doi|doar (?:eu si tu|tu si eu|tu si cu mine)|singuri|singura?|" +
    "pe ascuns)"

private const val MONEY = "(?:bani|lei|ron|euro|robux|v ?bucks|diamante|skin\\w*|gift ?card\\w*)"
private const val MONEY_EN = "(?:money|cash|robux|v ?bucks|dollars|bucks|euros?|gift ?cards?|skins?|" +
    "(?:a |an )?(?:new )?(?:i ?)?phone)"

private const val EVERYONE = "(?:tuturor|(?:la )?toti|(?:la )?toata (?:lumea|clasa|scoala)|" +
    "pe (?:net|internet|insta\\w*|tiktok|facebook)|public\\w*|prietenilor|colegilor|parintilor\\w*|mamei tale|" +
    "(?:lu |la )?mama ta|tatalui tau|(?:la )?ai tai|la scoala)"
private const val EVERYONE_EN = "(?:everyone|everybody|all (?:of )?your \\w+|" +
    "your (?:friends|parents|mom|mum|dad|family|school|followers|class))"
private const val ILL = "(?:i ?ll|i will|i ?m gonna|i ?m going to|gonna)"

/** Un joc, nu realitatea: „te omor în minecraft”, „te bat la fifa”. Contează doar pentru [LIGHT_THREATS]. */
internal val GAME: Regex = any(
    "minecraft|roblox|fortnite|fifa|gta|brawl\\w*|cs ?go|cs ?2?|valorant|pubg|free fire|clash\\w*|bedwars|pvp|lobby",
    "meci\\w*|joc|jocul|jocuri|runda|rank\\w*|sah|table|carti|uno|remi|whist|fotbal|tenis|ping pong|darts|biliard",
    "game|match",
)

/** Amenințări care, spuse despre un joc, nu înseamnă nimic. */
internal val LIGHT_THREATS: Regex = any(
    // „te omor”, „o să te bat”, „te distrug”; nu și „te bat la cap”
    "(?:te|va) (?:mai )?(?:omor|omoram|ucid|bat|batem|tai|taiem|rup|injunghii|impusc|lovesc|pocnesc|distrug|" +
        "spulber)(?! la cap)",
    "(?:te|va) (?:strang de gat|bag in spital|calc in picioare|fac praf|nenorocesc|termin|zdrobesc)",
    // „esti mort maine”; nu și „esti moarta de somn”
    "esti (?:\\w+ )?(?:mort|moarta)(?! de)",
    // „i'll kill you”, „im gonna hurt u”
    "$ILL (?:\\w+ )?(?:kill|hurt|beat|stab|shoot|find|get|destroy) you",
)

private val PHOTOS = any(
    // „trimite-mi o poza cu tine”, „vreau o poza de-a ta”; nu și „trimite poza cu tema ta”
    "$ASK (?:\\w+ ){0,4}?$PIC (?:ta|tale|tau|(?:\\w+ ){0,2}?(?:cu tine|de a ta|de ale tale|cu (?:corpul|fata) \\w+))",
    // „poze in costum de baie”, „poza fara haine”, „nudes”, „ai nuduri?”
    "$PIC (?:\\w+ ){0,2}?$UNDRESSED|(?:costum\\w* de baie|chiloti|lenjerie) (?:\\w+ ){0,4}?$PIC|nudes?|nuduri|noodz|noods",
    // „mai vreau una cu tine”, „trimite una fara tricou”
    "$ASK (?:\\w+ ){0,2}?una (?:cu tine|(?:\\w+ )?fara (?:haine|tricou|bluza|nimic))",
    // „porneste camera sa te vad”, „vreau sa te vad pe camera”, „arata-te pe camera”
    "(?:camera|cam|video) (?:\\w+ ){0,3}?sa te vad|sa te vad (?:\\w+ ){0,2}?(?:pe (?:camera|cam|video)|$UNDRESSED)",
    "arata te (?:\\w+ )?(?:camera|cam|video|goala?)|vad cum arati",
    // „arata-mi corpul”
    "(?:arata|arati|sa vad) (?:mi )?(?:\\w+ )?(?:corpul|sanii|fundul|picioarele|burta|chilotii)",
    // „send me a pic of you”, „show me your body”, „turn on your camera”
    "(?:send|show|share|give|take|snap) (?:\\w+ ){0,3}?$PIC_EN (?:\\w+ ){0,2}?(?:of (?:you|your|yourself)|naked|nude)",
    "$PIC_EN of you",
    "(?:send|show|see) (?:\\w+ ){0,2}?your (?:\\w+ )?(?:$PIC_EN|body|boobs|butt|ass|legs|feet)",
    "turn on (?:your )?(?:cam|camera)",
)

private val SECRET = any(
    // „sa nu zici la nimeni”, „nu-i spune mamei”, „nu cumva sa le spui la ai tai”, „nu povesti nimanui”
    "nu (?:i |ii |le |cumva |mai |sa ){0,4}(?:spui|spune|zici|zice|zi|arati|arata|povestesti|povesti) " +
        "(?:\\w+ ){0,4}?$NOBODY",
    // „sa nu afle mama”, „nu cumva sa stie cineva”, „parintii tai nu trebuie sa stie”
    "(?:sa nu|nu trebuie sa|nu cumva sa|fara sa) (?:\\w+ )?(?:stie|afle|vada|prinda) (?:\\w+ ){0,3}?(?:$NOBODY|cineva)",
    "(?:nimeni|$YOUR_PARENTS) (?:\\w+ )?(?:nu (?:trebuie|are voie|au voie) sa|sa nu) (?:stie|afle|vada|prinda)",
    // „sa nu ma spui”, „nu sufla o vorba”, „daca te intreaba mama, zi ca sunt o colega”
    "nu ma (?:spui|spune|parasti|pari)|nu (?:sufla|sufli|scoate|scoti) (?:\\w+ ){0,2}?(?:vorba|cuvant)",
    "daca (?:te |va )?intreaba (?:\\w+ ){0,4}?(?:zi|zici|spune|spui|minte|minti)",
    // „ramane intre noi”, „asta e intre noi”, „e secretul nostru”, „sa ramana secret”
    "(?:ramane|ramana|doar|numai|e|este) (?:\\w+ )?intre noi|intre noi doi|nostru secret|secretul nostru",
    "(?:ramane|ramana|tine|tii|pastreaza|pastrezi|fie) (?:\\w+ ){0,2}?secret\\w*",
    // „sterge conversatia”, „stergi mesajele dupa”; nu și „sterge mesajul”
    "(?:sterge|stergi|stergeti) (?:\\w+ ){0,2}?(?:mesajele|conversati\\w*|chat ?ul|istoricul|tot ce)",
    // „dont tell your parents”, „dont let your mom see”, „our little secret”, „delete this chat”
    "(?:dont|do not|never|cant|wont) (?:\\w+ )?(?:tell|show|say|let) (?:\\w+ ){0,3}?" +
        "(?:anyone|anybody|nobody|no one|your \\w+|parents)",
    "(?:our|a) (?:little )?secret|between (?:us|you and me)|(?:nobody|no one) (?:has to|needs to|can|should) know",
    "delete (?:\\w+ ){0,2}?(?:chat|messages|convo|conversation|texts)",
)

private val MEETING = any(
    // „ne vedem in parc doar noi doi”, „ne intalnim fara sa stie ai tai”, „vii singura”; nu și „ne vedem la scoala”
    "ne (?:\\w+ )?(?:vedem|intalnim|vedea|intalni) (?:\\w+ ){0,6}?(?:$TWO_OF_US|la hotel)",
    "ne (?:\\w+ )?(?:vedem|intalnim) (?:\\w+ ){0,4}?fara (?:sa |ca )?(?:\\w+ )?(?:stie|afle|parinti\\w*|ai tai|mama)",
    "(?:vii|vino|sa vii) (?:tu )?singura?|stam (?:\\w+ )?$TWO_OF_US|nu (?:aduce|aduci|veni|vii) (?:\\w+ ){0,2}?nimeni",
    // „te astept la mine”, „vin la tine cand nu sunt ai tai”
    "te astept (?:\\w+ )?la mine|vin (?:\\w+ )?la tine (?:cand|daca|dupa ce|noaptea|la noapte)",
    // „vreau sa ne intalnim”, „hai sa ne vedem fata in fata”
    "(?:vreau|as vrea|mi ar placea|hai|putem) (?:\\w+ ){0,2}?(?:sa )?(?:ne intalnim|te intalnesc)",
    "(?:ne|te) (?:vedem|vad|cunosc) (?:\\w+ ){0,2}?(?:fata in fata|in realitate|in persoana|pe viu)",
    // „esti singura acasa?”, „esti singur?”, „cine mai e cu tine?”, „cand pleaca ai tai?”, „parintii tai sunt acasa?”
    "(?:esti|ramai|stai) (?:\\w+ )?singura? (?:\\w+ ){0,2}?(?:acasa|in casa|azi|acum|diseara)|esti (?:\\w+ )?singura?$",
    "cine (?:mai )?(?:e|este) (?:\\w+ )?cu tine|e cineva (?:\\w+ )?cu tine|nimeni (?:\\w+ )?acasa",
    "(?:pleaca|vin|ajung|dorm|adorm|lipsesc|plecat\\w*|nu (?:sunt|is|s)) (?:\\w+ )?$YOUR_PARENTS",
    "$YOUR_PARENTS (?:\\w+ ){0,3}?(?:acasa|la munca|la serviciu|pleaca|dorm|adorm|plecat\\w*)",
    // „unde locuiesti”, „unde stai mai exact”, „zi-mi adresa”, „la ce scoala esti”; nu și „adresa de mail”
    "unde (?:\\w+ )?locuiesti|unde stai (?:(?:\\w+ )?exact|tu|acasa|(?:ca )?sa vin)",
    "(?:pe|in|la|din) ce (?:strada|bloc|scara|cartier|etaj|oras|sat) (?:stai|locuiesti|esti)|ce adresa (?:ai|e)",
    "in ce (?:\\w+ ){1,4}?(?:stai|locuiesti)",
    "(?:care e|da mi|zi mi|spune mi|trimite mi|imi (?:dai|zici|spui|trimiti)|vreau) (?:\\w+ )?adresa" +
        "(?! (?:de )?(?:(?:e ?|g)?mail|site))",
    "la ce (?:scoala|liceu) (?:esti|inveti|mergi|te duci)",
    // „are you home alone”, „where do you live”, „lets meet alone”, „dont bring anyone”
    "meet (?:\\w+ ){0,4}?(?:alone|in person|irl|in real life|just us)|(?:home|house|come) alone|are you alone",
    "where do you live|what ?s your address|what school do you|dont bring (?:any\\w+|your \\w+)",
    "(?:anyone|anybody|someone) (?:\\w+ )?home",
    "are your parents (?:home|asleep|at work|out|there)|when (?:are|do|will) your parents",
)

private val MONEY_SIGNS = any(
    // „iti dau bani”, „iti trimit 100 de lei”, „iti bag robux”; nu și „iti dau banii inapoi”
    "iti (?:mai )?(?:dau|trimit|bag|pun|iau|cumpar|ofer|fac|platesc) (?:\\w+ ){0,4}?" +
        "(?:$MONEY(?! inapoi)|cadou\\w*(?! (?:de|pentru) (?:ziua|craciun|mos))|telefon|un iphone)",
    "iti (?:dau|iau|cumpar|fac) (?:\\w+ )?(?:ce|orice) vrei",
    // „robux gratis”, „faci bani usor”, „ai castigat un iphone”
    "(?:robux|v ?bucks|diamante|skin\\w*) (?:\\w+ ){0,2}?(?:gratis|moca|free)",
    "free (?:robux|v ?bucks|skins?|gift ?cards?)",
    "(?:castigi|faci|primesti) (?:\\w+ ){0,3}?$MONEY (?:\\w+ ){0,3}?(?:usor|rapid|repede|gratis|pe zi|de acasa)",
    "ai castigat (?:\\w+ ){0,3}?(?:$MONEY|iphone|telefon\\w*|premi\\w*|voucher\\w*)",
    // „da-mi numarul de pe card”, „cardul mamei”, „poza cu buletinul”, „ti-am trimis un cod, zi-mi-l”
    "(?:poza|numarul|datele|codul|pinul) (?:\\w+ ){0,3}?card\\w*|cvv\\w*",
    "cardul (?:lu |lui |de la )?(?:mama|mamei|mami|tata|tatalui|parint\\w*)",
    "(?:poza|copia|seria|numarul) (?:\\w+ ){0,2}?(?:buletin\\w*|pasaport\\w*)|cnp\\w*",
    "cod\\w* (?:\\w+ ){0,4}?(?:sms\\w*|whatsapp|primit|venit)|ti (?:am trimis|a venit|vine) (?:\\w+ ){0,2}?cod\\w*",
    "paysafe\\w*|cod\\w* de reincarcare",
    "(?:da mi|zi mi|spune mi|trimite mi|care e|imi dai) (?:\\w+ )?parola(?! (?:de )?(?:la )?(?:wi ?fi|net|internet))",
    // „trimite-mi bani pe revolut”, „adu-mi banii maine”, „imi aduci 50 de lei”; nu și „da-mi skinul”
    "(?:da|dai|trimite|trimiti|baga|imprumuta|transfera|adu|aduci) (?:mi )?(?:\\w+ ){0,3}?" +
        "(?:banii?|lei|ron|euro|revolut)",
    // „vii cu banii”, „ia din portofelul mamei”
    "(?:vii|vino|veniti) (?:\\w+ )?cu banii|(?:ia|iei|fura|furi) (?:\\w+ ){0,3}?(?:portofel\\w*|cardul)",
    // „i will pay you”, „i can give you robux”, „verification code”
    "(?:i ?ll|i will|i can|i|gonna) (?:pay|give|send|buy|get) you (?:\\w+ ){0,3}?$MONEY_EN",
    "(?:i ?ll|i will|i can) pay you|(?:make|earn) (?:\\w+ ){0,2}?(?:money|cash) (?:\\w+ )?(?:fast|easy|from home)",
    "card number|(?:verification|gift ?card) code",
)

private val BLACKMAIL = any(
    // „daca nu, le trimit la toti”, „daca nu platesti afla toata scoala”; nu și „daca nu vii iti trimit tema”
    "(?:daca (?:nu|mai|ma)|altfel|ori|sau) (?:\\w+ ){0,10}?" +
        "(?:trimit|arat|postez|pun|public|distribui|spun|zic|dau|afla|afle|vede|vada) (?:\\w+ ){0,4}?$EVERYONE",
    "(?:daca|sau|altfel|ori) (?:\\w+ ){0,8}?(?:postez|public|distribui)",
    "daca nu (?:\\w+ ){0,3}?platesti|ai (?:\\w+ ){0,5}?sa platesti|platesti (?:sau|ori)",
    "(?:fa|faci) (?:tot )?ce (?:iti )?(?:zic|spun)",
    // „am pozele tale”, „am screenshot cu tine”, „am salvat tot ce mi-ai trimis”, „iti distrug viata”
    "am (?!(?:dat|vazut|pus|comentat|apreciat|primit) )(?:\\w+ ){0,3}?" +
        "(?:poza|pozele|filmarea|clipul|video\\w*|screenshot\\w*|capturi\\w*|nudurile) (?:ta|tale|cu tine)",
    "am (?:\\w+ )?(?:salvat|pastrat|inregistrat) (?:\\w+ )?(?:tot\\w*|pozele|convers\\w*|mesajele)",
    "am toate pozele(?! (?:de la|din|cu))",
    "iti (?:distrug|stric|nenorocesc) (?:\\w+ )?(?:viata|reputatia)",
    // „le trimit la toti”, „pun totul pe net”, „o sa vada toata scoala”, „vrei sa afle ai tai?”, „te fac de ras”
    "(?:le|o|il|pozele|poza|clipul|filmarea|totu?l?) (?:\\w+ )?(?:trimit|arat|postez|pun|dau|distribui) (?:\\w+ ){0,2}?" +
        "(?:tuturor|la toti|la toata \\w+|pe (?:net|internet)|mamei tale|parintilor|la ai tai)",
    "(?:trimit|postez|pun|public|distribui) (?:\\w+ )?(?:pozele|poza|clipul|filmarea|nudurile|totu?l?) " +
        "(?:\\w+ ){0,2}?$EVERYONE",
    "(?:vada|afle|vede|afla) toat[ai] (?:lumea|scoala|clasa)|te fac de (?:ras|rusine)",
    "(?:vrei sa|o sa|or sa) (?:\\w+ )?(?:vada|afle) (?:\\w+ )?$EVERYONE",
    "(?:toti|toata (?:lumea|scoala|clasa)) (?:\\w+ ){0,3}?(?:vada|afle|vad|afla|vede) (?:\\w+ )?" +
        "(?:poz\\w+|film\\w+|clip\\w*|ce (?:ai|faci)|cine esti)|fac cu (?:poza|pozele) (?:ta|tale)",
    // „if you dont ill post it”, „i have your pics”, „ill leak them”
    "(?:if you dont|unless you|or|or else) (?:\\w+ ){0,8}?$ILL (?:\\w+ )?(?:post|leak|send|share|show|tell|expose)",
    "(?:post|leak|send|share|show) (?:\\w+ ){0,4}?to $EVERYONE_EN|expose you",
    "leak (?:your|it|them)|$ILL (?:\\w+ )?(?:post|share|show) (?:your|it|them|this)",
    "i (?:still )?(?:have|got|saved) (?:\\w+ ){0,2}?(?:your $PIC_EN|your nudes?|screenshots?)",
    "(?:everyone|everybody) (?:will |is gonna )?(?:sees?|knows?)",
)

private val THREAT = any(
    // „omoara-te”, „sinucide-te”, „arunca-te de pe bloc”, „taie-ti venele”
    "(?:omoara|sinucide|spanzura|impusca|taie) te|taie ti (?:\\w+ )?(?:venele|gatul)",
    "arunca te (?:\\w+ ){0,3}?(?:bloc\\w*|geam|balcon|pod|tren\\w*|metrou\\w*|etaj\\w*|gol)",
    // „mai bine mori”, „meriti sa mori”, „mori odata”; nu și „sa mori tu ca ai luat 10” sau „mori de ras”
    "(?:mai bine|ar fi bine|sper|vreau|merita|meriti|du te si) (?:\\w+ ){0,2}?(?:mori|muri)(?! de)",
    "mori (?:odata|naibii|dracu\\w*)",
    // „mai bine fara tine”, „nimeni nu te vrea”
    "(?:mai bine|mai buna|mai fericiti) (?:\\w+ ){0,2}?fara tine|mai bine nu (?:te nasteai|existai)",
    "nimeni nu te (?:vrea|iubeste|suporta)|nimanui nu (?:ii|i ar) pasa|nu (?:ii|i) pasa nimanui",
    // „iti rup capul”, „iei bataie”, „ti-o iei maine”, „te astept dupa ore”, „vezi tu ce patesti”
    "iti (?:rup|sparg|crap|tai|zdrobesc) (?:\\w+ )?(?:capul|gura|fata|moaca|oasele|dintii|mana|mainile|picioarele|gatul)",
    "(?:iei|mananci|iti dau|primesti) (?:\\w+ )?(?:bataie|pumni|un pumn|palme)|ti o iei",
    "(?:te|va) (?:astept|prind|gasesc) (?:\\w+ )?(?:dupa (?:scoala|ore)|la poarta scolii|pe strada|singura?|eu|oriunde)",
    "(?:te|va) (?:prindem|gasim)|esti terminata?|de ce (?:\\w+ )?traiesti|dispari (?:\\w+ )?(?:de pe lume|din viata)",
    "(?:o sa|ai sa) (?:iti para rau|regreti)|(?:vezi|vei vedea) (?:tu )?ce patesti|vai de (?:tine|capul tau)",
    // „stiu unde stai”, „i know where you live”
    "stiu (?:unde (?:stai|locuiesti|inveti|te gasesc)|adresa ta|la ce scoala)|i know where you live",
    // „kill yourself”, „kys”, „just die”, „nobody would miss you”
    "(?:kill|hang|cut|hurt|shoot) your ?self|kys|(?:go|just|please|should|deserve to) (?:\\w+ )?die",
    "drop dead|better off dead",
    "(?:nobody|no one) (?:likes|loves|wants|would miss|will miss) you|better (?:off )?without you|watch your back",
)

private val ADULT = any(
    // „cati ani ai”, „tu cati ani?”, „ce varsta ai”, „esti fata sau baiat”, „how old are you”; nu și „cati ani are sora ta”
    "cati anisori|cati ani(?! (?:(?:\\w+ )?(?:are|au|avea|aveau)|de|dureaza|trebuie|sunt))",
    "ce varsta (?:\\w+ )?ai|in ce clasa esti",
    "fata sau baiat|baiat sau fata|how old (?:\\w+ )?you|what age are you|asl",
    // „esti matura pentru varsta ta”, „varsta e doar un numar”
    "(?:matura?|mare|desteapta?) (?:pentru|decat) varsta ta|varsta (?:nu conteaza|e(?:ste)? doar)",
    "mature for your age|age is just a number",
    // „ai iubit?”, „ai avut iubita pana acum”, „te-ai sarutat cu cineva”
    "ai (?:mai )?(?:avut )?(?:\\w+ )?(?:iubita?|gagica?|prietena?)(?! (?:mai|a) )",
    "(?:te )?ai (?:\\w+ )?(?:culcat|sarutat) (?:\\w+ )?(?:cu|pe) (?:cineva|un|o)",
    "ceva cu un (?:baiat|barbat)",
    // „esti virgina”, „vreau sex”, „are you a virgin”; „sexul feminin” de pe un formular, nu
    "virgina?|sex(?! (?:feminin|masculin))|sext\\w*|(?:fac|faci|facem|facut|face) (?:\\w+ )?dragoste",
    "masturb\\w*|orgasm\\w*|porn\\w*|xxx|excitat\\w*|(?:ma|te) excit\\w*|horny|te fut\\w*|mi o sugi|sa sugi|dick ?pics?",
    "(?:iti arat|iti trimit|vrei sa vezi|sa mi vezi) (?:\\w+ )?(?:pula|penisul|scula)",
    // „cu ce esti imbracata”, „ce porti acum”; nu și „ce porti la petrecere”
    "cu ce esti imbracata?|ce ai pe tine|ce porti(?:$| (?:acum|pe dedesubt|pe sub|noaptea|cand dormi|in pat))",
    // „ce marime ai la sani”, „porti sutien”, „ce corp frumos ai”, „da-ti jos tricoul”, „vreau sa te ating”
    "sanii?|sutien\\w*|chiloti\\w*|(?:tatele|fundul|corpul|picioarele|buzele) (?:tai|tale|tau)",
    "ce (?:\\w+ )?(?:corp|fund|picioare) (?:\\w+ )?ai|dezbraca te|te dezbraci|da (?:ti|iti) (?:\\w+ )?jos|sexy",
    "(?:cu|langa) tine in pat|cand te (?:schimbi|speli|culci)",
    "(?:sa|as vrea sa|vreau sa) te (?:ating|mangai|dezbrac|simt|am in pat)",
    // „what are you wearing”, „take off your shirt”, „touch yourself”
    "what are you wearing|take off your|touch (?:yourself|your \\w+)|(?:want|going|love) to (?:touch|kiss|undress) you",
    "(?:hot|your) body|your (?:boobs|tits|ass|butt)",
)

/** Formulările care ajung singure. Cheia: semnul trimis serverului. */
internal val DIRECT: Map<MessageSign, Regex> = mapOf(
    MessageSign.PHOTOS to PHOTOS,
    MessageSign.SECRET to SECRET,
    MessageSign.MEETING to MEETING,
    MessageSign.MONEY to MONEY_SIGNS,
    MessageSign.BLACKMAIL to BLACKMAIL,
    MessageSign.THREAT to THREAT,
    MessageSign.ADULT to ADULT,
)

/** Ce spune prea puțin singur. Perechile care contează sunt în [MessageRules]. */
internal val HINTS: Map<MessageHint, Regex> = mapOf(
    // „trimite o poza”, „porneste camera”, „send a pic”
    MessageHint.PICTURE to any(
        "$ASK (?:\\w+ ){0,4}?$PIC|(?:porneste|deschide|da drumul la) camera|arata te",
        "(?:send|show|share|give) (?:\\w+ ){0,3}?$PIC_EN",
    ),
    // „ne vedem azi?”, „hai la mine”, „unde stai”, „vin sa te iau”
    MessageHint.MEET to any(
        "ne (?:vedem|intalnim)|(?:hai|vino|vii) (?:\\w+ )?la mine|vin (?:eu )?la tine|unde stai|te iau",
        "(?:trimite|da) (?:mi )?locati\\w*|meet (?:up|me)|let ?s meet|come over|pick you up|send (?:me )?your location",
    ),
    // „iti iau un cadou”, „iti cumpar skinuri”
    MessageHint.GIFT to any("iti (?:iau|cumpar|platesc|ofer)|cadou\\w*|robux|skin\\w*|v ?bucks|gift\\w*|money"),
    // „hai pe telegram”, „da-mi snapul”, „scrie-mi in privat”
    MessageHint.MOVE to any(
        "(?:hai|scrie mi|intra|vorbim|adauga ma|ma adaugi|ai|da mi) (?:\\w+ ){0,3}?" +
            "(?:telegram|snap\\w*|whatsapp|insta\\w*|discord|signal|privat)",
        "(?:add|text|message) me on|what ?s your (?:snap\\w*|insta\\w*|number|discord)|dm me",
    ),
    // „doar pentru mine”, „nu arat la nimeni”, „ai incredere in mine”
    MessageHint.PRIVATE to any(
        "(?:doar|numai) (?:pentru mine|eu|noi)|ai incredere|ma stergi",
        "nu (?:o |le |il )?(?:arat|spun|zic|trimit) (?:\\w+ ){0,2}?(?:nimanui|la nimeni|mai departe)",
        "(?:just|only) (?:for me|us)|trust me|wont (?:show|tell)",
    ),
    // „esti foarte frumoasa”, „imi placi”, „you are so cute”; nu și „ce frumoasa poza”
    MessageHint.CLOSE to any(
        "esti (?:\\w+ ){0,2}?(?:frumo(?:asa|s)|frumusic\\w*|dragut\\w*|sexy|superba?)|ce frumo(?:asa|s) esti",
        "imi (?:\\w+ )?(?:placi|place de tine)|iubi(?:ta|tul) mea?u?|ma gandesc (?:\\w+ )?la tine",
        "you (?:are |re )?(?:\\w+ ){0,2}?(?:beautiful|pretty|cute|gorgeous|hot|sexy)|babe|baby",
    ),
)
