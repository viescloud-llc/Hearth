---
name: open-questions
description: Decisions still open for Hearth that were put to the user and not yet answered
metadata:
  type: project
---

All four question rounds (2026-12-10 and 2026-12-11) were answered; see [[decisions]], [[households-and-roles]], [[instance-and-auth]], [[core-concept-connect-and-share]] and [[v1-spec-and-checklist]].

Open as of 2026-12-11:

1. The nine "points to confirm" in section 14 of `docs/v1-spec.md`.
   The user started implementation on 2026-12-11 without answering them; milestone 0 does not depend on them, but milestones 1 onward do (setup code, cookie sessions, exact-username search, PIN per profile, and so on). Ask again before building those parts.

Open as of the end of the V1 build (2026-12-11):

3. Whether event editing behaves against real Google as it does against the stand-in (create, edit one occurrence, edit all, delete, conflict). The user has only reported that connecting works.
4. Whether the Raspberry Pi guide matches the user's hardware and OS release.
5. Whether the kiosk link's cap on unlocked calendars (a view-only screen stays view-only for a person's own calendars too) is what the user wants.

