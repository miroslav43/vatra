# Deploy pe VM (spike-ul S2): `cluj.solemtrix.ro`

Aceeași compoziție ca local (`postgres`, `api`, `worker`), în spatele nginx cu HTTPS. API-ul ascultă doar pe `127.0.0.1:8000`; din afară se ajunge la el doar prin nginx, pe `/v1/`.

## 1. DNS

La furnizorul DNS al `solemtrix.ro`, adaugi o înregistrare `A`: `cluj` → IP-ul public al VM-ului (și `AAAA`, dacă VM-ul are IPv6). Verifici de pe laptop:

```bash
dig +short cluj.solemtrix.ro      # IP-ul VM-ului
```

## 2. Pachetele de pe VM (Ubuntu/Debian)

```bash
curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker $USER && newgrp docker
sudo apt-get update && sudo apt-get install -y nginx certbot python3-certbot-nginx git
sudo ufw allow OpenSSH && sudo ufw allow 'Nginx Full' && sudo ufw enable   # doar 22, 80, 443
```

## 3. Codul și configurarea

```bash
git clone <URL-ul repo-ului> vatra && cd vatra/infra
cp .env.example .env && chmod 600 .env
```

În `infra/.env` completezi:

- `POSTGRES_PASSWORD` și aceeași parolă în `DATABASE_URL` (doar litere și cifre: `openssl rand -hex 16`);
- `DEVICE_TOKEN_SECRET` (`openssl rand -hex 32`); dacă îl schimbi, toate telefoanele trebuie să reintre cu codul de invitație;
- `ANTHROPIC_API_KEY` (sau `LLM_ENABLED=false` pentru doar regulile de rezervă);
- transcrierea: `STT_PROVIDER=fake` (scenariu redat) sau, fără cheie, `STT_EXTRAS=1` + `STT_PROVIDER=whisper_local` (imaginea include faster-whisper; prima pornire descarcă modelul `small`, ~0,5 GB, în volumul `models`, înainte ca `/health` să răspundă); cu cheie, `STT_PROVIDER=speechmatics` sau `assemblyai` + `STT_API_KEY` și tot `STT_EXTRAS=1`;
- opțional, `REVIEW_TOKEN` (`openssl rand -hex 32`) pentru pagina de recenzie a contestațiilor, `https://cluj.solemtrix.ro/v1/review/`; gol, pagina și rutele ei răspund 404. Tokenul se dă doar echipei;
- lista ONJN: worker-ul o descarcă singur la `ONJN_SYNC_HOURS` (implicit 24; 0 = oprit), după `seed`; de mână: `docker compose exec worker python -m app.shield.onjn_sync --once`;
- restul rămân ca în exemplu.

Contul de serviciu FCM (dat de la om la om, niciodată prin git):

```bash
mkdir -p secrets
scp fcm.json <vm>:~/vatra/infra/secrets/fcm.json      # de pe laptop
sudo chown 10001:10001 secrets/fcm.json && chmod 400 secrets/fcm.json   # containerele rulează ca uid 10001
```

## 4. Pornirea

```bash
docker compose up -d --build
docker compose ps                                   # postgres healthy, api healthy, worker running
curl -s localhost:8000/v1/health                    # {"status":"ok"}
docker compose exec api python -m seed.seed --reset --codes random   # pe VM: coduri noi, afișate o singură dată
docker compose exec api python -m scripts.haiku_smoke   # JSON cu "specialists" (cere cheia)
```

## 5. nginx și certificatul

```bash
sudo cp nginx/cluj.solemtrix.ro.conf /etc/nginx/sites-available/cluj.solemtrix.ro
sudo ln -s /etc/nginx/sites-available/cluj.solemtrix.ro /etc/nginx/sites-enabled/
sudo nginx -t && sudo systemctl reload nginx
sudo certbot --nginx -d cluj.solemtrix.ro           # alegi redirecționarea HTTP → HTTPS
```

Certbot scrie blocul 443 în același fișier și instalează reînnoirea automată (`systemctl list-timers | grep certbot`).

## 6. Verificarea

```bash
curl -s https://cluj.solemtrix.ro/v1/health         # {"status":"ok"}, fără avertisment de certificat

# WSS: așteptăm "HTTP/1.1 101 Switching Protocols" (stub-ul închide imediat conexiunea)
curl -si --http1.1 -N --max-time 5 \
  -H "Connection: Upgrade" -H "Upgrade: websocket" \
  -H "Sec-WebSocket-Version: 13" -H "Sec-WebSocket-Key: $(openssl rand -base64 16)" \
  https://cluj.solemtrix.ro/v1/companion/call | head -1

curl -s -XPOST https://cluj.solemtrix.ro/v1/invites/MARIA1/accept \
  -H 'content-type: application/json' -d '{}'       # device_token, helpers Andrei și Ioana
```

Pe telefoane: APK-ul construit cu `-Pvatra.baseUrl=https://cluj.solemtrix.ro`.

## 7. Actualizare după fiecare val

```bash
~/vatra/infra/update.sh            # git pull, imaginile noi, pornirea și verificările; spune unde s-a oprit
~/vatra/infra/update.sh --sonde    # plus sonda zonei copilului (două familii de probă, șterse la final)
docker compose logs -f --tail=100 api worker       # doar identificatori și durate
```

Scriptul verifică `/v1/health`, pagina omului de sprijin, „Verifică un mesaj” (`/v1/try/`), worker-ul și adresa
publică din `PUBLIC_BASE_URL`. Pe VM-ul comun, vhost-ul `cluj.solemtrix.ro` e în nginx-ul central, nu în
`infra/nginx/`: ca adresa goală (și QR-ul juriului) să ducă la `/v1/try/`, acolo se adaugă
`location = / { return 302 /v1/try/; }`. Scriptul spune dacă lipsește.

> **Fără seed la o actualizare.** API-ul creează singur tabelele noi la pornire, iar lista ONJN o ține la zi worker-ul. `seed.seed --reset` golește toate tabelele, deci șterge toate familiile, dispozitivele și istoricul copiilor: e doar pentru prima instalare (§4) sau pentru o demonstrație de la zero. Fără `--reset`, seed-ul ar pune pe serverul public codurile fixe `MARIA1`, `ANDREI1` și `IOANA1`, pe care le poate ghici oricine.

## 8. Opțional: pagina de test a scutului, `casino-test.solemtrix.ro`

O pagină statică ce imită un cazinou (scrie sus, clar, că e pagină de test), ca serverul să aibă ce clasifica la demo: prima vizită se deschide, a doua e blocată. DNS: încă o înregistrare `A` `casino-test` → același IP. Pe VM:

```bash
sudo mkdir -p /var/www/casino-test && sudo cp ~/vatra/infra/casino-test/index.html /var/www/casino-test/
sudo cp ~/vatra/infra/nginx/casino-test.conf /etc/nginx/sites-available/casino-test.solemtrix.ro
sudo ln -s /etc/nginx/sites-available/casino-test.solemtrix.ro /etc/nginx/sites-enabled/
sudo nginx -t && sudo systemctl reload nginx
sudo certbot --nginx -d casino-test.solemtrix.ro
curl -s https://casino-test.solemtrix.ro/ | grep -o '<title>.*</title>'
```

Verificarea din API (cere `LLM_ENABLED=true` și cheia; cu modelul oprit răspunsul rămâne `ALLOW`, `source: null`):

```bash
TA_C(){ curl -s -XPOST https://cluj.solemtrix.ro/v1/shield/classify -H "authorization: Bearer $TA" -H 'content-type: application/json' -d "{\"domain\":\"$1\"}"; }
TA_C casino-test.solemtrix.ro; TA_C casino-test.solemtrix.ro      # a doua oară: source "AI", din bază
docker compose logs api | grep 'shield\.'                         # o singură linie shield.fetch cu acea etichetă dom=
docker compose exec postgres psql -U vatra -c "select domain,category,confidence,source from domain_verdicts where source<>'LIST'"
```

Containerul `api` deschide pagina prin IP-ul public al VM-ului (adresele private sunt refuzate de scut); dacă furnizorul nu permite conexiunea spre propriul IP public (hairpin NAT), fetch-ul eșuează, iar domeniul rămâne permis.

## Verificări de securitate înainte de demo

```bash
git log --all -- '*.env'          # nu trebuie să întoarcă nimic
git status --ignored | grep .env  # infra/.env apare doar ca ignorat
ss -ltnp | grep 8000              # 127.0.0.1:8000, nu 0.0.0.0:8000
```
