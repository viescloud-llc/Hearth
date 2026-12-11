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
- [ ] Trial against a real Google account (everything above is verified against a stand-in Google server only)

## 4. Sharing

- [ ] Share a calendar to a household as read or read-and-write
- [ ] Separate shares per household for users in several
- [ ] Tag a shared calendar to a profile
- [ ] Change or remove a share, including deletion of copies
- [ ] Shares enforced on every read and write

## 5. Calendar and personal view

- [ ] Calendar widget with day, week, month and agenda displays
- [ ] Combined display of several calendars
- [ ] Same event in several calendars shown once
- [ ] Colour by profile or by calendar, with filtering
- [ ] Create an event with target calendar picker
- [ ] Edit and delete an event, written to Google first
- [ ] Recurring events: edit "this event" and "all events"
- [ ] Conflict handling when the event changed at Google
- [ ] Read-only events shown as read-only
- [ ] Personal view with calendar selection from own and household-shared calendars
- [ ] View stored as configuration: layout, theme, calendars
- [ ] One theme, built from named design values
- [ ] Layouts for phone, tablet and desktop

## 6. Family view and kiosk

- [ ] Family view with calendar selection by owner and maintainers
- [ ] Household default calendar for new events
- [ ] Kiosk layout, touch-first
- [ ] Create a kiosk link as read-only or read-and-write
- [ ] Device pairing from the link
- [ ] List, approve and revoke links and paired devices
- [ ] Effective permission as the lower of link and share
- [ ] Changes appear on the kiosk without refresh
- [ ] Offline display, indicator and automatic reconnect

## 7. Kiosk identity and PIN

- [ ] "Who are you?" profile picker
- [ ] Edits require an acting profile
- [ ] Inactivity timeout, active-profile indicator and switch control
- [ ] Set and change a PIN, from a full login only
- [ ] PIN attempt limit and lockout cleared by full login
- [ ] Per-user opt-in for unlock on kiosks
- [ ] Unlock tier: unshared calendars viewable and editable on a paired device
- [ ] Shorter timeout, indicator and "lock now" while unlocked
- [ ] Unlock blocked from connections, sharing, credentials and household management
- [ ] Touch-friendly event entry with pickers and presets

## 8. Hardening and release

- [ ] Audit log for edits through shares and on kiosks
- [ ] Review that no role can read unshared data
- [ ] Review of link, session and PIN handling
- [ ] Image published as `viescloud/hearth`, tagged with version and `latest`
- [ ] Docker Compose template file with optional PostgreSQL, volume, health check and documented environment variables
- [ ] Kubernetes manifests, including secrets for the encryption key
- [ ] Backup and restore procedure for the database
- [ ] Raspberry Pi kiosk setup guide
- [ ] Instance admin guide: installation, Google setup, first run
- [ ] Trial with the real family on the real kiosk
