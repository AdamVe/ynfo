#!/usr/bin/env bash
# Builds release APK and AAB (unsigned unless a signing config is added).
set -euo pipefail
cd "$(dirname "$0")/.."

./gradlew :androidApp:assembleRelease :androidApp:bundleRelease

echo
echo "Artifacts:"
ls -1 androidApp/build/outputs/apk/release/*.apk androidApp/build/outputs/bundle/release/*.aab
