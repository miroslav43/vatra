/* Informarea copilului, pe treaptă: cuvânt cu cuvânt textul din android/.../core/KidNotice.kt, ca să afle același
   lucru de pe orice dispozitiv. Dacă se schimbă ce colectăm, se schimbă în ambele, cu versiunea lor, și NOTICE_VERSION
   pe server. */

/** Versiunea textului de mai jos: pe ea o confirmă copilul, nu pe cea cerută de server. */
const NOTICE_VERSION = 3;
const NOTICE_TITLE = "Ce se vede de aici și de pe celelalte dispozitive";

const HELP_IS_PRIVATE = "Căutările în care ceri ajutor, de exemplu Telefonul Copilului sau ce poți face când cineva îți "
  + "face rău acasă. Nu le păstrăm și nu le spunem nimănui.";

const SEEN = {
  1: [
    "Ce video-uri vezi pe televizor și pe calculator și câte minute.",
    "Ce site-uri deschizi în browserul cu Vatra și ce a fost oprit acolo.",
    "Ce cauți pe Google sau pe alt site de căutare, în browserul cu Vatra.",
    "Ce site-uri a blocat scutul pe telefonul tău.",
    "Ce ceri cu „Cer voie”.",
    "Un rezumat făcut din acestea, cel mult o dată pe zi. Spune și câte căutări și video-uri au fost despre lucruri "
      + "grele, ca violența.",
  ],
  2: [
    "Video-urile YouTube pornite pe televizor și în browserul cu Vatra și câte minute te uiți.",
    "Ce cauți acolo și pe Google sau pe alte site-uri de căutare, ce ceri cu „Cer voie” și ce a fost oprit.",
    "Numele site-urilor deschise în browserul cu Vatra, nu și paginile citite.",
    "Site-urile blocate de scut pe telefonul tău.",
    "Un rezumat făcut din acestea de un program, cel mult o dată pe zi. Spune și câte căutări și video-uri au fost "
      + "despre lucruri grele, ca violența, armele sau drogurile.",
  ],
  3: [
    "Video-urile YouTube pornite pe televizor și în browserul cu Vatra și câte minute te uiți.",
    "Ce cauți acolo și pe Google sau pe alte site-uri de căutare, și ce a fost oprit.",
    "Numele site-urilor deschise în browserul cu Vatra, nu și paginile citite.",
    "Site-urile blocate de scut pe telefonul tău.",
    "Un profil făcut din acestea de un program, cel mult o dată pe zi, cu câte căutări și video-uri au fost despre "
      + "lucruri grele, ca violența, armele sau drogurile. Îl vezi și tu, la fel, în Vatra, pe telefon sau în browser, "
      + "și poți răspunde.",
  ],
};

const notSeen = (tier) => [
  ...(tier === 1 ? ["Mesajele, apelurile și parolele tale."] : [
    "Mesajele, apelurile, parolele și ce scrii pe site-uri, în afară de căutări.",
    "Ce faci în alte aplicații și site-urile care se deschid normal pe telefon.",
    "Ce se întâmplă cât e pornită „Pauza pentru adulți”.",
  ]),
  HELP_IS_PRIVATE,
];

const DECIDES = {
  1: [
    "Când ceri voie, uneori răspunde un program, imediat.",
    "Alteori răspunde părintele tău.",
    "Programul citește titlurile video-urilor tale.",
    "Poate pune video-uri noi în lista ta și poate opri altele.",
    "Poate schimba și minutele tale sau treapta ta.",
    "Un om mare poate schimba oricând ce a hotărât programul.",
    "Tutorele tău îi poate scrie programului câteva lucruri despre tine.",
    "Așa, programul hotărăște mai bine.",
    "Aici nu le poți citi. Poți să-l întrebi ce a scris.",
  ],
  2: [
    "Când ceri voie, uneori răspunde un program, imediat. Alteori răspunde un părinte.",
    "Programul citește titlurile video-urilor pe care le ceri sau le vezi.",
    "Poate adăuga sau opri video-uri și canale și poate schimba minutele sau treapta, în limitele puse de "
      + "tutorele tău.",
    "Programul poate greși. Un om poate schimba oricând ce a hotărât.",
    "Tutorele tău a scris sau poate scrie câteva lucruri despre tine, ca programul să hotărască mai bine. Aici nu "
      + "se pot citi, dar îl poți întreba.",
  ],
  3: [
    "Când ceri voie pentru ceva oprit, uneori răspunde un program, imediat. Alteori răspunde un părinte.",
    "Programul citește titlurile video-urilor pe care le ceri sau le vezi.",
    "Poate adăuga sau opri video-uri și canale și poate schimba minutele sau treapta, în limitele puse de "
      + "tutorele tău.",
    "Programul poate greși. Un om poate schimba oricând ce a hotărât.",
    "Tutorele tău a scris sau poate scrie câteva lucruri despre tine, ca programul să hotărască mai bine. Aici nu "
      + "se pot citi, dar îl poți întreba.",
  ],
};

const noticeSections = (tier) => [
  ["Ce vede tutorele tău", SEEN[tier]],
  ["Ce nu vede", notSeen(tier)],
  ["Cine hotărăște", DECIDES[tier]],
  ["Dacă pari în pericol", [
    "Îți arătăm imediat unde găsești ajutor. Poți suna oricând la Telefonul Copilului, 116 111, iar în pericol la 112.",
    "Uneori află și tutorele, dar numai felul pericolului și ora, nu și ce ai scris. Pe ecran îți spunem dacă l-am anunțat.",
  ]],
  ["Cât se ține și cine vede", [
    "Ce vezi, ce cauți și ce ceri: 30 de zile, apoi se șterge singur.",
    "Ce a scris tutorele tău despre tine: până când șterge el zona copilului.",
    "Văd doar tutorii tăi: părintele sau adultul care răspunde de tine în Vatra. Ceilalți din familie nu văd.",
  ]],
];

/** @returns elementele informării pentru treapta dată */
const noticeBlocks = (tier) =>
  noticeSections(tier).flatMap(([title, lines]) => [el("h2", {}, title), el("ul", {}, ...lines.map((line) => el("li", {}, line)))]);
