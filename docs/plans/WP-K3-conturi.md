# WP-K3: conturile și legătura părinte–copil

Până acum omul era legat de telefon: cine își schimba telefonul intra cu alt cod și devenea alt membru. Acum fiecare om are
un **cont** (nume de utilizator și parolă), iar dispozitivele se leagă de el. Telefon nou = același om, cu tot ce avea.

Contractul: `backend/app/contracts_accounts.py`, `contracts_family.py`, `db_accounts.py`; oglinda Android:
`core/model/AccountContracts.kt`, `core/net/AccountApi.kt`. Baza centrală e PostgreSQL-ul de pe VM (`vatra-postgres`).

## Cum intră fiecare

```text
Părinte:  Creez o familie → cont + cod de recuperare → „Ai copii?” → Adaugă copil → conectează TV / laptop
Copil:    pe telefonul lui: „Am cont” → numele și parola puse de părinte → citește informarea → gata
Bunica:   cod de invitație → cont + cod de recuperare → oamenii ei de sprijin
Telefon nou, oricine:  „Am cont” → același om
```

Pe TV și în extensie rămâne principal codul de 6 caractere; „Intră cu contul” e a doua opțiune. Pe pagina web intră doar
adulții și bunicii.

## Reguli care nu se negociază

1. **Contul copilului îl face și îl schimbă doar tutorele.** Copilul nu are cod de recuperare: dacă uită parola, i-o
   schimbă părintele. Formularul cere să nu fie numele întreg sau anul nașterii.
2. **Copilul poate intra singur, dar nu pe ascuns.** La fiecare conectare nouă tutorii primesc `KID_DEVICE` și pot scoate
   dispozitivul, inclusiv telefonul. Regulile zonei se aplică pe orice dispozitiv intrat cu contul lui.
3. **Copilul nu iese singur din cont** de pe telefon: `POST /me/kid/logout` cere PIN-ul, iar `/devices/logout` răspunde 403.
   Altfel ar ocoli scutul cu două apăsări. PIN-ul greșit: 5 încercări la 15 minute pe dispozitiv și 30 pe zi pe copil.
4. **Nimeni nu resetează contul altui adult**, nici pe al bunicii. Cine pierde și parola, și codul, intră cu o invitație
   nouă, ca om nou, iar profilul vechi se scoate din familie.
5. **Rolul de „adult” îl dă doar un adult.** Un adult poate invita oameni, deci un escroc la telefon ar cere tocmai rolul
   ăsta. Singur, omul poate trece doar pe „bunic”.
6. **Al doilea tutore acceptă singur.** Până atunci nu vede nimic din zona copilului. Propunerea e bună doar cât cel care a
   făcut-o mai e tutore.
7. **Niciun copil fără tutore, nicio familie fără adult.** Ultimul tutore și ultimul adult nu pot ieși (409). Când pleacă un
   tutore, deciziile lui trec la alt tutore: golite ar însemna „a hotărât agentul”.
8. **Nimeni nu e dat afară pe ascuns.** Un adult scoate doar un profil nefolosit de 7 zile, pe niciun dispozitiv, nici
   dintre cele deconectate. Copilul se scoate doar din „Copiii mei”.
9. **În loguri** nu ajung nume de utilizator, parole, coduri sau ce a trimis omul. Un 422 spune câmpul, nu valoarea.

## Cum e făcut

- **Parola:** scrypt cu `p=5`, parametrii în hash (`app/secret_hash.py`). PIN-urile vechi rămân bune. Cel mult patru
  calcule deodată, ca un val de încercări să nu umple memoria.
- **Codul de recuperare:** 16 caractere fără 0/O și 1/I, arătat o singură dată, păstrat ca HMAC. Merge o dată. Parola
  schimbată aduce și ea un cod nou.
- **Intrarea:** un nume inexistent și o parolă greșită dau același răspuns, după aceeași muncă. Limitele: 10 greșeli la 15
  minute pe client și 20 pe nume. Parola se verifică din nou după blocarea rândului, ca o schimbare făcută în același timp să
  nu lase să intre cine știa doar parola veche.
- **Ordinea blocărilor:** Member → Account → Device. În zona copilului: Member → KidSettings → KidApproval → KidAgentAction.
- **Tabele noi:** `accounts`, `account_devices`, `kid_guardian_offers`. Le creează `init_db()` la pornire. Coloanele noi nu se
  adaugă singure, de aceea tot ce e nou stă în tabele noi.
- **Granițe:** `app/family/` și `app/accounts/` nu importă `app.kids`; le leagă rutele din `app/api/`.

## Ce s-a mai schimbat

- Un singur „Adaugă copil”, din telefonul părintelui, cu zona mereu pornită. Rolul „Copil” nu mai apare la invitații; serverul
  îl acceptă în continuare de la aplicațiile vechi. Minorul intrat cu o invitație veche îl preia tot cel mai vechi adult.
- După un „nu” al părintelui, aceeași cerere primește 24 de ore același răspuns, fără altă notificare.
- Codul de pe TV sau din browser arată întâi ce dispozitiv e (`/kids/{id}/devices/preview`).
- `GET /me/family` spune cine are telefon (`has_phone`): un copil fără telefon nu apare la „Sună”.
- Notificări noi: `KID_DEVICE`, `KID_TIER`, `KID_OFFER`, `KID_GUARDIANS`, `KID_GONE`, `FAMILY_JOINED`, `FAMILY_LEFT`,
  `FAMILY_ROLE`. Toate generice, fără nume, și niciuna în orele de liniște.

## Verificare

În containerul `api`: `python -m seed.accounts_probe`, `seed.family_probe`, `seed.kids_probe`, `seed.agent_probe`,
`seed.gate_probe` (ultima cere familia de demo).

## Deliberat în afară

- **18 ani:** nu păstrăm data nașterii; ce se întâmplă atunci e o hotărâre separată.
- **Resetarea prin e-mail:** ar cere un serviciu extern și date noi.
- **Copiii deja dublați:** sunt doar familii de probă; dublura se șterge.
- **Înainte de prima familie reală**, juristul trebuie să vadă și conturile de copil: strâng date noi despre minori.
