-- Agreement types are SERVICE, COOPERATION (teaching and development) and OTHER: TEACHING becomes COOPERATION.
update agreement set agreement_type = 'COOPERATION' where agreement_type = 'TEACHING';

-- What the work is, on the agreement ("Lectures of mathematics", "Cleaning") ...
alter table agreement add column description varchar(500);

-- ... and as named at registration by the partner or the manager; it prefills the first agreement.
alter table partner add column work_type varchar(16);
alter table partner add column work_description varchar(500);
