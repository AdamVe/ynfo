#!/usr/bin/env bash
# Wraps the jpackage app-image into a portable AppImage.
# Linux (x86_64) only. Scratch space goes under $TMPDIR (auto-purged).
#
# Deliberately uses appimagetool instead of linuxdeploy: linuxdeploy rewrites
# the RUNPATH of every ELF it finds (including the bundled JRE) and copies
# duplicate JVM libs into usr/lib, which breaks libjli's Java-home resolution
# ("could not open .../usr/lib/jvm.cfg"). appimagetool just packs the AppDir.
set -euo pipefail
cd "$(dirname "$0")/.."

./gradlew :desktopApp:createDistributable

IMAGE=desktopApp/build/compose/binaries/main/app/ynfo
OUT=desktopApp/build/compose/binaries/main/appimage
[[ -d $IMAGE ]] || { echo "app image not found at $IMAGE" >&2; exit 1; }

WORK=$(mktemp -d)
curl -fL --retry 3 -o "$WORK/appimagetool.AppImage" \
  https://github.com/AppImage/appimagetool/releases/download/continuous/appimagetool-x86_64.AppImage
chmod +x "$WORK/appimagetool.AppImage"

APPDIR="$WORK/ynfo.AppDir"
mkdir -p "$APPDIR/usr/share/applications" \
         "$APPDIR/usr/share/icons/hicolor/256x256/apps"
cp -r "$IMAGE/bin" "$IMAGE/lib" "$APPDIR/usr/"
# appimagetool looks for a desktop file named after the AppDir at its root.
cp linux/ynfo.desktop "$APPDIR/ynfo.desktop"
cp linux/ynfo.desktop "$APPDIR/usr/share/applications/dev.adamve.ynfo.desktop"
ICON=$(find desktopApp/build/compose/default-resources -name 'default-icon-linux.png' | head -1)
cp "$ICON" "$APPDIR/usr/share/icons/hicolor/256x256/apps/dev.adamve.ynfo.png"
cp linux/AppRun "$APPDIR/AppRun"
chmod +x "$APPDIR/AppRun"

# appimagetool writes <name>-<arch>.AppImage into the current directory.
(
  cd "$WORK"
  ARCH=x86_64 "./appimagetool.AppImage" --appimage-extract-and-run "$APPDIR"
)

mkdir -p "$OUT"
find "$WORK" -maxdepth 1 -name '*.AppImage' ! -name 'appimagetool*' -exec cp -f {} "$OUT/" \;
echo "AppImage:"
ls -1 "$OUT"/*.AppImage
