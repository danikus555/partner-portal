-- Partner service v0.2: the account service owns accounts and provisioning; national identifiers are
-- kept encrypted (needed later for the Virosoft lecturer registration); agreement documents are stored here.

drop table provisioning_job;
drop table directory_account;

alter table access_request drop column activated;

-- National identifier: country, keyed hash (matching), AES-GCM ciphertext, masked form for display. PII.
alter table person add column national_id_country   varchar(2);
alter table person add column national_id_encrypted varchar(200);
alter table person add column national_id_masked    varchar(40);

alter table access_request add column req_national_id_country   varchar(2);
alter table access_request add column req_national_id_encrypted varchar(200);
alter table access_request add column req_national_id_masked    varchar(40);

-- Hashes from v0.1 cannot be decrypted; they stay only for matching until the person is next seen.
-- (v0.1 only ran locally, so in practice these tables are empty.)

-- Outbox: "tell the account service the current relationships of this person". No personal data.
create table account_sync (
    id              uuid primary key,
    person_id       uuid         not null references person (id),
    status          varchar(16)  not null,
    attempts        int          not null,
    next_attempt_at timestamptz  not null,
    last_error      varchar(500),
    created_at      timestamptz  not null,
    sent_at         timestamptz,
    account_status  varchar(16),
    account_name    varchar(254),
    version         bigint       not null
);
create index ix_account_sync_due on account_sync (status, next_attempt_at);
create index ix_account_sync_person on account_sync (person_id, status);
-- at most one pending sync per person: changes before a send collapse into one message
create unique index uq_account_sync_pending on account_sync (person_id) where status = 'PENDING';

-- Signed agreement documents (until WebDesktop takes them over). Deleted after the document retention period.
create table agreement_document (
    id             uuid primary key,
    agreement_id   uuid          not null references agreement (id),
    file_name      varchar(150)  not null,
    document_type  varchar(8)    not null,
    content_type   varchar(100)  not null,
    size_bytes     bigint        not null,
    sha256         varchar(64)   not null,
    description    varchar(500),
    uploaded_by    varchar(64)   not null,
    uploaded_at    timestamptz   not null,
    archive_status varchar(32)   not null,
    content        bytea
);
create index ix_agreement_document_agreement on agreement_document (agreement_id);

create index ix_partner_status_decided on partner (status, decided_at);
