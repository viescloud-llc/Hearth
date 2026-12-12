# Hearth

A self-hosted "everything" application for families. People connect their external services and choose what to share with their household; a shared screen at home shows the household's combined view. V1 delivers a combined Google Calendar.

- Specification: [docs/v1-spec.md](docs/v1-spec.md)
- Progress: [docs/v1-todo.md](docs/v1-todo.md)

Guides:

- [Installing and running an instance](docs/admin-guide.md)
- [Setting up Google](docs/google-setup.md)
- [Setting up a Raspberry Pi as a kiosk](docs/kiosk-raspberry-pi.md)
- [Backing up and restoring](docs/backup-and-restore.md)
- [Security review](docs/security-review.md)

## Layout

| Path | Contents |
| --- | --- |
| `backend/` | Spring Boot service (Java 21, Maven). One module per package under `com.viescloud.hearth`. |
| `frontend/` | Angular application. |
| `api/openapi.json` | API description published by the backend. The Angular client is generated from it. |
| `Dockerfile` | Builds frontend and backend into the single image `viescloud/hearth`. |
| `docker-compose.yml` | Template for running Hearth. |
| `docker-compose.dev.yml` | PostgreSQL for development. |
| `deploy/nginx/` | Example reverse proxy configuration. |
| `k8s/` | Kubernetes deployment, service and secret, with `{{ ... }}` placeholders filled in by the deploy workflow. |
| `.gitea/workflows/` | Image build with automatic versioning, Kubernetes deployment, and backup to GitHub. |

## Development

Requirements: Java 21, Node 24, Docker.

```sh
docker compose -f docker-compose.dev.yml up -d   # PostgreSQL on localhost:5432
export HEARTH_ENCRYPTION_KEY=...                 # once: openssl rand -base64 32, then keep using the same value
cd backend && ./mvnw spring-boot:run             # API on http://localhost:8080
cd frontend && npm install && npm start          # UI on http://localhost:4200, /api proxied to the backend
```

### Trying it without a Google project

```sh
cd frontend && npm run build
cd backend && ./mvnw spring-boot:test-run        # http://localhost:8080
```

This starts Hearth with a throwaway database and a stand-in for Google that holds sample calendars. Complete the setup wizard (the code is in the log), enter any client ID and secret in the instance settings, and "Connect a Google account" succeeds at once as `demo@example.org`.

### Tests

```sh
cd backend && ./mvnw verify                      # starts its own PostgreSQL through Docker
cd frontend && npm test -- --watch=false
```

To run the backend tests against an existing database instead, set `HEARTH_TEST_EXTERNAL_DB=true` and the `HEARTH_DB_*` variables.

### Changing the API

The backend tests fail when `api/openapi.json` no longer matches the code. After an intended change, refresh the file and commit it:

```sh
cd backend && ./mvnw test -Dhearth.openapi.update=true
```

The frontend regenerates its client (`frontend/src/app/api`, not committed) from that file before every start, build and test.

### Module boundaries

Each package directly under `com.viescloud.hearth` is a module. Other modules may use only the types in a module's top-level package; anything in a sub-package is internal. `ModularityTests` enforces this.

## Running the image

```sh
docker build -t viescloud/hearth .
docker compose up -d
```

| Variable | Default | Purpose |
| --- | --- | --- |
| `HEARTH_DB_HOST` | `localhost` | PostgreSQL host |
| `HEARTH_DB_PORT` | `5432` | PostgreSQL port |
| `HEARTH_DB_NAME` | `hearth` | Database name |
| `HEARTH_DB_USER` | `hearth` | Database user |
| `HEARTH_DB_PASSWORD` | `hearth` | Database password |
| `HEARTH_PORT` | `8080` | Port Hearth listens on |
| `HEARTH_ENCRYPTION_KEY` | none, required | Encrypts stored Google tokens and the Google client secret. 32 random bytes in base64 (`openssl rand -base64 32`). Set once and keep |
| `HEARTH_SYNC_INTERVAL` | `PT5M` | How often connected calendars are refreshed |
| `HEARTH_SETUP_CODE` | generated and logged | One-time code the first-run wizard asks for |
| `HEARTH_BASE_URL` | none | Initial public address, until an instance admin saves one |
| `HEARTH_TRUSTED_PROXIES` | private and loopback ranges | Regular expression of proxy addresses whose `X-Forwarded-*` headers are believed |

On first start Hearth has no users: open the web page and complete the setup wizard, using the setup code printed in the server log (or the one you set). The account it creates is the instance admin.

Connecting Google accounts needs a one-time setup by the instance admin: see [docs/google-setup.md](docs/google-setup.md).

Hearth expects an HTTPS reverse proxy in front of it; see [deploy/nginx/hearth.conf](deploy/nginx/hearth.conf). Health is reported at `/actuator/health`.
