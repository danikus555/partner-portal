-- TLÜ Account Service. Holds what the directory needs: names, the account name, relationship dates
-- and roles. No national identifiers.

create table account (
    id                   uuid primary key,
    source               varchar(32)  not null,
    source_person_id     varchar(64)  not null,
    first_name           varchar(100) not null, -- PII
    last_name            varchar(100) not null, -- PII
    account_name         varchar(254) unique,   -- PII (also the e-mail address)
    status               varchar(16)  not null,
    status_since         date         not null,
    state_version        bigint       not null,
    relationships        text         not null,
    applied_roles        varchar(500) not null,
    applied_entitlements varchar(2000) not null,
    created_at           timestamptz  not null,
    version              bigint       not null,
    constraint uq_account_source unique (source, source_person_id)
);
create index ix_account_status on account (status, status_since);

-- Transactional outbox of directory changes.
create table provisioning_job (
    id              uuid primary key,
    account_id      uuid          not null references account (id),
    action          varchar(32)   not null,
    target          varchar(32)   not null,
    desired_enabled boolean       not null,
    activation_at   timestamptz,
    roles           varchar(500)  not null,
    entitlements    varchar(2000) not null,
    status          varchar(16)   not null,
    attempts        int           not null,
    next_attempt_at timestamptz   not null,
    last_error      varchar(500),
    requested_at    timestamptz   not null,
    confirmed_at    timestamptz,
    version         bigint        not null
);
create index ix_provisioning_due on provisioning_job (status, next_attempt_at);
create index ix_provisioning_requested on provisioning_job (requested_at desc);
