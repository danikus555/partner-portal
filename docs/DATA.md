# Data: what is kept, external databases, backup and restore

## What survives a restart or an update

| Data | Where | Restart, `docker compose down`, `up --build`, new version |
|---|---|---|
| Partners, agreements, people, accounts (both services) | PostgreSQL, volume `pgdata` or the folder in `POSTGRES_DATA` | kept |
| Keycloak users and realms (development directory) | volume `keycloak-data` or the folder in `KEYCLOAK_DATA` | kept (before this change they were lost, see below) |
| Log files | `./logs` (`LOG_HOST_DIR`) | kept |
| Settings and secrets | `.env`, `branding/` | kept (your files) |

Data is lost only with `docker compose down -v` (deletes the volumes), `docker volume rm`, or a lost disk.
Database changes in new versions are applied by Flyway at start and keep the existing data.

**Why a one-time password once failed with "not in the directory":** Keycloak in development mode kept its
users inside its container, so recreating the container (`docker compose up --build`, `down` + `up`) lost the
accounts created by the account service, while the portal still had them as ACTIVE. Keycloak's data now has its
own volume, and issuing a one-time password for an account missing in the directory creates it there again
(logged as `ACCOUNT_RESTORED_IN_DIRECTORY` in the audit log).

## Keep the database in a folder on the server

```
POSTGRES_DATA=/srv/partner-portal/postgres
KEYCLOAK_DATA=/srv/partner-portal/keycloak
```

A folder can sit on its own disk or volume and is easy to see and back up. To move existing data from the
named volume into a folder: make a backup, set the folders in `.env`, `docker compose up -d`, then restore.

## Use an external database (dev, test or production server)

Only `.env` changes:

```
POSTGRES_LOCAL=0                     # the local postgres container does not start
DB_HOST=db.example.org
DB_PORT=5432
POSTGRES_DB=partner_portal
DB_URL_PARAMS=?sslmode=require       # TLS to the database server
APP_DB_USER=partner_app              # the partner service's role (schema "partner")
APP_DB_PASSWORD=...
ACCOUNT_DB_USER=account_app          # the account service's role (schema "accounts")
ACCOUNT_DB_PASSWORD=...
```

Once, the database needs the two roles and schemas: `./scripts/init-external-db.sh` (with `POSTGRES_USER` and
`POSTGRES_PASSWORD` of a user who may create roles), or the DBA runs the SQL in `infra/postgres/01-app-user.sh`.
The tables are created by the services themselves (Flyway) at their first start.

To take the data of the local container along: `./scripts/backup.sh` with the old settings, change `.env`,
`./scripts/init-external-db.sh`, start the services once, then `./scripts/restore.sh backups/<folder>`.

## Backup and restore

```
./scripts/backup.sh                          # -> backups/20261209-030000/
./scripts/restore.sh backups/20261209-030000 # asks before it replaces anything
```

A backup holds the database (`pg_dump`, both schemas), Keycloak's data, `branding/` and a copy of `.env`.
The `.env` copy matters: it has `NATIONAL_ID_ENCRYPTION_KEY`, without which the encrypted personal codes in
the database cannot be read. So backups are secret: the folder is readable by its owner only and `backups/` is
not in Git. Keycloak stops for a few seconds during the backup. A checksum file lets the restore refuse a
damaged backup.

Recommended on a server:

1. Daily from cron: `0 3 * * * cd /srv/partner-portal && ./scripts/backup.sh >> logs/backup.log 2>&1`.
   `BACKUP_KEEP_DAYS` (30) removes older ones.
2. Copy `backups/` to another machine or storage (rsync, restic, the organisation's backup system), encrypted.
   A backup on the same disk does not survive the disk.
3. Try a restore every few months on a test machine, so you know it works and how long it takes.
4. With an external database, its own backups (the DBA's, point-in-time recovery) come first; the script is an
   extra copy you control.
