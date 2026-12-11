---
name: project-vision
description: What Hearth is, the V1 scope, the user/role model and the tech the user already has available
metadata:
  type: project
---

Stated by the user on 2026-12-10.

**Vision:** Hearth is a central "everything" application for the user's family. Web application with a separate frontend and backend server. The frontend should be "as flexible as possible".

**Primary display:** a dedicated Raspberry Pi with a big screen, running the frontend in kiosk mode.

**Available infrastructure (already running, ready to integrate):** PostgreSQL, Nextcloud, Docker, Kubernetes. Host is Unraid; source is in Gitea.

**V1 feature:** a calendar viewer/editor that connects to Google Calendar and Nextcloud Calendar, for both viewing and editing.

**People and views:**
- One household, multiple family members.
- Two roles: member and maintainer (admin).
- Each member has their own view.
- A maintainer can create a share link; anyone opening that link (mainly the family kiosk) gets a family view.

**Updates 2026-12-11:** V1 is Google Calendar only (Nextcloud deferred); the role model grew to owner/maintainer/member with multiple households possible — see [[households-and-roles]] and [[decisions]].

See [[architecture-recommendations]] for the advice given and [[open-questions]] for what is still undecided.
