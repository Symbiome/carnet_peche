# Image Superset de la stack déployée : l'image officielle n'embarque plus
# aucun pilote de base de données (psycopg2 absent depuis la 4.1), indispensable
# ici pour la base de métadonnées et pour interroger les données de captures.
ARG SUPERSET_IMAGE=apache/superset:6.1.0
FROM ${SUPERSET_IMAGE}

ARG PSYCOPG2_VERSION=2.9.11

USER root
RUN uv pip install --no-cache --python /app/.venv/bin/python "psycopg2-binary==${PSYCOPG2_VERSION}"
COPY superset_config.py /app/pythonpath/superset_config.py
COPY pin_dwh_database_uuid.py /app/scripts/pin_dwh_database_uuid.py
USER superset
