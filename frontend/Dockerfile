# syntax=docker/dockerfile:1
# Build context: repository root (the UI types are generated from api/openapi.yaml).
FROM node:22-alpine AS build
WORKDIR /workspace/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY api/ /workspace/api/
COPY frontend/ ./
RUN npm run build

FROM nginx:1.27-alpine
COPY --from=build /workspace/frontend/dist /usr/share/nginx/html
COPY frontend/docker/default.conf.template /etc/nginx/templates/default.conf.template
COPY frontend/docker/40-portal-config.sh /docker-entrypoint.d/40-portal-config.sh
COPY frontend/docker/15-oidc-origin.envsh /docker-entrypoint.d/15-oidc-origin.envsh
RUN chmod +x /docker-entrypoint.d/40-portal-config.sh /docker-entrypoint.d/15-oidc-origin.envsh \
 && chown -R nginx:nginx /usr/share/nginx/html /var/cache/nginx /etc/nginx/conf.d \
 && touch /var/run/nginx.pid && chown nginx:nginx /var/run/nginx.pid
USER nginx
EXPOSE 8080
ENV API_UPSTREAM=http://backend:8080 \
    OIDC_AUTHORITY=http://localhost:8081/realms/tlu \
    OIDC_CLIENT_ID=partner-portal-ui \
    OIDC_SCOPE="openid profile"
