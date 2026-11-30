#!/bin/sh
# Writes the runtime UI configuration from environment variables, so one image serves every environment.
set -eu
# single quotes in values would break the generated JavaScript
esc() { printf '%s' "$1" | sed "s/'/\\\\'/g"; }
cat > /usr/share/nginx/html/config.js <<CONFIG
window.__PORTAL_CONFIG__ = {
  oidcAuthority: '${OIDC_AUTHORITY}',
  oidcClientId: '${OIDC_CLIENT_ID}',
  oidcScope: '${OIDC_SCOPE}',
  apiBaseUrl: '',
  orgName: '$(esc "${ORG_NAME}")',
  orgShortName: '$(esc "${ORG_SHORT_NAME}")',
  logoUrl: '$(esc "${ORG_LOGO}")'
}
CONFIG
