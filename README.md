# ynfo — security key overview

A Kotlin Multiplatform tool that shows **everything about a connected
security key in one screen** — over USB or NFC, on desktop and mobile.

* See what every applet holds — **OATH, YubiOTP, OpenPGP, PIV, FIDO**:
  accounts, keys, certificates, PIN states and capabilities.
* Configurable weakness rules make you aware of a fragile setup — weak
  algorithms, missing or factory-default PINs, SHA1 OATH credentials,
  U2F-only FIDO.

<p align="center">
  <img src="docs/screenshot.png" alt="ynfo overview — device panels and weakness report">
</p>

## Platforms & transports

Supported platforms are macOS (ARM), Windows, Linux, Android and iOS.
USB/NFC functionality might not be tested on every platform.

On Linux install the udev rule once so your user can open the key without
root: see [`linux/99-security-keys.rules`](linux/99-security-keys.rules).

## Install

Grab the latest build from [Releases](../../releases): `.deb`, `.rpm`, a
portable AppImage and a Flatpak bundle. Windows, macOS, Android and iOS are
built from source — see [Build & run](#build--run) below.

## Build & run

JDK 21 is all desktop needs; the full toolchain, test commands, CI layout
and the release ritual live in [CONTRIBUTING.md](CONTRIBUTING.md).

```bash
scripts/dev-desktop.sh        # run desktop UI from sources
scripts/build-desktop.sh      # .deb/.rpm | .dmg | .msi (per host OS)
scripts/build-appimage.sh     # Linux: portable .AppImage
scripts/build-android.sh      # release APK + AAB
scripts/build-ios.sh          # macOS only: ynfo.app via xcodegen+xcodebuild
```

## Architecture

See design notes and the weakness-rule reference:
[docs/architecture.md](docs/architecture.md).

## License

Released under the MIT license — see [LICENSE](LICENSE).

