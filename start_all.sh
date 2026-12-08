#!/bin/bash
set -uo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

DB_CONTAINER=postgres-18-fishola
DB_NAME=fishola
SUPERSET_CONTAINER=superset-carnet-peche
SUPERSET_IMAGE=carnet-peche-superset:6.1.0
DBT_IMAGE=carnet-peche-dwh-dbt:1.11.17
# Les conteneurs Superset et dbt joignent le PostgreSQL local via l'hôte
# (port 15432 publié par start_db.sh). Mots de passe de dev uniquement.
HOST_FROM_CONTAINER=host.docker.internal
LOCAL_PG_PORT=15432
PIDS=()

cleanup() {
  echo ""
  echo "==> Stopping services..."
  for pid in "${PIDS[@]}"; do
    kill "${pid}" 2>/dev/null
  done
  wait 2>/dev/null
}
trap cleanup EXIT INT TERM

psql_as_superuser() {
  # Lit le SQL sur stdin et l'exécute en superutilisateur sur la base $1.
  docker exec -i "${DB_CONTAINER}" psql -q -v ON_ERROR_STOP=1 -U postgres -d "$1"
}

create_dwh_and_superset_roles() {
  # Rôles dwh_etl / dwh_reader / superset et base de métadonnées Superset,
  # comme le playbook Ansible, avec les mots de passe de dev de
  # docs/architecture-dwh.md. Idempotent.
  psql_as_superuser postgres <<'SQL'
SELECT 'CREATE ROLE dwh_etl LOGIN' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'dwh_etl')\gexec
ALTER ROLE dwh_etl WITH LOGIN PASSWORD 'dwh_etl';
SELECT 'CREATE ROLE dwh_reader LOGIN' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'dwh_reader')\gexec
ALTER ROLE dwh_reader WITH LOGIN PASSWORD 'dwh_reader';
SELECT 'CREATE ROLE superset LOGIN' WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'superset')\gexec
ALTER ROLE superset WITH LOGIN PASSWORD 'superset';
SELECT 'CREATE DATABASE superset OWNER superset' WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'superset')\gexec
SQL
}

build_dwh_after_backend() {
  # grants.sql exige les tables créées par Flyway : on attend que le backend
  # (qui joue les migrations au démarrage) réponde, puis on lance dbt build.
  until curl -fs http://localhost:8080/api/v1/status >/dev/null 2>&1; do
    sleep 5
  done
  echo "==> [dbt] Applying DWH grants..."
  psql_as_superuser "${DB_NAME}" < carnet-peche-dwh/sql/grants.sql || return 1
  echo "==> [dbt] Building image and running dbt build..."
  docker build -q -t "${DBT_IMAGE}" carnet-peche-dwh >/dev/null || return 1
  docker run --rm \
    --add-host "${HOST_FROM_CONTAINER}:host-gateway" \
    -e DWH_DB_HOST="${HOST_FROM_CONTAINER}" \
    -e DWH_DB_PORT="${LOCAL_PG_PORT}" \
    -e DWH_ETL_PASSWORD=dwh_etl \
    -e DWH_ANGLER_HASH_SALT=local \
    -e POSTGRES_DB="${DB_NAME}" \
    "${DBT_IMAGE}" build
  echo "==> [dbt] Done (rerun: docker run of ${DBT_IMAGE}, see docs/architecture-dwh.md)."
}

start_superset() {
  # Image du déploiement (docker/superset) ; au démarrage du conteneur :
  # migrations des métadonnées, admin/admin, rôles, connexion « Carnet de
  # pêche DWH » (dwh_reader) avec le même UUID qu'en recette et production
  # (import des tableaux de bord, DEPLOYMENT.md §7), puis serveur web sur :8088.
  if [ -n "$(docker ps -q -f name="^${SUPERSET_CONTAINER}$")" ]; then
    echo "    already running."
    return 0
  fi
  docker build -q -t "${SUPERSET_IMAGE}" docker/superset >/dev/null || return 1
  docker run -d --rm --name "${SUPERSET_CONTAINER}" \
    --add-host "${HOST_FROM_CONTAINER}:host-gateway" \
    -p 8088:8088 \
    -v superset_home_dev:/app/superset_home \
    -e SUPERSET_SECRET_KEY=local-dev-secret-key-not-for-production \
    -e SUPERSET_DB_HOST="${HOST_FROM_CONTAINER}" \
    -e SUPERSET_DB_PORT="${LOCAL_PG_PORT}" \
    -e SUPERSET_DB_PASSWORD=superset \
    -e DWH_READER_PASSWORD=dwh_reader \
    -e POSTGRES_DB="${DB_NAME}" \
    "${SUPERSET_IMAGE}" \
    sh -c 'superset db upgrade \
      && superset fab create-admin --username admin --email admin@localhost \
         --password admin --firstname Admin --lastname Superset \
      && superset init \
      && superset set-database-uri --database_name "Carnet de pêche DWH" \
         --uri "$(python -c "from superset_config import build_dwh_database_uri; print(build_dwh_database_uri())")" \
      && python /app/scripts/pin_dwh_database_uuid.py \
      && exec /app/docker/entrypoints/run-server.sh' >/dev/null
}

echo "==> PostgreSQL (Docker)..."
if [ -n "$(docker ps -q -f name="^${DB_CONTAINER}$")" ]; then
  echo "    already running."
elif [ -n "$(docker ps -aq -f name="^${DB_CONTAINER}$")" ]; then
  docker start "${DB_CONTAINER}"
else
  (cd carnet-peche-backend && ./start_db.sh)
fi

echo "==> Waiting for PostgreSQL to accept connections..."
until docker exec "${DB_CONTAINER}" pg_isready -U postgres >/dev/null 2>&1; do
  sleep 1
done

echo "==> Creating DWH and Superset roles..."
create_dwh_and_superset_roles

echo "==> Starting backend (Quarkus dev) on :8080..."
(cd carnet-peche-backend && mvn clean compile quarkus:dev) &
PIDS+=($!)

echo "==> Starting mobile front (Vue) on :8081..."
(
  cd carnet-peche-mobile
  # Toujours lancé (pas juste si node_modules absent) : sinon un node_modules
  # existant mais périmé (nouvelle dépendance ajoutée par un collègue) passe
  # inaperçu. npm install est rapide et sans effet si rien n'a changé.
  npm install
  npm run serve
) &
PIDS+=($!)

echo "==> Starting admin front (Vue) on :8082..."
(
  cd carnet-peche-admin
  npm install
  npm run serve
) &
PIDS+=($!)

echo "==> Starting maildev (Docker) on :41080..."
if [ -n "$(docker ps -q -f name=^/maildev$)" ]; then
  echo "    already running."
elif [ -n "$(docker ps -aq -f name=^/maildev$)" ]; then
  docker start maildev
else
  docker run -p 41080:80 -p 41025:25 -d --name maildev --rm djfarrelly/maildev
fi

echo "==> Starting Superset (Docker) on :8088..."
start_superset

echo "==> dbt build scheduled once the backend has run its migrations..."
build_dwh_after_backend &
PIDS+=($!)

echo ""
echo "All services starting (Ctrl+C stops everything). Logs are interleaved below."
echo "  Backend    : http://localhost:8080/api/v1/status"
echo "  Mobile     : http://localhost:8081"
echo "  Admin      : http://localhost:8082"
echo "  Maildev    : http://localhost:41080"
echo "  Superset   : http://localhost:8088 (admin / admin, ~1 min to boot)"
echo ""

wait
