-- A profile's kiosk PIN: 4 to 8 digits, stored hashed, separate from any account password.
alter table profile add column pin_hash text;
alter table profile add column pin_failures int not null default 0;
-- Set after too many wrong attempts; cleared when the person signs in fully or a new PIN is set.
alter table profile add column pin_locked boolean not null default false;
-- The person's own choice: whether their PIN may also show their unshared calendars on a kiosk.
alter table profile add column kiosk_unlock boolean not null default false;

-- Who is currently identified on a kiosk through "who are you?", until a period of inactivity ends it.
alter table kiosk_device add column acting_profile_id uuid references profile (id) on delete set null;
alter table kiosk_device add column acting_unlocked boolean not null default false;
alter table kiosk_device add column acting_expires_at timestamptz;
