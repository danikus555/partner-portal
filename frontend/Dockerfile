# syntax=docker/dockerfile:1
# Build context: repository root (the UI types are generated from the specs in api/).
FROM node:22-alpine AS build
WORKDIR /workspace/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund --prefer-offline
COPY api/ /workspace/api/
# the translation check in the type build reads branding/i18n
COPY branding/ /workspace/branding/
COPY frontend/ ./
RUN npm run build

FROM nginx:1.27-alpine
COPY --from=build /workspace/frontend/dist /usr/share/nginx/html
# default branding; docker compose mounts ./branding over it
COPY branding/ /usr/share/nginx/html/branding/
COPY frontend/docker/default.conf.template /etc/nginx/templates/default.conf.template
COPY frontend/docker/proxy-headers.inc /etc/nginx/conf.d/proxy-headers.inc
COPY frontend/docker/40-portal-config.sh /docker-entrypoint.d/40-portal-config.sh
COPY frontend/docker/15-oidc-origin.envsh /docker-entrypoint.d/15-oidc-origin.envsh
RUN chmod +x /docker-entrypoint.d/40-portal-config.sh /docker-entrypoint.d/15-oidc-origin.envsh \
 && chown -R nginx:nginx /usr/share/nginx/html /var/cache/nginx /etc/nginx/conf.d \
 && touch /var/run/nginx.pid && chown nginx:nginx /var/run/nginx.pid
USER nginx
EXPOSE 8080
ENV API_UPSTREAM=http://partner-service:8080 \
    ACCOUNT_API_UPSTREAM=http://account-service:8082 \
    OIDC_AUTHORITY=http://localhost:8081/realms/tlu \
    OIDC_CLIENT_ID=partner-portal-ui \
    OIDC_SCOPE="openid profile" \
    REAL_IP_FROM=172.16.0.0/12 \
    API_RATE_LIMIT=20r/s \
    PUBLIC_RATE_LIMIT=10r/m \
    ORG_NAME="Partner portal" \
    ORG_SHORT_NAME="" \
    ORG_LOGO="" \
    ORG_LOGO_DARK="" \
    UI_LANGUAGES="en,et" \
    UI_DEFAULT_LANGUAGE="en" \
    UI_SERVICE_SYSTEMS="" \
    PORTAL_ENVIRONMENT="TEST"
