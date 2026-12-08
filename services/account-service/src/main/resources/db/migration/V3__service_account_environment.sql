-- The TEST or LIVE environment of the system a service account is for (null: the portal's environment).
alter table account add column service_environment varchar(8);
