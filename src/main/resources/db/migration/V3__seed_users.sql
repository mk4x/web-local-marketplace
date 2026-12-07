-- test users with fixed ids, so me.ts works on every machine
insert into users (id, current_version, current_email)
values
('3fae4f21-dbba-4e69-8d2e-9d11eff632ac', 1, 'anna@test.dk'),
('5abaa583-5aac-40ee-9fd7-0b9e0926a94b', 1, 'mads@test.dk');

insert into user_versions (user_id, version, email, display_name)
values
('3fae4f21-dbba-4e69-8d2e-9d11eff632ac', 1, 'anna@test.dk', 'Anna Jensen'),
('5abaa583-5aac-40ee-9fd7-0b9e0926a94b', 1, 'mads@test.dk', 'Mads Nielsen');
