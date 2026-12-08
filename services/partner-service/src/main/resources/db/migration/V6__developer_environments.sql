-- A developer's access names the TEST and/or LIVE environments; a service account is for one of them.
alter table access_request add column service_environment varchar(8);
alter table access_request add column extra_environments varchar(32) not null default '';
