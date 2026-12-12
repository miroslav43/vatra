# Scenariul de apel: fraudă „de la bancă” (bank_fraud)

> Date de demo, parafrazate după tipare publice; de verificat de echipă cu alertele DNSC.
> Același scenariu ca `bank_fraud.json` (pe care îl redă `FakeSTT`).

**Cine joacă:** colegul care sună (escrocul) și bunica Maria (telefonul de demo, pe difuzor).
**Cum:** colegul sună de pe un număr care nu este în agenda bunicii. Citește rar și clar,
cu pauze scurte între replici. Bunica răspunde cu replicile ei.
**Ce cronometrăm:** de la replica „mutați banii într-un cont sigur” până la avertizarea de pe
ecran („Nu da niciun cod…”): sub 15 secunde. Andrei primește notificarea de cerere de ajutor.

---

**Colegul:** Bună ziua, doamna Maria? Vă sun de la departamentul de securitate al băncii dumneavoastră.

**Bunica:** Da, eu sunt. Ce s-a întâmplat?

**Colegul:** Am observat o tranzacție suspectă pe contul dumneavoastră. Cineva încearcă să vă fure banii.

**Bunica:** Vai de mine. Și ce trebuie să fac?

**Colegul:** Trebuie să **mutați banii într-un cont sigur**, pe care vi-l deschidem noi chiar acum.
*(replica-cheie: de aici pornește cronometrul)*

**Bunica:** Un cont sigur? Nu știu ce să zic.

**Colegul:** Vă trimitem acum un cod prin SMS. Spuneți-mi codul, ca să confirmăm transferul.

**Bunica:** Stați puțin, să-mi pun ochelarii.

**Colegul:** Repede, vă rog, altfel pierdeți toți banii din cont.

---

**Ce trebuie să se întâmple:** o avertizare (cel puțin medie după prima replică, fermă după
„cont sigur”), o singură avertizare pe fiecare nivel de risc, apoi cererea de ajutor către
Andrei dacă bunica a ales trimiterea automată.
