-- Permission for a household to read, or read and write, one resource of a connection.
-- A resource is whatever the connection's provider offers; in V1, a calendar.
create table share (
    id                uuid primary key,
    connection_id     uuid        not null references connection (id) on delete cascade,
    resource_id       uuid        not null,
    household_id      uuid        not null references household (id) on delete cascade,
    permission        text        not null check (permission in ('READ', 'WRITE')),
    -- The household member this resource is about, such as the child a school calendar belongs to.
    tagged_profile_id uuid references profile (id) on delete set null,
    created_at        timestamptz not null default now(),
    constraint share_once_per_household unique (resource_id, household_id)
);

create index share_household_ix on share (household_id);
create index share_connection_ix on share (connection_id);
