-- An access request can ask for a service account of a system (e.g. moodle) instead of a named account.
alter table access_request add column service_system varchar(32);
