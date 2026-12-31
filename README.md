<p align="center">
  <img src="docs/images/readme-hero.png" alt="Slate TV — Gallery-First Android TV Launcher" width="100%" />
</p>

# Slate TV

**Slate TV** (`com.stasisstate.slatetv`) is an ultra-minimal, gallery-first Android TV launcher built by Stasis State. It pairs full-bleed photo backdrops, a quiet clock and caption overlay, reorderable rows of pinned apps sorted by category, and an idle gallery mode with built-in photo, live-TV and Home Assistant connectors—all inside one lightweight Android TV app with zero companion APKs required.

Slate TV is completely free and open source—with zero ads, zero paywalls, and zero locked features. Optional consumable tips (`$1`, `$3`, `$5`, `$10`, `$20`) are available in Settings when installed from Google Play and unlock nothing.

---

## Screenshots

| Full-Bleed Gallery Home | Optional Home Shelf (On Now + Guide) |
| :---: | :---: |
| ![Gallery Home](app/src/main/play/listings/en-US/graphics/tv-screenshots/1.png) | ![Home Shelf](app/src/main/play/listings/en-US/graphics/tv-screenshots/2.png) |

| All Apps Grid | Settings Drawer |
| :---: | :---: |
| ![All Apps](app/src/main/play/listings/en-US/graphics/tv-screenshots/3.png) | ![Settings Drawer](app/src/main/play/listings/en-US/graphics/tv-screenshots/4.png) |

---

## Built-In Connectors

Slate TV ships as a **single self-contained APK / App Bundle**—no companion APKs, no Binder IPC, and no sideloading required. Connectors run in-process as isolated Gradle library modules:

| Module | Role |
| :--- | :--- |
| **`:app`** | Core Android TV launcher host (`com.stasisstate.slatetv`) bundling built-in Ambient Slate, Local Photos, and the in-process connectors |
| **`:connector-immich`** | In-process photo-server background connector (mDNS discovery, direct sign-in with automatic `:2283`/scheme detection, firewall-friendly QR phone pairing via an Immich shared album, TOFU SHA-256 TLS pinning) |
| **`:connector-livetv`** | In-process Live TV & EPG guide shelf connector. Channels come only from Android TV System Live Channels via `READ_TV_LISTINGS` (no sign-in). Also hosts App Channels, which shows installed apps' home-screen rows; Jellyfin rows appear there with no Jellyfin sign-in |
| **`:connector-homeassistant`** | In-process Home Assistant connector: home-screen light/switch/scene controls and doorbell alerts with a live camera card and D-pad quick replies (long-lived access token, WebSocket live updates) |
| **`:plugin-api`** | Clean Kotlin interfaces (`BackgroundPlugin`, `ShelfPlugin`) shared by the built-in connectors |

---

## Engineered for Fast Wake Recovery & Low Overhead

1. **No Accessibility Service Polling:** Registers cleanly as a standard Android TV `HOME` activity (`singleTask`, `stateNotNeeded`) without background accessibility hooks competing with the system launcher.
2. **HDMI-CEC & HDR Wake Hardening:** Handles display configuration changes (`colorMode`, `screenSize`, `smallestScreenSize`, `screenLayout`, `orientation`, `uiMode`, `density`) in place so HDMI-CEC wakes and SDR/HDR mode handshakes do not recreate the Activity or flash black.
3. **Zero `SurfaceView` / Video Wallpapers:** Uses hardware-accelerated double-buffered `ImageView` crossfades over an opaque `#0A0D12` window background, releasing outgoing drawables cleanly after transitions.
4. **Instant Disk Hydration & Wake Backoff:** Persists the last displayed photo per plugin in an atomic bounded LRU disk cache (`<= 48 MB`, 16 MB streaming cap, panorama pixel ceiling) and recovers smoothly on wake via `onLinkPropertiesChanged` + bounded backoff retries.
5. **Hardened Network Boundaries:** Trust-on-first-use (TOFU) SHA-256 certificate pinning (zero trust-all `X509TrustManager`), Android Keystore AES-256-GCM secret encryption, origin-bound redirect header stripping, HTTP 303 body-header stripping, and strict launch URI allowlists.

---

## Remote Control Shortcuts

| Key | Action |
| :--- | :--- |
| **D-Pad Left / Right** | Navigate apps within a category row, Home Shelf cards, header actions, and the `Next` photo pill |
| **OK / Center** | Launch app, open shelf item or guide, or trigger focused action |
| **Hold OK** or **Menu** | Context menu (**Move / Reorder** continuous D-Pad sliding, Pin/Unpin, Category, Hide, App Info) |
| **D-Pad Up / Down** (in the rows) | Move between category rows; rows that don't fit scroll into view |
| **D-Pad Up** (from the top row) | Focuses the Home Shelf if visible → **Up** again moves to shelf header (`Full Guide` / `Next Shelf`) → **Up** again reaches the Settings gear (top right) → **Up** from the gear enters distraction-free Gallery Mode |
| **D-Pad Down** (from the bottom row) | Opens **All Apps** (also with no apps on Home); holding Down stops at the bottom row |
| **D-Pad Up** (from the top row of All Apps) or **Back** | Returns to where you were |
| **D-Pad Down** (from the gear) | Returns to where you came from |
| **D-Pad Down** (from Shelf) | Moves from shelf header → shelf cards → app rows |
| **Any Key** (in Gallery Mode) | Restores dock & HUD immediately |
| **Media Next** / **Channel Up** | Skips immediately to the next background photo |

**Category rows.** An app's row comes from your own choice, then a built-in list of common TV apps, then its public Google Play page (fetched once and cached; this sends the package name to Google; turn it off in Settings → Google Play Category Lookup), then what the app declares, else **Other**.

---

## Building from Source

Requires JDK 17+ (builds natively on JDK 27) and Android SDK (API 37). Optional release signing reads untracked `keystore.properties`; debug builds require no credentials.

```bash
# Run all unit tests across all modules
./gradlew testDebugUnitTest

# Build Debug APK
./gradlew :app:assembleDebug

# Build minified Release APK / Signed App Bundle
./gradlew :app:assembleRelease
./gradlew :app:bundleRelease
```

---

## Documentation & Links

- [Slate TV Product Page](https://stasisstate.com/slatetv.html)
- [Slate TV Privacy Policy](https://stasisstate.com/slatetv-privacy.html)
- [Android TV Setup Guide](docs/SETUP.md)
- [Google Play Release & Signing Guides](docs/play/publishing.md)
