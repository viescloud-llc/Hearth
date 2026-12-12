# Hearth V1 specification

Status: implemented as written, 2026-12-11, except the trial with the real family. The points in section 14 were never explicitly confirmed and were built as proposed. See the checklist for what is verified and how.

Progress is tracked in [v1-todo.md](v1-todo.md).

## 1. Purpose

Hearth is a self-hosted "everything" application for families. People connect their external services to Hearth and choose what to share with their household. A shared screen in the home (a Raspberry Pi with a touchscreen, running the web frontend in kiosk mode) shows the household's combined view.

V1 delivers one feature on that foundation: a combined calendar that reads from and writes to Google Calendar.

## 2. Scope

### In V1

- First-run setup wizard and instance administration
- Local user accounts
- Households with owner, maintainer and member roles
- Household profiles, including people with no login
- Connecting Google accounts and sharing individual calendars to households
- Personal view and family view, each showing a combined calendar
- Viewing, creating, editing and deleting events
- Kiosk access by share link, device pairing, "who are you?" and PIN unlock
- One theme and one layout per screen class

### Not in V1

- Nextcloud calendar and Nextcloud file storage
- OpenID Connect login (planned with Authentik as the tested provider)
- Additional themes and layout templates
- Widgets other than the calendar
- Instant change notifications from Google (V1 polls)
- Assigning individual events to a person
- "Busy only" sharing

The V1 design must leave room for all of these without rework. Section 12 lists what that means in practice.

## 3. Terms

| Term | Meaning |
| --- | --- |
| Instance | One running installation of Hearth |
| Instance admin | A user with the additional right to manage the instance |
| User | A login account on the instance, independent of any household |
| Household | A group of people sharing a family view |
| Profile | A person as they appear in one household; may or may not be linked to a user |
| Connection | A link from a user or a household to one external account |
| Calendar | One calendar inside a connection |
| Share | Permission for a household to read, or read and write, one calendar |
| View | A stored screen configuration: layout, theme and which calendars to show |
| Kiosk link | A maintainer-created link that pairs a device to a household's family view |
| Acting profile | The profile currently identified on a kiosk through "who are you?" |

## 4. Architecture

- **Backend:** Java with Spring Boot, built as one service with internal modules: instance, identity, household, connection, calendar, view and kiosk.
- **Frontend:** Angular single-page application.
- **Database:** PostgreSQL, with versioned schema migrations.
- **Network:** nginx reverse proxy in front, providing HTTPS. Frontend and API are served from the same origin.
- **API:** the backend publishes an API description, and the Angular client is generated from it so the two sides cannot drift apart.
- **Packaging:** one container image, `viescloud/hearth`, holding both backend and frontend. See section 15.

Hearth never becomes the source of truth for calendar data. Google stays authoritative; Hearth keeps a synced copy.

## 5. Instance

### First run

When the instance has no users, opening the UI shows a setup wizard. The wizard creates the first user, who becomes the instance admin. Completing the wizard requires a one-time setup code printed in the server log, so that a stranger reaching a fresh public instance cannot claim it.

### Instance admin

The instance admin is an ordinary user with one extra role. There may be several instance admins, and never fewer than one. The role covers instance management only: it gives no access to anyone's unshared data or to households the admin does not belong to.

### Instance settings

| Setting | Purpose |
| --- | --- |
| Base URL | Authoritative public address, used for the Google sign-in return address and for links created by background work |
| Google OAuth client ID and secret | Credentials of the instance's own Google Cloud project |
| Local registration | On or off |

Setting up the Google Cloud project is described in [google-setup.md](google-setup.md).

The UI pre-fills the base URL from the address in use and warns when the two differ. Links are never built from an unvalidated request host.

The instance admin can also create local users directly and reset a user's password.

### Authentication

- Local accounts with username and password.
- Server-side sessions held in a cookie, so a session can be revoked immediately.
- Passwords stored with a modern slow hash.
- The login module is structured so OpenID Connect can be added later as a second way in, identifying people by the provider's unique ID.

## 6. Households, roles and profiles

### Households

- Any user can create a household and becomes its owner.
- A household has exactly one owner. Ownership can be transferred.
- The owner can appoint any number of maintainers.
- A user can belong to several households.

### Profiles

Every person in a household is a profile: display name, colour, avatar and optional PIN. A profile may be linked to a user account or stand alone, which covers young children and relatives who have no login. A standalone profile can be linked to a user later; nothing else about it changes.

Role is held on the profile. A standalone profile is always a member.

### Joining and leaving

- An owner or maintainer can find a user by exact username and add them directly. The user is notified.
- A user can find a household and request to join; an owner or maintainer accepts or declines.
- A household can opt out of being findable.
- When a person leaves or is removed, their shares to that household end and Hearth deletes the copies held for it.
- The owner cannot leave without first transferring ownership.

### Permissions

| Action | Owner | Maintainer | Member |
| --- | --- | --- | --- |
| See the family view and shared calendars | Yes | Yes | Yes |
| Share own calendars to the household | Yes | Yes | Yes |
| Add or remove members, accept join requests | Yes | Yes | No |
| Create and edit standalone profiles | Yes | Yes | No |
| Manage household-owned connections | Yes | Yes | No |
| Configure the family view | Yes | Yes | No |
| Create, revoke and approve kiosk links and devices | Yes | Yes | No |
| Appoint or remove maintainers | Yes | No | No |
| Transfer ownership, delete the household | Yes | No | No |
| See another person's unshared data | No | No | No |

## 7. Connections and sharing

This is the central pattern of Hearth, and it is built once so later integrations reuse it.

- A **connection** belongs to a user or to a household. A user can have any number of connections. A household-owned connection is managed by the owner and maintainers and outlives any individual member.
- Connecting a Google account lists its **calendars**.
- The connection's owner creates a **share** per calendar and per household, with permission read or read-and-write. Calendars that are not shared stay private.
- A share can tag the calendar to a profile, for example a school calendar to a child, which drives colour and filtering.
- Removing a share or a connection deletes Hearth's copy of the affected data.
- Credentials for connections are encrypted in the database, with the key supplied by the deployment.

Edits made through a share are sent to Google with the connection owner's credentials, so Google records them as the owner's. Hearth keeps its own audit log of which profile and device made each change.

## 8. Calendar

### Synchronisation

- Each connected calendar is copied into PostgreSQL and refreshed incrementally on a schedule of a few minutes, and on demand after an edit.
- Views read only from the copy, so the kiosk stays fast and keeps displaying during a Google outage.
- A connection that Google has revoked is marked as needing attention and its owner is prompted to reconnect.

### Editing

- Create, edit and delete go to Google first; the copy is updated when Google confirms.
- If the event changed at Google in the meantime, the edit is rejected and the user sees the current version.
- Creating an event requires choosing a target calendar from those the person can write to. A household can set a default.
- Recurring events: V1 displays them fully and supports editing "this event" and "all events". "This and following events" is deferred.
- Events the person cannot write to are visibly read-only.

### Combined display

- A view merges all its selected calendars into one calendar.
- When the same event appears in several calendars because several members were invited, it is shown once with all of those people.
- Colour is by profile or by calendar, with tap-to-filter.
- Day, week, month and agenda displays.

## 9. Views

A view is stored configuration: a layout template, a theme and the list of calendars to show.

- **Personal view:** belongs to a user. The user chooses which calendars appear, from their own calendars and from those shared to their households.
- **Family view:** belongs to a household. Owner and maintainers choose which calendars appear, from those shared to that household.

V1 ships one theme and one layout for each screen class (kiosk, tablet, phone, desktop). Themes are sets of named design values and layouts are predefined templates, so more can be added without touching the widgets.

## 10. Kiosk

### Link and pairing

- An owner or maintainer creates a kiosk link for the family view and sets it to read-only or read-and-write.
- Opening the link pairs the device: the link is exchanged for a device session and cannot be reused to pair another device without approval.
- Links and paired devices are listed in the household settings and can be revoked individually.
- What the kiosk can do with a calendar is the lower of the link's permission and the calendar's share permission.

### Who are you?

- Viewing needs no identification.
- Any edit requires an acting profile, chosen from a picker of the household's profiles.
- The acting profile is dismissed after a period of inactivity. The screen always shows who is active, with a control to switch or sign out.

### PIN unlock

Identification has two tiers.

| Tier | Requires | Allows |
| --- | --- | --- |
| Attribution | Picking a profile; PIN if the profile has one | Editing calendars shared to the household with write permission |
| Unlock | PIN, opt-in by the user, a paired device | Also viewing and editing that person's unshared calendars |

Safeguards for unlock:

- Each user opts in; it is off by default.
- It works only on a paired device.
- PINs are four to eight digits, stored hashed, and separate from the account password.
- A few wrong attempts lock the PIN until the user signs in fully.
- The unlocked state has a shorter idle timeout than attribution, a visible indicator and a "lock now" control.
- Unlock never reaches connections, sharing settings, password or PIN changes, or household management.

### Kiosk behaviour

- Touch-first: large targets, nothing that depends on hover, and event entry through pickers and presets to minimise typing.
- Changes appear without a manual refresh.
- On losing the connection the kiosk keeps showing its last data, indicates that it is offline and reconnects by itself.

## 11. Security and privacy

- Private by default: nothing is visible to a household until its owner shares it.
- No role, including instance admin, can read another person's unshared data.
- Connection credentials are encrypted at rest.
- Kiosk links and PINs are stored hashed; links are revocable.
- Attempt limits on login and PIN entry.
- Audit log for edits made through shares and on kiosks.
- nginx passes forwarded headers and the backend trusts them only from the proxy.

## 12. Room for later versions

- Calendar access sits behind a provider boundary, so a Nextcloud provider can be added beside Google.
- Connections, calendars and shares are modelled generically as connection, resource and share, so files can reuse them.
- Views reference widgets by type, so new widgets slot into existing layouts.
- Login is structured to accept OpenID Connect alongside local accounts.
- Every household-scoped record carries the household's ID.

## 13. Data outline

| Record | Holds |
| --- | --- |
| Instance setting | Base URL, Google credentials, registration policy |
| User | Login, password hash, instance admin flag |
| Household | Name, discoverability, default calendar |
| Profile | Household, optional user, role, name, colour, avatar, PIN hash, unlock opt-in |
| Join request | User, household, state |
| Connection | Owner (user or household), provider, encrypted credentials, state |
| Calendar | Connection, provider's ID, name, provider access level, sync position |
| Share | Calendar, household, permission, optional tagged profile |
| Event | Copy of one event, including recurrence data and provider version |
| View | Owner (user or household), layout, theme |
| View calendar | Which calendars a view shows |
| Kiosk link | Household, view, hashed token, permission, state |
| Kiosk device | Paired device session, link, last seen |
| Audit entry | Who, which device, what changed, when |

## 14. Points to confirm

These were proposed during design and not explicitly agreed. They are written into this document as if decided; say so if any should change.

1. Google remains the source of truth and Hearth keeps a synced copy (sections 4 and 8).
2. Server-side sessions with cookies (section 5).
3. A setup code from the server log protects the first-run wizard (section 5).
4. Users are found by exact username, and households can opt out of being findable (section 6).
5. The PIN belongs to the profile, so a person in two households has a PIN in each (section 6).
6. Any kiosk edit requires an acting profile; there are no anonymous edits (section 10).
7. Recurring events: "this and following" editing is deferred (section 8).
8. V1 polls Google every few minutes; instant notifications come later (section 8).
9. Tagging applies to whole calendars, not individual events (section 7).

## 15. Packaging and deployment

- **One image:** `viescloud/hearth` contains both the backend and the frontend, so a deployment runs a single container beside PostgreSQL.
- **One Dockerfile:** a multi-stage build compiles the Angular application, compiles the Spring Boot application with the Angular output bundled as its static files, and produces a slim runtime image containing only the Java runtime and the application.
- **Serving:** the backend serves the frontend and the API from the same port. Unknown non-API paths return the frontend's entry page so that deep links and the kiosk link work after a reload.
- **Configuration:** everything deployment-specific is supplied through environment variables: database address and credentials, the encryption key for connection credentials, and an optional initial base URL. Nothing is baked into the image.
- **Docker Compose template:** the repository ships a template compose file with the Hearth service, an optional PostgreSQL service for people who do not already run one, a persistent volume for the database, a health check and commented environment variables.
- **Kubernetes:** manifests use the same image and the same environment variables, with secrets for the database password and the encryption key.
- **Versioning:** images are tagged with the release version and `latest`.
