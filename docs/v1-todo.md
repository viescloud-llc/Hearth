# Hearth V1 checklist

Tracks the work described in [v1-spec.md](v1-spec.md). Tick an item when it is built and verified. Milestones are in build order; each depends on the ones before it.

## 0. Foundation

- [ ] Confirm the open points in section 14 of the specification (work is proceeding on the specification as written)
- [x] Repository layout for backend and frontend
- [x] Spring Boot backend skeleton with module boundaries
- [x] Angular frontend skeleton
- [x] PostgreSQL connection and schema migrations
- [x] API description published by the backend and Angular client generated from it
- [x] Single multi-stage Dockerfile building frontend and backend into one image
- [x] Backend serves the frontend, with fallback to the entry page for deep links
- [x] Docker Compose environment for development
- [x] Build and test pipeline (image build, deploy and GitHub backup through the shared Gitea workflows; tests are run locally, not by the pipeline)
- [x] nginx configuration with forwarded headers, and the backend trusting them only from the proxy

## 1. Instance and authentication

- [x] First-run detection and setup wizard
- [x] Setup code printed in the server log and required by the wizard
- [x] First user created as instance admin
- [x] Local login and logout with server-side sessions
- [x] Password hashing and login attempt limits
- [x] Instance settings: base URL, with pre-fill and mismatch warning
- [x] Instance settings: Google OAuth client ID and secret
- [x] Instance settings: local registration on or off
- [x] Self-registration page, shown only when enabled
- [x] Instance admin creates users and resets passwords
- [x] Granting and removing the instance admin role, never fewer than one
- [x] Account page: change own password

## 2. Households and profiles

- [x] Create a household; creator becomes owner
- [x] Profiles: name, colour, avatar
- [x] Standalone profiles without a login
- [x] Link a standalone profile to a user
- [x] Find a user by exact username and add them, with notification
- [x] Find a household and request to join; accept or decline
- [x] Household discoverability setting
- [x] Appoint and remove maintainers
- [x] Transfer ownership
- [x] Leave or remove a member (cleanup of their shares and copies hooks into the `MembershipEnded` event when sharing is built in milestone 4)
- [x] Delete a household
- [x] Household switcher for users in several households
- [x] Permission checks for every action in the specification's permissions table (household actions; connections, family view and kiosk rows are checked as those milestones are built)

## 3. Google connection and synchronisation

- [x] Google Cloud project set up and documented for instance admins
- [x] Connect a Google account as a user
- [x] Connect a Google account as a household
- [x] Encrypted storage of connection credentials
- [x] List the calendars of a connection
- [x] Provider boundary with Google as the first provider
- [x] Initial copy of a calendar's events
- [x] Scheduled incremental refresh
- [x] Recurring events, exceptions, time zones and all-day events stored correctly
- [x] Detect a revoked connection and prompt to reconnect
- [x] Disconnect, including deletion of copies
- [x] Trial against a real Google account (the owner connected a real account on 2026-12-11 and reported it working; the automated tests use a stand-in Google server)

## 4. Sharing

- [x] Share a calendar to a household as read or read-and-write
- [x] Separate shares per household for users in several
- [x] Tag a shared calendar to a profile
- [x] Change or remove a share (the household's access ends at once; there is one copy per calendar, kept for its owner until they disconnect)
- [x] Shares enforced on every read and write (one access check, `CalendarAccess`, which the event reading and editing of milestone 5 must go through)

## 5. Calendar and personal view

- [x] Calendar widget with day, week, month and agenda displays
- [x] Combined display of several calendars
- [x] Same event in several calendars shown once
- [x] Colour by profile or by calendar, with filtering
- [x] Create an event with target calendar picker
- [x] Edit and delete an event, written to Google first
- [x] Recurring events: edit "this event" and "all events"
- [x] Conflict handling when the event changed at Google
- [x] Read-only events shown as read-only
- [x] Personal view with calendar selection from own and household-shared calendars
- [x] View stored as configuration: layout, theme, calendars
- [x] One theme, built from named design values
- [x] Layouts for phone, tablet and desktop

## 6. Family view and kiosk

- [x] Family view with calendar selection by owner and maintainers
- [x] Household default calendar for new events
- [x] Kiosk layout, touch-first
- [x] Create a kiosk link as read-only or read-and-write
- [x] Device pairing from the link
- [x] List, approve and revoke links and paired devices
- [x] Effective permission as the lower of link and share
- [x] Changes appear on the kiosk without refresh
- [x] Offline display, indicator and automatic reconnect

## 7. Kiosk identity and PIN

- [x] "Who are you?" profile picker
- [x] Edits require an acting profile
- [x] Inactivity timeout, active-profile indicator and switch control
- [x] Set and change a PIN, from a full login only
- [x] PIN attempt limit and lockout cleared by full login
- [x] Per-user opt-in for unlock on kiosks
- [x] Unlock tier: unshared calendars viewable and editable on a paired device
- [x] Shorter timeout, indicator and "lock now" while unlocked
- [x] Unlock blocked from connections, sharing, credentials and household management
- [x] Touch-friendly event entry with pickers and presets

## 8. Hardening and release

- [x] Audit log for edits through shares and on kiosks (shown on the Activity page)
- [x] Review that no role can read unshared data (see [security-review.md](security-review.md); enforced by automated tests)
- [x] Review of link, session and PIN handling (see [security-review.md](security-review.md); five findings fixed)
- [x] Image published as `viescloud/hearth`, tagged with version and `latest` (by the Gitea build workflow, confirmed working by the owner; not rebuilt here since milestone 0)
- [x] Docker Compose template file with optional PostgreSQL, volume, health check and documented environment variables
- [x] Kubernetes manifests, including secrets for the encryption key
- [x] Backup and restore procedure for the database ([backup-and-restore.md](backup-and-restore.md); the commands were run against a real PostgreSQL)
- [x] Raspberry Pi kiosk setup guide ([kiosk-raspberry-pi.md](kiosk-raspberry-pi.md); written, not yet tried on real hardware)
- [x] Instance admin guide: installation, Google setup, first run ([admin-guide.md](admin-guide.md))
- [ ] Trial with the real family on the real kiosk
