#!/usr/bin/env bash
# Runs the desktop UI from sources (hot iteration loop).
set -euo pipefail
cd "$(dirname "$0")/.."
exec ./gradlew :desktopApp:run
