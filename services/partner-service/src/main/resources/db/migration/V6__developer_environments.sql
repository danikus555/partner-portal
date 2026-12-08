-- A developer's access names the TEST and/or LIVE environments; a service account is for one of them.
alter table access_request add column service_environment varchar(8);
alter table access_request add column extra_environments varchar(32) not null default '';

-- Registry codes are validated as up to 10 digits; the column held only 8, so longer codes failed.
alter table partner alter column registry_code type varchar(10);
