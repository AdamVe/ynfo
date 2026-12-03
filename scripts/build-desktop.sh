#!/usr/bin/env bash
# Builds the native desktop installer for the machine you run this on:
#   Linux   -> .deb (+ .rpm if rpm tooling present)
#   macOS   -> .dmg
#   Windows -> .msi
set -euo pipefail
cd "$(dirname "$0")/.."

./gradlew :desktopApp:packageDistributionForCurrentOS

echo
echo "Artifacts:"
find desktopApp/build/compose/binaries/main -maxdepth 2 -type f \( -name '*.deb' -o -name '*.rpm' -o -name '*.dmg' -o -name '*.msi' \)
