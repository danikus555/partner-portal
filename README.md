# TLÜ Partner Portal (phase 1 MVP)

Partner registry and partner portal for Tallinn University: partner companies, access-relevant
agreements and their documents, the named people who do the work for a set period, approvals,
and a separate **account service** that owns the account lifecycle towards AD / Entra ID.

Two Spring Boot services (Kotlin, PostgreSQL) in **one Gradle multi-project**, plus a **React UI**,
run with Docker Compose. Phase 1 of the *TLÜ HR/Partner Service* specification (scenarios P1.1 to P1.7).

| Part | Technology |
|---|---|
| API contracts | OpenAPI 3: [`api/partner-service.yaml`](api/partner-service.yaml), [`api/account-service.yaml`](api/account-service.yaml) |
| Services | Kotlin 2.3, Spring Boot 4.1, Spring Security (OAuth2 resource server and client), JPA, Flyway, Java 21 |
| Database | PostgreSQL 16 (one schema and role per service) |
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
| http://localhost:8081 | Keycloak (admin / `KEYCLOAK_ADMIN_PASSWORD`) |
| `./logs/<service>/` | audit, activity and error log of the day ([docs/LOGGING.md](docs/LOGGING.md)) |

Everything listens on 127.0.0.1 only, and the service APIs are not published at all (the UI proxies them).
The first build takes a few minutes (Gradle and npm download their dependencies); both services are
compiled in one shared Gradle run (`services/Dockerfile`) and later builds reuse the caches. The services
need about 30–60 seconds to start; the UI starts when both report healthy.

For development with the APIs and Swagger UI on 8080 and 8082:
`docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d --build`.
Before putting the portal on a server read [docs/SECURITY.md](docs/SECURITY.md) and run
`./scripts/check-security.sh`.
Data survives restarts and updates (volumes or server folders); backups, restore and external databases
are in [docs/DATA.md](docs/DATA.md) (`./scripts/backup.sh`, `./scripts/restore.sh`).

Local staff accounts (realm `tlu`, development only):

| User | Password | Keycloak role → portal role |
|---|---|---|
| `manager` | `manager-dev-password` | `partner-manager` → PARTNER_MANAGER: registers partners, agreements, documents and people, and confirms all of them |
| `auditor` | `auditor-dev-password` | `auditor` → AUDITOR: reads everything incl. the audit trail |

Three kinds of users only: the **public** (self-registration at `/register`, no sign-in), the
**manager** and the **auditor**.

The partner service itself signs in to Keycloak as client `partner-service` (client credentials,
role `account-writer`) to call the account service.

A typical walk-through, all as `manager`: approve a company registered at `/register` (the company
can already name the people who will do the work, each with a suggested role: lecturer, developer or
other) → add an agreement (only type and dates; it gets a number like `AG-2026-001`) → on the agreement
page set the real agreement number and document reference, approve it and upload the signed file under
**Documents** (file, description and link in one row; *Send to WebDesktop* becomes active once the
document register is connected) → add a person: typing a name or e-mail offers the contact persons and
proposed people, and the role and access follow the agreement type (service or other: a named account
only; cooperation: *Lecturer* or *Developer* with systems, a note such as simple account,
machine-to-machine, read or read/write) → confirm the access → **Accounts** shows the account (e.g. `jaan.tamm@tlu.ee`) and the
provisioning job. People not confirmed yet are listed under **Accounts → Waiting for confirmation**;
an account exists only after the confirmation. **Audit** shows every decision. The *Colours* menu in
the header switches between light and dark.

### Running in IntelliJ IDEA

Works in IntelliJ IDEA Community or Ultimate (Kotlin plugin is built in; the UI configuration needs
the JavaScript support of Ultimate, otherwise run `npm run dev` in the terminal).

1. **Open** the repository folder (`File > Open`, the root of the repo). When IntelliJ offers
   "Load Gradle project", accept it; otherwise right-click `services/settings.gradle.kts` → *Link Gradle Project*.
   Gradle JVM: **JDK 21** (`Settings > Build Tools > Gradle`). The first sync downloads the dependencies
   and generates the API code from `api/*.yaml`.
2. **Start the infrastructure** (Postgres on `localhost:5432`, Keycloak on `localhost:8081`):
   ```bash
   cp .env.example .env
   docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d postgres keycloak
   ```
   (If you ran the full stack before this change, run `docker compose down -v` once first.)
3. **Run** the shared run configurations from the toolbar (they are in `.run/` and appear automatically):
   * `Partner service`: `:partner-service:bootRun` on http://localhost:8080
   * `Account service`: `:account-service:bootRun` on http://localhost:8082
   * `Portal UI (npm dev)`: Vite on http://localhost:5173 (run `npm ci` in `frontend/` once), or the
     Docker variant below if you do not want Node.js on your machine
   * `Local stack`: all three at once
   * `All service tests`: `gradle build` with all tests (needs Docker for Testcontainers)

   The service configurations carry the development values from `.env.example` as environment
   variables; change them under *Edit Configurations* if your `.env` differs. Debugging works with the
   Debug button on the same configurations. To run a single test, use the gutter icon next to it.
4. Open http://localhost:5173 and sign in with one of the users above. The Vite dev server sends
   `/api/v1/accounts` and `/api/v1/provisioning` to the account service and the rest of `/api` to the
   partner service, like nginx does in Docker.

**The UI without installing Node.js.** Node 22 runs in a container, your `frontend/` folder is mounted
into it and the page reloads when you save a file. The services keep running from IntelliJ:

```bash
docker compose -f docker-compose.yml -f docker-compose.dev.yml up ui-dev    # http://localhost:5173
```

The first start installs the dependencies into a Docker volume (nothing is written to your
`node_modules`). The full stack (`docker compose up --build`, port 3000) also needs no Node.js.

Without IntelliJ, the same from a terminal:

```bash
docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d postgres keycloak
cd services
DB_PASSWORD=change-me-app NATIONAL_ID_HMAC_SECRET=change-me-to-a-long-random-secret-of-32-chars-or-more \
  NATIONAL_ID_ENCRYPTION_KEY=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY= \
  ACCOUNT_SERVICE_CLIENT_SECRET=partner-service-dev-secret ./gradlew :partner-service:bootRun
DB_USER=account_app DB_PASSWORD=change-me-account ./gradlew :account-service:bootRun   # second terminal
cd ../frontend && npm ci && npm run dev                                                # third terminal
```

## The two services

```
                 ┌───────────── partner service (8080) ─────────────┐
 portal UI ────▶ │ partners · agreements · documents · persons ·    │   PUT relationships
                 │ access requests · approvals · retention · audit  │ ───────────────────┐
                 └──────────────────────────────────────────────────┘  (client creds,   │
                                                                         outbox+retry)   ▼
 Virosoft, ÕIS ◀── pulled on a schedule (no APIs yet) ── ┌──── account service (8082) ────────┐
                                                         │ accounts · name template ·         │
 portal UI (Accounts page) ────────────────────────────▶ │ 05:00 activation · 23:59 closing · │ ──▶ AD DS / Entra ID
                                                         │ provisioning queue · retention     │     (logging adapter for now)
                                                         └────────────────────────────────────┘
```

* **Partner service** is the phase 1 portal. When access is approved, revoked, expires or follows
  an agreement renewal, it writes an `account_sync` outbox row in the same transaction. A worker sends
  the person's **complete current set of relationships** (dates, roles, entitlements, first and last
  name, never the national id) to the account service. Several changes before a send collapse into
  one message; failures back off exponentially and end in a dead letter.
* **Account service** is the single writer to the directory and will be used in phases 2 and 3 for
  employees (Virosoft) and students (ÕIS) too. It keeps the relationships per source and person and
  decides the account state itself:
  * PLANNED before the first start: a disabled account is prepared with its activation time;
  * ACTIVE from **05:00** on the start date (daily run);
  * the roles are the sum of the active relationships; each relationship ends on its own;
  * INACTIVE at **23:59** of the last end date (daily run), deleted after `ACCOUNT_RETENTION`.
  * Account names come from a template: `{firstName}.{lastName}@tlu.ee` turns *Annika Martinson*
    into `annika.martinson@tlu.ee`, *Jüri Õun* into `juri.oun@tlu.ee`; a taken name gets a number
    (`annika.martinson2@tlu.ee`).
  * Updates carry a monotonic `stateVersion`; older ones are ignored (idempotent, order-safe).
* Both share the `platform` module: value objects, errors as RFC 9457 problems, request ids,
  token-to-role mapping and the log masking.

## Phase 1 scope

| Scenario | Where |
|---|---|
| P1.1 Partner registration (registry code format, unique id, audit) | `partner` module, `RegistryCode` (digits only, up to 10) |
| P1.2 Duplicate company returns the existing partner | `PartnerService.register` → `200` with the existing partner |
| P1.3 Agreement PENDING_APPROVAL, approval stores approver, time, version | `agreement` module; the partner manager approves |
| P1.4 Named person under an approved agreement, identity matched | `access` + `identity` modules; personal code + country required |
| P1.5 Future start: blocked account, planned activation | account service: `PREPARE_ACCOUNT` with `activationAt` 05:00 Europe/Tallinn |
| P1.6 Expiry only removes that relationship; renewal avoids suspension | partner service sends the new relationship set; account service recomputes roles |
| P1.7 Ambiguous match → manual review, nothing auto-created | `IdentityMatcher` → `MANUAL_REVIEW`, resolved by the manager |

Also in: partner self-registration (pending until approved), contact persons, people proposed by
the partner, agreement termination, agreement documents, retention, and an append-only audit trail.

### Decisions

| Question | Decision |
|---|---|
| One service or two? | Two services in one Gradle project (`services/partner-service`, `services/account-service`, shared `services/platform`). |
| Self-registration | Yes, from the UI; the partner stays PENDING_APPROVAL until the manager accepts it. Later via Entra ID from allowed addresses. |
| Registry code | Digits only, up to 10 (registrikood as shown on the registry); no check digit validation. |
| National identifier | Required, with the issuing country. One country + code is one person: the same code with another first name is refused (`409 national-id-in-use`); a changed last name is accepted. Only the format is checked (Estonian: 11 digits, no check digit), so test codes such as `11111111111` work. Stored AES-256-GCM encrypted (for the later Virosoft lecturer registration), an HMAC for matching, and a masked form (`EE *******6526`) for display. The API never returns it in clear. |
| Who approves | The partner manager does all confirmations (partners, agreements, people, access). Roles: public, manager, auditor. |
| Agreement types | SERVICE (electrical work, cleaning, a café…), COOPERATION (teaching and development: lectures, building a system) and OTHER, each with a work description. Chosen at registration by the company or the manager and prefilled into the agreement. |
| Roles of a person | Partner, plus Lecturer or Developer under a COOPERATION agreement only. SERVICE and OTHER give a named account without roles or systems. |
| Extra access | When adding a person the manager can ask for additional roles, rights or access in other systems (ÕIS, Moodle, other + free text). Stored with the access request; not sent to the account service yet. |
| Agreement number | Not needed to create an agreement: the portal numbers it `AG-<year>-<nnn>` per partner; the manager replaces it with the signed agreement's number (and document reference) on the agreement page. |
| Activation time | 05:00 on the start date; closing 23:59 on the end date. |
| Documents | File first; description and link optional and editable later (`PATCH /documents/{id}`). In PostgreSQL (`bytea`) with metadata and SHA-256. PDFs and images open in the browser to read. *Send to document register* (`POST /documents/{id}/send-to-register`) hands the file over; the register is configured in properties (`portal.document-register.type: WEBDESKTOP`, name `WebDesktop`) and stays disabled until its API is known. |
| Retention | 6 months, in properties, for personal data and for documents. |
| Virosoft / ÕIS | No APIs yet. The account service will pull from them (GET/POST); base URL, user and password are properties, the adapters are disabled stubs. |
| Paths | `/api/v1/partners`, `/agreements`, `/agreements/{id}/documents`, `/documents/{id}/content`, `/access-requests`, `/persons`; account service: `/api/v1/accounts/{source}/{sourcePersonId}/relationships`, `/api/v1/accounts`, `/api/v1/provisioning/jobs`. |

## Architecture

```
api/*.yaml ──generates──▶ controller interfaces + DTOs (both services), frontend TypeScript types

services/
  platform/         shared kernel (framework free), web plumbing, security, log masking
  partner-service/  ee.tlu.partnerservice
    partner/  agreement/ (+ documents)  identity/  access/  accountsync/  audit/  shared/
  account-service/  ee.tlu.accountservice
    domain/ (Account, AccountNameTemplate, ProvisioningPlanner, ProvisioningJob)
    application/ (AccountService, ProvisioningService, ports)  adapter/ (web, persistence,
    scheduling, directory, sources)  config/
```

Each module is layered: `domain` (pure Kotlin, no framework) → `application` (use cases and outbound
ports) → `adapter` (REST controllers implementing the generated API, JPA, schedulers, clients).
Use cases are plain classes wired in `ApplicationConfig`. ArchUnit tests fail the build if the
domain imports Spring/JPA/Jackson, if application code touches adapters, if generated DTOs leak out of
the web adapters, or if the account service depends on the partner service.

### API-first workflow

1. Change `api/partner-service.yaml` or `api/account-service.yaml`.
2. `cd services && ./gradlew compileKotlin` regenerates the Spring interfaces and DTOs; the compiler
   shows which controllers must change.
3. `cd frontend && npm run generate:api` regenerates the TypeScript types; `tsc` shows UI changes.

### Reports

**Reports** in the menu (manager and auditor): summary, people and accounts, agreements or companies,
for all companies or one, for a calendar week, month or year or any dates. The page shows key figures,
pie and bar charts and the table; *CSV*, *PDF* (figures, charts and table) and *JSON* download the same
report, with the roles used (partner, lecturer, developer) and other systems (ÕIS, Moodle). The same
API serves other systems; the parameters go in a JSON body, so they stay out of URLs and access logs:

```
POST /api/v1/reports/{SUMMARY|ACCOUNTS|AGREEMENTS|COMPANIES}/getReport
     {"period": "WEEK|MONTH|YEAR", "date": "2026-12-08", "partnerId": "…"}        -> JSON
POST /api/v1/reports/{name}/export
     {"format": "CSV|PDF|JSON", "period": "CUSTOM", "from": "2026-01-01", "until": "2026-06-30"}  -> file
```

GDPR: the manager gets people by user name only (no names, e-mails or personal codes); the auditor
also gets names, e-mails and masked personal codes. Every report is in the audit trail
(`REPORT_GENERATED` with who, which report and period), and report responses are `Cache-Control: no-store`.
CSV cells that could start a spreadsheet formula are escaped.

### Swagger UI (try the APIs in a browser)

With `API_DOCS_ENABLED=true` (set by `docker-compose.dev.yml` and the IntelliJ run configurations;
off in `.env.example` and plain `docker compose up`) each service shows its contract with "Try it out":

* Account service: http://localhost:8082/swagger-ui.html
* Partner service: http://localhost:8080/swagger-ui.html

Click **Authorize**, tick `openid` under `login` and press Authorize: you sign in through Keycloak
(for example `manager` / `manager-dev-password`) and every call then carries your token, so
the same role rules apply as in the portal. Account writes (`PUT .../relationships`) need the
`account-writer` role, which only the partner service has (client credentials).

The login URLs come from `OIDC_ISSUER_URI`; for Entra ID set `API_DOCS_AUTHORIZATION_URL`,
`API_DOCS_TOKEN_URL` and `API_DOCS_CLIENT_ID`, and register `<service>/swagger-ui/oauth2-redirect.html`
as a redirect URI. Keep `API_DOCS_ENABLED=false` (the application default) in production.

## Configuration

Settings live in each service's `application.yml` (`portal.*` in the partner service, `account.*` in
the account service); secrets come from environment variables (see `.env.example`), never from
committed files.

### Partner service

| Variable / property | Default | Meaning |
|---|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | local Postgres | Database connection (schema `partner`) |
| `OIDC_ISSUER_URI`, `OIDC_AUDIENCE` | Keycloak, `partner-portal-api` | Token validation |
| `OIDC_ROLES_CLAIM`, `OIDC_USER_ID_CLAIM` | `realm_access.roles`, `preferred_username` | Where roles and the staff id are in the token |
| `portal.security.role-mapping.*` | see yml | Provider role or Entra group id → portal role |
| `NATIONAL_ID_HMAC_SECRET` | required | HMAC key for matching, 32+ characters |
| `NATIONAL_ID_ENCRYPTION_KEY` | required | AES-256 key, base64 (`openssl rand -base64 32`) |
| `ACCOUNT_SERVICE_URL` | `http://localhost:8082` | Account service base URL |
| `ACCOUNT_SERVICE_CLIENT_ID`, `ACCOUNT_SERVICE_CLIENT_SECRET`, `OIDC_TOKEN_URI` | `partner-service` | Client credentials for calling the account service |
| `RETENTION_PERSONAL_DATA` | `P6M` | Anonymise a person this long after their last relationship ended; also contacts of rejected partners |
| `RETENTION_DOCUMENTS` | `P6M` | Delete agreement documents this long after the agreement ended |
| `DOCUMENT_MAX_SIZE` | `10MB` | Largest document upload |
| `DOCUMENT_REGISTER_TYPE`, `DOCUMENT_REGISTER_NAME` | `WEBDESKTOP`, `WebDesktop` | Which document register signed agreements are sent to; the name is shown on the *Send to …* button |
| `DOCUMENT_REGISTER_ENABLED`, `WEBDESKTOP_BASE_URL`, `WEBDESKTOP_USERNAME`, `WEBDESKTOP_PASSWORD` | off, empty | Register connection, for when its API is known |
| `DB_POOL_SIZE` | `5` | Database connections per service (both services) |
| `DB_CONNECTION_TIMEOUT_MS`, `DB_LEAK_DETECTION_THRESHOLD_MS` | `10000`, `30000` | Wait at most this long for a free connection; log a connection held longer than this (0 = off). Both services. |
| `portal.lifecycle.cron` | `0 5 0 * * *` | Daily run: expiry statuses and retention |

### Account service

| Variable / property | Default | Meaning |
|---|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | local Postgres | Database connection (schema `accounts`) |
| `OIDC_AUDIENCE` | `account-service-api` | Required `aud` in tokens |
| `ACCOUNT_NAME_TEMPLATE` | `{firstName}.{lastName}@tlu.ee` | Account name / e-mail template |
| `account.lifecycle.activation-time`, `closing-time` | `05:00`, `23:59` | Daily switch-on and switch-off times (Europe/Tallinn) |
| `account.lifecycle.activation-cron`, `closing-cron` | `0 0 5 * * *`, `0 59 23 * * *` | When the runs fire |
| `ACCOUNT_RETENTION` | `P90D` | Delete an inactive account after this |
| `DIRECTORY_TARGET` | `KEYCLOAK` in Compose | `KEYCLOAK`: accounts are created in the local Keycloak realm `partners`, so their login can be tried; `LOGGING`: log only. AD DS / Entra adapters come later |
| `DIRECTORY_KEYCLOAK_URL`, `DIRECTORY_KEYCLOAK_REALM`, `DIRECTORY_KEYCLOAK_CLIENT_ID`, `DIRECTORY_KEYCLOAK_CLIENT_SECRET` | `http://keycloak:8080`, `partners`, `account-service-directory`, from `.env` | The development directory |
| `ACCOUNT_LOGIN_CHECK_URL` | `http://localhost:8081/realms/partners/account` | Shown with a one-time password: where the person signs in to check the account |
| `AD_URL`, `AD_BASE_DN`, `AD_BIND_DN`, `AD_BIND_PASSWORD` | empty | For the LDAPS adapter |
| `ENTRA_TENANT_ID`, `ENTRA_CLIENT_ID`, `ENTRA_CLIENT_SECRET` | empty | For the Microsoft Graph adapter |
| `VIROSOFT_ENABLED`, `VIROSOFT_BASE_URL`, `VIROSOFT_USERNAME`, `VIROSOFT_PASSWORD` | off, empty | Virosoft pull (employees, lecturers) |
| `OIS_ENABLED`, `OIS_BASE_URL`, `OIS_USERNAME`, `OIS_PASSWORD` | off, empty | ÕIS pull (students) |
| `account.sources.poll-cron` | hourly | When Virosoft and ÕIS are polled |

### UI and branding

`frontend/docker/40-portal-config.sh` writes `config.js` at container start from `OIDC_AUTHORITY`,
`OIDC_CLIENT_ID`, `OIDC_SCOPE` and the branding variables. nginx sends `/api/v1/accounts` and
`/api/v1/provisioning` to the account service and the rest of `/api` to the partner service.

### Account credentials and checking a login

An ordered account has no password until a partner manager issues one:

1. When the access request is approved, the account service creates the account in the directory. It is enabled at 05:00 on its first day.
2. On **Accounts**, an active account has a **One-time password** button. It sets a random 16-character password
   in the directory, marked "must change at first sign-in", and shows it once. The password is not stored or
   logged anywhere and cannot be shown again; pressing the button again replaces it.
3. Give the person the account name and the password over two different channels, e.g. the name by e-mail and
   the password by phone or SMS.
4. The person signs in at the login check address. In development that is the Keycloak account console
   (`http://localhost:8081/realms/partners/account`). The person must choose a new password, and that proves the
   login works. In production the same button sets the AD / Entra password (`pwdLastSet=0` /
   `forceChangePasswordNextSignIn`) once those adapters exist.

The roles and access a person can get depend on the agreement type. A SERVICE agreement gives the partner
relationship and a named account only, and so does OTHER. COOPERATION (teaching or development) offers Lecturer or Developer, with access to other
systems. A Developer also ticks the TEST and/or LIVE environment and chooses a personal named account or a service
(machine-to-machine) account. A service account is one account per environment:
`moodle.test.virosoft@tlu.ee` for TEST and `moodle.virosoft@tlu.ee` for LIVE.

### One system for any organisation

The partner service, account service and UI hold no organisation in code. TLÜ is a configuration:

| What | Where | TLÜ value |
|---|---|---|
| Name in the UI and report PDFs | `.env` `ORG_NAME`, `ORG_SHORT_NAME` | `Tallinn University`, `TLÜ` |
| Logos for light and dark mode | `branding/` files, `.env` `ORG_LOGO`, `ORG_LOGO_DARK` | `logo-light.png`, `logo-dark.png` |
| Favicon | `branding/favicon.ico`, `favicon-32.png`, `apple-touch-icon.png` | the TLÜ arch |
| Colours and fonts | `branding/theme.css` | TLÜ visual identity |
| UI languages | `branding/i18n/<lang>.json`, `.env` `UI_LANGUAGES`, `UI_DEFAULT_LANGUAGE` | `et,en`, default `et` |
| Named accounts | `.env` `ACCOUNT_NAME_TEMPLATE` | `{firstName}.{lastName}@tlu.ee` |
| Service accounts | `.env` `PORTAL_ENVIRONMENT` (`TEST`/`LIVE`), `SERVICE_ACCOUNT_NAME_TEMPLATE_TEST`, `_LIVE` | `{system}.test.{partner}@tlu.ee`, `{system}.{partner}@tlu.ee` |
| Systems offered for service accounts | `.env` `UI_SERVICE_SYSTEMS` | `ois:ÕIS,moodle:Moodle,virosoft:Virosoft` |

Another organisation replaces the `branding/` folder and these `.env` lines; nothing is rebuilt.

**Named or service account.** When a partner employee is added to an agreement (partner service,
cooperation or other work), the manager chooses a *named account*
(`name.surname@tlu.ee`) or a *service account for a system* (ÕIS, Moodle, Virosoft or another slug).
A service account is its own account in the account service, named from the TEST or LIVE template,
e.g. `moodle.test.virosoft@tlu.ee`; the person stays the responsible user and the account follows the
validity of that one request.

**Languages.** The backend and its API stay in English. The UI's English text is the key, and
`branding/i18n/et.json` maps it to Estonian (`{ "Partners": "Partnerid" }`). A missing entry falls back
to English; `{org}` is filled from `ORG_SHORT_NAME`. Add a language by adding `<lang>.json` and listing it in
`UI_LANGUAGES`; the header then offers a language switch, remembered in the browser.
`frontend/src/i18n.test.ts` fails when a UI text has no Estonian entry.
Colours and fonts are in [`branding/theme.css`](branding/theme.css): the TLÜ visual identity (design
red `#d0043c` as the accent, black, white and the TLÜ greys; Minion Pro / Times New Roman for headings,
Arial for text). Replace that file for another organisation; without it the UI uses neutral colours.
`frontend/src/theme.test.ts` checks its contrast ratios.

Accessibility (WCAG 2.1 AA): light and dark colour themes (*Colours* in the header, or automatic from
the operating system) with at least 4.5:1 text contrast, more contrast when the system asks for it
(`prefers-contrast: more`), visible keyboard focus, a skip link, labelled form fields and reduced
motion when requested.

### Resources and running in the cloud

The images are ready for a container platform (Kubernetes, Azure Container Apps and the like): they run
as a non-root user, the services have a read-only root file system (only `/tmp` is writable), log to
standard output, expose `/actuator/health/liveness` and `/readiness`, and shut down gracefully (running
requests get 20 s). Compose applies the same limits a cloud deployment should:

| Container | CPU (reserved → limit) | Memory (reserved → limit) |
|---|---|---|
| partner-service, account-service, keycloak | 0.2 → 2 cores | 256 MB → 768 MB |
| postgres | 0.1 → 1 core | 128 MB → 512 MB |
| frontend (nginx) | 0.05 → 0.5 core | 16 MB → 64 MB |

Change the Java limits with `JAVA_CPU_LIMIT`, `JAVA_CPU_RESERVATION`, `JAVA_MEMORY_LIMIT` and
`JAVA_MEMORY_RESERVATION` in `.env`. The JVM sizes itself from the limit (heap up to 70 %, the rest for
threads and metaspace) and restarts the container after an out-of-memory error instead of limping on.
Requests run on virtual threads with a small connection pool (`DB_POOL_SIZE`, default 5). Every
container restarts on failure and rotates its logs (3 × 10 MB). In Kubernetes use the same numbers as
`requests` and `limits` and point the probes at the actuator endpoints.

### Switching to Microsoft Entra ID

No code change is needed, only configuration:

1. Register an app for each API (App ID URIs e.g. `api://partner-portal-api`, `api://account-service-api`).
   Give the partner API **app roles** `partner-manager` and `auditor`, and the account API an application role `account-writer` granted to the partner
   service's app registration (client credentials). Register a SPA for the UI with redirect URI
   `https://<portal>/auth/callback`.
2. Services:
   ```
   OIDC_ISSUER_URI=https://login.microsoftonline.com/<tenant-id>/v2.0
   OIDC_AUDIENCE=api://partner-portal-api            # account service: api://account-service-api
   OIDC_ROLES_CLAIM=roles
   OIDC_TOKEN_URI=https://login.microsoftonline.com/<tenant-id>/oauth2/v2.0/token
   ACCOUNT_SERVICE_SCOPE=api://account-service-api/.default
   ```
   (remove `SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_JWK_SET_URI`). With groups instead of app roles,
   set `OIDC_ROLES_CLAIM=groups` and map group object ids in `role-mapping`.
3. UI: `OIDC_AUTHORITY=https://login.microsoftonline.com/<tenant-id>/v2.0`, `OIDC_CLIENT_ID=<spa-client-id>`,
   `OIDC_SCOPE="openid profile api://partner-portal-api/access"`.

Directory writes go behind the account service's `DirectoryGateway` port; add an adapter next to
`LoggingDirectoryGateway` and select it with `DIRECTORY_TARGET`.

## Security (OWASP)

* **Authentication**: OIDC bearer tokens only (issuer, signature, expiry and audience validated);
  stateless, no session cookies, so no CSRF surface. The UI uses the code flow with PKCE.
  Service-to-service calls use client credentials with their own audience and role.
* **Authorisation**: deny by default; every endpoint has an explicit role rule; only the partner
  manager changes or confirms anything, every decision is in the audit trail with who and when. Only
  the `account-writer` role may change accounts.
* **Input validation**: bean validation generated from the OpenAPI schemas plus domain invariants
  (registry code format, personal code format, one code per person, date ranges, LECTURER and
  DEVELOPER only on COOPERATION agreements, document links must be http(s)).
* **File uploads**: type detected from the content (PDF, DOCX, PNG, JPEG), the name must match,
  file names reduced to a safe base name, size limit, SHA-256 stored, downloads as attachments with
  `nosniff`.
* **No information leakage**: RFC 9457 problems without stack traces or SQL; the public registration
  endpoint answers the same way whether or not the company exists. Ids are random UUIDs.
* **Abuse protection**: per-IP rate limits at nginx (API 20/s, public registration 10/min, 429 above),
  connection limit, request body and time-out limits.
* **Headers**: CSP, HSTS over HTTPS, `X-Frame-Options: DENY`, `nosniff`, `Referrer-Policy: no-referrer`,
  `Permissions-Policy`, cross-origin policies, on every response including static files.
* **Exposure**: only the UI and Keycloak are published, on 127.0.0.1, for a TLS proxy in front
  (`infra/proxy/Caddyfile`); APIs, Actuator, Swagger and the database stay inside the Docker network.
* **Deployment**: [docs/SECURITY.md](docs/SECURITY.md) answers what a scan (nmap, Burp, ZAP) finds and lists
  what to change on a server; `./scripts/check-security.sh` finds development secrets in `.env`.
* **Swagger UI**: off unless `API_DOCS_ENABLED=true`; it only serves the contract and the UI (with its
  own, looser CSP), every API call still needs a valid token.
* **Least privilege**: each service has its own non-superuser database role and schema; containers
  run as non-root with a read-only file system, no Linux capabilities and `no-new-privileges`;
  the database is not published from Compose.
* **Integrity**: optimistic locking on aggregates; the `audit_event` table rejects updates and deletes.

## GDPR and logging

* **Data minimisation**: names, work e-mail, optional phone, and the national identifier (needed for
  the Virosoft lecturer registration). The account service never receives the national identifier.
* **National identifier protection**: encrypted at rest (AES-256-GCM, fresh IV, country as associated
  data), matched by keyed hash, shown only masked.
* **Retention** (properties, default 6 months): persons and request snapshots are anonymised 6 months
  after the last relationship ended; contacts of rejected partners 6 months after the rejection;
  agreement documents are deleted 6 months after the agreement ended. Inactive accounts are deleted
  after `ACCOUNT_RETENTION`.
* **Transparency**: self-registration requires accepting the privacy notice; its version is stored.
* **Audit without personal data**: ids, statuses and dates only.
* **Logs at INFO with masking**: e-mails, Estonian personal codes and phone numbers are masked in
  every log line; domain objects with personal data mask themselves in `toString()`. Each line has
  the request id.
* **Log files**: `logs/<service>/audit-ddMMyyyy.log`, `activity-ddMMyyyy.log` and `error-ddMMyyyy.log`
  as JSON lines, archived daily into `archive/<monthyy>/`, kept `LOG_RETENTION_DAYS`; they can also go to
  Loki/Grafana, a syslog server or any log agent. See [docs/LOGGING.md](docs/LOGGING.md).

## Code quality and resource handling

* **Clean architecture**: each module has `domain` (plain Kotlin, no framework), `application` (use
  cases and ports) and `adapter` (web, persistence, clients). ArchUnit fails the build if a domain class
  uses Spring or JPA, or a module reaches into another module's adapters.
* **Connections and sessions**: no code opens a database connection by hand. Spring takes one from the
  Hikari pool for each transaction and returns it when the transaction ends, also on an exception;
  `open-in-view` is off, so no connection is held while a response is written. The pool has a connect
  timeout and leak detection (defaults 10 s and 30 s, set with `DB_CONNECTION_TIMEOUT_MS` and
  `DB_LEAK_DETECTION_THRESHOLD_MS` in `.env`). HTTP clients have connect and read
  timeouts. Files and PDF documents are closed with Kotlin `use` (try-with-resources).
* **Errors**: business errors are typed exceptions mapped in one place to RFC 9457 problems; anything
  unexpected becomes a generic 500 without details. Background jobs catch failures per item, record them
  and retry with back-off, so one bad item does not stop the rest. No empty catch blocks.

## Tests

```bash
cd services && ./gradlew build     # both services; needs Docker for Testcontainers
cd frontend && npm test
```

* Domain unit tests (named after the P1.x scenarios), account naming, 05:00 / 23:59 rules, planner.
* Use-case scenarios with in-memory adapters and a movable clock in both services.
* API tests against real PostgreSQL (Testcontainers) with mocked tokens: full flow, documents,
  personal code validation, 401/403, problem details, security headers, stale updates.
* Architecture rules (ArchUnit) and UI tests (Vitest + Testing Library).

## Known limitations and next steps

* AD DS and Entra adapters are placeholders: implement `DirectoryGateway` for LDAPS and Graph.
* WebDesktop, Virosoft and ÕIS adapters wait for their APIs; the settings are in place.
* The daily runs assume one instance per service; add ShedLock or a DB advisory lock before scaling
  out. The outbox workers are already safe with several instances (`SKIP LOCKED`).
* Account names are per source for now; merging the same person across sources (phases 2 and 3)
  needs a shared person key, e.g. from Virosoft.
* Partner contact persons cannot sign in yet (Entra External ID or separate accounts is open).
