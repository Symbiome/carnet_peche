# Image d'exécution de dbt pour le data warehouse Darwin Core. Lancée à la
# demande (docker compose run --rm dwh-dbt build), jamais en service permanent.
FROM python:3.12-slim

RUN useradd --create-home --uid 1000 dbt
WORKDIR /dbt
RUN chown dbt:dbt /dbt
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY --chown=dbt:dbt . .

USER dbt
ENV DBT_PROFILES_DIR=/dbt
ENTRYPOINT ["dbt"]
CMD ["build"]
