# BlockHost Development & Feature Progress

## Completed Features

### 1. Public Address Without Port Forwarding (`jniLibs` Native Packaging)
- Added optional (`continue-on-error: true`) CI steps in `.github/workflows/build.yml` to compile:
  - `playit-agent` (`v0.16.2`, `playit-cli`) via Rust `cargo-ndk` -> `app/src/main/jniLibs/arm64-v8a/libplayit.so`
  - `frp` (`v0.62.1`, `cmd/frpc`) via Go + NDK clang -> `app/src/main/jniLibs/arm64-v8a/libfrpc.so`
- Enabled `packaging { jniLibs { useLegacyPackaging = true } }` in `app/build.gradle.kts` and `android:extractNativeLibs="true"` in `AndroidManifest.xml` so binaries execute directly from `applicationInfo.nativeLibraryDir`.
- Removed any runtime executable download fallback to `filesDir`.
- `TunnelManager.kt`:
  - Launches `libplayit.so` / `libfrpc.so` cleanly or reports `"Tunnel not available in this build"` without crashing if a CI build omitted the native tunnel binary.
  - Implements `TunnelPhase` (`IDLE`, `STARTING`, `WAITING_FOR_CLAIM`, `ONLINE`, `FAILED`), extracts `playit.gg` claim URLs (`Open in browser`), stores playit agent secrets encrypted via Android Keystore (`CryptoStore`), parses public Java TCP & Bedrock UDP (`19132`) addresses, auto-injects `[mc_java]`/`[mc_bedrock]` into `frpc.toml`, and detects installed Tailscale + Tailscale IPv4.
  - Auto-starts/stops tunnels when a server reaches `RUNNING` or exits in `ProcessManager.kt`.

### 2. Dedicated Mods Tab & Modpacks Manager
- **`ModsTab.kt` & `ContentInstaller.kt`**: Dedicated Mods tab for `FABRIC`, `QUILT`, `NEOFORGE`, `FORGE` (and `CUSTOM`) with Modrinth search, sort, category chips, `server_side!=unsupported` toggle, Coil icons + gallery + Markdown modal, release list & dependencies, automatic required-dependency installation, incompatible-mod warning, enable/disable toggle (`.jar` <-> `.jar.disabled`), duplicate conflict detection banner, auto-backup before updates, SAF `.jar` import, and delete confirmation.
- **`ModpacksScreen.kt` & `ModpackManager.kt`**: Modrinth modpack search + RAM recommendations & low-RAM phone warning, parallel `.mrpack` download (`Semaphore(4)`, 3 retries, SHA-512/SHA-1 verified, skips `env.server == "unsupported"`), `overrides/` + `server-overrides/` application, local `.mrpack` and `.zip` server pack import, CurseForge API key explanation note, file integrity re-verification, and diff-based modpack updater that backs up first and preserves `world/` & `config/`.

### 3. Additional Server Software
- Added `SPIGOT` (Paper Fill v3 engine with Bukkit/Spigot plugin compatibility), `FOLIA` (Fill v3 `folia`), `FORGE` (Maven metadata + SHA-1 verified installer + `--installServer`), and `QUILT` (Quilt Meta v3 + SHA-256 `quilt-installer`).
- **`JvmPresets.kt`**: Handles Forge `libraries/net/minecraftforge/forge/.../unix_args.txt` and Quilt `quilt-server-launch.jar`.

### 4. Performance Mode (ON by Default) & Log Batching
- Added `performanceMode = true` and `whitelistEnabled = true` on `ServerEntity` (Room v2 `MIGRATION_1_2`).
- **`JvmPresets.kt` / `ServerPropertiesManager.kt`**: Skips `-XX:+AlwaysPreTouch` in Performance Mode, sets `-XX:-UseStringDeduplication`, `-Xss512k`, caps `ParallelGCThreads`, reduces idle thread priority, and writes mobile-friendly defaults (`bukkit.yml`, `spigot.yml`, `config/paper-world-defaults.yml`, `sync-chunk-writes=false`).
- **`ProcessManager.kt`**: Batches console log lines via `ArrayDeque<String>` (5,000 max, flushed every 250 ms) and pauses telemetry/log polling when the screen is off (`PowerManager.isInteractive`).

### 5. Offline Crash Helper & Zero-AI Cleanup
- Deleted `CrashExplainer.kt` and removed all AI / `bore` endpoints and settings.
- Added deterministic `OfflineCrashHelper.kt` diagnosing 11 common Minecraft crash signatures (EULA, OOM, port conflict, Java class version, missing mod dependencies, Mixin failure, corrupted world/chunks, invalid `server.properties`, plugin enable errors, watchdog timeout, JRE init) with one-tap fixes (`RaiseRam`, `ChangePort`, `SwitchJava`, `AcceptEula`, `ResetProperties`, `DisableAddon`, `EnablePerformanceMode`, `OpenMods`, `OpenBackups`, `OpenRuntimeSettings`).
- Added `"Why did it crash?"` notification action on crash alerts opening directly into the Crash Helper dialog.

### 6. Players, World Map, Public Status Page & Quick Start
- **`PlayersTab.kt` + `PlayerSessionEntity`**: Tracks join/leave sessions cleanly using spoof-resistant anchored `LogParser` regexes, displays total playtime & last-seen history, supports sorting, and provides Kick/Ban/Op/Whitelist/TP/Message actions.
- **`WorldMapScreen.kt`**: Sandboxed WebView locked to `127.0.0.1`/`localhost` with one-tap BlueMap setup and LAN share.
- **`WebDashboardServer.kt`**: Added read-only `/status` JSON/HTML status endpoint gated by `statusPageEnabled` (off by default, clear privacy warning in Settings).
- **`QuickStartScreen.kt`**: 1-tap Paper latest stable + Balanced + Performance Mode ON + smart RAM + EULA check + cancelable install/launch + join & QR card.

## Decisions & Postponed / Excluded Items
- **Pumpkin (Rust server)**: Intentionally excluded from the server types list because no official upstream Android `aarch64` release binary exists cleanly without unstable custom cross-compilation.
- **CurseForge browser**: Omitted automatic CurseForge API browsing because CurseForge mandates a proprietary API key; users can import downloaded CurseForge `.zip` server packs via `Import .mrpack / .zip`.
- **Toolchain Note**: The local AI Studio container builds with AGP `9.1.1` / Kotlin `2.4.21` / Gradle `9.3.1` (`libs.versions.toml`) and does not pre-install NDK/CMake, so APKs built inside AI Studio omit `libmclauncher.so` (falling back to `bin/java` where the OS allows, or advising a GitHub Actions build on Android 10+ W^X devices). `.github/workflows/build.yml` uses JDK 17, Gradle `9.3.1` (matching AGP 9.1.1), NDK `27.0.12077973`, and CMake `3.22.1`.
- **Native Launcher Packaging (`CMakeLists.txt`)**: Set `RUNTIME_OUTPUT_DIRECTORY "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}"` on `add_executable(mclauncher ...)` so AGP always packages `libmclauncher.so` into `lib/arm64-v8a/` inside the APK when built with NDK + CMake.
- **Android Manifest `extractNativeLibs` Warning**: Retained `android:extractNativeLibs="true"` alongside `useLegacyPackaging = true` as explicitly requested so `libplayit.so` and `libfrpc.so` unpack into `nativeLibraryDir` with execute permission.
- **ARM64 Java Runtime Sources (`RuntimeSources.kt`)**: Switched primary JRE 8/17/21 source to `AngelAuraMC/angelauramc-openjdk-build` (`download_jre21/jre21-android-arm64.tar.xz`, `download_jre17/jre17-android-arm64.tar.xz`, `download_jre8/jre8-android-arm64.tar.xz`) with `PojavLauncherTeam/android-openjdk-build-multiarch` mirrors for Java 17 & 8, replacing the non-existent `/releases/latest/download/jre21-arm64.tar.xz` URL that returned HTTP 404.

## Verification
- `compile_applet`: **Passed**
- `./gradlew :app:testDebugUnitTest`: **Passed** (`BlockHostUnitTest` verifying Java major rules across MC/Forge/NeoForge, ARM64 runtime fallback URLs, anti-spoof `LogParser`, `ServerPropertiesManager` Performance Mode + whitelist defaults, `JvmPresets`, and `OfflineCrashHelper` diagnoses).
