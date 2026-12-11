# Hearth V1 fix checklist 1

Results of testing the deployment at `http://10.23.3.26` on 2026-12-11, written for whoever implements the fixes. Tick an item when it is fixed and verified against the deployment.

Related documents: [v1-spec.md](v1-spec.md), [v1-todo.md](v1-todo.md).

## Summary

The deployed build is the milestone 0 foundation only: version `0.1.0-SNAPSHOT`, one API operation (`GET /api/status`) and one placeholder page. What exists works. Nothing from milestones 1 to 8 is deployed, which matches the checklist in [v1-todo.md](v1-todo.md) (9 of 94 items ticked).

The instance admin account (`admin` / `admin`) was **not** created, because the first-run wizard and login do not exist yet. Section A covers this.

Ten fixes are listed: one blocker, three of high priority, four medium and two low.

## How it was tested

- Headless Chromium through Playwright, at desktop (1280×800), phone (390×844, touch) and kiosk (1920×1080, touch) sizes.
- Simulated failures of `/api/status`: connection aborted, and a 500 response.
- Direct HTTP requests for endpoints, headers, deep links, malformed paths and forwarded headers.
- Requests were sent from a machine on the private network, straight to the load balancer address, not through nginx.

Not tested: behaviour through the nginx proxy and HTTPS, the database beyond the application starting, the Raspberry Pi itself.

## A. Blocker

- [ ] **A1. Build milestone 1 so the instance admin can be created.**
  - Observed: `/setup` and `/login` return the placeholder page; `/api/setup` and `/api/auth/login` return 404. There is no way to create a user.
  - Expected: the first-run wizard from section 5 of the specification.
  - Before starting: the specification's section 14 has unconfirmed points that milestone 1 depends on (setup code from the server log, cookie sessions). Get them confirmed.
  - After deploying: create the instance admin with username `admin` and password `admin`, as the project owner requested. The wizard's setup code has to be read from the pod log. If a password strength rule is added, it must not make this impossible without the owner's agreement, and the owner should be told that `admin` / `admin` needs changing before the instance is reachable from the internet.

## B. High priority

- [ ] **B1. Forwarded headers are believed from any private address.**
  - Observed: `curl -H "X-Forwarded-Host: evil.example" -H "X-Forwarded-Proto: https" http://10.23.3.26/actuator` returns links starting `https://evil.example/`. The request came from an ordinary machine on the network, not from the proxy.
  - Cause: the default for `HEARTH_TRUSTED_PROXIES` in `backend/src/main/resources/application.yaml` covers every private range, and `k8s/k8s-config.yaml` leaves the variable commented out.
  - Why it matters: share links, the base URL pre-fill and the Google sign-in return address will all be derived from these headers.
  - Fix: set `HEARTH_TRUSTED_PROXIES` in the Kubernetes config to the address nginx's requests arrive from. Check what source address the pod sees, because the load balancer may replace it with a node address. Consider narrowing the built-in default to loopback so a missing setting fails safe.
  - Verify: the command above returns links with the real host.

- [ ] **B2. The service is reachable over plain HTTP, bypassing nginx.**
  - Observed: `http://10.23.3.26` answers directly; nothing listens on port 443 at that address.
  - Why it matters: logins and session cookies in milestone 1 must only travel over HTTPS, and Google sign-in needs an HTTPS address on a real domain.
  - Fix: decide whether the load balancer address should accept clients at all, or only nginx. Before milestone 1 is deployed, use the instance through its nginx HTTPS address and mark session cookies as secure.

- [ ] **B3. API errors come back as HTML to a browser.**
  - Observed: `curl -H "Accept: text/html" http://10.23.3.26/api/nope` returns Spring's "Whitelabel Error Page". The setting `server.error.whitelabel.enabled: false` in `application.yaml` has no effect. Malformed paths such as `/%2e%2e/x` return Tomcat's default HTML error page with status 400.
  - Expected: every error under `/api/` is JSON in one consistent shape, whatever the `Accept` header; no framework error pages anywhere.
  - Fix: add one error handler for the API and define the error shape in `api/openapi.json` so the Angular client gets a type for it.

## C. Medium priority

- [ ] **C1. Unknown addresses silently show the home page.**
  - Observed: `/setup`, `/kiosk/abc123` and `/API/status` all load the application and the browser address changes to `/`.
  - Cause: `{ path: '**', redirectTo: '' }` in `frontend/src/app/app.routes.ts`.
  - Why it matters: a mistyped or revoked kiosk link would look like a working home page.
  - Fix: add a "page not found" screen and route unknown paths to it, keeping the address.

- [ ] **C2. Static files are sent without caching instructions or compression.**
  - Observed: no `Cache-Control` header on any response; `main-XSYIGCKE.js` is sent as 236,439 bytes even when the request accepts gzip.
  - Why it matters: load time on the Raspberry Pi kiosk, on every reload.
  - Fix: long-lived, immutable caching for files with a content hash in the name; no caching for `index.html`; turn on response compression in the backend or confirm nginx does it.

- [ ] **C3. The displayed version is always `0.1.0-SNAPSHOT`.**
  - Observed: the page and `/api/status` report the version from `backend/pom.xml`, while `.gitea/workflows/docker-build-auto-version.yml` gives each image its own version tag.
  - Fix: pass the image version into the build so the running application reports the version it was published as.

- [ ] **C4. No automated tests run before an image is published.**
  - Observed: the Dockerfile builds with tests skipped and no workflow runs them.
  - Fix: run backend and frontend tests in a workflow on every push, and make the image build depend on it.

## D. Low priority

- [ ] **D1. The failure message is wrong for server errors, and there is no retry.**
  - Observed: when `/api/status` returns 500, the page says "The server cannot be reached." The page stays in that state until reloaded by hand.
  - Fix: distinguish "cannot be reached" from "the server reported a problem", and retry automatically. The kiosk needs automatic reconnection in any case (section 10 of the specification), so build it once and reuse it.

- [ ] **D2. Decide what stays public without signing in.**
  - Observed: `/api/openapi`, `/api/openapi.yaml`, `/actuator` and `/actuator/health` are readable by anyone. No security headers are sent (`X-Content-Type-Options`, frame protection, `Referrer-Policy`).
  - Fix: when Spring Security arrives in milestone 1, keep `/api/status` and the health probes public, decide whether the API description is public, and confirm the security headers are present.

## What passed

- The page loads with no console errors and no failed requests at all three screen sizes; first load took about 1.5 seconds, later loads about 0.6 seconds.
- No horizontal scrolling at phone width; the layout holds at kiosk size.
- The page reaches the backend through the generated client and shows the reported version.
- Deep links return the entry page from the server (`/setup`, `/a/b/c/d`), so a reload on a frontend route will work once routes exist.
- Unknown paths under `/api/` return a JSON 404 instead of the entry page; missing files such as `/nope.js` return 404.
- Wrong method on `/api/status` returns 405.
- Path traversal attempts are rejected with 400.
- Liveness and readiness probes answer `UP`. The application validates the database schema at start-up, so a running instance implies the database connection and first migration worked.
- Other actuator endpoints (`/actuator/env`, `/actuator/info`) are not exposed.
- Requests from another origin get no cross-origin permission headers.
- Conditional requests for static files return 304.
