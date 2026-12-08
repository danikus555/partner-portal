-- Documents: the file comes first; description and WebDesktop name/link can be added later.
alter table agreement_document add column web_desktop_name varchar(200);
alter table agreement_document add column web_desktop_url  varchar(500);

-- Access requests: extra roles, rights or access in other systems (ÕIS, Moodle, other).
alter table access_request add column extra_systems        varchar(200) not null default '';
alter table access_request add column extra_systems_other  varchar(200);
alter table access_request add column extra_access_comment varchar(1000);
