---
name: architecture-recommendations
description: Claude's architecture advice for Hearth V1 (calendar sync model, auth, kiosk link, modularity) — proposals, not yet agreed by the user
metadata:
  type: project
---

Advice given on 2026-12-10 in response to [[project-vision]]. These are my recommendations; the user has not confirmed any of them yet. Update this note as they accept or reject each one.

**Shape**
- Modular monolith: one backend service with internal modules (identity/household, calendar, later chores/lists/etc.), one SPA frontend, existing PostgreSQL. No microservices.
- API-first backend, so the kiosk, personal views and any later client all use the same API.
- Ship as container image(s); Docker Compose for development, Kubernetes manifests for deployment.

**Calendar integration (the hard part of V1)**
- Hearth is not the source of truth. Google and Nextcloud stay authoritative.
- Sync-and-cache: keep a copy of events in PostgreSQL, refreshed incrementally (Google sync tokens; CalDAV sync-collection / ctag+etag). Kiosk reads only from the cache, so it is fast and survives provider outages.
- Edits are write-through: send to the provider first, update the cache on success, use etags for conflict detection.
- Provider adapter interface (Google adapter, CalDAV adapter) behind one internal event model. CalDAV adapter also covers other CalDAV servers later.
- Risk areas: recurring events (RRULE, exceptions, "this event vs all events" edits), time zones, all-day events. Use an established library; do not hand-write recurrence expansion.
- Google specifics: needs a Google Cloud OAuth project; if left in "testing" status refresh tokens expire after 7 days, so it must be set to production; redirect URI needs HTTPS on a real domain; push notifications need a publicly reachable endpoint, otherwise poll.
- Nextcloud specifics: CalDAV with a per-user app password is the simplest V1 path.
- Store provider credentials encrypted at rest, key supplied from a Kubernetes secret.

**Identity and roles**
- Schema carries household_id everywhere, even though one household is expected.
- Calendar connections belong to a member. Each calendar has a per-calendar setting for whether it appears on the family view (default off), so private calendars are not exposed on the kiosk by accident.

**Kiosk / share link**
- The link is a bearer credential: long random token, stored hashed, revocable, listed in the maintainer UI, scoped to one view.
- Read-only by default. If editing from the kiosk is wanted, make it an explicit permission on the link, with a "who is this?" member picker (optional PIN) so edits are attributed.
- Exchange the link for a device session cookie on first open so the token does not stay in the URL bar/history.
- Kiosk needs: live updates pushed from server (SSE is enough), auto-reconnect, showing cached data when offline, light rendering load for the Pi.

**"Flexible frontend"**
- Interpreted as: views are data, not code. A view = stored layout config (JSON) listing widgets and their settings. Personal view and family view are the same mechanism with different config and permissions.
- For V1 build only the calendar widget and a fixed layout, but keep the view-as-config seam. Do not build a drag-and-drop dashboard builder in V1.

**Stack**
- Superseded: I first suggested TypeScript end to end. The user chose Java/Spring Boot + Angular; see [[decisions]] for the stack and library notes.
- To recover shared types across the API: generate the Angular client from the backend's OpenAPI description.
