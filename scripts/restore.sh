#!/bin/sh
# Restores a backup made by backup.sh: the database and Keycloak's data. The current data is replaced.
#   ./scripts/restore.sh backups/20261209-030000
# Also moves the portal to another server or database: copy the backup folder there, put its env file
# in place as .env (adjust DB_HOST etc.), start the stack once (docker compose up -d), then restore.
set -eu
cd "$(dirname "$0")/.."
SRC="${1:?usage: restore.sh <backup folder>}"
[ -f "$SRC/database.dump" ] || { echo "No database.dump in $SRC"; exit 1; }
( cd "$SRC" && sha256sum -c --quiet SHA256SUMS ) || { echo "Checksums do not match; the backup is damaged"; exit 1; }
. ./scripts/env.sh; load_env
DB="${POSTGRES_DB:-partner}"
OWNER="${POSTGRES_USER:-partner_owner}"

printf 'Replace the data of database %s and Keycloak with %s? Type yes: ' "$DB" "$SRC"
read -r answer
[ "$answer" = "yes" ] || { echo "Cancelled"; exit 1; }

echo "Stopping the services"
docker compose stop frontend partner-service account-service >/dev/null

echo "Restoring the database"
if [ "${POSTGRES_LOCAL:-1}" = "0" ]; then
  docker run --rm -i -e PGPASSWORD="$POSTGRES_PASSWORD" postgres:16-alpine \
    pg_restore -h "${DB_HOST:?set DB_HOST}" -p "${DB_PORT:-5432}" -U "$OWNER" -d "$DB" --clean --if-exists --no-owner --role="$OWNER" < "$SRC/database.dump" || true
else
  docker compose exec -T postgres pg_restore -U "$OWNER" -d "$DB" --clean --if-exists < "$SRC/database.dump"
fi

KC=$(docker compose ps -a -q keycloak 2>/dev/null || true)
if [ -n "$KC" ] && [ -f "$SRC/keycloak-data.tar.gz" ]; then
  echo "Restoring Keycloak's data"
  docker compose stop keycloak >/dev/null
  docker run --rm -i --volumes-from "$KC" busybox:1.37 sh -c \
    'find /opt/keycloak/data -mindepth 1 -maxdepth 1 ! -name import -exec rm -rf {} + && tar xzf - -C /opt/keycloak/data' < "$SRC/keycloak-data.tar.gz"
  docker compose start keycloak >/dev/null
fi

echo "Starting the services"
docker compose up -d >/dev/null
echo "Restored from $SRC. Check the portal, then the Accounts page."
