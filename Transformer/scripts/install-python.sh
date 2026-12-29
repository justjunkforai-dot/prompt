#!/bin/bash
# Xcode build step: puts Python, the download engines and Downloader/grab.py into the app.
# iOS only loads code from frameworks, so every compiled Python module becomes a small one.
set -euo pipefail
APP="$CODESIGNING_FOLDER_PATH"
FROM="$PROJECT_DIR/build/python"
XC="$FROM/Python.xcframework"
if [ "$EFFECTIVE_PLATFORM_NAME" = -iphonesimulator ]; then SLICE="$XC/ios-arm64_x86_64-simulator"; else SLICE="$XC/ios-arm64"; fi
ARCH=${ARCHS%% *}
LIB="$APP/python/lib/python3.13"
mkdir -p "$LIB" "$APP/Frameworks" "$APP/python/app"
rsync -a --delete --exclude test --exclude tests --exclude idlelib --exclude tkinter --exclude turtledemo --exclude turtle.py --exclude ensurepip \
  --exclude pydoc_data --exclude __pycache__ --exclude 'config-*' --exclude lib-dynload "$XC/lib/python3.13/" "$LIB/"
rsync -a --exclude 'libpython*' --exclude '_test*' --exclude '_xx*' --exclude 'xx*' --exclude '_ctypes_test*' --exclude __pycache__ "$SLICE/lib-$ARCH/python3.13/" "$LIB/"
rsync -a --delete --exclude __pycache__ --exclude '*.data' "$FROM/packages/" "$APP/python/packages/"
cp "$PROJECT_DIR/Downloader/grab.py" "$APP/python/app/"

find "$LIB/lib-dynload" -name '*.so' | while read -r so; do
  name=$(basename "$so" | cut -d. -f1)
  framework="Frameworks/$name.framework"
  mkdir -p "$APP/$framework"
  mv "$so" "$APP/$framework/$name"
  # Python follows these two notes from the module to its framework and back.
  echo "$framework/$name" > "${so%.so}.fwork"
  relative=${so#"$APP"/}
  echo "${relative%.so}.fwork" > "$APP/$framework/$name.origin"
  cat > "$APP/$framework/Info.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
<key>CFBundleExecutable</key><string>$name</string>
<key>CFBundleIdentifier</key><string>$PRODUCT_BUNDLE_IDENTIFIER.python.$(echo "$name" | tr _ -)</string>
<key>CFBundleInfoDictionaryVersion</key><string>6.0</string>
<key>CFBundleName</key><string>$name</string>
<key>CFBundlePackageType</key><string>FMWK</string>
<key>CFBundleShortVersionString</key><string>1.0</string>
<key>CFBundleVersion</key><string>1</string>
<key>CFBundleSupportedPlatforms</key><array><string>$([ "$EFFECTIVE_PLATFORM_NAME" = -iphonesimulator ] && echo iPhoneSimulator || echo iPhoneOS)</string></array>
<key>MinimumOSVersion</key><string>13.0</string>
</dict></plist>
PLIST
  if [ -n "${EXPANDED_CODE_SIGN_IDENTITY:-}" ] && [ "${CODE_SIGNING_ALLOWED:-YES}" != NO ]; then
    codesign --force --sign "$EXPANDED_CODE_SIGN_IDENTITY" --timestamp=none "$APP/$framework"
  fi
done
echo "Python: $(find "$APP/Frameworks" -name '*.origin' | wc -l | tr -d ' ') modules, $(du -sh "$APP/python" | cut -f1)"
