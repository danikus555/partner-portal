#!/bin/sh
# Writes the runtime UI configuration from environment variables, so one image serves every environment.
set -eu
cat > /usr/share/nginx/html/config.js <<CONFIG
window.__PORTAL_CONFIG__ = {
  oidcAuthority: '${OIDC_AUTHORITY}',
  oidcClientId: '${OIDC_CLIENT_ID}',
  oidcScope: '${OIDC_SCOPE}',
  apiBaseUrl: ''
}
CONFIG
