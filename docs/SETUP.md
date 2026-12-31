# Android TV Setup Guide

Slate TV (`com.stasisstate.slatetv`) is a single APK. Every connector is built in, so you don't need any companion apps.

To make Slate TV the Home screen, follow [stasisstate.com/slatetv-setup.html](https://stasisstate.com/slatetv-setup.html). It has steps for each TV and computer, scripts that run them, and how to undo.

---

## 1. Install

Install from Google Play, or sideload over ADB.

### Enable ADB debugging

1. **Unlock Developer options.** Open **Settings → System → About** (on SHIELD and older Android TVs: **Settings → Device Preferences → About**). Select **Build** (labelled **Android TV OS build** on Google TV) 7 times.
2. **Turn on debugging.** In **Settings → System → Developer options**, turn on **USB debugging**, then one of:
   - **Wireless debugging** (Google TV and other newer TVs; Google lists Android 13 or later for TVs). Open it, then select **Pair device with pairing code**. Note the IP, port and code it shows.
   - **Network debugging** (SHIELD and older Android TV). The TV listens on port `5555`.
3. **Connect.** Accept the **Allow debugging?** prompt on the TV.
   ```bash
   # Wireless debugging: pair once, then connect to the port on the Wireless debugging screen (not the pairing port)
   adb pair <TV_IP>:<PAIRING_PORT> <CODE>
   adb connect <TV_IP>:<PORT>

   # Network debugging
   adb connect <TV_IP>:5555
   ```

On Google TV, Wireless debugging turns off when the TV restarts. Turn it back on to reconnect.

### Install the APK

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk

# Optional: Live Channels guide access, if the TV never shows the permission prompt
adb shell pm grant com.stasisstate.slatetv android.permission.READ_TV_LISTINGS
```

---

## 2. Set Slate TV as the Home launcher

On first launch, if Slate TV isn't already your Home app, a welcome screen offers these steps once. Reopen it from **Slate TV Settings → APPS & SYSTEM → Home Setup Guide**.

1. Open **Slate TV Settings → APPS & SYSTEM → Default Home Launcher → Set Slate TV as Default Home**. Pick **Slate TV** and select **Set as default**, then press **Home** to check.
2. If you used an Accessibility-based launcher before, turn off its service in **Settings → Device Preferences → Accessibility**.
3. If Home still opens the stock launcher, set Slate TV as Home over ADB, then check which app handles Home:
   ```bash
   adb shell cmd package set-home-activity --user current com.stasisstate.slatetv/.ui.HomeActivity
   adb shell cmd package resolve-activity --brief --user current --query-flags 65536 -a android.intent.action.MAIN -c android.intent.category.HOME
   ```
4. **Android TV and NVIDIA SHIELD:** if the old home screen still opens or the check reports `com.google.android.tvlauncher`, turn off Android TV Home:
   ```bash
   adb shell pm disable-user --user current com.google.android.tvlauncher
   # Undo
   adb shell pm enable --user current com.google.android.tvlauncher
   ```

> **Google TV (Chromecast and others):** Google TV ignores the preferred Home setting. Turning off `com.google.android.apps.tv.launcherx` makes Home open Google's setup-recovery screen instead of Slate TV. **Do not turn off `com.google.android.tungsten.setupwraith`.** Doing that took a Chromecast HD offline. Undo with `adb shell pm enable --user current <package>`.

---

## 3. Configure

Everything is in **Slate TV Settings**:

| Feature | Where | Notes |
| --- | --- | --- |
| **Background** | **BACKGROUND SOURCE** | Ambient Slate, Local Photos, Slate Collection, or Immich Photos. |
| **Live TV & Guide** | **HOME SHELVES → Configure Live TV & Guide** | Uses the TV's System Live Channels guide and needs `READ_TV_LISTINGS`. Jellyfin rows appear through App Channels when the Jellyfin app is installed. The shelf hides when it has nothing to show. |
| **Google Calendar** | **DISPLAY & GALLERY → Show Google Calendar Events** | Off by default. Shows up to 3 events from the next 7 days, from the one Google account synced on the TV. It stays hidden if the TV has more than one account. Events are visible to anyone who can see the screen. |
| **Home Assistant** | **SMART HOME → Home Assistant** | See [section 4](#4-home-assistant). |

### Immich Photos

Open **BACKGROUND SOURCE → Configure Immich Photos**. Slate TV can find servers on your network and pins each server's TLS certificate the first time it connects.

- **Email & password:** enter the server address, such as `192.168.1.20`. Slate TV finds the scheme and port (default `2283`) and creates a read-only "Slate TV" API key. It doesn't store your password.
- **Phone QR pairing** (Immich v1.137+, one album): the TV shows a QR code and a code like `slate-k7m4q9xa`. In Immich on your phone, open an album, select **Share → Create link**, set **Custom URL** to that code, and create the link. The TV picks it up within seconds. Only the TV makes connections, so this works behind strict firewalls.

---

## 4. Home Assistant

1. **Pick the server.** In **SMART HOME → Home Assistant**, select a **Found: …** server, or select **Server address** and type it (for example `http://homeassistant.local:8123`).
2. **Sign in.** Select **Sign in** and enter your Home Assistant username, password and two-factor code if you use one. Slate TV creates a long-lived token named `Slate TV (<device name>)`, encrypts it and sends it only to that server. Changing the address clears it. Your password isn't stored. This needs the **Home Assistant Local** login. If your server only offers SSO, use **ADVANCED → Paste an access token** or [configure over ADB](#configure-over-adb).
3. **Home controls (optional).** Under **Choose home controls**, pick up to 12 lights, switches, fans, covers, input booleans, scenes or scripts. They appear in a row above your apps. Press **Up** to reach them and **OK** to toggle or run one. Hold **OK** on a dimmable light to set its brightness.
4. **Doorbells.** Select **Add doorbell**, pick the entity that fires on a ring (binary sensor, `event.*` or button), and optionally a camera. When someone rings, a card with the live camera feed appears. Press **Left/Right** to choose a reply, **OK** to send it, or **Back** to dismiss it.
5. **Quick replies.** Each reply fires a `slatetv_quick_reply` event with `message`, `doorbell`, `camera` and `source`, and can also run a script, scene or button. Scripts get the same fields as variables, for example `{{ message }}`. Firing the event needs an admin token. Running a script works with any token.

### Configure over ADB

Create a long-lived token (**Profile → Security**), save it in `token.txt`, connect adb to the TV and run:

```bash
adb shell am broadcast -a com.stasisstate.slatetv.action.HA_CONFIGURE \
  -n com.stasisstate.slatetv/com.stasisstate.slatetv.connector.homeassistant.HaAdbConfigReceiver \
  --es url https://your-ha:8123 --es token "$(cat token.txt)"
```

`result=-1` means saved and connected. `2` is a bad `url` or `token`, `3` a rejected token, `4` an unreachable server, `5` another error. Only adb can send this broadcast; the receiver requires `android.permission.DUMP`. Android keeps recent broadcast extras, including the token, in `dumpsys activity broadcasts` for a while, readable only by adb and system apps. Repeated wrong tokens count as failed logins and can trip Home Assistant's IP ban.

**Alerts over other apps:** select **Show alerts over other apps** in the Home Assistant settings. If your TV doesn't have that screen, run:

```bash
adb shell appops set com.stasisstate.slatetv SYSTEM_ALERT_WINDOW allow
```

Without this access, alerts only appear while Slate TV is on screen. While alerts are on, a small background service keeps the connection alive. Some system screens, such as Settings, hide all overlays.
