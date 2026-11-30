-- TLÜ Partner Service, phase 1 schema.
-- Personal data columns are marked with "PII" comments. National identifiers are never stored
-- in clear text: only an HMAC (national_id_hash) used for deterministic matching.

create table partner (
    id                      uuid primary key,
    registry_code           varchar(8)   not null unique,
    name                    varchar(200) not null,
    status                  varchar(32)  not null,
    source                  varchar(32)  not null,
    tlu_owner_id            varchar(64),
    tlu_contact_email       varchar(254),
    privacy_notice_version  varchar(32),
    created_by              varchar(64)  not null,
    created_at              timestamptz  not null,
    decided_by              varchar(64),
    decided_at              timestamptz,
    decision_reason         varchar(500),
    version                 bigint       not null
);
create index ix_partner_status on partner (status);

create table partner_contact (
    id          uuid primary key,
    partner_id  uuid         not null references partner (id),
    position    int          not null,
    first_name  varchar(100) not null, -- PII
    last_name   varchar(100) not null, -- PII
    email       varchar(254) not null, -- PII
    phone       varchar(30)            -- PII
);
create index ix_partner_contact_partner on partner_contact (partner_id);

create table partner_proposed_worker (
    id               uuid primary key,
    partner_id       uuid         not null references partner (id),
    position         int          not null,
    first_name       varchar(100) not null, -- PII
    last_name        varchar(100) not null, -- PII
    email            varchar(254) not null, -- PII
    work_description varchar(500),
    valid_from       date         not null,
    valid_until      date         not null
);
create index ix_partner_worker_partner on partner_proposed_worker (partner_id);

create table agreement (
    id                    uuid primary key,
    partner_id            uuid         not null references partner (id),
    agreement_number      varchar(64)  not null,
    source_system         varchar(32)  not null,
    document_reference    varchar(500),
    agreement_type        varchar(32)  not null,
    valid_from            date         not null,
    valid_until           date         not null,
    responsible_person_id varchar(64)  not null,
    status                varchar(32)  not null,
    created_by            varchar(64)  not null,
    created_at            timestamptz  not null,
    approved_by           varchar(64),
    approved_at           timestamptz,
    approved_version      bigint,
    termination_reason    varchar(500),
    version               bigint       not null,
    constraint uq_agreement_number unique (partner_id, agreement_number),
    constraint ck_agreement_validity check (valid_until >= valid_from)
);
create index ix_agreement_status_until on agreement (status, valid_until);

create table person (
    id               uuid primary key,
    first_name       varchar(100) not null, -- PII
    last_name        varchar(100) not null, -- PII
    email            varchar(254),          -- PII
    national_id_hash varchar(64) unique,    -- keyed hash, not reversible without the key
    created_at       timestamptz  not null,
    anonymised_at    timestamptz,
    version          bigint       not null
);
create index ix_person_email on person (email);
create index ix_person_name on person (lower(first_name), lower(last_name));

create table access_request (
    id                     uuid primary key,
    agreement_id           uuid         not null references agreement (id),
    partner_id             uuid         not null references partner (id),
    person_id              uuid references person (id),
    req_first_name         varchar(100) not null, -- PII
    req_last_name          varchar(100) not null, -- PII
    req_email              varchar(254),          -- PII
    req_national_id_hash   varchar(64),
    affiliations           varchar(200) not null,
    entitlements           varchar(2000) not null,
    candidate_person_ids   varchar(2000) not null,
    valid_from             date         not null,
    valid_until            date         not null,
    status                 varchar(32)  not null,
    identity_match         varchar(32)  not null,
    requested_by           varchar(64)  not null,
    created_at             timestamptz  not null,
    decided_by             varchar(64),
    decided_at             timestamptz,
    decision_reason        varchar(500),
    activated              boolean      not null,
    version                bigint       not null,
    constraint ck_access_validity check (valid_until >= valid_from)
);
create index ix_access_agreement on access_request (agreement_id);
create index ix_access_person on access_request (person_id);
create index ix_access_status_dates on access_request (status, valid_from, valid_until);

create table directory_account (
    person_id    uuid primary key references person (id),
    status       varchar(32) not null,
    status_since date        not null,
    version      bigint      not null
);
create index ix_directory_account_status on directory_account (status, status_since);

-- Transactional outbox of directory changes. No personal data: the worker looks it up when processing.
create table provisioning_job (
    id              uuid primary key,
    person_id       uuid          not null references person (id),
    action          varchar(32)   not null,
    target          varchar(32)   not null,
    desired_enabled boolean       not null,
    activation_at   timestamptz,
    roles           varchar(500)  not null,
    entitlements    varchar(2000) not null,
    status          varchar(32)   not null,
    attempts        int           not null,
    next_attempt_at timestamptz   not null,
    last_error      varchar(500),
    requested_at    timestamptz   not null,
    confirmed_at    timestamptz,
    version         bigint        not null
);
create index ix_provisioning_due on provisioning_job (status, next_attempt_at);

-- Append-only audit trail: identifiers, statuses and dates only.
create table audit_event (
    id             uuid primary key,
    occurred_at    timestamptz  not null,
    actor          varchar(64)  not null,
    action         varchar(64)  not null,
    aggregate_type varchar(64)  not null,
    aggregate_id   uuid         not null,
    details        text         not null
);
create index ix_audit_aggregate on audit_event (aggregate_id, occurred_at desc);
create index ix_audit_time on audit_event (occurred_at desc);

create function audit_event_is_append_only() returns trigger language plpgsql as $$
begin
    raise exception 'audit_event is append-only';
end;
$$;

create trigger trg_audit_event_append_only
    before update or delete on audit_event
    for each row execute function audit_event_is_append_only();
