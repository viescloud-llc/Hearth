---
name: commit-only-when-asked
description: Never make a git commit in Hearth unless the user explicitly says to
metadata:
  type: feedback
---

On 2026-12-11 the user asked for a commit of the work so far and added: "don't commit anything unless I say so."

**Why:** the user wants to control what goes into the repository history. (Their stated rule; no further reason given.)

**How to apply:** each commit needs its own explicit request. One request to commit does not authorise later commits. After changing files, leave them uncommitted and say so. The same caution applies to pushing.
