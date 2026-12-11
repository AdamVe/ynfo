# Spike: Nucleus 3 as the desktop layer for ynfo

**Verdict: strongly positive.** Nucleus 3.0.1 compiles against our exact stack
(Compose Multiplatform 1.13, Kotlin 2.5.0, Gradle 9.7+, JDK 21) and replaces
most of our hand-rolled packaging with maintained Gradle tasks. Everything
below was verified on Linux on 2026-12-03 in this worktree.

## What Nucleus is

A production desktop layer for Compose Multiplatform (`dev.nucleusframework`,
MIT). It extends the JetBrains Compose plugin: AWT-free Tao/Rust windowing
(Wayland included), OS integration (notifications, tray, deep links, file
dialogs), code signing/notarization, auto-update with differential downloads,
GraalVM native-image support, and 18 packaging formats driven from one DSL.
Repo: <https://github.com/NucleusFramework/Nucleus>, docs:
<https://nucleusframework.dev>. Young project (created Feb 2026, ~433 stars)
but disciplined: `explicitApi()`, binary-compatibility validator, per-platform
CI.

## Compatibility with ynfo

| Requirement | Nucleus 3.0.x | ynfo | OK |
|---|---|---|---|
| Kotlin | >= 2.4.21 | 2.5.0 | yes |
| Compose Multiplatform | >= 1.13.0 | 1.13.0 | yes |
| Gradle | >= 9.0 | 9.7.1 (9.9.3 pending) | yes |
| JDK | >= 17 (25 for AOT cache/Jewel) | toolchain 21 | yes |

Our UI surface migrated without changes: plain Compose `Dialog` (our
UnlockDialog) is explicitly supported inside Nucleus windows; only `Main.kt`
needed edits. Android/iOS modules untouched — Nucleus desktop-only concerns
stay in `desktopApp`.

## What the migration touched (this branch)

- `libs.versions.toml`: `nucleus = "3.0.1"` + library/plugin entries.
- root `build.gradle.kts`: plugin declared `apply false`.
- `desktopApp/build.gradle.kts`: `compose.desktop.application` ->
  `nucleus.application`, DSL `TargetFormat` import swapped, `homepage` added
  (required by their deb task), `nucleus-application` dependency,
  `AppImage` + `Flatpak` added to target formats.
- `Main.kt`: `application {}` -> `nucleusApplication(args)`, `Window` imported
  from `dev.nucleusframework.application`. Dropped `rememberWindowState`
  size (use `dev.nucleusframework.window.tao.v2` state if we want explicit
  sizing back).

## Verified locally

- `:desktopApp:compileKotlin` — clean first try.
- `:desktopApp:run` — app boots under the Tao runtime, zero errors.
- `:desktopApp:packageAppImage` — produces
  `binaries/main/AppImage/ynfo-1.0.0-linux-x86_64.AppImage`; **it launches and
  stays running** (the jpackage-under-appimagetool `jvm.cfg` failure mode is
  gone — they package AppImage with electron-builder's toolchain instead).
- `:desktopApp:packageFlatpak` — produces a 63 MB
  `ynfo-1.0.0-linux-x86_64.flatpak` bundle plus a generated manifest, using
  the system flatpak-builder. Our hand-maintained
  `flatpak/dev.adamve.ynfo.yaml` becomes unnecessary.

## Issues found

1. **Node provisioning bug (Linux):** the plugin downloads its own Node.js
   (`~/.gradle/nucleus/nodejs/...`) but runs `npm ci` without that bin dir on
   `PATH`, so `#!/usr/bin/env node` fails with exit 127. Workaround used:
   prefix `PATH` with the provisioned node bin dir when invoking Gradle.
   Worth an upstream issue; until fixed, CI would set the PATH or install
   node via setup-node.
2. Output dirs are capitalized (`binaries/main/AppImage`, `/Flatpak`) —
   release workflow globs must match.
3. **Generated Flatpak manifest is wrong for a device-access app**
   (verified by installing the produced bundle): Context has only
   `shared=ipc; sockets=x11;wayland;pulseaudio; devices=dri;` — no USB/PCSC
   access, so the YubiKey would be invisible. It also ships app id
   `com.app.ynfo` (Nucleus default; must be set to `dev.adamve.ynfo`),
   runtime 23.08, and bases the container on
   `org.electronjs.Electron2.BaseApp` with an `electron-wrapper` command
   (electron-builder's Flatpak target; the JVM app inside is untouched).
   Before adopting their Flatpak task, confirm the DSL can inject custom
   finish-args + app id; otherwise keep our hand-written manifest next to
   their other formats — they coexist fine.
4. Still ours to maintain regardless: udev rule (`linux/99-yubico.rules`),
   pcscd expectations, JNA/hid4java stay JVM-mode (no GraalVM pass attempted).

## GraalVM follow-up (later session)

`graalvm { isEnabled = true }` + `packageGraalvmDeb`: native-image compilation
**succeeded** — hid4java/JNA survived closed-world analysis at build time.
The task failed only on electron-builder demanding an author email in the
generated package.json (config nit). Unpacked graalvm-app: 133 MB vs 152 MB
JVM (skiko dominates both; the win is startup, not size). Runtime behavior
with HID under native image remains untested.

## Why adopt

- Deletes `scripts/build-appimage.sh` and `flatpak/dev.adamve.ynfo.yaml`;
  shrinks `release.yml` (one matrix task list instead of bespoke jobs).
- Built-in GitHub Releases auto-update feed (`publish { github { ... } }`,
  `serveReleaseUpdateFeed`) — differential updates for free.
- Native title bars + Wayland-correct windowing instead of the skiko/AWT
  frame; Nsis/AppX/PKG/Snap available later; macOS notarization wired in.
- Opt-in GraalVM native image (~0.2 s start) as a future experiment, once
  hid4java/JNA reachability metadata exists.

## Risks

- Project maturity: 10 months old, moves fast (2.x -> 3.0 broke source and
  binary compat within months). Pin versions deliberately.
- Single-vendor maintenance (kdroidfilter); mitigated by MIT license and the
  fact that reverting is again just the 15-line diff above.
- Packaging internals (electron-builder for AppImage) pull a Node toolchain
  into CI — see issue 1.

## Recommendation

Adopt for `desktopApp` on the current JVM runtime mode. Merge path: rebase
this onto main after the version-audit branch lands, fix the release workflow
globs + node PATH, keep the old scripts for one release as fallback, then
delete them.
