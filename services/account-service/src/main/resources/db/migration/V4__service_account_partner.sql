-- The partner organisation a service account is for; its short form is part of the account name
-- ({system}.test.{partner}@tlu.ee), so the account shows whom it was created for.
alter table account add column service_partner varchar(200);
