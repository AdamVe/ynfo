# Contributing

## Toolchain

* JDK 21 (Gradle toolchain auto-provisioning works too)
* Android SDK with platform **37.2** for Android builds
* Xcode + [XcodeGen](https://github.com/yonaskolb/XcodeGen) for iOS
* Everything else arrives through the pinned Gradle wrapper and the version
  catalog — no global installs.

## Build scripts

```bash
scripts/dev-desktop.sh        # run desktop UI from sources
scripts/build-desktop.sh      # .deb/.rpm | .dmg | .msi (per host OS)
scripts/build-appimage.sh     # Linux: portable .AppImage via appimagetool
scripts/build-android.sh      # release APK + AAB
scripts/build-ios.sh          # macOS only: ynfo.app via xcodegen+xcodebuild
```

The Flatpak manifest is `flatpak/dev.adamve.ynfo.yaml`, built in CI.

## Tests & lint

```bash
./gradlew :domain:jvmTest :device-jvm:test :androidApp:testDebugUnitTest
./gradlew ktlintCheck
```

CI ([`ci.yml`](.github/workflows/ci.yml)) runs ktlint, unit tests and
desktop/Android assembles on PRs and links the iOS framework on macOS
runners. The iOS job is non-blocking until the Swift bridge is verified on
real hardware.

## Releasing

The app version lives in `ynfo-app` in
[`gradle/libs.versions.toml`](gradle/libs.versions.toml); `main` carries
the next development version (e.g. `1.0.0-dev.0`). To cut a release:

1. Branch off `main` (`release/X.Y.Z`).
2. Set `ynfo-app` to the release version.
3. Move the `[Unreleased]` entries of [`CHANGELOG.md`](CHANGELOG.md) under
   a dated `[X.Y.Z]` heading and add a fresh empty `[Unreleased]`.
4. Commit `chore(release): X.Y.Z`, sign-tag it `vX.Y.Z` and push the tag —
   that triggers [`release.yml`](.github/workflows/release.yml), which
   attaches `.deb`/`.rpm`, an AppImage and a Flatpak bundle to a GitHub
   Release. Other platforms are built locally from source (see the README).
5. Merge the release branch back to `main`.

Installer formats receive the numeric base of the version only — jpackage
and rpm reject semver qualifiers.
