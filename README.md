<div align="center">
  <h1>KIWI</h1>

  <p>
    A cross-platform extensible open-source music streaming client.<br>
    Bring your own music metadata, playlists, and audio sources with plugins.
  </p>

  <a href="https://github.com/Rishiworks07/Kiwi/releases">Releases</a> ·
  <a href="https://github.com/Rishiworks07/Kiwi/issues">Issues</a> ·
  <a href="PRIVACY_POLICY.md">Privacy Policy</a>
</div>

---

## Features

- Plugin powered: supports custom music metadata and audio source plugins.
- Cross-platform support across Android, iOS, and desktop (Linux, macOS, Windows).
- Freely downloadable tracks with tagged metadata.
- Time-synced lyrics regardless of plugin support.
- Equalizer, crossfade, smart transitions, and loudness normalization.
- Local media library with on-device playlists, albums, and artists.
- Group Jam synchronized listening rooms (default server: `https://kiwi-jam-server.kiwimusic.workers.dev`, configurable in Settings → Group Jam).
- Custom JSON theme engine with light and dark modes.
- No telemetry, diagnostics, or tracking.
- Open source under the AGPL-3.0-or-later License.

## Download

Download the latest builds from [GitHub Releases](https://github.com/Rishiworks07/Kiwi/releases).

<details>
<summary>
<h3 style="display: inline;">Building from source</h3>
</summary>
<hr/>

KIWI is a Compose Multiplatform app.

### 1. Prerequisites

- **JDK 21** to run Gradle (the Gradle daemon JDK and GraalVM are provisioned automatically).
- **Rust** (`rustup` + `cargo`), for the `composeApp` library built through [Gobley](https://gobley.dev).
- **Android SDK**, only for Android builds.
- **[ComposeNativeWebview](https://github.com/kdroidFilter/ComposeNativeWebview)**, if not cached locally; clone at the pinned commit and run `./gradlew publishToMavenLocal`.
- **Linux only: runtime libraries, including VLC.** Needed to run the app, including `:composeApp:run`:

  | Distro                   | Command                                                                                                                                                          |
  | ------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------- |
  | Debian/Ubuntu            | `sudo apt-get install libvlc5 vlc-plugin-base libwebkit2gtk-4.1-0 libgtk-3-0 libasound2 libgl1 libxtst6 libxi6 libxrender1`                                      |
  | Fedora                   | `sudo dnf install vlc-libs webkit2gtk4.1 gtk3 alsa-lib mesa-libGL libXtst libXi libXrender` (`vlc-libs` needs [RPM Fusion](https://rpmfusion.org/Configuration)) |
  | Arch / CachyOS / Manjaro | `sudo pacman -S vlc webkit2gtk-4.1 gtk3 alsa-lib libglvnd libxtst libxi libxrender`                                                                              |
  | openSUSE                 | `sudo zypper install libvlc5 libwebkit2gtk-4_1-0 libgtk-3-0 libasound2 Mesa-libGL1 libXtst6 libXi6 libXrender1`                                                  |

### 2. Run in development

Desktop (JVM):
```bash
./gradlew :composeApp:run
```

Android debug APK:
```bash
./gradlew :composeApp:assembleStableDebug
```
> Use `./gradlew :composeApp:assembleNightlyDebug` for the nightly channel.

### 3. Build the desktop app

A native GraalVM build takes **about 10 minutes**, uses all CPU cores, and peaks at ~15 GB RAM.

```bash
./gradlew :composeApp:createGraalvmNativeDistributable
```
> Output folder: `composeApp/build/compose/binaries/main/graalvm-app/`

Keep the `kiwi` binary next to the libraries it was built with; it loads them from its own folder.

**Installers** (each OS builds only its own):

| OS               | Command                                                                 |
| ---------------- | ----------------------------------------------------------------------- |
| Linux            | `./gradlew :composeApp:packageGraalvmDeb :composeApp:packageGraalvmRpm` |
| Linux (AppImage) | `./gradlew :composeApp:packageGraalvmAppImage -PappImage=true`          |
| Windows          | `./gradlew :composeApp:packageGraalvmExe` (or `packageGraalvmMsi`)      |
| macOS            | `./gradlew :composeApp:packageGraalvmDmg`                               |

> Add `-Pnightly=true` for the nightly channel (separate icons and name).

### 4. Android release signing

Configure `composeApp/local.properties` with your release keystore (never commit it):

```properties
release.signing.storeFile=/path/to/kiwi-release.jks
release.signing.storePassword=...
release.signing.keyAlias=...
release.signing.keyPassword=...
```

Then build:
```bash
./gradlew :composeApp:assembleStableRelease
```

### 5. Production vs development builds

Production mode turns on automatically for `package*`, `create*`, `notarize*`, and `nativeImageCompile` tasks. Force it with `-Pproduction=true|false`.

| Area        | Development            | Production                                                                                                               |
| ----------- | ---------------------- | ------------------------------------------------------------------------------------------------------------------------ |
| Rust lib    | fast `debug` profile   | `release` with LTO and stripping                                                                                         |
| Desktop app | hot-reloadable JVM app | size-optimized (`-Os`) GraalVM native image                                                                              |
| Native libs | all                    | host OS/CPU only; Skia loaded from `lib/`                                                                                |

</details>

## Credits & Attribution

KIWI is based on [Spotube](https://github.com/team-spotube/spotube), originally created by Kingkor Roy Tirtho and Spotube Contributors, and built on:

- [Kotlin Multiplatform](https://kotlinlang.org/docs/multiplatform.html) & [Compose Multiplatform](https://www.jetbrains.com/compose-multiplatform/)
- [Koin](https://insert-koin.io/docs/reference/koin-mp/kmp), [Ktor](https://ktor.io/docs/client-create-multiplatform-application.html), and [DataStore](https://developer.android.com/kotlin/multiplatform/datastore)
- [Nucleus](https://github.com/kdroidFilter/Nucleus), [ComposeNativeWebview](https://github.com/kdroidFilter/ComposeNativeWebview), [Gobley](https://gobley.dev), [vlcj](https://github.com/caprica/vlcj), and [Zipline](https://github.com/cashapp/zipline)

## License

KIWI is open source and licensed under the [AGPL-3.0-or-later](/LICENSE) License.
