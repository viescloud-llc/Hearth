-- Who changed what through Hearth. The provider records every change as made by the connection's
-- owner, so this is the only record of who actually made it.
create table audit_entry (
    id                uuid primary key,
    at                timestamptz not null default now(),
    -- CREATED, UPDATED, UPDATED_ALL, DELETED or DELETED_ALL
    action            text        not null,
    -- The calendar and connection are kept by ID without a reference, so the record outlives them.
    calendar_id       uuid        not null,
    connection_id     uuid        not null,
    calendar_name     text        not null,
    provider_event_id text        not null,
    summary           text,
    -- Who: the signed-in user, or on a kiosk the profile that was identified. Names are kept as they
    -- were at the time, since users and profiles can be renamed or removed.
    user_id           uuid,
    profile_id        uuid,
    actor_name        text        not null,
    -- Set when the change was made on a kiosk: the device, and the household it belongs to.
    device_id         uuid,
    household_id      uuid,
    -- Whether the change was made by someone other than whoever manages the connection.
    through_share     boolean     not null
);

create index audit_entry_connection_ix on audit_entry (connection_id, at desc);
create index audit_entry_household_ix on audit_entry (household_id, at desc) where household_id is not null;
