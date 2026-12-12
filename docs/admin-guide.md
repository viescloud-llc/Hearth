# Hearth instance admin guide

For whoever installs and runs a Hearth instance. It covers installation, the first run, connecting Google, and what to keep an eye on afterwards.

## What you need

- A machine that runs Docker, or a Kubernetes cluster.
- PostgreSQL 15 or newer (the Docker Compose template can run one for you).
- A domain name for Hearth and an HTTPS reverse proxy in front of it. Google sign-in requires HTTPS on a real domain.
- A Google account to create the Google Cloud project with.

## 1. Install

### Generate the encryption key

Hearth encrypts the Google credentials it stores. Generate the key once and keep it safe; see [backup-and-restore.md](backup-and-restore.md) for why it matters.

```sh
openssl rand -base64 32
```

### With Docker Compose

1. Copy [docker-compose.yml](../docker-compose.yml) from the repository.
2. Next to it, create a file named `.env`:

   ```
   HEARTH_ENCRYPTION_KEY=<the key you generated>
   HEARTH_DB_PASSWORD=<a database password of your choosing>
   ```

3. Start it:

   ```sh
   docker compose up -d
   ```

To use a PostgreSQL server you already run, delete the `postgres` service from the file as its comments describe, and point the `HEARTH_DB_*` variables at your server. Create an empty database for Hearth first; Hearth creates its own tables.

### With Kubernetes

[k8s/k8s-config.yaml](../k8s/k8s-config.yaml) holds a deployment, a service and a secret, with `{{ ... }}` placeholders that the repository's deploy workflow fills in from Gitea secrets and variables. Run one replica: the scheduled calendar refresh and the attempt limits assume a single instance.

### Settings

| Variable | Required | Purpose |
| --- | --- | --- |
| `HEARTH_ENCRYPTION_KEY` | Yes | Encrypts stored Google credentials. 32 random bytes in base64. |
| `HEARTH_DB_HOST`, `HEARTH_DB_PORT`, `HEARTH_DB_NAME`, `HEARTH_DB_USER`, `HEARTH_DB_PASSWORD` | Yes, unless the defaults fit | Where the database is. |
| `HEARTH_BASE_URL` | No | The public address, until you save one in the instance settings. |
| `HEARTH_SETUP_CODE` | No | The code the first-run wizard asks for. Generated and logged when not set. |
| `HEARTH_TRUSTED_PROXIES` | No | Which addresses Hearth believes forwarded headers from. Default: private and loopback ranges. |
| `HEARTH_SYNC_INTERVAL` | No | How often calendars are refreshed from Google. Default `PT5M`. |
| `HEARTH_PORT` | No | The port Hearth listens on. Default `8080`. |

### Reverse proxy

Put an HTTPS reverse proxy in front of port 8080. [deploy/nginx/hearth.conf](../deploy/nginx/hearth.conf) is a working nginx example. Three things matter:

- It must pass `X-Forwarded-Proto`, `X-Forwarded-Host` and `X-Forwarded-For`, overwriting whatever the client sent.
- It must not buffer responses and must allow long-lived connections; kiosk screens rely on one to hear about changes.
- Port 8080 itself should not be reachable from outside. Hearth believes forwarded headers only from the proxy's address range.

## 2. First run

1. Open Hearth's address. A fresh instance shows the setup wizard.
2. Find the setup code in the server log:

   ```sh
   docker compose logs hearth | grep -A2 "not set up yet"
   ```

   It exists so that a stranger who reaches a new instance first cannot claim it.
3. Enter the code and create your account. It becomes the instance admin.
4. You land on **Instance**. Check the **Base URL**: it must be the public HTTPS address people use, with nothing after the host name. Save.

## 3. Connect Google

Follow [google-setup.md](google-setup.md) to create the Google Cloud project, then paste the client ID and secret into **Instance**. After that every user can connect their own Google account on the **Connections** page.

## 4. Add people

- **Users** lists every account. Create accounts there, or switch on **Let anyone who can reach this instance create their own account** under **Instance** and switch it off again when everyone has registered.
- You can reset a user's password under **Users**; they are signed out everywhere.
- Grant another person the instance admin role so you are not the only one. Hearth always keeps at least one.

Households, sharing and kiosk screens are then up to the people themselves: anyone can create a household, and its owner and maintainers manage it. The instance admin role gives no access to anyone's calendars or to households the admin does not belong to.

## 5. Kiosk screens

A household's owner or maintainer creates a kiosk link under **Kiosk screens** in the household. To turn a Raspberry Pi into such a screen, see [kiosk-raspberry-pi.md](kiosk-raspberry-pi.md).

## Keeping it running

- **Health:** `GET /actuator/health` answers `{"status":"UP"}` when Hearth and its database are well. The image and the Compose template both use it as their health check.
- **Backups:** see [backup-and-restore.md](backup-and-restore.md). Back up the database and keep the encryption key.
- **Updates:** pull the new image and restart. Hearth upgrades its own database tables on start; take a backup first.
- **Logs:** a Google connection that stops working is logged and its owner is notified in Hearth; they fix it themselves with "Connect it again".

## If something goes wrong

| What you see | Likely cause |
| --- | --- |
| Hearth does not start: "HEARTH_ENCRYPTION_KEY must be set" | The key is missing or is not 32 bytes of base64. |
| Hearth does not start: connection to the database refused | The `HEARTH_DB_*` settings, or the database is not up yet. With Compose, Hearth is restarted until it is. |
| The instance settings warn that the address in use is not the base URL | You are reaching Hearth by another address than the saved one, or the proxy does not pass the forwarded headers. |
| Signing in works, but every change is refused | The proxy strips cookies or the `X-XSRF-TOKEN` header. |
| Google shows "redirect_uri_mismatch" | See the table in [google-setup.md](google-setup.md). |
| Kiosk screens show "Offline" although Hearth is up | The proxy buffers responses or cuts long-lived connections. |
| Someone is locked out after wrong passwords | Wait 15 minutes, or reset their password under **Users**. Restarting Hearth also clears the limit. |
