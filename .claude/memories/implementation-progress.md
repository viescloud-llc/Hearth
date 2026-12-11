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

**Google publishing (2026-12-11)**
- Google refuses to publish an app without a home page and a privacy policy address, and its branding review does not run scripts and rejects a home page behind a login. So `frontend/public/about.html` and `privacy.html` are plain static pages, and the backend serves any `<path>.html` file at `<path>` (so `/about`, `/privacy`). The user's instance is at `https://hearth.viescloud.com`.
- A logo exists at `frontend/public/logo.svg` (plus 120 and 512 pixel PNGs); not yet used as favicon or in the top bar. Uploading a logo to Google forces verification, so the guide says not to.
- I first told the user to leave the home page and privacy links empty; that was wrong.

**Development machine quirks**
- The workspace is itself a container with the host's Docker socket. Ports published by containers are not on `localhost`; reach them through the Docker gateway address (Testcontainers picked `172.18.0.1`).
- Docker is slow here: a PostgreSQL test container takes 45–90 seconds to start, and an image build can exceed ten minutes.
- `start.spring.io` reports version IDs like `4.2.0.RELEASE`; the real Maven version is `4.2.0`.

Related: [[v1-spec-and-checklist]], [[open-questions]], [[commit-only-when-asked]].
