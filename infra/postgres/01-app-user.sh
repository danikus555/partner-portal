#!/bin/sh
# Least privilege: each service connects as its own role that owns only its own schema.
# Neither is a superuser or can create databases or roles, and neither can use the other's schema.
set -eu
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<SQL
CREATE ROLE ${APP_DB_USER} LOGIN PASSWORD '${APP_DB_PASSWORD}' NOSUPERUSER NOCREATEDB NOCREATEROLE;
GRANT CONNECT ON DATABASE ${POSTGRES_DB} TO ${APP_DB_USER};
CREATE SCHEMA IF NOT EXISTS partner AUTHORIZATION ${APP_DB_USER};
ALTER ROLE ${APP_DB_USER} SET search_path = partner;

CREATE ROLE ${ACCOUNT_DB_USER} LOGIN PASSWORD '${ACCOUNT_DB_PASSWORD}' NOSUPERUSER NOCREATEDB NOCREATEROLE;
GRANT CONNECT ON DATABASE ${POSTGRES_DB} TO ${ACCOUNT_DB_USER};
CREATE SCHEMA IF NOT EXISTS accounts AUTHORIZATION ${ACCOUNT_DB_USER};
ALTER ROLE ${ACCOUNT_DB_USER} SET search_path = accounts;
SQL
