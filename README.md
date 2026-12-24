<div align="center">
  <img src="composeApp/icons/stable/icon.png" width="112" alt="KIWI app icon">

  <h1>KIWI</h1>

  <p>
    <strong>A modern, plugin-powered music player for Android, iOS, and Desktop.</strong><br>
    Clean light &amp; dark design, dedicated Group Jam sync, local library playback, synced lyrics, and zero telemetry.
  </p>

  <p>
    <a href="https://github.com/Rishiworks07/Kiwi/releases"><strong>Download Releases</strong></a>
    &nbsp;&middot;&nbsp;
    <a href="https://github.com/Rishiworks07/Kiwi/issues">Report an Issue</a>
    &nbsp;&middot;&nbsp;
    <a href="PRIVACY_POLICY.md">Privacy Policy</a>
    &nbsp;&middot;&nbsp;
    <a href="LICENSE">AGPL-3.0</a>
  </p>
</div>

---

## Why KIWI?

KIWI brings a fresh, focused listening experience across mobile and desktop — combining extensible music plugins with refined UI design, reliable background playback, and its own real-time Group Jam infrastructure.

### What's built into KIWI
- **Redesigned KIWI UI & Theme System** — crisp light and dark modes with KIWI green accents, a custom JSON theme engine, and an animated Sun ↔ Crescent Moon theme switcher right in the header.
- **Custom Sonic Kiwi Turntable Identity** — unified adaptive Android icons, iOS dark/tinted icons, desktop icons, and notification artwork.
- **Dedicated Group Jam Infrastructure** — listen together in real time using KIWI's own Cloudflare Workers room server (`https://kiwi-jam-server.kiwimusic.workers.dev`), with automatic migration from legacy defaults and full support for self-hosted URLs in **Settings → Group Jam**.
- **Hardened Mobile Playback Reliability** — Android network wake lock, preserved playback state during queue updates, proper end-of-track transitions, and automatic retry/recovery on stream errors.
- **Non-Intrusive Update Banner** — checks GitHub Releases daily and shows a subtle banner on Home linking straight to the latest release (tap the banner to read release notes or ignore a version).
- **Decluttered First-Run & Settings** — streamlined onboarding and clean settings that hide optional integrations (Discord Rich Presence, donations) until configured.

### Core Features
- **Plugin-powered streaming** — bring your own metadata, playlists, and audio sources via community plugins.
- **Local library** — browse and manage on-device tracks, folders, albums, artists, and local playlists.
- **Audio controls** — 10-band ISO equalizer (with per-output profiles and saved presets), smart crossfade, silence trimming, and EBU R128 loudness normalization.
- **Time-synced lyrics** — synchronized lyrics across platforms.
- **Downloads & caching** — offline track downloads with embedded metadata tags.
- **Cross-platform** — Android, iOS, Linux, macOS, and Windows from one Compose Multiplatform codebase.
- **Privacy-first** — no ads, no analytics, no telemetry, and no account required by KIWI itself.

---

## Download & Updates

Download the latest build for your platform from **[GitHub Releases](https://github.com/Rishiworks07/Kiwi/releases)**.

- When a newer version is published, KIWI displays a compact **update banner** at the top of the Home screen.
- Tap **Update** to open the release page and install the latest build, or tap the banner itself to view release notes first.
- All Android release builds share a consistent signing key so updates install smoothly in place without losing your playlists or settings.

---

## Building from source

<details>
<summary><strong>Click to expand build instructions</strong></summary>

KIWI is built with **Compose Multiplatform**, **Kotlin**, and **Rust**.

### Prerequisites
- **JDK 21** (Gradle daemon JDK and GraalVM are handled automatically)
- **Rust** (`rustup` + `cargo`) for the native audio analysis library via [Gobley](https://gobley.dev)
- **Android SDK** (for Android builds)
- **Xcode + CocoaPods** on macOS (for iOS builds via `iosApp/iosApp.xcworkspace`)
- **[ComposeNativeWebview](https://github.com/kdroidFilter/ComposeNativeWebview)** published to Maven Local if not already cached
- **Linux runtime libraries (including VLC):**

  | Distro | Command |
  | --- | --- |
  | Debian / Ubuntu | `sudo apt-get install libvlc5 vlc-plugin-base libwebkit2gtk-4.1-0 libgtk-3-0 libasound2 libgl1 libxtst6 libxi6 libxrender1` |
  | Fedora | `sudo dnf install vlc-libs webkit2gtk4.1 gtk3 alsa-lib mesa-libGL libXtst libXi libXrender` ([RPM Fusion](https://rpmfusion.org/Configuration) for `vlc-libs`) |
  | Arch / CachyOS / Manjaro | `sudo pacman -S vlc webkit2gtk-4.1 gtk3 alsa-lib libglvnd libxtst libxi libxrender` |
  | openSUSE | `sudo zypper install libvlc5 libwebkit2gtk-4_1-0 libgtk-3-0 libasound2 Mesa-libGL1 libXtst6 libXi6 libXrender1` |

### Run in development

```bash
# Desktop (JVM)
./gradlew :composeApp:run

# Android debug APK (use assembleNightlyDebug for nightly channel)
./gradlew :composeApp:assembleStableDebug
```

### Android release signing

Add your release keystore details to `composeApp/local.properties` (never commit keystores or `local.properties`):

```properties
release.signing.storeFile=/absolute/path/to/kiwi-release.jks
release.signing.storePassword=YOUR_STORE_PASSWORD
release.signing.keyAlias=YOUR_KEY_ALIAS
release.signing.keyPassword=YOUR_KEY_PASSWORD
```

Then build the signed release APK or Play App Bundle:

```bash
./gradlew :composeApp:assembleStableRelease
./gradlew :composeApp:bundleStableRelease
```

### Desktop native builds

Native GraalVM builds take ~10 minutes, use all CPU cores, and peak around ~15 GB RAM.

```bash
# App directory
./gradlew :composeApp:createGraalvmNativeDistributable

# Platform installers (each OS builds its own)
./gradlew :composeApp:packageGraalvmDeb :composeApp:packageGraalvmRpm
./gradlew :composeApp:packageGraalvmAppImage -PappImage=true
./gradlew :composeApp:packageGraalvmExe
./gradlew :composeApp:packageGraalvmDmg
```

Output is written under `composeApp/build/compose/binaries/main/`. Keep the `kiwi` binary next to its bundled libraries.

### Group Jam integration tests

```bash
JAM_TEST_URL=http://127.0.0.1:8787 ./gradlew :composeApp:jvmTest \
  --tests "org.spotube.spotube.core.jam.*" \
  --tests "org.spotube.spotube.modules.jam.*"
```

</details>

---

## Credits & License

KIWI builds upon the open-source foundation of [Spotube](https://github.com/team-spotube/spotube) by Kingkor Roy Tirtho and Spotube Contributors, keeping its plugin system and core engine open while evolving the interface, Group Jam infrastructure, and mobile playback experience.

Licensed under the **[GNU Affero General Public License v3.0 or later (AGPL-3.0-or-later)](LICENSE)**.
