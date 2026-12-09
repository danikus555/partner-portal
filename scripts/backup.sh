#!/bin/sh
# Backup of the portal: the database (both services' schemas), Keycloak's data and the .env settings.
#   ./scripts/backup.sh                 -> backups/20261209-0300/
# Settings from .env: BACKUP_DIR (default ./backups), BACKUP_KEEP_DAYS (default 30),
# POSTGRES_LOCAL=0 + DB_HOST/DB_PORT for an external database.
# Keycloak is stopped for a few seconds while its files are copied (sign-in is unavailable meanwhile).
# Run it from cron, e.g. daily at 03:00:  0 3 * * * cd /srv/partner-portal && ./scripts/backup.sh >> logs/backup.log 2>&1
# Copy the backups to another machine or storage too: a backup on the same disk does not survive a disk failure.
set -eu
cd "$(dirname "$0")/.."
. ./scripts/env.sh; load_env

DIR="${BACKUP_DIR:-./backups}/$(date +%Y%m%d-%H%M%S)"
umask 077
mkdir -p "$DIR"
DB="${POSTGRES_DB:-partner}"
OWNER="${POSTGRES_USER:-partner_owner}"

echo "Database $DB -> $DIR/database.dump"
if [ "${POSTGRES_LOCAL:-1}" = "0" ]; then
  docker run --rm -e PGPASSWORD="$POSTGRES_PASSWORD" postgres:16-alpine \
    pg_dump -h "${DB_HOST:?set DB_HOST}" -p "${DB_PORT:-5432}" -U "$OWNER" -Fc "$DB" > "$DIR/database.dump"
else
  docker compose exec -T postgres pg_dump -U "$OWNER" -Fc "$DB" > "$DIR/database.dump"
fi

KC=$(docker compose ps -a -q keycloak 2>/dev/null || true)
if [ -n "$KC" ]; then
  echo "Keycloak data -> $DIR/keycloak-data.tar.gz"
  docker compose stop keycloak >/dev/null
  docker run --rm --volumes-from "$KC" busybox:1.37 tar czf - -C /opt/keycloak/data --exclude=./import . > "$DIR/keycloak-data.tar.gz"
  docker compose start keycloak >/dev/null
fi

# the settings, including the key that decrypts personal codes: without it the database copy is of little use
cp .env "$DIR/env"
[ -d branding ] && tar czf "$DIR/branding.tar.gz" branding

( cd "$DIR" && sha256sum * > SHA256SUMS )
echo "Backup done: $DIR ($(du -sh "$DIR" | cut -f1))"

# old backups
find "${BACKUP_DIR:-./backups}" -mindepth 1 -maxdepth 1 -type d -mtime +"${BACKUP_KEEP_DAYS:-30}" -exec rm -rf {} + 2>/dev/null || true
