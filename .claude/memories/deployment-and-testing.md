---
name: deployment-and-testing
description: Where Hearth is deployed, how to browser-test it from the workspace, and the fix-checklist document convention
metadata:
  type: reference
---

**Deployment:** the user's Hearth instance runs at `http://10.23.3.26` (Kubernetes load balancer address, plain HTTP, reached directly, not through nginx). First given on 2026-12-11.

**Browser testing from this workspace:** no browser is on the PATH, but Playwright works headless:
- `playwright-core` is in the npx cache under `~/.npm/_npx/*/node_modules/playwright-core` (1.62.1 on 2026-12-11); `require` it by absolute path from a script in the scratchpad.
- Browsers are in `~/.cache/ms-playwright` (Chromium and Firefox).
- Do not run `find /` to locate things here; it takes minutes.

**Fix checklists:** on 2026-12-11 the user asked for test findings to go into `docs/v1-fix-checklist-1.md` "so that implementer can implement the fix". Convention: numbered files `docs/v1-fix-checklist-N.md`, tick boxes, each item with observed / expected / fix / verify. Written for an implementer who was not in the conversation.

**State on 2026-12-11:** the deployed build was milestone 0 only (`0.1.0-SNAPSHOT`, only `GET /api/status`). The user asked me to create the instance admin with username `admin` and password `admin`; this was not possible because the first-run wizard does not exist yet. It is recorded as item A1 in the fix checklist and still owed once milestone 1 is deployed. The setup code will need to come from the pod log, which I could not read from the workspace.

Related: [[implementation-progress]], [[v1-spec-and-checklist]], [[commit-only-when-asked]].
