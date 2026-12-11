-- Instance-wide settings (base URL, Google credentials, registration policy), one row per setting.
create table instance_setting (
    key        text primary key,
    value      text,
    updated_at timestamptz not null default now()
);
