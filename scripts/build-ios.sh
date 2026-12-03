#!/usr/bin/env bash
# macOS only: builds the Kotlin framework and the iOS app with Xcode.
# Requires: Xcode 15+, xcodegen (brew install xcodegen).
set -euo pipefail
cd "$(dirname "$0")/.."

if [[ "$(uname)" != "Darwin" ]]; then
  echo "iOS builds require macOS." >&2
  exit 1
fi

command -v xcodegen >/dev/null || { echo "Install xcodegen first: brew install xcodegen" >&2; exit 1; }

# Single source of truth for the app version.
export YNFO_VERSION="$(grep -m1 '^ynfo-app' gradle/libs.versions.toml | cut -d'"' -f2)"

cd iosApp
xcodegen generate
xcodebuild -project ynfo-iOS.xcodeproj -scheme ynfo \
  -sdk iphoneos -destination 'generic/platform=iOS' \
  CODE_SIGNING_ALLOWED="${CODE_SIGNING_ALLOWED:-NO}" \
  -derivedDataPath build build

echo
echo "Built app at: iosApp/build/Build/Products/Debug-iphoneos/ynfo.app"
echo "(pass CODE_SIGNING_ALLOWED=YES with proper identities for device installs)"
