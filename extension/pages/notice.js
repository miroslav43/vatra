/* Informarea copilului, pe treaptă: cuvânt cu cuvânt textul din android/.../core/KidNotice.kt, ca să afle același
   lucru de pe orice dispozitiv. Dacă se schimbă ce colectăm, se schimbă în ambele, cu versiunea lor, și NOTICE_VERSION
   pe server. */

/** Versiunea textului de mai jos: pe ea o confirmă copilul, nu pe cea cerută de server. */
const NOTICE_VERSION = 4;
const NOTICE_TITLE = "Ce se vede de aici și de pe celelalte dispozitive";

const SUMMARY = "Un rezumat făcut din acestea de un program, cel mult o dată pe zi. Spune și câte căutări și video-uri au "
  + "fost despre lucruri grele, ca violența, armele sau drogurile.";
const PROFILE = "Un profil făcut din acestea de un program, cel mult o dată pe zi, cu câte căutări și video-uri au "
  + "fost despre lucruri grele, ca violența, armele sau drogurile. Îl vezi și tu, la fel, în Vatra, pe telefon sau în "
  + "browser, și poți răspunde.";
const NEW_DEVICE = "Părinții află când intri cu contul tău pe un dispozitiv nou.";

const seen = (tier) => (tier === 1 ? [
  "Ce video-uri vezi pe televizor și pe calculator și câte minute.",
  "Ce site-uri deschizi în browserul cu Vatra și ce a fost oprit acolo.",
  "Ce cauți pe Google sau pe alt site de căutare, în browserul cu Vatra.",
  "Ce site-uri a blocat scutul pe telefonul tău.",
  "Ce aplicații ai pe telefon și câte minute le folosești, și după ora 22:00.",
  "Dacă Vatra merge pe telefonul tău.",
  "Ce ceri cu „Cer voie”.",
  "Un rezumat făcut din acestea, cel mult o dată pe zi. Spune și câte căutări și video-uri au fost despre lucruri "
    + "grele, ca violența.",
  NEW_DEVICE,
] : [
  "Video-urile YouTube pornite pe televizor și în browserul cu Vatra și câte minute te uiți.",
  "Ce cauți acolo și pe Google sau pe alte site-uri de căutare, ce ceri cu „Cer voie” și ce a fost oprit.",
  "Numele site-urilor deschise în browserul cu Vatra, nu și paginile citite.",
  "Site-urile blocate de scut pe telefonul tău.",
  "Ce aplicații ai pe telefon și câte minute le folosești, în total și după ora 22:00.",
  "Dacă Vatra merge pe telefonul tău și ce permisiuni îi lipsesc.",
  tier === 2 ? SUMMARY : PROFILE,
  NEW_DEVICE,
]);

const YOUR_WORDS = "Ce scrii tu nu se citește.";

const messages = (tier) => (tier === 1 ? [
  "Telefonul caută lucruri periculoase în notificările de la mesaje.",
  "De exemplu, cineva îți cere poze, secrete, bani sau o întâlnire. Ori te amenință.",
  "Dacă un mesaj pare periculos, îl citește un program, cu câteva dinaintea lui. Restul rămâne pe telefon.",
  "Dacă e periculos, vezi un avertisment. Tutorele vede cine ți-a scris și mesajul acela.",
  YOUR_WORDS,
] : [
  "Telefonul caută lucruri periculoase în notificările de la mesaje: cineva îți cere poze, secrete, o întâlnire sau "
    + "bani, te întreabă despre corpul tău, te amenință ori te șantajează.",
  "Dacă un mesaj pare periculos, îl citește un program, cu cel mult cinci dinaintea lui, de la același om. Restul nu "
    + "pleacă de pe telefon.",
  "Dacă programul confirmă, vezi un avertisment, iar tutorele vede aplicația, cine ți-a scris și mesajul acela.",
  YOUR_WORDS,
]);

const notSeen = (tier) => (tier === 1 ? [
  "Apelurile, parolele și mesajele obișnuite.",
  "Ce faci în jocurile și aplicațiile de pe telefon.",
  "Când cauți ajutor, de exemplu la Telefonul Copilului. Nici aplicațiile de ajutor pe care le știm.",
] : [
  "Apelurile, parolele și ce scrii pe site-uri sau în mesaje, în afară de căutări.",
  "Mesajele obișnuite pe care le primești.",
  "Ce faci în aplicațiile de pe telefon și site-urile care se deschid normal acolo.",
  "Ce se întâmplă pe televizor sau în browser cât e pornită acolo „Pauza pentru adulți”.",
  "Căutările, site-urile și video-urile prin care cauți ajutor, de exemplu Telefonul Copilului sau ce poți face când "
    + "cineva îți face rău acasă. Nu le spunem nimănui. De la video rămân doar minutele.",
  "Aplicațiile de ajutor de pe telefon, nici cu minute. Vatra poate să nu le recunoască pe toate.",
]);

const decides = (tier) => (tier === 1 ? [
  "Când ceri voie, uneori răspunde un program, imediat. Alteori răspunde părintele tău.",
  "Programul citește titlurile video-urilor tale și numele aplicațiilor tale.",
  "Poate pune video-uri noi în lista ta și poate opri altele. Poate schimba și minutele sau treapta ta.",
  "Poate opri un joc care nu e pentru vârsta ta. Poți cere voie.",
  "Aplicația de telefon, mesajele SMS și setările nu se opresc.",
  "Un om mare poate schimba oricând ce a hotărât programul.",
  "Tutorele tău îi poate scrie programului câteva lucruri despre tine. Aici nu le poți citi, dar îl poți întreba.",
] : [
  "Când ceri voie, uneori răspunde un program, imediat. Alteori răspunde un părinte.",
  "Programul citește titlurile video-urilor pe care le ceri sau le vezi și numele aplicațiilor de pe telefon.",
  "Poate adăuga sau opri video-uri și canale și poate schimba minutele sau treapta, în limitele puse de tutorele tău.",
  "Poate opri un joc sau o aplicație care nu e pentru vârsta ta, iar tu poți cere voie. Aplicația de telefon, "
    + "mesajele SMS și setările nu se opresc.",
  "Programul poate greși. Un om poate schimba oricând ce a hotărât.",
  "Tutorele tău a scris sau poate scrie câteva lucruri despre tine, ca programul să hotărască mai bine. Aici nu se "
    + "pot citi, dar îl poți întreba.",
]);

const HELP_NOW = "Îți arătăm imediat unde găsești ajutor. Poți suna oricând la Telefonul Copilului, 116 111, iar în "
  + "pericol la 112.";
const HARM_AT_HOME = "Dacă pare că cineva de acasă îți face rău, nu anunțăm pe nimeni de acasă. Îți arătăm doar unde "
  + "găsești ajutor.";

const danger = (tier) => (tier === 1 ? [
  HELP_NOW,
  "Uneori află și tutorele ce fel de pericol e și ora, nu și ce ai scris tu. Pe ecran îți spunem dacă l-am anunțat.",
  "Tutorele poate vedea și un mesaj periculos trimis de altcineva.",
  HARM_AT_HOME,
] : [
  HELP_NOW,
  "Uneori află și tutorele: felul pericolului și ora, nu și ce ai scris tu. Pe ecran îți spunem dacă l-am anunțat.",
  "Dacă a pornit verificarea mesajelor, tutorele poate vedea și un mesaj periculos trimis de altcineva.",
  HARM_AT_HOME,
]);

const KEPT = [
  "Ce vezi, ce cauți, ce ceri, minutele din aplicații și mesajele periculoase: 30 de zile, apoi se șterg singure.",
  "Lista aplicațiilor și ce a scris tutorele tău despre tine: până când șterge el zona copilului.",
  "Văd doar tutorii tăi: părintele sau adultul care răspunde de tine în Vatra. Ceilalți din familie nu văd.",
];

const noticeSections = (tier) => [
  ["Ce vede tutorele tău", seen(tier)],
  ["Mesajele, doar dacă tutorele pornește verificarea lor", messages(tier)],
  ["Ce nu vede", notSeen(tier)],
  ["Cine hotărăște", decides(tier)],
  ["Dacă pari în pericol", danger(tier)],
  ["Cât se ține și cine vede", KEPT],
];

/** @returns elementele informării pentru treapta dată */
const noticeBlocks = (tier) =>
  noticeSections(tier).flatMap(([title, lines]) => [el("h2", {}, title), el("ul", {}, ...lines.map((line) => el("li", {}, line)))]);
