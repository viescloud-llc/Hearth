---
name: core-concept-connect-and-share
description: The central pattern of Hearth — a member connects an external service and optionally shares it (read and/or write) to the household
metadata:
  type: project
---

The user stated on 2026-12-10 that this is "the main concept of our application": a user connects to a service (Google Calendar, Nextcloud calendar, Nextcloud files, more later) and can share it to the household if they want to. Each family member has their own Google account. When they connect a calendar they choose whether to share read and/or write to the household, and the household family view can then view/edit it.

Nextcloud is also meant for file storage/sharing, "either for themselves or the household".

**My proposed model for it (not yet confirmed by the user):**
- Connection: owned by a member (possibly also by the household itself), one provider, encrypted credentials.
- Resource: a thing inside a connection (one calendar, one folder).
- Share grant: resource → household, with permission none / read / write. Granularity is per resource, not per account, so a work calendar can stay private while a family calendar is shared.
- Built once as a generic mechanism, so every later integration reuses it instead of inventing its own sharing.

**Consequences I raised:**
- Delegated writes: an edit made on the family view is sent with the owning member's credentials, so the provider sees it as the owner's edit. Hearth needs its own audit trail of who/which device actually did it.
- The maintainer role manages the household but must not be able to read a member's unshared data.
- Disconnecting or unsharing must purge the cached copy.
- Effective permission on the kiosk = the lower of (share link permission, calendar share permission).
- New events created on the family view need a target calendar: pick among write-shared calendars, with a household default.
- Possible later addition: "busy only" sharing (shows a block without details).

**Confirmed 2026-12-11:** household-owned connections are allowed. A user can connect and share multiple calendar accounts; all of a user's calendars are combined into one big calendar for display in their personal view, and the same combining applies to the family calendar in the family view (everything shared to that household).

**My advice on the combined view (not yet confirmed):**
- Sharing is decided per household, since a user can be in several.
- The same event often exists in two members' calendars (both invited); detect by the event's shared identifier and show it once with both people.
- Colour by person or by calendar, with tap-to-filter toggles.
- Read-only events must look and behave as non-editable.

Related: [[project-vision]], [[decisions]], [[architecture-recommendations]].
