---
name: instance-and-auth
description: Hearth instance-level setup — first-run wizard, instance admin role, OIDC via Authentik, local registration controls
metadata:
  type: project
---

Decided by the user on 2026-12-11.

- **First run:** when the application starts with no users and someone opens the UI, a special wizard creates the first user account. That account is the instance admin.
- **Instance admin:** a normal user with all ordinary user functions, plus a role granting permission to manage the instance.
- **OIDC:** the instance admin can hook up OIDC with Authentik (the user wrote "OCID"); then anyone can log in through it.
- **Local registration:** the instance admin can turn local user registration on or off, and can create local users directly.

**My advice (not yet confirmed)**
- First-run race: on a publicly reachable instance, whoever opens the UI first becomes admin. Require a one-time setup code printed in the server log (or supplied as a deployment setting) to complete the wizard.
- Implement OIDC as generic OpenID Connect (Spring Security supports it), with Authentik as the tested provider, not Authentik-specific code.
- Identify OIDC users by issuer + subject, never by email match alone; offer explicit linking of an existing local account to an OIDC identity.
- Setting for whether a first OIDC login auto-creates a Hearth account.
- Always keep a local login for the instance admin as a fallback if Authentik is down or misconfigured.
- Allow more than one instance admin, but never fewer than one.
- Instance admin manages the instance, not people's data: no access to unshared calendars or to households they are not in.
- Instance-level settings so far: base URL, Google OAuth client ID/secret, OIDC provider, registration policy.

Related: [[decisions]], [[households-and-roles]].
