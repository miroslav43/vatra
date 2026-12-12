# Imaginea backend-ului Vatra (api și worker). Build din rădăcina repo-ului:
#   docker compose -f infra/docker-compose.yml build    (contextul este `..`)
# Se copiază doar backend/: infra/.env și infra/secrets/ nu intră niciodată în imagine.
FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    PIP_DISABLE_PIP_VERSION_CHECK=1

WORKDIR /app

# STT_EXTRAS=1 adaugă furnizorii reali de transcriere (requirements-stt.txt), inclusiv
# faster-whisper pentru STT_PROVIDER=whisper_local (planul C, fără cheie). Implicit nu.
ARG STT_EXTRAS=0
COPY backend/requirements.txt backend/requirements-stt.txt /app/
RUN pip install -r /app/requirements.txt \
    && if [ "$STT_EXTRAS" = "1" ]; then pip install -r /app/requirements-stt.txt; fi

COPY backend/ /app/

RUN useradd --system --uid 10001 --no-create-home vatra \
    && mkdir -p /models && chown vatra /models
# Modelul faster-whisper se descarcă la prima pornire în /models (volum în compose).
ENV HF_HOME=/models
USER vatra

EXPOSE 8000

# Portul e publicat doar pe 127.0.0.1 (nginx pe gazdă), deci antetele X-Forwarded-*
# pot fi crezute de la orice adresă din rețeaua Docker.
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000", "--proxy-headers", "--forwarded-allow-ips", "*"]
