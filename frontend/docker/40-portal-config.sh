#!/bin/sh
# Writes the runtime UI configuration from environment variables, so one image serves every organisation and environment.
set -eu
# single quotes and backslashes in values would break the generated JavaScript
esc() { printf '%s' "$1" | sed -e 's/\\/\\\\/g' -e "s/'/\\\\'/g"; }
# "et, en" -> 'et','en'
langs() { printf '%s' "$1" | tr -d ' ' | tr ',' '\n' | grep -E '^[a-z]{2}(-[A-Z]{2})?$' | sed "s/.*/'&'/" | tr '\n' ',' | sed 's/,$//'; }
if [ "${PORTAL_ENVIRONMENT:-TEST}" = "LIVE" ]; then SERVICE_TEMPLATE="${SERVICE_ACCOUNT_NAME_TEMPLATE_LIVE:-}"; else SERVICE_TEMPLATE="${SERVICE_ACCOUNT_NAME_TEMPLATE_TEST:-}"; fi
cat > /usr/share/nginx/html/config.js <<CONFIG
window.__PORTAL_CONFIG__ = {
  oidcAuthority: '$(esc "${OIDC_AUTHORITY}")',
  oidcClientId: '$(esc "${OIDC_CLIENT_ID}")',
  oidcScope: '$(esc "${OIDC_SCOPE}")',
  apiBaseUrl: '',
  orgName: '$(esc "${ORG_NAME}")',
  orgShortName: '$(esc "${ORG_SHORT_NAME}")',
  logoUrl: '$(esc "${ORG_LOGO}")',
  logoDarkUrl: '$(esc "${ORG_LOGO_DARK:-}")',
  languages: [$(langs "${UI_LANGUAGES:-en}")],
  defaultLanguage: '$(esc "${UI_DEFAULT_LANGUAGE:-en}")',
  serviceSystems: '$(esc "${UI_SERVICE_SYSTEMS:-}")',
  namedAccountTemplate: '$(esc "${ACCOUNT_NAME_TEMPLATE:-}")',
  serviceAccountTemplate: '$(esc "${SERVICE_TEMPLATE}")'
}
CONFIG
