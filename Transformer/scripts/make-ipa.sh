#!/bin/bash
# Builds build/Transformer.ipa without a signature: the tool that installs it signs it with your own Apple ID.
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
(cd "$STAGE" && zip -qry Transformer.ipa Payload)
cp "$STAGE/Transformer.ipa" build/Transformer.ipa
echo "Frameworks: $(ls "$STAGE/Payload/Transformer.app/Frameworks" | wc -l)"; ls -lh build/Transformer.ipa
