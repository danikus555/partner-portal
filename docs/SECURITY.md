# Security: what a scan finds, and what to do before going on a server

This answers "if the portal is put on a server and scanned with Kali (nmap, Burp Suite, OWASP ZAP),
is it safe?" from the actual configuration in this repository.

**Short answer.** The application layer is in good shape and the Docker set-up is now safe by default.
The development identity provider (Keycloak in `start-dev` with demo users) and the development secrets
are **not** safe on a server: they must be replaced at deploy time (checklist below). Run
`./scripts/check-security.sh` before each deployment; it fails while development values are left.

## What a scan sees with the default `docker compose up`

| Check | Result |
|---|---|
| nmap | Only `127.0.0.1:3000` (UI) and `127.0.0.1:8081` (Keycloak) listen. The service APIs (8080, 8082), PostgreSQL (5432), Prometheus, Loki and Alloy are inside the Docker network only. On a server only the TLS proxy's 80/443 are open. |
| HTTP methods | GET, HEAD, POST, PUT, PATCH, DELETE, OPTIONS; TRACE and others get 405. |
| Security headers on every response | `Content-Security-Policy` (scripts and styles only from the portal, no inline), `X-Frame-Options: DENY` and `frame-ancestors 'none'`, `X-Content-Type-Options`, `Referrer-Policy: no-referrer`, `Permissions-Policy`, `Cross-Origin-Opener-Policy`, `Cross-Origin-Resource-Policy`; `Strict-Transport-Security` when served over HTTPS. Static files and `/config.js` carry the same headers (before this change they did not). |
| Server banner | `Server: nginx` without version; no `X-Powered-By`. |
| Hidden files | `/.env`, `/.git/…`, `*.bak`, `*.map` give 404. Nothing secret is in the UI bundle (`/config.js` holds only public settings). |
| API without a token | 401. Every endpoint needs a valid OIDC token with the right role (deny by default); `/api/v1/public/partner-registrations` is the only open one. |
| Swagger UI, `/openapi.yaml`, Actuator | Not reachable through the portal. Swagger is off (`API_DOCS_ENABLED=false`); metrics are only inside the Docker network. |
| Rate limits | API 20 requests/s per address (burst 60), public registration 10/min (burst 5), 50 connections per address; then 429. Keycloak locks accounts after repeated wrong passwords. |
| Errors | No stack traces or messages in responses (`server.error.include-*: never`); RFC 7807 problem responses. |
| Injection (Burp/ZAP active scan) | SQL through JPA with parameters only; input validated from the OpenAPI schemas and in the domain; CSP blocks injected scripts. Upload: type and size checked (PDF, DOCX, PNG, JPEG, 10 MB). |
| Personal data | Personal codes encrypted (AES-GCM) with a separate HMAC for search; masked in the UI, API and every log line. |
| Containers | Non-root (uid 10001 / nginx), read-only root file system, `no-new-privileges`, all Linux capabilities dropped, memory and CPU limits. |
| Passwords handed out | One-time password shown once (`Cache-Control: no-store`), must be changed at first sign-in, password policy and brute-force protection in the account realm. |

## What a scan would rightly flag today, and the fix

These are development choices that are fine on a laptop and wrong on a server:

1. **Keycloak runs `start-dev`** (in-memory H2 database, HTTP, dev mode). Use production mode or Entra ID.
2. **Demo users with known passwords** in `infra/keycloak/tlu-realm.json` (`manager`, `auditor`). On a server
   anyone could sign in as Partner Manager. Remove them from the import, or switch staff sign-in to Entra ID.
3. **Development client secrets** are in the realm files and `.env.example` (`partner-service-dev-secret`,
   `account-directory-dev-secret`) and the passwords in `.env.example` start with `change-me`.
4. **No HTTPS by itself.** The stack speaks HTTP on 127.0.0.1 and expects a TLS proxy in front.

## Deploy checklist

1. **Secrets.** New random values for every password and secret in `.env` (`openssl rand -base64 32`),
   also in Keycloak for the two clients. Keep `.env` out of Git (it is in `.gitignore`), readable only by the
   deploy user (`chmod 600 .env`). Run `./scripts/check-security.sh` until it says OK.
2. **TLS proxy.** Caddy (`infra/proxy/Caddyfile`, automatic Let's Encrypt) or nginx/Traefik/a load balancer
   in front, with HSTS, HTTP→HTTPS redirect, TLS 1.2+. Keep `BIND_ADDRESS=127.0.0.1`.
   Set `CORS_ALLOWED_ORIGINS`, `UI_OIDC_AUTHORITY`, `OIDC_ISSUER_URI` and `ACCOUNT_LOGIN_CHECK_URL` to the https addresses.
3. **Identity provider.** Preferably Entra ID for staff (see the README). If Keycloak stays: production mode
   (`start --optimized`) with PostgreSQL, `KC_HOSTNAME=https://auth.…`, `KC_PROXY_HEADERS=xforwarded`,
   no demo users, a strong admin password, the admin console not public (the Caddyfile blocks `/admin`;
   administer through an SSH tunnel), MFA for staff.
4. **Firewall.** Only 80 and 443 open (plus SSH from known addresses). Docker publishes only on 127.0.0.1.
5. **Swagger off** (`API_DOCS_ENABLED=false`, default) and no `docker-compose.dev.yml` on the server.
6. **Backups** of the PostgreSQL volume (encrypted, tested restore) and of the `logs/` folder if it is the audit record.
7. **Updates.** Rebuild images monthly for OS and Java patches; scan them (`docker scout cves` or Trivy) and
   the dependencies (OWASP Dependency-Check, `npm audit`).
8. **Monitoring.** `--profile observability` (or your own Prometheus/Loki) with alerts on errors, 401/429 spikes
   and failed provisioning jobs.
9. **Scan it yourself** after deploying, from outside: `nmap -sV <host>`, OWASP ZAP baseline
   (`docker run -t ghcr.io/zaproxy/zaproxy:stable zap-baseline.py -t https://<host>`), `testssl.sh <host>`.
   Only scan servers you are allowed to scan.
