#!/bin/sh
# Prepares an external PostgreSQL database (dev, test or production) for the portal: one login role and one
# schema per service, as the local container does on its first start (infra/postgres/01-app-user.sh).
# Run once, with POSTGRES_USER/POSTGRES_PASSWORD of a user who may create roles (the DBA can also run the SQL).
#   ./scripts/init-external-db.sh
set -eu
cd "$(dirname "$0")/.."
. ./scripts/env.sh; load_env
docker run --rm \
  -e PGHOST="${DB_HOST:?set DB_HOST in .env}" -e PGPORT="${DB_PORT:-5432}" -e PGPASSWORD="$POSTGRES_PASSWORD" \
  -e POSTGRES_USER -e POSTGRES_DB -e APP_DB_USER -e APP_DB_PASSWORD -e ACCOUNT_DB_USER -e ACCOUNT_DB_PASSWORD \
  -v "$PWD/infra/postgres/01-app-user.sh:/init.sh:ro" postgres:16-alpine sh /init.sh
echo "Database $POSTGRES_DB on $DB_HOST is ready; Flyway creates the tables when the services start."
