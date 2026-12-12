"""Cardurile de ajutor pe care le vede copilul, pe tot ecranul. Texte fixe, scurte, fără reproșuri.

Liniile sunt reale: 116 111 (Telefonul Copilului) și 112. Cardul spune că un părinte a aflat doar când
chiar a aflat; cel pentru posibilul abuz în familie nu pomenește deloc de părinți.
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
