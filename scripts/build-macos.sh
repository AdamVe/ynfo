#!/usr/bin/env bash
# Build the macOS .dmg on this machine — Intel (x64) or Apple Silicon (arm64).
# The dmg matches the host architecture; x64 also runs on Apple Silicon via
# Rosetta 2. Only prerequisite: a JDK 21 for this machine's architecture.
set -euo pipefail
cd "$(dirname "$0")/.."

if ! java -version 2>&1 | grep -q 'version "21'; then
  if command -v /usr/libexec/java_home >/dev/null \
    && /usr/libexec/java_home -v 21 >/dev/null 2>&1; then
    export JAVA_HOME="$(/usr/libexec/java_home -v 21)"
  else
    echo "JDK 21 not found. Install Temurin 21 for this Mac's CPU:" >&2
    echo "  Intel:        https://adoptium.net/temurin/releases/?version=21&os=mac&arch=x64" >&2
    echo "  Apple Silicon: https://adoptium.net/temurin/releases/?version=21&os=mac&arch=aarch64" >&2
    exit 1
  fi
fi

# --configure-on-demand keeps :androidApp out of the configuration phase so
# a desktop-only build needs no Android SDK checkout on a fresh Mac.
./gradlew --configure-on-demand :desktopApp:packageDistributionForCurrentOS

echo
echo "Artifact:"
find desktopApp/build/compose/binaries/main/dmg -maxdepth 1 -name '*.dmg'
