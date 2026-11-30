#!/bin/sh
# Least privilege: the application connects as its own role that owns only the "partner" schema.
# It is not a superuser and cannot create databases or roles.
set -eu
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<SQL
CREATE ROLE ${APP_DB_USER} LOGIN PASSWORD '${APP_DB_PASSWORD}' NOSUPERUSER NOCREATEDB NOCREATEROLE;
GRANT CONNECT ON DATABASE ${POSTGRES_DB} TO ${APP_DB_USER};
CREATE SCHEMA IF NOT EXISTS partner AUTHORIZATION ${APP_DB_USER};
ALTER ROLE ${APP_DB_USER} SET search_path = partner;
SQL
