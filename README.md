# TLÜ Partner Portal (phase 1 MVP)

Partner registry and partner portal for Tallinn University: partner companies, access-relevant
agreements, the named people who do the work for a set period, approvals, a scheduled account
lifecycle and provisioning intentions towards AD / Entra ID.

It is built as **one modular Spring Boot service** (Kotlin, PostgreSQL) plus a **React UI**, and runs
with Docker Compose. Phase 1 of the *TLÜ HR/Partner Service* specification (scenarios P1.1 to P1.7).

| Part | Technology |
|---|---|
| API contract | OpenAPI 3 in [`api/openapi.yaml`](api/openapi.yaml): the single source of truth |
| Backend | Kotlin 2.3, Spring Boot 4.1, Spring Security (OAuth2 resource server), JPA, Flyway, Java 21 |
| Database | PostgreSQL 16 |
| Frontend | React 19, TypeScript, Vite, `react-oidc-context` (OIDC code flow with PKCE), `openapi-fetch` |
| Identity provider | Keycloak locally (stand-in); Microsoft Entra ID by configuration |
| Tests | JUnit 5, Testcontainers, MockMvc, ArchUnit, Vitest, Testing Library |

## Quick start

```bash
cp .env.example .env          # change the secrets for anything beyond your laptop
docker compose up --build
```

| URL | What |
|---|---|
| http://localhost:3000 | Portal (public self-registration and staff area) |
| http://localhost:3000/register | Partner self-registration form |
| http://localhost:8080/openapi.yaml | API contract served by the backend |
| http://localhost:8081 | Keycloak (admin / `KEYCLOAK_ADMIN_PASSWORD`) |

Local staff accounts (realm `tlu`, development only):

| User | Password | Role |
|---|---|---|
| `manager` | `manager-dev-password` | PARTNER_MANAGER: registers partners, agreements, access requests |
| `approver` | `approver-dev-password` | ACCESS_APPROVER: approves partners, agreements, access; renewals; retries |
| `auditor` | `auditor-dev-password` | AUDITOR: reads everything incl. the audit trail |

A typical walk-through: register a company at `/register` → sign in as `approver`, approve it →
sign in as `manager`, add an agreement → `approver` approves the agreement → `manager` adds a person
(pick one of the people the partner proposed) → `approver` approves access → the **Provisioning**
page shows the directory job confirmed by the logging adapter, **Audit** shows every decision.

### Running without Docker

```bash
# database
docker run -d --name partner-db -e POSTGRES_DB=partner -e POSTGRES_USER=partner_app \
  -e POSTGRES_PASSWORD=dev -p 5432:5432 postgres:16-alpine
# identity provider (or point OIDC_ISSUER_URI at another one)
docker compose up -d keycloak

cd backend
DB_PASSWORD=dev NATIONAL_ID_HMAC_SECRET=dev-secret-dev-secret-dev-secret-123 ./gradlew bootRun

cd ../frontend
npm ci && npm run dev        # http://localhost:5173, proxies /api to :8080
```

## Phase 1 scope

| Scenario | Where |
|---|---|
| P1.1 Partner registration (registry code format, unique id, audit) | `partner` module, `RegistryCode` (8 digits + check digit) |
| P1.2 Duplicate company returns the existing partner | `PartnerService.register` → `200` with the existing partner |
| P1.3 Agreement PENDING_APPROVAL, approval stores approver, time, version | `agreement` module, four-eyes: the creator cannot approve |
| P1.4 Named person under an approved agreement, identity matched | `access` + `identity` modules |
| P1.5 Future start: blocked account, planned activation | `ProvisioningPlanner` → `PREPARE_ACCOUNT` with `activationAt` (05:00 Europe/Tallinn) |
| P1.6 Expiry only removes that relationship; renewal avoids suspension | `LifecycleService` (daily), `EffectiveAccessCalculator`, renewal follows the agreement |
| P1.7 Ambiguous match → manual review, nothing auto-created | `IdentityMatcher` → `MANUAL_REVIEW`, resolved by an approver |

Also in: partner self-registration (pending until approved), contact persons, people proposed by
the partner, agreement termination, a transactional outbox with retry, back-off and dead letter,
account deletion and person anonymisation 90 days after the last end date, and an append-only audit trail.

Out of scope for phase 1: a real AD/Entra write (the port exists, a logging adapter stands in),
signed-document storage (WebDesktop keeps documents; we store a reference), Virosoft and ÕIS adapters.

### Decisions on the open points

The design documents disagree on four points. The MVP takes the proposals from the phase 1 summary
and keeps each easy to change:

1. **One service or two?** One deployable. Provisioning is an isolated module (`provisioning`) with
   its own tables and a narrow facade, so it can be split into a separate account service later.
2. **Partner self-registration?** Yes: it creates a `PENDING_APPROVAL` partner that an approver
   accepts or rejects. Staff-registered partners are active at once.
3. **National identifier.** Optional. Stored only as an HMAC-SHA256 hash used for matching
   (`NATIONAL_ID_MODE=HASH`); `NATIONAL_ID_MODE=DISCARD` stores nothing and matching falls back to
   e-mail plus name with manual review.
4. **Path naming.** As in the phases spec: `/api/v1/partners`, `/api/v1/agreements`, `/api/v1/access-requests`.

## Architecture

```
api/openapi.yaml ──generates──▶ backend controller interfaces + DTOs, frontend TypeScript types

backend/src/main/kotlin/ee/tlu/partnerservice/
  partner/       Partner registry          ┐
  agreement/     Agreements & approvals    │ each module:
  identity/      Persons & matching        │   domain/       pure Kotlin, no framework
  access/        Access requests/grants,   │   application/  use cases + outbound ports (interfaces)
                 lifecycle                 │   adapter/web          REST controllers (generated API)
  provisioning/  Directory outbox, worker  │   adapter/persistence  JPA entities + repositories
  audit/         Append-only audit trail   ┘   adapter/...          schedulers, directory, events
  shared/        value objects, errors, security, logging, composition root
```

* **Domain-driven design.** Aggregates (`Partner`, `Agreement`, `Person`, `AccessRequest`,
  `ProvisioningJob`, `DirectoryAccount`) guard their own invariants; value objects (`RegistryCode`,
  `EmailAddress`, `PersonName`, `ValidityPeriod`, `NationalIdHash`); domain services
  (`IdentityMatcher`, `EffectiveAccessCalculator`, `ProvisioningPlanner`).
* **Clean / hexagonal architecture.** Dependencies point inwards. Use cases are plain classes wired in
  `shared/config/ApplicationConfig.kt`. `ArchitectureTest` (ArchUnit) fails the build if the domain
  imports Spring/JPA/Jackson, if the application layer touches adapters, or if generated DTOs leak
  out of the web adapters.
* **Modules talk through application services and domain events** (`AgreementValidityChanged`,
  `AgreementTerminated`, `AgreementExpired`), handled in the same transaction.
* **Roles are derived, never input.** A person's roles are the sum of the roles of their active
  relationships; the account is deactivated only when no relationship remains.
* **Asynchronous provisioning.** Approvals write a job to the `provisioning_job` outbox in the same
  transaction and answer `202 Accepted`. A worker locks due jobs with `FOR UPDATE SKIP LOCKED`,
  calls the `DirectoryGateway` port, and retries with exponential back-off, then dead-letters.

### API-first workflow

1. Change `api/openapi.yaml`.
2. `./gradlew compileKotlin` regenerates the Spring interfaces and DTOs
   (`build/generated/openapi`); the compiler shows which controllers must change.
3. `npm run generate:api` regenerates `frontend/src/api/schema.d.ts`; `tsc` shows UI changes needed.

## Configuration

All settings are in `backend/src/main/resources/application.yml` under `portal.*` and standard Spring
keys; secrets come from environment variables (see `.env.example`), never from committed files.

| Variable | Default | Meaning |
|---|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | local Postgres | Database connection |
| `OIDC_ISSUER_URI` | `http://localhost:8081/realms/tlu` | Token issuer that is validated |
| `SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_JWK_SET_URI` | from issuer | Internal URL for signing keys |
| `OIDC_AUDIENCE` | `partner-portal-api` | Required `aud` in access tokens |
| `OIDC_ROLES_CLAIM` | `realm_access.roles` | Dotted path to the roles array in the token |
| `OIDC_USER_ID_CLAIM` | `preferred_username` | Claim used as the staff id in the audit trail |
| `portal.security.role-mapping.*` | Keycloak role names | Maps provider roles or group ids to portal roles |
| `NATIONAL_ID_MODE` | `HASH` | `HASH` or `DISCARD` |
| `NATIONAL_ID_HMAC_SECRET` | (required in HASH mode) | At least 32 characters; keep in a secret store |
| `PROVISIONING_TARGET` | `LOGGING` | Directory adapter; `LOGGING` until AD DS/Entra adapters exist |
| `portal.provisioning.activation-time` | `05:00` | Activation time on the start date (Europe/Tallinn) |
| `portal.provisioning.account-retention` | `P90D` | Delete account and anonymise person after this |
| `portal.lifecycle.cron` | `0 5 0 * * *` | Daily run; access ending yesterday closes (23:59 rule) |
| `AD_URL`, `AD_BASE_DN`, `AD_BIND_DN`, `AD_BIND_PASSWORD` | empty | Placeholders for the LDAPS adapter |
| `ENTRA_TENANT_ID`, `ENTRA_CLIENT_ID`, `ENTRA_CLIENT_SECRET` | empty | Placeholders for the Microsoft Graph adapter |
| `CORS_ALLOWED_ORIGINS` | localhost UI origins | Allowed browser origins |

UI runtime config (`frontend/docker/40-portal-config.sh` writes `config.js` at container start):
`OIDC_AUTHORITY`, `OIDC_CLIENT_ID`, `OIDC_SCOPE`, `API_UPSTREAM`.

### Switching to Microsoft Entra ID

No code change is needed, only configuration:

1. In Entra ID register an app for the API (expose an API, App ID URI e.g. `api://partner-portal-api`)
   with **app roles** `partner-manager`, `access-approver`, `auditor`, and a SPA app registration
   for the UI with redirect URI `https://<portal>/auth/callback`.
2. Backend:
   ```
   OIDC_ISSUER_URI=https://login.microsoftonline.com/<tenant-id>/v2.0
   OIDC_AUDIENCE=api://partner-portal-api        # or the API app's client id
   OIDC_ROLES_CLAIM=roles
   OIDC_USER_ID_CLAIM=preferred_username          # or oid
   ```
   (remove `SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_JWK_SET_URI`). If you use groups instead of app
   roles, set `OIDC_ROLES_CLAIM=groups` and map group object ids in `portal.security.role-mapping`.
3. UI: `OIDC_AUTHORITY=https://login.microsoftonline.com/<tenant-id>/v2.0`,
   `OIDC_CLIENT_ID=<spa-client-id>`, `OIDC_SCOPE="openid profile api://partner-portal-api/access"`.

Directory writes (AD DS over LDAPS, Graph for Entra-only steps) go behind the `DirectoryGateway`
port in `provisioning/application`; add an adapter next to `LoggingDirectoryGateway` and select it
with `PROVISIONING_TARGET`.

## Security (OWASP)

* **Authentication**: OIDC bearer tokens only (issuer, signature, expiry and audience validated);
  stateless, no session cookies, so no CSRF surface. The UI uses the code flow with PKCE.
* **Authorisation**: deny by default; every endpoint has an explicit role rule in `SecurityConfig`;
  four-eyes in the domain (the creator of an agreement or the requester of access cannot approve it);
  approved agreement dates can only be moved by an approver.
* **Input validation**: bean validation generated from the OpenAPI schema (lengths, patterns, enums)
  plus domain invariants (registry code check digit, date ranges, LECTURER only on TEACHING agreements).
* **No information leakage**: RFC 9457 problem responses without stack traces or SQL; unexpected
  errors only return a request id. The public registration endpoint answers the same way whether or
  not the company exists (no enumeration). Ids are random UUIDs.
* **Abuse protection**: per-IP rate limit on public endpoints (`portal.registration.rate-limit-per-minute`),
  1 MB request body limit at the nginx proxy.
* **Tokens in the browser** are kept in `sessionStorage` (cleared when the tab closes) with a 5 minute
  access token lifetime; the strict CSP allows scripts only from the portal itself.
* **Headers**: CSP, HSTS, `X-Frame-Options: DENY`, `nosniff`, `Referrer-Policy: no-referrer` on API and UI.
* **Least privilege**: the app uses its own non-superuser database role and schema; containers run as
  non-root; the database is not published from Compose.
* **Integrity**: optimistic locking on all aggregates; the `audit_event` table rejects updates and
  deletes with a trigger.

## GDPR and logging

* **Data minimisation**: only names, work e-mail and optional phone; the national identifier is
  write-only and stored only as a keyed hash (or not at all). The API never returns it.
* **Transparency**: self-registration requires accepting the privacy notice; its version is stored.
* **Retention**: 90 days after the last relationship ends the directory account is deleted and the
  person and request snapshots are anonymised (`LifecycleService.runDaily`).
* **Audit without personal data**: audit details hold ids, statuses and dates only.
* **Logs at INFO with masking**: `MaskingConverter` masks e-mails, Estonian personal codes and phone
  numbers in every log line (`logback-spring.xml`); domain objects holding personal data mask
  themselves in `toString()`. Each line carries the request id (`X-Request-Id`).
* Proposed retention periods for other categories, a DPIA screening and the processing record are
  listed in the phase 1 summary and need the DPO's sign-off.

## Tests

```bash
cd backend && ./gradlew test     # needs Docker for Testcontainers
cd frontend && npm test
```

* Domain unit tests for every aggregate and domain service (named after the P1.x scenarios).
* Use-case scenarios with in-memory adapters and a movable clock (`Phase1LifecycleTest`): future
  start, expiry with two relationships, renewal, ambiguous match, termination, retention, retries.
* API tests against real PostgreSQL (Testcontainers) with mocked tokens: full flow, 401/403,
  validation problems, security headers, no national id in responses.
* Architecture rules (ArchUnit) and UI tests (Vitest + Testing Library).

## Known limitations and next steps

* AD DS and Entra adapters are placeholders: implement `DirectoryGateway` for LDAPS and Graph.
* The daily lifecycle job assumes one instance; add ShedLock or a DB advisory lock before scaling out.
  The provisioning worker is already safe with several instances.
* The rate limiter is in memory; use the API gateway's limiter in production.
* Partner contact persons cannot sign in yet (partner login is an open question: Entra External ID or
  separate accounts).
* No reconciliation (drift detection) between desired and actual directory state yet.
