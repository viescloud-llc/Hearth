-- The calendar preselected for new events in a view.
alter table view add column default_calendar_id uuid references calendar (id) on delete set null;

-- A link that pairs devices to a household's family view. Only a hash of its token is kept.
create table kiosk_link (
    id           uuid primary key,
    household_id uuid        not null references household (id) on delete cascade,
    name         text        not null,
    token_hash   text        not null unique,
    permission   text        not null check (permission in ('READ', 'WRITE')),
    revoked      boolean     not null default false,
    created_by   uuid references app_user (id) on delete set null,
    created_at   timestamptz not null default now()
);

create index kiosk_link_household_ix on kiosk_link (household_id);

-- A device paired through a link. It holds a long random token in a cookie; only its hash is kept.
create table kiosk_device (
    id           uuid primary key,
    link_id      uuid        not null references kiosk_link (id) on delete cascade,
    name         text        not null,
    token_hash   text        not null unique,
    -- The first device of a link is approved at once; later ones wait for an owner or maintainer.
    state        text        not null check (state in ('PENDING', 'APPROVED', 'REVOKED')),
    created_at   timestamptz not null default now(),
    last_seen_at timestamptz
);

create index kiosk_device_link_ix on kiosk_device (link_id);
