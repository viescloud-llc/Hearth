-- A stored screen configuration: which layout and theme to use and how to colour events.
-- A user has one personal view; a household has one family view.
create table view (
    id                 uuid primary key,
    owner_user_id      uuid unique references app_user (id) on delete cascade,
    owner_household_id uuid unique references household (id) on delete cascade,
    layout             text        not null,
    theme              text        not null,
    colour_by          text        not null check (colour_by in ('CALENDAR', 'PERSON')),
    created_at         timestamptz not null default now(),
    constraint view_one_owner check ((owner_user_id is null) <> (owner_household_id is null))
);

-- Explicit choices about which calendars a view shows. A calendar with no row here follows the
-- view's default (a person's own calendars are shown; calendars shared by others are not).
create table view_calendar (
    view_id     uuid    not null references view (id) on delete cascade,
    calendar_id uuid    not null references calendar (id) on delete cascade,
    shown       boolean not null,
    primary key (view_id, calendar_id)
);
