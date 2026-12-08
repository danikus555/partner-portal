-- Documents: one optional link instead of a WebDesktop name and link.
alter table agreement_document rename column web_desktop_url to link_url;
alter table agreement_document drop column web_desktop_name;

-- People proposed by the partner: what they will do (LECTURER, DEVELOPER, OTHER).
alter table partner_proposed_worker add column suggested_role varchar(16);
