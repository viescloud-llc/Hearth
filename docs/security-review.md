# Hearth V1 security review

Carried out on 2026-12-11, at the end of the V1 build, against section 11 of the [specification](v1-spec.md). It covers the two review items of the [checklist](v1-todo.md): that no role can read unshared data, and the handling of links, sessions and PINs.

Each rule below names the automated test that enforces it, so a later change that breaks the rule fails the build. The review was done by the implementer, by reading the code and writing those tests; it is not an independent audit or a penetration test.

## 1. Nothing unshared can be read by any role

**Rule.** A calendar is visible to nobody but whoever manages its connection until it is shared with a household, and then only to that household's members.

**How it is built.** Every read and write of calendar data goes through one check, `CalendarAccess`. A caller that fails it is answered as if the calendar did not exist.

**What was checked.** With a member's unshared calendar holding a marker event, every read endpoint was requested as each role, and every response searched for the marker, the calendar's name, its ID and the account's address. Each role also asked for the calendar to be shown in their views first.

| Caller | Result | Test |
| --- | --- | --- |
| Instance admin, not in the household | Nothing visible; writes answered 404 | `AuditAndPrivacyTests.noRoleCanReadACalendarThatIsNotShared` |
| Household owner | Same | same |
| Maintainer | Same | same |
| Another member | Same | same |
| Kiosk, nobody identified | Nothing visible | `AuditAndPrivacyTests.noKioskCanReadACalendarThatIsNotSharedWhoeverIsIdentified` |
| Kiosk, owner identified without unlocking | Nothing visible | same |
| Kiosk, another person unlocked | Sees their own calendars only | same |

Related rules, each with its own test:

- Sharing for viewing exposes events but never the Google account's address or credentials (`sharingForViewingExposesEventsButNoCredentialsOrAccountDetails`).
- A household's own connection is private to its managers until shared (`SharingTests.aHouseholdsOwnConnectionIsSharedOnlyWithThatHousehold`).
- Leaving or being removed ends what that person shared (`SharingTests.leavingAHouseholdEndsWhatThatPersonSharedWithIt`).
- A kiosk reaches nothing of the API meant for signed-in users (`FamilyViewAndKioskTests.openingTheLinkPairsTheDeviceWhichThenNeedsNoSignIn`).

## 2. Kiosk links and paired devices

| Property | How | Test |
| --- | --- | --- |
| A link's secret is 256 random bits, shown once, stored only as a hash | `Kiosks` | `ownerAndMaintainersCreateKioskLinksAndTheSecretIsShownOnce` |
| Opening a link exchanges it for a device token in an HttpOnly cookie; the address is replaced so the secret does not stay in the address bar | `KioskController.pair`, `KioskPairPage` | `openingTheLinkPairsTheDeviceWhichThenNeedsNoSignIn` |
| A link pairs one device by itself; any further device waits for an owner or maintainer | `Kiosks.pair` | `aSecondDeviceUsingTheSameLinkWaitsForApproval` |
| Guessing links is limited per address | `AttemptLimiter` | `guessingLinksIsRefusedAndLimited` |
| Links and devices can be revoked individually, effective at once, open connections included | `Kiosks`, `KioskStream` | `devicesAndLinksCanBeRevoked`, `aRevokedKiosksConnectionIsClosedAndAWaitingOneIsToldWhenApproved` |
| A kiosk may change only what both its link and the share allow | `KioskIdentity.level` | `aKioskMayChangeOnlyWhatBothItsLinkAndTheShareAllow` |

## 3. Sessions

| Property | How | Test |
| --- | --- | --- |
| Sessions are held server-side and can be ended at once | Spring Session in PostgreSQL | `InstanceAndAuthTests.loginAndLogout` |
| The session cookie is HttpOnly, SameSite=Lax, and Secure when reached over HTTPS | cookie settings, trusted forwarded headers | `AuditAndPrivacyTests.cookiesAreProtectedAndResponsesCarryProtectiveHeaders` |
| Signing in issues a fresh session ID | `SignIn` | covered by `loginAndLogout` |
| Changing a password ends the person's other sessions; an admin reset ends all of them | `Users` | `changingOwnPasswordKeepsThisSessionAndEndsTheOthers`, `adminCreatesUsersAndResetsPasswords` |
| Every change needs the CSRF token | Spring Security | `changesWithoutTheCsrfTokenAreRefused` |
| Password guesses are limited per account and address | `AttemptLimiter` | `loginGuessesAreLimited` |
| Roles are read from the database on every request, so a change takes effect at once | `SecurityConfiguration` | `thereIsAlwaysAtLeastOneInstanceAdmin` |
| Forwarded headers are believed only from the proxy | Tomcat remote-address valve | `ForwardedHeadersTests` |

## 4. PINs and unlocking

| Property | How | Test |
| --- | --- | --- |
| A PIN is 4 to 8 digits, hashed, separate from the password, set only from a full login | `ProfilePins` | `aPinIsSetFromAFullLoginByItsOwnerOrByAManagerForSomeoneWithoutALogin` |
| Five wrong attempts lock it, on every screen, until its owner signs in fully or a new PIN is set | `ProfilePins.verify` | `wrongPinsLockItUntilItsOwnerSignsInFully` |
| Unlocking is off unless the person switched it on themselves | `ProfilePins.setKioskUnlock` | `unlockingOnKiosksIsEachPersonsOwnChoiceAndNeedsAPin` |
| Unlocking works only on a paired, approved device, and shows only that person's own calendars | `KioskIdentity` | `unlockingShowsAndEditsThatPersonsOwnCalendarsForAShorterTime`, `unlockingShowsOnlyThatPersonsOwnCalendarsAndRespectsAViewOnlyLink` |
| The unlocked state times out sooner than attribution, and can be locked at once | `KioskIdentity` | `unlockingShowsAndEditsThatPersonsOwnCalendarsForAShorterTime` |
| An unlocked kiosk still reaches no connections, sharing, credentials or household management | separate kiosk API | `anUnlockedKioskStillReachesNothingButTheCalendar` |
| There are no anonymous changes from a kiosk | `KioskController.editor` | `changesFromAKioskNeedSomeoneToSayWhoTheyAre` |

## 5. Stored secrets

- Google refresh tokens and the Google client secret are encrypted with AES-256-GCM under `HEARTH_ENCRYPTION_KEY`; Hearth refuses to start without a valid key (`SecretCipherTests`, `GoogleConnectionTests.connectingStoresTheAccountWithEncryptedCredentials`).
- Passwords and PINs are stored as bcrypt hashes; link and device tokens as SHA-256 hashes of 256 random bits.
- No API response contains a password, PIN, token or client secret.

## What the review found and fixed

1. **Wrong PIN attempts were not counted.** The count was written in the same database transaction as the request, which failed and rolled it back, so the lockout never triggered. The count now commits on its own.
2. **An unlocked kiosk kept showing a person's own calendars after they withdrew the permission or removed their PIN**, until the inactivity timeout. The permission is now checked on every request.
3. **Pages carried no referrer policy or content security policy.** A kiosk link has its secret in the address for a moment, so pages now send `Referrer-Policy: no-referrer`, and a content security policy that allows scripts only from Hearth itself.
4. **A dead network connection could go unnoticed by a kiosk**, which would then show a stale calendar without saying so. The server now sends a message every 15 seconds and the kiosk treats 40 seconds of silence as offline.
5. **The first sign-in after signing out was refused**, because signing out discards the CSRF token and the page did not fetch a new one.

## Known limits

These are accepted for V1 and worth knowing when operating an instance.

- **Attempt limits live in memory.** Restarting Hearth clears the limits on password, setup-code and kiosk-link guesses, and they are not shared between instances. PIN lockout is stored in the database and is not affected. Run a single instance.
- **A PIN is a weak secret by nature.** Its protection is the lockout and the requirement of a paired device, not its length. Anyone who can read a shared screen over someone's shoulder can learn it.
- **Whoever holds an unrevoked kiosk link can pair a device**, the first without approval. Hearth shows the link once; treat it like a password and revoke links that are no longer needed.
- **Deleting a household does not withdraw Hearth's access at Google** for connections the household owned; disconnecting them first does.
- **The instance operator can read everything.** Whoever controls the server has the database and the encryption key. The roles inside Hearth do not limit them.
- **Google credentials allow full calendar access** for each connected account, because V1 edits events. A stolen database is useless without the key; a stolen database and key together are not.
- **Google has not verified the app**, unless the operator completes that process; people see Google's warning page when connecting.
