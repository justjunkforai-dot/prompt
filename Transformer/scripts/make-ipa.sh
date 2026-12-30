#!/bin/bash
# Builds build/Transformer.ipa: the tool that installs it signs it with your own Apple ID.
# build/Transformer-without-widgets.ipa is the same app for when that tool can't deal with widgets.
set -euo pipefail
cd "$(dirname "$0")/.."
. scripts/newest-xcode.sh
. scripts/get-xcodegen.sh
scripts/get-downloader.sh || exit 1
xcodegen generate --quiet
xcodebuild -project Transformer.xcodeproj -scheme Transformer -configuration Release -sdk iphoneos -destination generic/platform=iOS \
  -derivedDataPath build/device CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY="" build > build/device.log 2>&1 \
  || { grep -E "error|Undefined|duplicate symbol|ld:" build/device.log | sort -u | head -n 80; exit 1; }
STAGE=$(mktemp -d)
mkdir "$STAGE/Payload"
cp -R build/device/Build/Products/Release-iphoneos/Transformer.app "$STAGE/Payload/"
/usr/libexec/PlistBuddy -c "Print :CFBundleIdentifier" -c "Print :MinimumOSVersion" -c "Print :CFBundleDisplayName" "$STAGE/Payload/Transformer.app/Info.plist"
xcrun lipo -info "$STAGE/Payload/Transformer.app/Transformer"
# A signature that belongs to nobody. It only carries the wish for a folder that the app and its widgets share, so that the
# installing tool knows about it.
APP="$STAGE/Payload/Transformer.app"
seal() { codesign --force --sign - --timestamp=none "$@" 2> "$STAGE/codesign.txt" || { cat "$STAGE/codesign.txt"; exit 1; }; }
find "$APP" -name '*.dylib' -print0 | while IFS= read -r -d '' library; do seal "$library"; done
for framework in "$APP"/Frameworks/*.framework; do seal "$framework"; done
WIDGETS="$APP/PlugIns/TransformerWidgets.appex"
/usr/libexec/PlistBuddy -c "Print :CFBundleIdentifier" -c "Print :MinimumOSVersion" "$WIDGETS/Info.plist"
seal --entitlements build/Widgets.entitlements "$WIDGETS"
seal --entitlements build/App.entitlements "$APP"
codesign --verify --deep "$APP" || echo "warning: the signature has a hole"
codesign -d --entitlements - --xml "$WIDGETS" 2>/dev/null | grep -o "group\.[a-z.]*"
(cd "$STAGE" && zip -qry Transformer.ipa Payload)
cp "$STAGE/Transformer.ipa" build/Transformer.ipa
rm -r "$APP/PlugIns"
codesign --force --sign - --timestamp=none "$APP" 2>/dev/null
(cd "$STAGE" && zip -qry Transformer-without-widgets.ipa Payload)
cp "$STAGE/Transformer-without-widgets.ipa" build/
echo "Frameworks: $(ls "$APP/Frameworks" | wc -l)"; ls -lh build/*.ipa
