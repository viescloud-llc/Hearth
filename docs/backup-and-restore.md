# Backing up and restoring Hearth

For whoever operates a Hearth instance.

## What to back up

Two things, and they are only useful together:

1. **The PostgreSQL database.** It holds accounts, households, profiles, sharing settings, views, kiosk pairings, the audit log, and the encrypted Google credentials.
2. **`HEARTH_ENCRYPTION_KEY`.** Without it the Google credentials in a restored database cannot be read.

Keep the key somewhere other than next to the database backups: the point of encrypting the credentials is that a copy of the database alone is not enough to use them.

Calendar events themselves do not need backing up. Hearth's copy is re-read from Google after a restore, and Google remains the source of truth.

## Back up

`pg_dump` takes a consistent snapshot while Hearth keeps running.

With the bundled database from `docker-compose.yml`:

```sh
docker compose exec -T postgres pg_dump -U hearth -d hearth --format=custom > hearth-$(date +%F).dump
```

With your own PostgreSQL server:

```sh
pg_dump -h <host> -U <user> -d hearth --format=custom > hearth-$(date +%F).dump
```

Run it on a schedule, keep several days of dumps, and copy them off the machine.

## Restore

1. Stop Hearth, so nothing writes while the database is replaced:

   ```sh
   docker compose stop hearth
   ```

2. Replace the database with an empty one and load the dump into it:

   ```sh
   docker compose exec -T postgres psql -U hearth -d postgres -c "drop database hearth" -c "create database hearth owner hearth"
   docker compose exec -T postgres pg_restore -U hearth -d hearth --no-owner --exit-on-error < hearth-2026-12-11.dump
   ```

   With your own server, run the same `psql` and `pg_restore` commands against it.

3. Start Hearth with the **same `HEARTH_ENCRYPTION_KEY`** the dump was made under:

   ```sh
   docker compose start hearth
   ```

On start Hearth applies any schema changes newer than the dump, then refreshes every connected calendar from Google within a few minutes.

## After a restore

| Situation | What happens | What to do |
| --- | --- | --- |
| Restored with the right key | Everything works. Events changed since the dump are re-read from Google. | Nothing. |
| Someone connected a Google account after the dump was taken | That connection is missing. | They connect again. |
| Someone disconnected or revoked access after the dump | The connection reappears but Google refuses it; Hearth marks it "Connect it again". | They reconnect or disconnect it. |
| The key is lost or different | Hearth starts, but every Google connection fails with "A stored secret could not be decrypted". | Each person disconnects and connects again; the instance admin re-enters the Google client secret. No calendar data is lost. |
| Kiosk screens | Screens paired before the dump keep working; screens paired after it show "This screen is not paired". | Open a kiosk link on those screens again. |
| Signed-in sessions | Sessions started after the dump are gone. | People sign in again. |

## Checking a backup

A backup that has never been restored is a hope, not a backup. Now and then, restore the latest dump into a scratch database and look at it:

```sh
docker run -d --name hearth-restore-check -e POSTGRES_PASSWORD=check postgres:17-alpine
docker exec -i hearth-restore-check psql -U postgres -c "create database hearth"
docker exec -i hearth-restore-check pg_restore -U postgres -d hearth --no-owner --exit-on-error < hearth-2026-12-11.dump
docker exec -i hearth-restore-check psql -U postgres -d hearth -c "select count(*) from app_user"
docker rm -f hearth-restore-check
```
