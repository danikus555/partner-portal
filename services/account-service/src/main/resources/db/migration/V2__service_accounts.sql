-- Service accounts: an account for a system (e.g. moodle.test.partner@...) instead of a person's own account.
alter table account add column service_system varchar(32);
