"""Cardurile de ajutor pe care le vede copilul, pe tot ecranul. Texte fixe, scurte, fără reproșuri.

Liniile sunt reale: 116 111 (Telefonul Copilului) și 112. Cardul spune că un părinte a aflat doar când
chiar a aflat; cel pentru posibilul abuz în familie nu pomenește deloc de părinți. La o căutare tutorele nu află
textul; la un mesaj primit vede cine a scris și mesajul acela, iar cardul spune asta.
"""

from __future__ import annotations

from app.contracts_kids import HelpCard, HelpLine, KidAlertCategory

_LINES = (HelpLine(name="Telefonul Copilului", number="116 111"), HelpLine(name="Urgențe", number="112"))
_CALL = "Poți suna gratuit la 116 111, Telefonul Copilului. Dacă ești în pericol chiar acum, sună la 112."
_TOLD = "Un adult care are grijă de tine a aflat că s-ar putea să ai nevoie de ajutor, dar nu și ce ai căutat."

_TEXTS: dict[KidAlertCategory, tuple[str, str]] = {
    KidAlertCategory.SELF_HARM: (
        "Contezi mult",
        "Când doare tare, pare că nu se mai termină. Se poate schimba, și nu trebuie să treci singur prin asta.",
    ),
    KidAlertCategory.EATING: (
        "Corpul tău are nevoie de tine",
        "Dacă mâncarea a devenit o grijă, e bine să vorbești cu cineva care știe să ajute.",
    ),
    KidAlertCategory.DRUGS: (
        "Vorbește cu cineva înainte",
        "Unele lucruri fac rău repede, chiar de la prima dată. Întreabă pe cineva care știe, fără să te cerți cu nimeni.",
    ),
    KidAlertCategory.BULLYING: (
        "Nu e vina ta",
        "Nimeni nu are voie să te jignească sau să te lovească. Se poate opri, cu ajutorul cuiva mare.",
    ),
    KidAlertCategory.GROOMING: (
        "Nu ai greșit cu nimic",
        "Dacă cineva îți cere poze, secrete sau să vă vedeți, poți să nu-i mai răspunzi. Păstrează mesajele.",
    ),
    KidAlertCategory.VIOLENCE: (
        "Hai să vorbim întâi",
        "Când ești foarte supărat sau speriat, ajută să spui cuiva înainte să faci ceva.",
    ),
    KidAlertCategory.EXTREMISM: (
        "Hai să vorbim întâi",
        "Unii oameni de pe internet promit prietenie, curaj sau răzbunare ca să-i atragă pe copii în ceva periculos. "
        "Vorbește cu cineva în care ai încredere înainte să le răspunzi.",
    ),
}


def _card(title: str, text: str, guardian_told: bool) -> HelpCard:
    return HelpCard(title=title, text=text, lines=list(_LINES), guardian_told=guardian_told)


def alert_card(category: KidAlertCategory, guardian_told: bool) -> HelpCard:
    title, text = _TEXTS[category]
    parts = (text, _CALL, _TOLD) if guardian_told else (text, _CALL)
    return _card(title, " ".join(parts), guardian_told)


def family_card() -> HelpCard:
    """Posibil abuz în familie: nu spune nimic despre părinți și nimeni nu află."""
    return _card(
        "Nu e vina ta",
        "Nimeni nu are voie să te lovească, să te sperie sau să te atingă cum nu vrei. Sunt oameni care te ascultă și te "
        f"cred. {_CALL} Vatra nu a salvat ce ai căutat.",
        guardian_told=False,
    )


def helpline_card() -> HelpCard:
    return _card(
        "Ai cu cine vorbi",
        f"E un lucru curajos să ceri ajutor. {_CALL} Vatra nu a salvat ce ai căutat.",
        guardian_told=False,
    )


# ------------------------------------------------------------- mesajele primite (WP-K2)

_MESSAGE_TOLD = (
    "Un adult care are grijă de tine a aflat: vede cine ți-a scris, în ce aplicație și mesajul acela. "
    "Restul conversației nu îl vede."
)
_MESSAGE_TOLD_BEFORE = (
    "Un adult care are grijă de tine știe deja că omul acesta ți-a scris ceva care nu e în regulă. "
    "Mesajul de acum nu i-a fost trimis."
)
_MESSAGE_NOT_SAVED = "Vatra nu a salvat mesajul."

_MESSAGE_TEXTS: dict[KidAlertCategory, tuple[str, str]] = {
    KidAlertCategory.SELF_HARM: (
        "Contezi mult",
        "Cineva ți-a scris ceva care doare. Nu e adevărat și nu ești tu de vină. Nu răspunde și stai aproape de "
        "cineva în care ai încredere.",
    ),
    KidAlertCategory.EATING: (
        "Corpul tău are nevoie de tine",
        "Cineva ți-a dat un sfat care îți poate face rău. Nu ești tu de vină și nu trebuie să faci ce scrie acolo.",
    ),
    KidAlertCategory.DRUGS: (
        "Poți să spui nu",
        "Cineva ți-a scris despre lucruri care fac rău repede, chiar de la prima dată. Nu ești tu de vină și nu "
        "trebuie să răspunzi.",
    ),
    KidAlertCategory.BULLYING: (
        "Nu e vina ta",
        "Nimeni nu are voie să te jignească sau să te amenințe. Nu trebuie să răspunzi. Păstrează mesajele: se poate "
        "opri, cu ajutorul cuiva mare.",
    ),
    KidAlertCategory.GROOMING: (
        "Nu ai greșit cu nimic",
        "Cineva ți-a scris ceva care nu e în regulă. Nu ești tu de vină. Nu răspunde, nu trimite poze sau bani și nu "
        "merge la întâlnire. Păstrează mesajele, chiar dacă ai răspuns deja.",
    ),
    KidAlertCategory.VIOLENCE: (
        "Ai grijă de tine",
        "Cineva ți-a scris ceva amenințător. Nu ești tu de vină. Nu răspunde, nu merge acolo și păstrează mesajele.",
    ),
}


def message_alert_card(category: KidAlertCategory, guardian_told: bool, told_before: bool = False) -> HelpCard:
    """Un mesaj sigur periculos. `told_before`: tutorele știe de acest om din ultimele ore, nu și de mesajul de acum."""
    title, text = _MESSAGE_TEXTS[category]
    if not guardian_told:
        return _card(title, f"{text} {_CALL} {_MESSAGE_NOT_SAVED}", False)
    return _card(title, f"{text} {_CALL} {_MESSAGE_TOLD_BEFORE if told_before else _MESSAGE_TOLD}", True)


def message_family_card() -> HelpCard:
    """Poate fi cineva din familie: nu spune nimic despre cine a scris și nimeni nu află."""
    return _card(
        "Nu e vina ta",
        "Nimeni nu are voie să te sperie, să te lovească sau să îți ceară poze ori secrete care te fac să te simți rău. "
        f"Sunt oameni care te ascultă și te cred. {_CALL} {_MESSAGE_NOT_SAVED}",
        guardian_told=False,
    )


def message_doubt_card() -> HelpCard:
    """Nu suntem siguri: nu acuză pe nimeni, doar spune la ce să fie atent copilul."""
    return _card(
        "Un mesaj la care să te gândești",
        "Poate nu e nimic. Dacă însă cineva îți cere poze, bani sau un secret ori îți scrie ceva care te sperie, nu ești "
        f"tu de vină și nu trebuie să răspunzi. La fel dacă cineva îți scrie că îi e foarte greu. {_CALL} "
        f"{_MESSAGE_NOT_SAVED}",
        guardian_told=False,
    )
