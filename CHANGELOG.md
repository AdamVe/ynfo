# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [1.0.0] - 2026-12-11

### Added

- Security key overview for OATH, OTP, OpenPGP, PIV and FIDO applets over USB
  and NFC on Linux, macOS, Windows, Android and iOS.
- PIN-gated reveal of secrets with retry on failed unlock; FIDO resident
  credential (passkey account) listing behind the FIDO PIN.
- Weakness rules engine flagging missing/default PINs, weak RSA (<3072) and
  ECC keys, SHA-1 OATH credentials and U2F-only FIDO applets; rules are
  configurable via TOML file and in-app settings.
- Factory-default PIN, PUK and management-key detection on PIV keys that
  expose it through read-only metadata — reported as critical findings
  without consuming any unlock attempt.
- Post-quantum ML-DSA certificate naming from FIPS 204 signature OIDs, with
  key-size disambiguation for generic algorithm identifiers.
- Retro 80s terminal UI built with Compose Multiplatform, with card accents
  driven by the worst finding severity.
- Capability gating: applets disabled on the key report as unavailable
  instead of failing.
- Desktop packaging: deb, rpm, AppImage and Flatpak built automatically on
  Linux through GitHub Actions into a draft Release; Windows (.msi) and
  macOS (.dmg) via manually dispatched workflows on self-hosted or hosted
  runners, attached to the same draft; Android and iOS built from source.
- Linux udev rule for non-root security key access.
