---
name: v1-spec-and-checklist
description: Where the Hearth V1 specification and TODO checklist live, what V1 scope was agreed, and which spec points are still unconfirmed
metadata:
  type: project
---

On 2026-12-11 the user asked for a V1 specification document and a V1 TODO feature checklist to track what needs to be done. Both were written (documents only, no code, not committed):

- `docs/v1-spec.md` — the specification
- `docs/v1-todo.md` — milestone checklist with tick boxes, in build order

**How to apply:** treat the spec as the current source of truth for the design; the memory notes hold the history and reasoning. When work starts, tick items in the checklist as they are built and verified, and keep the spec in step with any changed decision.

**Agreed by the user on 2026-12-11**
- PIN unlock safeguards, including pairing the kiosk as a trusted device (see [[households-and-roles]]).
- V1 scope: local accounts, first-run wizard, households and roles, profiles, Google connect and share, personal and family views, kiosk with PIN. OIDC/Authentik and multiple themes/layouts are deferred, along with Nextcloud.
- Views: showing calendars shared by others is optional; the UI lets the user choose which calendars appear in a view.

**Still unconfirmed:** section 14 of the spec lists nine points I proposed that the user never explicitly agreed (source of truth and sync, cookie sessions, setup code, exact-username search, PIN per profile, no anonymous kiosk edits, deferring "this and following" recurrence edits, polling, calendar-level tagging). Get these confirmed before implementation.

Consult-only mode ended on 2026-12-11; see [[notes-location-and-consult-mode]] and [[implementation-progress]].
