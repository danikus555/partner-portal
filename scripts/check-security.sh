#!/bin/sh
# Pre-flight check before the portal goes on a server: finds development values in .env
# and settings that must not reach a shared or public installation.
#   ./scripts/check-security.sh [path/to/.env]
# Exit code 1 when something must be fixed. It reads only the .env file; nothing is sent anywhere.
ENV_FILE="${1:-.env}"
[ -f "$ENV_FILE" ] || { echo "No $ENV_FILE (copy .env.example and fill it in)"; exit 1; }

fail=0
problem() { echo "FIX   $1"; fail=1; }
note() { echo "CHECK $1"; }
value() { sed -n "s/^$1=//p" "$ENV_FILE" | tail -1 | sed 's/^"\(.*\)"$/\1/'; }

for key in POSTGRES_PASSWORD APP_DB_PASSWORD ACCOUNT_DB_PASSWORD KEYCLOAK_ADMIN_PASSWORD \
           NATIONAL_ID_HMAC_SECRET NATIONAL_ID_ENCRYPTION_KEY ACCOUNT_SERVICE_CLIENT_SECRET \
           DIRECTORY_KEYCLOAK_CLIENT_SECRET GRAFANA_ADMIN_PASSWORD; do
  v=$(value "$key")
  case "$v" in
    "") [ "$key" = GRAFANA_ADMIN_PASSWORD ] || [ "$key" = DIRECTORY_KEYCLOAK_CLIENT_SECRET ] || problem "$key is empty" ;;
    *change-me*|*dev-secret*|*dev-password*|password|admin|secret) problem "$key still has a development value" ;;
    *) [ ${#v} -lt 16 ] && problem "$key is shorter than 16 characters" ;;
  esac
done

[ "$(value BIND_ADDRESS)" = "0.0.0.0" ] && problem "BIND_ADDRESS=0.0.0.0 publishes the UI and Keycloak on every interface; keep 127.0.0.1 behind the TLS proxy"
[ "$(value API_DOCS_ENABLED)" = "true" ] && problem "API_DOCS_ENABLED=true shows Swagger UI and the API description"
case "$(value UI_OIDC_AUTHORITY)$(value OIDC_ISSUER_URI)" in
  *http://*) problem "OIDC addresses use http://; use the https:// address of the identity provider" ;;
esac
case "$(value CORS_ALLOWED_ORIGINS)" in
  ""|*localhost*) note "CORS_ALLOWED_ORIGINS: set the portal's https address, e.g. https://partners.example.org" ;;
esac
[ "$(value DIRECTORY_TARGET)" = "KEYCLOAK" ] && note "DIRECTORY_TARGET=KEYCLOAK creates accounts in the local development realm"
note "infra/keycloak/tlu-realm.json has demo users (manager, auditor) with known passwords: remove them or use Entra ID"
note "Keycloak runs start-dev; see docs/SECURITY.md for production mode"

[ $fail -eq 0 ] && echo "OK    no development secrets found in $ENV_FILE"
exit $fail
