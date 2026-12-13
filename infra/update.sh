#!/usr/bin/env bash
# Actualizarea Vatra pe server (infra/DEPLOY.md, §7), cu verificările de după. Rulează pe VM, din orice director:
#
#   infra/update.sh            # git pull, imaginile noi, pornirea, verificările
#   infra/update.sh --sonde    # și sonda zonei copilului (își face două familii de probă și le șterge)
#
# Nu rulează niciodată seed-ul: ar șterge familiile reale (DEPLOY.md, §7). Se oprește la primul pas care nu merge și
# spune care. Nu afișează nimic din infra/.env.
set -euo pipefail

cd "$(dirname "$0")"
SONDE=0
[[ "${1:-}" == "--sonde" ]] && SONDE=1

pas() { printf '\n== %s\n' "$1"; }
bun() { printf '   ok: %s\n' "$1"; }
rau() { printf '   NU MERGE: %s\n' "$1" >&2; exit 1; }
atentie() { printf '   atenție: %s\n' "$1"; }

[[ -f .env ]] || rau "lipsește infra/.env (vezi DEPLOY.md, §3)"
valoare() { grep -E "^$1=" .env | tail -1 | cut -d= -f2- || true; }

pas "Codul"
if [[ -n "$(git status --porcelain --untracked-files=no)" ]]; then
  rau "sunt modificări locale în repo; nu le suprascriu. Vezi: git status"
fi
before=$(git rev-parse --short HEAD)
git pull --ff-only --quiet || rau "git pull --ff-only: ramura locală s-a despărțit de cea de pe GitHub"
after=$(git rev-parse --short HEAD)
bun "de la $before la $after"

pas "Imaginile și pornirea (poate dura câteva minute)"
docker compose up -d --build --quiet-pull >/dev/null || rau "docker compose up -d --build"
bun "containerele pornite"

# Portul local al API-ului: 8000 pe un server obișnuit, 9330 pe VM-ul comun (docker-compose.vm.yml).
adresa=$(docker compose port api 8000 2>/dev/null | head -1)
[[ -n "$adresa" ]] || rau "nu găsesc portul API-ului (docker compose port api 8000)"
local_url="http://${adresa/0.0.0.0/127.0.0.1}"

pas "API-ul răspunde (cel mult 3 minute; prima pornire cu whisper_local descarcă modelul)"
for _ in $(seq 1 90); do
  curl -fsS "$local_url/v1/health" >/dev/null 2>&1 && break
  sleep 2
done
curl -fsS "$local_url/v1/health" >/dev/null 2>&1 || rau "$local_url/v1/health nu răspunde. Vezi: docker compose logs --tail=100 api"
bun "$local_url/v1/health"

cod() { curl -s -o /dev/null -w '%{http_code}' "$1"; }
[[ "$(cod "$local_url/v1/web/")" == 200 ]] && bun "pagina omului de sprijin (/v1/web/)" || rau "/v1/web/ nu răspunde cu 200"
if [[ "$(valoare PUBLIC_TRY)" == "false" ]]; then
  atentie "PUBLIC_TRY=false: pagina „Verifică un mesaj” e oprită"
else
  [[ "$(cod "$local_url/v1/try/")" == 200 ]] && bun "„Verifică un mesaj” (/v1/try/)" || rau "/v1/try/ nu răspunde cu 200"
fi
docker compose ps --format '{{.Service}} {{.State}}' | grep -q '^worker running' && bun "worker-ul rulează" \
  || rau "worker-ul nu rulează. Vezi: docker compose logs --tail=100 worker"

public=$(valoare PUBLIC_BASE_URL)
if [[ -n "$public" ]]; then
  pas "Adresa publică ($public)"
  [[ "$(cod "$public/v1/health")" == 200 ]] && bun "$public/v1/health" || rau "$public/v1/health nu răspunde: nginx sau certificatul"
  [[ "$(cod "$public/v1/try/")" == 200 ]] && bun "$public/v1/try/" || atentie "$public/v1/try/ nu răspunde cu 200"
  # Adresa goală ar trebui să ducă la /v1/try/ (QR-ul juriului). Pe VM-ul comun, asta e în nginx-ul central.
  if curl -s -o /dev/null -w '%{redirect_url}' "$public/" | grep -q '/v1/try/'; then
    bun "$public/ duce la „Verifică un mesaj”"
  else
    atentie "$public/ nu duce la /v1/try/. În vhost-ul nginx adaugă: location = / { return 302 /v1/try/; }"
  fi
fi

if (( SONDE )); then
  pas "Sonda zonei copilului"
  docker compose exec -T api python -m seed.kids_probe | tail -3
fi

printf '\nGata: Vatra rulează pe %s. Informarea copilului poate cere din nou „Am înțeles” pe dispozitive.\n' "$after"
