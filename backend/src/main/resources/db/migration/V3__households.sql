-- In-app notices for a user, such as being added to a household.
create table notification (
    id         uuid primary key,
    user_id    uuid        not null references app_user (id) on delete cascade,
    message    text        not null,
    created_at timestamptz not null default now(),
    read_at    timestamptz
);

create index notification_user_ix on notification (user_id, created_at desc);

create table household (
    id           uuid primary key,
    name         text        not null,
    discoverable boolean     not null default true,
    created_at   timestamptz not null default now()
);

create index household_name_ix on household (lower(name));

-- A person as they appear in one household. Linked to a user, or standing alone for people with no login.
create table profile (
    id           uuid primary key,
    household_id uuid        not null references household (id) on delete cascade,
    user_id      uuid references app_user (id) on delete set null,
    role         text        not null check (role in ('OWNER', 'MAINTAINER', 'MEMBER')),
    display_name text        not null,
    colour       text        not null,
    avatar       text,
    created_at   timestamptz not null default now(),
    -- A standalone profile is always a member.
    constraint profile_standalone_is_member check (user_id is not null or role = 'MEMBER')
);

create unique index profile_one_per_user_ix on profile (household_id, user_id) where user_id is not null;
create unique index profile_one_owner_ix on profile (household_id) where role = 'OWNER';
create index profile_user_ix on profile (user_id);

create table join_request (
    id           uuid primary key,
    household_id uuid        not null references household (id) on delete cascade,
    user_id      uuid        not null references app_user (id) on delete cascade,
    state        text        not null check (state in ('PENDING', 'ACCEPTED', 'DECLINED')),
    created_at   timestamptz not null default now(),
    decided_at   timestamptz
);

create unique index join_request_one_pending_ix on join_request (household_id, user_id) where state = 'PENDING';
