-- An access request can ask for a service account of a system (e.g. moodle) instead of a named account.
alter table access_request add column service_system varchar(32);

-- The outbox now keeps an account subject: a person (named account) or a service-account request.
alter table account_sync drop constraint account_sync_person_id_fkey;
comment on column account_sync.person_id is 'Account subject: person id for a named account, access request id for a service account';
