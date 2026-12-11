# BlockHost

BlockHost is a 100% free, open-source Android app for hosting Minecraft Java Edition servers (with optional Bedrock cross-play via Geyser + Floodgate) directly on an Android phone. Zero ads, zero paid tiers, zero accounts, zero analytics, zero AI telemetry, and zero tracking.

## Features

- **Server Software**: Paper, Spigot-compatible (Paper), Purpur, Folia, Fabric, Quilt, NeoForge, Forge, Vanilla, Velocity proxy, and Custom JARs.
- **Quick Start (1-Tap)**: Creates a balanced Paper server with Performance Mode enabled, smart mobile RAM sizing, and auto-launches with join & QR codes.
- **Public Address Without Port Forwarding**:
  - Built in CI via native `jniLibs` (`libplayit.so` and `libfrpc.so` for `arm64-v8a`) so binaries live in `nativeLibraryDir` and comply with Android 10+ W^X rules.
  - Supports LAN only, `playit.gg` (browser claim + Keystore-encrypted secret), `frp` (auto-port + UDP Bedrock block), and Tailscale IP detection.
  - Automatically opens a second UDP tunnel on port `19132` when Bedrock cross-play is enabled.
- **Dedicated Mods & Modpacks**:
  - Mods tab (Fabric, Quilt, NeoForge, Forge): Modrinth search, categories, sort, server-compatible filter, icons & gallery, Markdown description, release & dependency resolution, enable/disable toggle, duplicate conflict warning, update checker with automatic pre-update backup, and SAF `.jar` import.
  - Modpacks screen: Modrinth modpack search with RAM recommendations, parallel `.mrpack` download/SHA verification (`env.server != "unsupported"`), local `.mrpack`/`.zip` server pack import, diff-based modpack updater preserving `world/` & `config/`.
- **Performance Mode (ON by Default)**:
  - Mobile-tuned G1GC flags without `-XX:+AlwaysPreTouch`, `ParallelGCThreads` capped to big cores, `-Xss512k`, thread priority tuning, screen-off console/telemetry polling pause, and pre-tuned `server.properties` / `bukkit.yml` / `spigot.yml` / `paper-world-defaults.yml`.
- **Offline Crash Helper**: Deterministic analyzer for 11 common failures (EULA, OOM, port conflict, Java class version, missing mod dependencies, Mixin errors, corrupted worlds, bad `server.properties`, plugin startup failures, watchdog freezes, and JRE init errors) with one-tap fixes.
- **Server Management**:
  - Colored console (batched log buffer), search, command history, autocomplete.
  - Players tab with total playtime tracking, session history, Ops, Whitelist (ON by default), Ban list, and action modal (Kick/Ban/Op/Whitelist/TP/Message).
  - Embedded BlueMap live 3D World Map WebView (sandboxed to localhost).
  - Visual `server.properties` editor (with `online-mode=false` warning), File Browser + line-numbered editor, local/SAF backups (auto-backup before restores/upgrades/updates), embedded Ktor CIO Web Dashboard + optional `/status` page (off by default), WorkManager scheduled tasks, Discord webhooks, Velocity clusters, and English / French / Arabic (RTL) localization.

## Building on GitHub Actions

1. Push this repository to GitHub (`main` branch).
2. `.github/workflows/build.yml` optionally compiles `libplayit.so` (`playit-cli` `v0.16.2`) and `libfrpc.so` (`frp` `v0.62.1`), compiles `libmclauncher.so` with NDK `27.0.12077973` & CMake `3.22.1`, and builds the debug APK (`assembleDebug`).
3. Download the `app-debug` artifact from the GitHub Actions run.

## Installing the APK

1. Allow installing apps from your browser or file manager on Android.
2. Install the APK on an ARM64 Android 9+ device.
3. Complete onboarding (Notifications permission, Battery optimization exemption, Samsung Never Sleeping Apps guide, and Minecraft EULA acceptance).

## Legal Notice

- Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.
- BlockHost does not distribute Mojang server jars or game assets; server software is downloaded from official upstream providers only after EULA acceptance (`https://aka.ms/MinecraftEULA`).
- Licensed under the GNU General Public License v3.0 (GPL-3.0). See `LICENSE`.
