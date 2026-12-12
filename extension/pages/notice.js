/* Informarea copilului, pe treaptă. Dacă se schimbă ce colectăm, se schimbă și textul, și NOTICE_VERSION. */
const NOTICE_TITLE = "Ce se vede de aici";

const NOTICE = {
  1: [
    ["Ce văd părinții tăi", [
      "La ce video-uri te-ai uitat și câte minute.",
      "Ce site-uri ai deschis și ce ai încercat să deschizi.",
    ]],
    ["Ce nu se vede", ["Ce scrii tu, parolele tale și mesajele cu prietenii."]],
    ["Cine vede și cât timp", [
      "Doar părinții sau adulții care au grijă de tine.",
      "Lista se șterge singură după 30 de zile.",
      "O dată pe săptămână, ei primesc un rezumat: ce ți-a plăcut și despre ce ați putea vorbi.",
    ]],
    ["Dacă vrei un video nou", ["Apasă „Cer voie”. Cererea ajunge la părinte, iar el îți răspunde."]],
  ],
  2: [
    ["Ce se vede", [
      "Video-urile YouTube la care te uiți și câte minute.",
      "Ce cauți în pagina Vatra.",
      "Numele site-urilor pe care le deschizi și ce a fost oprit.",
    ]],
    ["Ce nu se vede", [
      "Ce scrii pe site-uri, parolele, mesajele și ce pagini citești în ele.",
      "Ce faci cât e pornită „Pauza pentru adulți”.",
    ]],
    ["Cine vede și cât timp", [
      "Doar adulții care au grijă de tine în Vatra. Nimeni altcineva din familie.",
      "Istoricul se șterge singur după 30 de zile. Părintele îl poate șterge și mai repede.",
      "O dată pe săptămână, din el se face un rezumat pentru părinți: ce te-a interesat și despre ce ați putea vorbi.",
    ]],
    ["Dacă ai o grijă mare", [
      "Dacă o căutare arată că ți-e greu, îți arătăm pe loc la cine poți suna.",
      "Uneori anunțăm și un părinte că ai nevoie de el, fără să-i arătăm ce ai scris. Pe ecran îți spunem dacă l-am anunțat.",
    ]],
  ],
  3: [
    ["Ce se colectează", [
      "Video-urile YouTube la care te uiți și minutele.",
      "Căutările de pe YouTube.",
      "Numele site-urilor deschise (nu paginile) și ce a fost blocat.",
    ]],
    ["Ce nu se colectează", [
      "Ce scrii, parolele, mesajele, paginile citite, căutările din alte locuri.",
      "Ce faci în alte aplicații sau cât e pornită „Pauza pentru adulți”.",
    ]],
    ["Cine vede și cât timp", [
      "Doar tutorii tăi din Vatra, nu toată familia.",
      "Istoricul se păstrează 30 de zile, apoi se șterge.",
      "Săptămânal se face un profil din cifrele astea. Îl vezi și tu, la fel ca părintele, și îi poți răspunde.",
    ]],
    ["Dacă o căutare arată că ți-e greu", [
      "Îți arătăm pe loc la cine poți suna. Căutarea aceea nu se păstrează.",
      "Uneori anunțăm și un tutore, doar cu tema și ora, fără textul căutării. Pe ecran scrie dacă l-am anunțat.",
    ]],
  ],
};

/** @returns elementele informării pentru treapta dată */
const noticeBlocks = (tier) =>
  NOTICE[tier].flatMap(([title, lines]) => [el("h2", {}, title), el("ul", {}, ...lines.map((line) => el("li", {}, line)))]);
