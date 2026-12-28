#!/bin/bash
# Runs every test on an iPhone simulator. Results, converted files and screenshots go to /tmp/results.
set -uo pipefail
cd "$(dirname "$0")/.."
. scripts/newest-xcode.sh
mkdir -p /tmp/results build

# Samples only a Mac can make.
STAGE=$(mktemp -d); mkdir "$STAGE/root"; echo "Hello from a disk image" > "$STAGE/root/hello.txt"
hdiutil create -quiet -srcfolder "$STAGE/root" -volname Hello -format UDZO "$STAGE/disk.dmg" && cp "$STAGE/disk.dmg" Tests/Fixtures/
pkgbuild --quiet --root "$STAGE/root" --identifier com.example.hello --version 1 "$STAGE/installer.pkg" && cp "$STAGE/installer.pkg" Tests/Fixtures/

DEVICE=$(xcrun simctl list devices available -j | python3 -c '
import json, sys, re
found = [(tuple(map(int, re.findall(r"\d+", runtime)[-2:])), d["name"], d["udid"])
         for runtime, devices in json.load(sys.stdin)["devices"].items() if "iOS" in runtime
         for d in devices if re.fullmatch(r"iPhone \d+( Pro)?", d["name"])]
print(max(found)[2])')
echo "Simulator: $(xcrun simctl list devices | grep "$DEVICE")"
xcrun simctl boot "$DEVICE" 2>/dev/null
xcodegen generate --quiet || exit 1
export TEST_RUNNER_RESULTS=/tmp/results
xcodebuild test -project Transformer.xcodeproj -scheme Transformer -destination "id=$DEVICE" -derivedDataPath build/simulator \
  ARCHS="$(uname -m)" CODE_SIGNING_ALLOWED=NO > /tmp/results/xcodebuild.log 2>&1
status=$?
grep -E "error:|Undefined symbols|duplicate symbol|^ld:|CHECKED|Test Case .*(passed|failed)|Executed|crashed|Fatal" /tmp/results/xcodebuild.log | sort -u | cut -c1-1500 | head -n 200
# Small copies of the screenshots in the log, for reviewing a run without downloading its results.
for shot in /tmp/results/screens/*.png; do
  [ -f "$shot" ] || continue
  sips -s format jpeg -s formatOptions 60 -Z 900 "$shot" --out "$STAGE/shot.jpg" >/dev/null 2>&1
  echo "SCREEN $(basename "$shot" .png) $(base64 -i "$STAGE/shot.jpg" | tr -d '\n')"
done
exit $status
