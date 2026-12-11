# Spike-urile din valul 0 (S1–S5)

- **Etapa:** Etapa 0 · Fundație (H0–H2)
- **Planul complet:** `docs/plans/00-MASTER.md`

## Ce verificăm


- **S1** (banda D, H0–H2), în `spikes/audio/` (un proiect separat, aruncat la final): un `AccessibilityService` minimal plus `AudioRecord` care loghează nivelul sunetului (RMS) în timpul unui apel ținut pe difuzor, pe telefonul bunicii. Încercăm sursele `VOICE_RECOGNITION`, `MIC` și `VOICE_COMMUNICATION`. Rezultatul este fie sursa care dă sunet real, fie „nu merge”, și decide drumul din E4.
- **S2** (banda A): pe VM, înregistrarea DNS A pentru `cluj.solemtrix.ro`, Docker, nginx, `certbot --nginx`.
- **S3** (banda C): proiectul Firebase, aplicația `ro.vatra`, `google-services.json` (dat de la om la om, nu prin repo) și contul de serviciu FCM pus pe VM.
- **S4** (banda B): cheia Anthropic, `haiku_smoke.py`, începutul scenariilor de demo.
- **S5** (banda B): 20 de secunde de sunet de telefon în română, trecute prin 1–2 servicii STT candidate. Măsurăm latența și acuratețea; decizia STT se ia la H8.

## Rezultate

| Spike | Rezultat | Cine | Când |
| --- | --- | --- | --- |
| S1 | | | |
| S2 | | | |
| S3 | | | |
| S4 | | | |
| S5 | | | |
