# Architecture

```
domain/         pure Kotlin models, TOML rules, weakness evaluator (all targets)
device-api/     DeviceSource / KeyReader contracts consumed by the UI
device-jvm/     yubikit session inspection (management/OATH/OpenPGP/PIV/FIDO)
device-desktop/ PCSC+HID enumeration, interface-face merging  (JVM)
device-android/ USB enumeration + NFC tap intake              (Android)
device-ios/     suspend wrapper over a Swift callback bridge  (iOS)
app/            shared Compose UI, OverviewViewModel, Koin DI, RuleStore
desktopApp/     window entry point + jpackage distributions
androidApp/     activity, manifest (USB host + NFC filters)
iosApp/         SwiftUI shell implementing YnfoNativeBridge with YubiKit
```

## Design notes

* **Platform-agnostic core.** The UI only knows `DeviceSource`/`KeyReader`;
  each platform wires an implementation through Koin (`expect`/`actual`
  `platformDeviceModule()`). All parsing into the domain model happens in
  common code where possible (`WeaknessEvaluator`, `reportFor` mappers are
  pure functions with unit tests).
* **iOS boundary.** Kotlin/Native cannot call Swift APIs directly, so
  `YnfoNativeBridge` crosses the ObjC boundary using plain callbacks and
  JSON payloads serialized with the shared `YnfoSerialization` schema
  (`@Serializable` domain types ↔ Codable mirrors in `iosApp/Sources`).
* **Multi-interface merging.** Desktop keys expose separate PCSC / OTP-HID /
  FIDO-HID devices; they are merged per physical key (serial, else
  fingerprint) so the UI lists one entry and sessions pick the right face.
* **OATH algorithm visibility.** yubikit's `Credential` doesn't expose the
  hash algorithm, so the JVM reader parses the raw OATH LIST response
  itself (type + SHA1/256/512 nibbles) — covered by unit tests.
* **OpenPGP sizes.** RSA modulus size / curve come from the card's
  algorithm-attributes DO (`7F49`), parsed in `parseOpenPgpAlgorithms`.

## Weakness rules reference

Stored at `~/.config/ynfo/rules.toml` (Android: app files dir, iOS: app
Documents). Editable in-app via **RULES** - the weak-algorithm list has a
tap-to-toggle picker covering RSA moduli, ECDSA curves, Edwards curves and
ML-DSA - or by hand:

```toml
flagMissingPin = true
flagDefaultPin = true
probeDefaultPin = false   # fallback for keys without default-state metadata; tries 123456 (costs a retry when wrong)
weakRsaBits = [1024, 2048]   # flags exactly these RSA moduli
weakCurves = ["P-256", "PRIME256V1", "SECP256R1", "NISTP256", "SECP256K1"]
flagOathSha1 = true
flagFidoU2fOnly = true
flagPasskeyWeakAlgo = true
flagEmptyApplets = false
```

`flagDefaultPin` covers the PIV PIN, PUK and management key. Keys supporting
it report their factory-default state through read-only PIV metadata -
nothing is verified, so no retry is ever consumed; `probeDefaultPin` exists
only as a fallback for keys without that metadata, where guessing 123456
costs one retry when wrong.

`flagPasskeyWeakAlgo` evaluates the passkeys actually stored on the key -
the resident credentials enumerated once with the FIDO PIN. It deliberately
ignores the algorithms a key advertises via CTAP2 `getInfo`: those are
capabilities for *new* passkeys, and every FIDO2 key advertises P-256, so
flagging them would fire on every key regardless of its contents.
Non-resident passkeys live on relying-party servers and cannot be inspected
from the key at all. `weakCurves` matches case-insensitively
and accepts any canonical curve/scheme name (see `AlgoCatalog`);
`weakRsaBits` matches exact modulus sizes (see `RsaCatalog`), so unusual
sizes are only flagged when listed explicitly. Files written before the
RSA toggles (`rsaBelowBits = ...`) still decode - the stale key is
ignored and defaults apply.
