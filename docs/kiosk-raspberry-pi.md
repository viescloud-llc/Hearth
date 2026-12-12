# Setting up a Raspberry Pi as a Hearth kiosk

For whoever sets up the shared screen. This turns a Raspberry Pi with a touchscreen into a screen that shows a household's family calendar as soon as it is switched on.

These steps are written for Raspberry Pi OS (64-bit, with desktop) on a Pi 4 or 5. They have not been tried on real hardware as part of building Hearth, so treat the exact file locations as the part most likely to need adjusting for your OS release.

## What you need

- A Raspberry Pi 4 or 5 with a touchscreen, on the same network as (or able to reach) your Hearth address.
- A Hearth household you own or maintain.
- A keyboard for the setup itself.

## 1. Prepare the Pi

1. Install Raspberry Pi OS (64-bit) with desktop using Raspberry Pi Imager, and complete the first-boot setup.
2. Update it:

   ```sh
   sudo apt update && sudo apt full-upgrade -y
   ```

3. In `sudo raspi-config`:
   - **System Options → Boot / Auto Login**: choose desktop with automatic login.
   - **Display Options → Screen Blanking**: turn it off, so the calendar stays visible.
   - **Localisation Options**: set your time zone. The kiosk shows times in the Pi's own time zone.

## 2. Pair the screen once, by hand

1. In Hearth, signed in as the household's owner or a maintainer, open the household and under **Kiosk screens** create a link. Choose "View and change the calendar" if people should be able to add events at the screen.
2. Hearth shows the link's address once. On the Pi, open Chromium and go to that address.
3. The screen pairs and shows the calendar. The address changes to `/kiosk`; the link itself is no longer needed on this screen.

The pairing is kept in Chromium's profile on the Pi. If you ever clear the browser's data, pair again with a new link.

If the screen says "Waiting for approval", the link had already been used by another screen: approve this one under **Kiosk screens** in Hearth.

## 3. Start the calendar automatically

Create a start-up entry that opens Chromium full-screen on the kiosk page. With the default desktop (labwc) on current Raspberry Pi OS:

```sh
mkdir -p ~/.config/labwc
cat >> ~/.config/labwc/autostart <<'AUTOSTART'
chromium --kiosk --noerrdialogs --disable-infobars --disable-session-crashed-bubble \
  --check-for-update-interval=31536000 --touch-events=enabled \
  https://hearth.example.org/kiosk &
AUTOSTART
```

Replace the address with your own. On older releases that use the LXDE desktop, put the same `chromium ...` line, prefixed with `@`, in `~/.config/lxsession/LXDE-pi/autostart` instead. On some releases the command is `chromium-browser`.

Reboot and check that the calendar appears without touching anything:

```sh
sudo reboot
```

## 4. Typing at the screen

Adding an event at the kiosk is designed to need as little typing as possible: the day, time and length are large buttons, and common titles are offered to tap. A title of your own still needs a keyboard. Install an on-screen one:

```sh
sudo apt install -y squeekboard
```

and enable it under **Raspberry Pi Configuration → Display → On-screen Keyboard**.

## How the screen behaves

- **Changes appear by themselves.** The screen keeps a connection open to Hearth and reloads when something changes.
- **If the network or server goes away**, the screen keeps showing the last calendar it had, says "Offline", and reconnects by itself.
- **"Who are you?"** Before anyone can change an event, they pick their profile, and enter its PIN if it has one. The screen forgets who they are after a few minutes without a touch.
- **A person's own calendars** appear only if they allowed it for their profile and enter their PIN with "Also show my own calendars"; they disappear again after two minutes without a touch, or with **Lock now**.

## If something goes wrong

| What you see | What to do |
| --- | --- |
| "This screen is not paired" | The pairing was revoked or the browser data was cleared. Create a new kiosk link and open it on the screen. |
| "Waiting for approval" | Approve the screen under **Kiosk screens** in the household. |
| "Offline" that does not go away | Check the Pi's network, and that the Hearth address opens from another device. |
| The screen goes black after a while | Screen blanking is still on; see step 1. |
| A PIN "has stopped working" | It was entered wrongly five times. Its owner signs in to Hearth with their password on any device, and the PIN works again. |
| To take a lost or replaced screen out of service | In the household, under **Kiosk screens**, remove that screen or revoke its link. |
