---
name: implementation-progress
description: Choices made while building Hearth that the spec does not record, and quirks of the development machine
metadata:
  type: project
---

Implementation started 2026-12-11 with milestone 0 (Foundation) of `docs/v1-todo.md`. The checklist is the record of what is done; this note holds only what it and the README do not say.

**My choices, not confirmed by the user**
- Java package and Maven group `com.viescloud.hearth` (guessed from the image name `viescloud/hearth` and the Gitea organisation `Viescloud-llc`).
- Maven rather than Gradle; Spring Boot 4.2.0, Java 21, Spring Modulith 2.2.0 for module boundaries, springdoc 3.2.1, Angular 22 (zoneless, Vitest), `ng-openapi-gen` for the Angular client.
- `api/openapi.json` is committed and a backend test fails when it drifts; the Angular client is generated from it and not committed. This avoids needing a running backend during the image build.
- Spring Security is not in the build yet; it arrives with milestone 1.
- `docker-compose.yml` (the deployment template, a milestone 8 item) already exists because it was needed to run the image; its milestone 8 box stays unticked until the encryption key variable and the rest are in.
- Workflows (2026-12-11, at the user's request): my own `ci.yml` was removed and replaced by three workflows modelled on `~/workspace/gitea/raphael/.gitea/workflows` (GitHub backup, Docker build with auto-versioning, Kubernetes deploy), all calling the shared `Viescloud-llc/workflows` repository. `k8s/k8s-config.yaml` is modelled on raphael's. Use raphael as the template for this kind of file in the user's projects. No workflow runs the tests; the Dockerfile builds with tests skipped.
- In the Kubernetes config I assumed secrets named `POSTGRES_IPV4`, `POSTGRES_PORT`, `POSTGRES_USERNAME`, `POSTGRES_PASSWORD` (by analogy with raphael's `MYSQL_*`) and a variable `HEARTH_LOAD_BALANCER_IP`; none confirmed to exist.

**Development machine quirks**
- The workspace is itself a container with the host's Docker socket. Ports published by containers are not on `localhost`; reach them through the Docker gateway address (Testcontainers picked `172.18.0.1`).
- Docker is slow here: a PostgreSQL test container takes 45–90 seconds to start, and an image build can exceed ten minutes.
- `start.spring.io` reports version IDs like `4.2.0.RELEASE`; the real Maven version is `4.2.0`.

Related: [[v1-spec-and-checklist]], [[open-questions]], [[commit-only-when-asked]].
