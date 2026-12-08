# Logs

Each service writes three files per day into `LOG_DIR`. With Docker Compose that is `./logs/<service>/`
on the host (`LOG_HOST_DIR`, a folder kept out of Git):

| File | What is in it |
|---|---|
| `audit-ddMMyyyy.log` | Who did what: partner, agreement and access decisions, persons created, accounts created or closed in the directory, one-time passwords issued (never the password). Written after the database commit, so it only shows what really happened. |
| `activity-ddMMyyyy.log` | Everything the service does at `LOG_LEVEL` (INFO): requests, account sync, provisioning jobs, scheduled runs. |
| `error-ddMMyyyy.log` | Errors only (`LOG_ERROR_LEVEL=WARN` adds warnings), with stack traces. |

At 00:01 (and at start) the files of earlier days are compressed into `archive/<monthyy>/`, e.g.
`logs/partner-service/archive/dec26/audit-08122026.log.gz`. Archived files older than `LOG_RETENTION_DAYS`
(400) are deleted. The console (`docker compose logs`) still shows readable text.

## Format: masked, but reproducible

`LOG_FORMAT=json` (default) writes one JSON object per line:

```json
{"@timestamp":"2026-12-09T00:31:33.619+02:00","level":"INFO","service":"partner-service","logger":"AUDIT",
 "requestId":"43195f15-…","message":"ACCESS_REQUESTED AccessRequest 439873d6-…","action":"ACCESS_REQUESTED",
 "actor":"manager","aggregateType":"AccessRequest","aggregateId":"439873d6-…","detail.accountType":"SERVICE:moodle:TEST"}
```

- **GDPR:** e-mail addresses (`m***@partner.ee`), Estonian personal codes and phone numbers are masked in the
  message, the stack trace and every field. Names are not written; people appear by id.
- **Reproduce and analyse:** every line has the `requestId` of the HTTP request (also sent to the services by
  the UI proxy), and audit lines have the action, the actor and the id of the partner, agreement, request
  or account. The ids lead to the record in the portal, where an authorised person sees the details.
  For example, everything one request did: `jq 'select(.requestId=="43195f15-…")' logs/*/activity-*.log`.

`LOG_FORMAT=text` writes the same fields as one readable line.

## Sending logs elsewhere

| Where | How |
|---|---|
| Grafana + Loki + Prometheus (bundled) | `docker compose --profile observability up -d`; Grafana at http://localhost:3001 (admin, `GRAFANA_ADMIN_PASSWORD`). Alloy reads `./logs` and labels lines with `service`, `type` (audit/activity/error) and `level`. |
| Your own Loki or Grafana Cloud | the same Alloy with `LOKI_URL` set to your push address. |
| Elastic, Graylog, Splunk, Datadog… | let their agent (Filebeat, Fluent Bit, Vector, the Splunk forwarder) read `./logs/*/*.log` as JSON lines; or |
| any syslog server | `LOG_SYSLOG_HOST` and `LOG_SYSLOG_PORT`: every line is also sent as masked JSON over syslog (UDP). |
| Prometheus (metrics) | `/actuator/prometheus` on both services inside the Docker network (`MANAGEMENT_ENDPOINTS`); scrape config in `infra/observability/prometheus.yml`. |

Without Docker the folder is `logs/<service>` next to where the service runs (or `LOG_DIR`).
