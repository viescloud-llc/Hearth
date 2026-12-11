---
name: decisions
description: Decisions the user has made for Hearth (stack, auth, base URL, kiosk, frontend flexibility)
metadata:
  type: project
---

Decided by the user on 2026-12-10.

- **Backend:** Java with Spring Boot.
- **Frontend:** Angular.
- **Kiosk:** most likely a touchscreen.
- **Network:** Hearth sits behind an nginx reverse proxy, which provides HTTPS.
- **Base URL:** an admin setting where the maintainer enters the domain, so share links are accurate; and/or dynamic detection from the URL currently being used.
- **Authentication:** Hearth has its own authentication system (not Nextcloud login).
- **Nextcloud:** users connect their own Nextcloud account for file storage/sharing, for themselves or for the household.
- **Flexible frontend:** flexible in everything (theme, screen sizes, widgets, ...), but themes and screen configurations are predefined templates, not free-form, so they are coherent and can be richer.
- **Google accounts:** one per family member; sharing to the household is opt-in, read and/or write. See [[core-concept-connect-and-share]].

Decided by the user on 2026-12-11:

- **V1 provider scope:** Google Calendar only. Nextcloud (calendar and files) moves to a later version. This removes the CalDAV client risk from V1; keep the provider adapter boundary so Nextcloud slots in later.
- **Multiple connections:** a user can connect as many calendar accounts as they want, from multiple providers, and share as many as they want to the household. (I read this as: within each account they choose which calendars to share; asked the user to confirm.)
- **Household-owned connections:** allowed.
- **Accounts, roles, joining, kiosk identification:** see [[households-and-roles]].

Packaging, decided by the user on 2026-12-11:

- **Single Dockerfile** holding both backend and frontend, for easy deployment.
- **Docker image name:** `viescloud/hearth`.
- **A Docker Compose template file** is wanted in the repo.
- My approach, written into section 15 of `docs/v1-spec.md` (not explicitly confirmed): multi-stage build, Spring Boot serves the Angular build as static files on one port with fallback to the entry page for deep links; all configuration via environment variables; compose template includes an optional PostgreSQL service since the user already runs one.

Advice specific to Google-only V1 (not yet confirmed): one Google Cloud OAuth project per Hearth instance, client ID/secret entered in instance settings; must be in production status so logins do not expire weekly; start with periodic incremental sync, add Google push notifications later (possible since the instance has public HTTPS).

**My advice on the 2026-12-10 decisions (not yet confirmed):**
- Base URL: keep the configured value as the authoritative one, because Google OAuth requires an exact pre-registered redirect address and background jobs have no request to read a domain from. Use detection only to pre-fill the setting and to warn on mismatch. For share links shown in the UI, the browser's own origin is the simplest reliable source. Do not build links from an unvalidated Host header; nginx must pass forwarded headers and Spring must be set to trust them.
- Auth: server-side sessions with cookies (same origin behind nginx) rather than JWT in the browser; first-run setup creates the first maintainer; members join by maintainer invite, no open registration; maintainer can reset a member's password (no email dependency).
- Touch kiosk: touch-first design (large targets, no hover) and low-typing flows, since an on-screen keyboard in a Pi browser kiosk is awkward.
- Java libraries: official Google Calendar Java client; ical4j for iCalendar and recurrence; CalDAV likely needs a thin client of our own on top of an HTTP client plus ical4j, because Java CalDAV client libraries are old. Flyway for schema migrations; Spring Security; Spring Modulith is an option to enforce module boundaries.
- Angular: a widget registry of standalone components; themes as design tokens (CSS custom properties); layout templates predefined per screen class (kiosk landscape/portrait, tablet, phone).

Supersedes the TypeScript stack suggestion in [[architecture-recommendations]].
