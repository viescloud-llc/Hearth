---
name: households-and-roles
description: Hearth's account/household model — independent local users, multiple households, owner/maintainer/member roles, join flows, kiosk identification
metadata:
  type: project
---

Decided by the user on 2026-12-11. This replaces the simpler "one household, member + maintainer" picture in [[project-vision]].

**Accounts and households**
- Users are local accounts on the Hearth instance, existing independently of any household.
- Any user can create a household and automatically becomes its head of household (owner).
- Exactly one owner per household; the role is transferable.
- The owner can appoint multiple maintainers.
- Roles are therefore: owner, maintainer, member.

**Joining**
- An owner or maintainer can find a local user and add them directly.
- Or a local user can find a household and request to join; an owner/maintainer accepts.

**Household-owned connections**
- Confirmed: the household itself can own a connection (not only individual members). See [[core-concept-connect-and-share]].

**Kiosk identification**
- "Who are you?" picker with optional PIN.
- The identified user is dismissed automatically after a certain amount of time, so people are not asked on every action.
- The kiosk also allows switching user.

**My advice on this (not yet confirmed)**
- Two layers on the kiosk: the device session (from the share link) and a temporary "acting member" on top. Dismiss on inactivity, not a fixed clock; show who is active with a visible switch/sign-out control.
- PIN is separate from the account password, stored hashed, with attempt limiting.
- Recommended rule: kiosk identification is for attribution only and never reveals unshared data; private views need a real login.
- Model membership as a user↔household table with role, so a user could belong to more than one household even if the UI starts with one.
- Because nginx exposes the instance, account creation needs an instance-level policy (open / closed / invite) and probably an instance administrator distinct from household owners.
- User and household search: match on exact username rather than a browsable directory; let households opt out of being discoverable.
- When a member leaves or is removed: their shares to that household are revoked and the cached copies dropped. Owner cannot leave without transferring ownership.
- Children or relatives with no login may still need to appear on the family view (profiles without accounts) — raised as a question.

**Further decisions, 2026-12-11 (second message that day)**
- A user can belong to multiple households (confirmed).
- Kiosk PIN: the user wants "who are you?" + PIN to serve both attribution and unlocking that person's unshared items on the kiosk, so they can make quick changes without fetching a phone or laptop. They asked my opinion.
- Profiles without a login (young children, grandparents) are wanted. If that person later needs an account, the profile is assigned/connected to the newly added user.

**My opinion on PIN unlock (given 2026-12-11, awaiting the user's reaction)**
Agree, as a second tier with safeguards, because a short PIN on a shared screen is weak and the instance is internet-reachable:
- No PIN = attribution only. PIN = may also unlock private items.
- Opt-in per user.
- Only on a trusted kiosk device: the share link pairs a device once (or a maintainer approves it); a leaked link alone must not turn the PIN into the only barrier.
- Lockout after a few wrong attempts, cleared only by a full login. Allow 4–8 digits.
- Shorter idle timeout while unlocked than for plain attribution; visible indicator and a "lock now" control.
- Unlock covers viewing/editing that person's calendars only. Never connections, sharing settings, password/PIN changes or household management — those need a full login.

**My advice on profiles (not yet confirmed)**
- Make the profile the household-level identity for everyone: display name, colour, avatar, optional PIN. A membership is a profile that may or may not be linked to a user account. Linking later is then a single assignment.
- In V1, associate people with events by tagging a whole calendar to a profile (for example "School" → the child). Per-event assignment needs Hearth-side data that Google does not hold; defer it.
- Profile colour/avatar are per household, since a user can be in several.

Open items are in [[open-questions]].
