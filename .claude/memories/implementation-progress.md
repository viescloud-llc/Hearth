---
name: implementation-progress
description: Choices made while building Hearth that the spec does not record, and quirks of the development machine
metadata:
  type: project
---

Implementation started 2026-12-11 with milestone 0 (Foundation) of `docs/v1-todo.md`. The checklist is the record of what is done; this note holds only what it and the README do not say.

**My choices, not confirmed by the user**
- Java package and Maven group `com.viescloud.hearth` (guessed from the image name `viescloud/hearth` and the Gitea organisation `Viescloud-llc`).
- Maven rather than Gradle; Spring Boot 4.2.0, Java 21, Spring Modulith 2.2.0 for module boundaries, springdoc 3.2.1, Angular 22 (zoneless, Vitest), `ng-openapi-gen` for the Angular client.
- `api/openapi.json` is committed and a backend test fails when it drifts; the Angular client is generated from it and not committed. This avoids needing a running backend during the image build.
- `docker-compose.yml` (the deployment template, a milestone 8 item) already exists because it was needed to run the image; its milestone 8 box stays unticked until the encryption key variable and the rest are in.
- Workflows (2026-12-11, at the user's request): my own `ci.yml` was removed and replaced by three workflows modelled on `~/workspace/gitea/raphael/.gitea/workflows` (GitHub backup, Docker build with auto-versioning, Kubernetes deploy), all calling the shared `Viescloud-llc/workflows` repository. `k8s/k8s-config.yaml` is modelled on raphael's. Use raphael as the template for this kind of file in the user's projects. No workflow runs the tests; the Dockerfile builds with tests skipped.
- Placeholders in `k8s/k8s-config.yaml` use the user's own style `{{ secrets.NAME }}` / `{{ vars.NAME }}` (they changed it from my bare `{{ NAME }}`); keep that style. `HEARTH_ENCRYPTION_KEY` was added to the config and deploy workflow on 2026-12-11 at the user's request. I originally assumed secrets named `POSTGRES_IPV4`, `POSTGRES_PORT`, `POSTGRES_USERNAME`, `POSTGRES_PASSWORD` (by analogy with raphael's `MYSQL_*`) and a variable `HEARTH_LOAD_BALANCER_IP`; none confirmed to exist.

**Milestones 1 and 2 (built 2026-12-11), choices the spec does not record**
- The user said "continue down the checklist" without answering the nine section 14 points, and said the Docker build and pipeline are confirmed working through the Gitea workflows. I proceeded on the spec as written; the checklist item for confirming section 14 is still unticked.
- Sessions are stored in PostgreSQL (Spring Session JDBC), cookie `HEARTH_SESSION`, 30 days idle. A session holds only the user ID; the instance admin role is read from the database on every request.
- CSRF uses Spring Security's single-page-application mode with Angular's built-in cookie-to-header support. Signing out discards the token, so the frontend re-reads `/api/status` after sign-out.
- Passwords: bcrypt through the delegating encoder, 8 to 72 characters. Usernames are stored lower-case.
- Attempt limits are in memory (5 failures per 15 minutes per account and address, 30 per address); fine for one replica only.
- Setup code: generated and logged at startup, or supplied as `HEARTH_SETUP_CODE`.
- The Google client secret is stored unencrypted in `instance_setting` for now and never returned by the API. Encrypt it when milestone 3 introduces the encryption key.
- Avatar is a short text (emoji or initials), not an uploaded image.
- Households are found by exact name, ignoring case. Notifications are a simple per-user list in the identity module.
- Only the owner can remove a maintainer; nobody but the person can edit a profile that has a login.
- `MembershipEnded` and `HouseholdDeleted` events are published for milestone 4 to hook share cleanup into.
- Browser checks: drive the real app with `playwright-core` and the Chromium already cached in `~/.cache/ms-playwright`; wait about 300 ms after a page appears before filling inputs, or the values are lost (Angular wires inputs up a frame later).

**Milestone 3 (built 2026-12-11), choices the spec does not record**
- The user confirmed the connection flow and chose full read-and-write calendar access (scope `https://www.googleapis.com/auth/calendar`, plus `openid email` for the account label).
- Google is called over plain HTTP with Spring's `RestClient`, not Google's Java client library, so tests can point the endpoint addresses (`hearth.google.*`) at `FakeGoogle`, a stand-in server in the test sources. Nothing has run against real Google yet; the checklist has an open item for that trial.
- `HEARTH_ENCRYPTION_KEY` is required at startup (AES-256-GCM, values prefixed `v1:`). It encrypts refresh tokens and the Google client secret; a plain client secret saved earlier is encrypted at startup.
- Redirect address: `<base URL>/api/connections/google/callback`, built from the saved base URL only.
- All calendars of a connected account are copied, except ones the account can only see as free/busy. Repeating events are stored as Google holds them (rules on the master, exceptions as separate rows, cancelled occurrences kept); expanding them into occurrences is milestone 5 work.
- Disconnecting revokes the token at Google (best effort) and deletes the copies by database cascade. Deleting a household removes its connections by cascade without revoking at Google.
- A connection Google rejects is marked `NEEDS_ATTENTION`, its copies are kept, and reconnecting the same Google account for the same owner restores the same connection row.
- The instance admin guide for Google is `docs/google-setup.md`; On 2026-12-11 the user's screenshot showed the console is organised as Google Auth Platform with pages Branding, Audience, Clients, Data Access; the guide was rewritten to those names, but the remaining steps are still unchecked against the real console.

**Milestone 4 (built 2026-12-11), choices the spec does not record**
- The user said the real Google connection "is working, I think" after publishing their Google app; nothing more detailed was reported.
- Shares are generic (`share` table and `Shares` service in the connection module, keyed by an opaque resource ID); the calendar module supplies the calendar-specific rules and API.
- A person's own connection can be shared with any household they belong to; a household's connection only with that household. Even a household's own calendars are private to its managers until shared.
- A calendar the connected account can only read at Google cannot be shared for changing.
- There is one copy per calendar, not one per household, so removing a share deletes nothing; it only ends the household's access. Copies go when the connection is removed.
- `CalendarAccess.levelFor / requireRead / requireWrite` is the single access check. Milestone 5's event endpoints must call it; managing a connection gives full access to its calendars.

**Google publishing (2026-12-11)**
- Google refuses to publish an app without a home page and a privacy policy address, and its branding review does not run scripts and rejects a home page behind a login. So `frontend/public/about.html` and `privacy.html` are plain static pages, and the backend serves any `<path>.html` file at `<path>` (so `/about`, `/privacy`). The user's instance is at `https://hearth.viescloud.com`.
- A logo exists at `frontend/public/logo.svg` (plus 120 and 512 pixel PNGs); not yet used as favicon or in the top bar. Uploading a logo to Google forces verification, so the guide says not to.
- I first told the user to leave the home page and privacy links empty; that was wrong.

**Development machine quirks**
- The workspace is itself a container with the host's Docker socket. Ports published by containers are not on `localhost`; reach them through the Docker gateway address (Testcontainers picked `172.18.0.1`).
- Docker is slow here: a PostgreSQL test container takes 45–90 seconds to start, and an image build can exceed ten minutes.
- `start.spring.io` reports version IDs like `4.2.0.RELEASE`; the real Maven version is `4.2.0`.

Related: [[v1-spec-and-checklist]], [[open-questions]], [[commit-only-when-asked]].

**Milestone 5 (built 2026-12-11), choices the spec does not record**
- On 2026-12-11 the user asked for all remaining checklist items to be implemented one by one, each tested, taking as long as needed.
- Recurrence rules are expanded with `org.dmfs:lib-recur`, in the event's own time zone. An occurrence that exists only through the rules has the ID `<repeating event ID>_<start as yyyyMMdd'T'HHmmss'Z' or yyyyMMdd>`, which is also how Google addresses it.
- The same event in several calendars is merged by its iCalendar UID plus start; edits go through a copy the viewer may change.
- "All events" edits are entered on one occurrence; the server moves the series' first occurrence by the same amount. Changing a series' rule after creation is not offered; new events can repeat daily, weekly, monthly or yearly.
- Before any edit the server refreshes that calendar and compares the version the person saw; Google's own If-Match check backs this up. A conflict returns 409 `event-changed`.
- The calendar screen is hand-built (no calendar library): `frontend/src/app/calendar/` holds pure date/layout logic, the widget, the event dialog and a board that takes a `ViewSource`, so the family view and kiosk reuse it.
- Dates and times are formatted with the browser's own locale through the `when` pipe, not Angular's locale.
- Demo mode: `./mvnw spring-boot:test-run` runs Hearth against the stand-in Google with sample calendars; it needs the frontend built first and serves it from `frontend/dist` via `hearth.frontend.location`.
- Server error messages for calls that return no content arrive as text; `problemOf` in `core/problem.ts` handles both forms.

**Milestone 6 (built 2026-12-11), choices the spec does not record**
- The family view shows every calendar shared with the household unless an owner or maintainer switches one off; its event permissions follow the share, the same for every member. The default calendar for new events is stored on the view (personal views have one too).
- Kiosk link: `/k/<token>`; the token and each device's cookie token (`HEARTH_KIOSK`, HttpOnly, path `/api/kiosk`) are 256 random bits stored as SHA-256. The first device of a link is approved automatically, later ones wait for an owner or maintainer.
- Kiosks are told to reload over server-sent events at `/api/kiosk/stream` (messages carry no data). The server sends a ping every 15 seconds; the kiosk treats 40 seconds of silence as offline and reconnects, because a vanished network can leave the connection open forever. This was found in the browser check.
- The kiosk page has no application bar; `/kiosk` and `/k/...` are public routes.

**Milestone 7 (built 2026-12-11), choices the spec does not record**
- PIN: 4 to 8 digits per profile, bcrypt, five wrong attempts lock it until its owner signs in with their password (any full sign-in publishes `UserSignedIn`) or a new PIN is set. People set their own; owner and maintainers set those of profiles without a login. Wrong attempts are counted in their own transaction, because the failing request rolls back; a test found that they were otherwise not counted at all.
- Kiosk identification lives on the device row and ends after inactivity: 5 minutes for attribution, 2 minutes while unlocked (`hearth.kiosk.attribution-timeout`, `hearth.kiosk.unlock-timeout`). Only touches extend it; reloads do not.
- Unlock adds the identified person's own calendars (those shown in their personal view), nothing shared with them by other households. A view-only kiosk link stays view-only even for unlocked calendars: the link's permission caps everything. That cap on private calendars is my reading of the spec, not something the user stated.
- Kiosk edits go through `/api/kiosk/calendars/...` and always carry the acting profile; there is no anonymous edit.
- Touch entry in the event dialog (kiosk only): day, hour, minute and length buttons, and title suggestions taken from the most frequent titles on screen.

**Milestone 8 (built 2026-12-11), and where V1 stands**
- Every checklist item is ticked except two that are the user's: confirming section 14 of the spec, and the trial with the real family on the real kiosk.
- Audit log: `audit_entry` table, filled from `EventEdited`; only changes by someone other than the calendar's manager, or made on a kiosk, are recorded. Shown on the Activity page to whoever manages the connection, and (kiosk changes) to the household's managers.
- Security review: `docs/security-review.md`, backed by `AuditAndPrivacyTests`. It fixed five things (PIN attempts not counted, unlock outliving its permission, missing referrer and content security policies, kiosks not noticing a dead connection, first sign-in after sign-out refused).
- The content security policy forbids inline scripts, so the Angular build has critical-CSS inlining switched off in `angular.json`. Keep it off.
- Guides written: `docs/admin-guide.md`, `docs/backup-and-restore.md` (commands verified against a real PostgreSQL), `docs/kiosk-raspberry-pi.md` (not tried on hardware).
- Not verified anywhere: the Docker image build since milestone 0 (the user said the Gitea workflow handles it), the Raspberry Pi steps, and anything against real Google beyond the user's own report that connecting works. Event editing in particular has only run against the stand-in.
- Final test counts: 120 backend, 71 frontend, plus browser runs for milestones 5 to 8 in demo mode.
