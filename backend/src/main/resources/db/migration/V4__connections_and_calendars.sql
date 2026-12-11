-- A link from a user or a household to one external account.
create table connection (
    id                 uuid primary key,
    owner_user_id      uuid references app_user (id) on delete cascade,
    owner_household_id uuid references household (id) on delete cascade,
    provider           text        not null,
    account_id         text        not null,
    account_label      text        not null,
    -- The provider's long-lived credential, encrypted with the deployment's key.
    credentials        text        not null,
    state              text        not null check (state in ('ACTIVE', 'NEEDS_ATTENTION')),
    created_at         timestamptz not null default now(),
    updated_at         timestamptz not null default now(),
    constraint connection_one_owner check ((owner_user_id is null) <> (owner_household_id is null))
);

create unique index connection_user_account_ix on connection (provider, account_id, owner_user_id)
    where owner_user_id is not null;
create unique index connection_household_account_ix on connection (provider, account_id, owner_household_id)
    where owner_household_id is not null;

-- One calendar inside a connection, with Hearth's position in the provider's change stream.
create table calendar (
    id                   uuid primary key,
    connection_id        uuid        not null references connection (id) on delete cascade,
    provider_calendar_id text        not null,
    name                 text        not null,
    colour               text,
    time_zone            text,
    -- What the connected account may do with it at the provider: OWNER, WRITER or READER.
    access               text        not null check (access in ('OWNER', 'WRITER', 'READER')),
    is_primary           boolean     not null default false,
    sync_token           text,
    last_synced_at       timestamptz,
    constraint calendar_provider_id_uq unique (connection_id, provider_calendar_id)
);

-- Hearth's copy of one event. The provider stays the source of truth.
create table event (
    id                   uuid primary key,
    calendar_id          uuid    not null references calendar (id) on delete cascade,
    provider_event_id    text    not null,
    -- The provider's version marker, sent back on edits to detect conflicting changes.
    etag                 text,
    ical_uid             text,
    status               text    not null check (status in ('CONFIRMED', 'TENTATIVE', 'CANCELLED')),
    summary              text,
    description          text,
    location             text,
    all_day              boolean not null,
    -- All-day events: calendar dates, end exclusive. Timed events: instants plus the zone they were entered in.
    start_date           date,
    end_date             date,
    start_at             timestamptz,
    end_at               timestamptz,
    start_time_zone      text,
    end_time_zone        text,
    -- Recurrence rules of a repeating event (RRULE, EXDATE and similar lines, one per line).
    recurrence           text,
    -- For an exception to a repeating event: the repeating event and the occurrence it replaces.
    recurring_event_id   text,
    original_start_date  date,
    original_start_at    timestamptz,
    html_link            text,
    provider_updated_at  timestamptz,
    -- The provider's full representation, so nothing is lost that Hearth does not model yet.
    raw                  jsonb   not null,
    constraint event_provider_id_uq unique (calendar_id, provider_event_id),
    constraint event_has_start check (status = 'CANCELLED' or start_date is not null or start_at is not null)
);

create index event_calendar_start_ix on event (calendar_id, start_at);
create index event_recurring_ix on event (calendar_id, recurring_event_id) where recurring_event_id is not null;
