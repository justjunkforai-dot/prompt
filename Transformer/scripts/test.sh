#!/bin/bash
# Runs every test on an iPhone simulator. Results, converted files and screenshots go to /tmp/results.
set -uo pipefail
cd "$(dirname "$0")/.."
# A commit message with "[tests: testOne testTwo]" runs only those, for quick rounds. Plain commits run everything.
# PART is "engine" or "screens", so that several Macs can share the work. Without it, one does both.
# "screens-1" and "screens-2" are every other one of the walks through the app.
case "${PART:-}" in engine) ALL=TransformerTests ;; screens*) ALL=TransformerUITests ;; *) ALL= ;; esac
ONLY=()
NAMES=$(sed -n 's/.*\[tests: \([^]]*\)\].*/\1/p' <<< "${COMMIT_MESSAGE:-}")
for name in $NAMES; do
  if grep -q "func $name(" UITests/*.swift; then target=TransformerUITests/ScreenTests; else target=TransformerTests/$(basename "$(grep -l "func $name(" Tests/*.swift | head -1)" .swift); fi
  if [ -z "$ALL" ] || [ "$ALL" = "${target%/*}" ]; then ONLY+=("-only-testing:$target/$name"); fi
done
if [ -n "$NAMES" ] && [ ${#ONLY[@]} -eq 0 ]; then echo "None of the named tests are in this part."; exit 0; fi
if [ -z "$NAMES" ] && [ -n "$ALL" ]; then ONLY=("-only-testing:$ALL"); fi
case "${PART:-}" in screens-[12])
  if [ -z "$NAMES" ]; then
    ONLY=()
    for name in $(grep -oh "func test[A-Za-z0-9]*" UITests/*.swift | awk -v half="${PART#screens-}" 'NR % 2 == half % 2 { print $2 }'); do ONLY+=("-only-testing:TransformerUITests/ScreenTests/$name"); done
  fi ;;
esac
echo "Tests: ${ONLY[*]:-all}"

# Intel Macs with macOS 15 couldn't start the iOS 26 simulator, so they test on iOS 18 with their default Xcode.
if [ "$(uname -m)" = arm64 ] || [ "$(sw_vers -productVersion | cut -d. -f1)" -ge 26 ]; then . scripts/newest-xcode.sh; else xcodebuild -version; fi
mkdir -p /tmp/results build

# Samples only a Mac can make.
STAGE=$(mktemp -d); mkdir "$STAGE/root"; echo "Hello from a disk image" > "$STAGE/root/hello.txt"
hdiutil create -quiet -srcfolder "$STAGE/root" -volname Hello -format UDZO "$STAGE/disk.dmg" && cp "$STAGE/disk.dmg" Tests/Fixtures/
pkgbuild --quiet --root "$STAGE/root" --identifier com.example.hello --version 1 "$STAGE/installer.pkg" && cp "$STAGE/installer.pkg" Tests/Fixtures/

SDK_VERSION=$(xcrun --sdk iphonesimulator --show-sdk-version)
# A little website for the downloader to visit.
python3 scripts/site.py Tests/Site >/tmp/results/site.log 2>&1 &
SITE=$!
trap 'kill $SITE' EXIT

# The newest iPhone whose iOS this Xcode knows.
DEVICE=$(xcrun simctl list devices available -j | SDK_VERSION=$SDK_VERSION python3 -c '
import json, os, re, sys
numbers = lambda text: tuple(map(int, re.findall(r"\d+", text)))
newest = numbers(os.environ["SDK_VERSION"])[:2]
found = [(numbers(runtime.split("iOS-")[1])[:2], numbers(d["name"]), d["name"], d["udid"])
         for runtime, devices in json.load(sys.stdin)["devices"].items() if "iOS-" in runtime
         for d in devices if re.fullmatch(r"iPhone \d+( Pro)?", d["name"])]
print(max(f for f in found if f[0] <= newest)[3])')
echo "Simulator: $(xcrun simctl list devices | grep "$DEVICE"), SDK $SDK_VERSION"
xcrun simctl boot "$DEVICE" 2>/dev/null
. scripts/get-xcodegen.sh
scripts/get-downloader.sh || exit 1
xcodegen generate --quiet || exit 1
# A test that wants to be filmed writes a name into this file, waits for "filming", and removes the name when it's done.
rm -f /tmp/results/film /tmp/results/filming /tmp/results/frames.txt /tmp/results/step /tmp/results/feed.txt
( while sleep 0.3; do
    [ -s /tmp/results/film ] || continue
    name=$(cat /tmp/results/film)
    xcrun simctl io "$DEVICE" recordVideo --codec h264 --force "/tmp/results/$name.mov" >/tmp/results/camera.txt 2>&1 & camera=$!
    # On a busy Mac the camera can take half a minute until it has its first picture.
    while [ -f /tmp/results/film ]; do
      if [ ! -f /tmp/results/filming ] && grep -q "Recording started" /tmp/results/camera.txt; then touch /tmp/results/filming; fi
      sleep 0.2
    done
    rm -f /tmp/results/filming
    kill -INT $camera; wait $camera
  done ) &
FILMING=$!
# A test that wants a link to be opened from outside writes it into this file.
rm -f /tmp/results/link
( while sleep 0.5; do
    [ -s /tmp/results/link ] || continue
    link=$(cat /tmp/results/link); rm -f /tmp/results/link
    xcrun simctl openurl "$DEVICE" "$link"
  done ) &
LINKS=$!
# When the app says that it's stuck, look at what it's doing.
rm -f /tmp/results/hang
( while sleep 1; do
    [ -s /tmp/results/hang ] || continue
    sample "$(cat /tmp/results/hang)" 2 -file /tmp/results/sample.txt >/dev/null 2>&1
    echo "error: HANG"; sed -n '/Call graph/,/^    [0-9]* Thread/p' /tmp/results/sample.txt | head -n 5
    awk '/Call graph/{on=1} on' /tmp/results/sample.txt | grep -v "^ *$" | head -n 240 | sed 's/  *\(\[0x\|(in \).*//; s/^ *[+!:| ]*//' | awk '!seen[$0]++' | head -n 130 | cut -c1-190 | sed 's/^/HANG /'
    rm -f /tmp/results/hang; sleep 20
  done ) &
HANGS=$!
trap 'kill $SITE $FILMING $LINKS $HANGS 2>/dev/null' EXIT
export TEST_RUNNER_RESULTS=/tmp/results
export TEST_RUNNER_TRANSFORMER_DEBUG=1  # the downloader then reports where it is when something takes long
# Smoothness is only worth measuring in code that's built like the real app.
FAST=(); if [[ "${PART:-}" == screens* ]]; then FAST=(SWIFT_OPTIMIZATION_LEVEL=-O GCC_OPTIMIZATION_LEVEL=2); fi
# Results are shown as they happen, and a test that hangs is stopped instead of taking the whole run with it.
# Signed, like on a phone: iOS doesn't tell its Shortcuts service about apps without a signature, and every button for Control Center then stops the widgets.
xcodebuild test -project Transformer.xcodeproj -scheme Transformer -destination "id=$DEVICE" -derivedDataPath build/simulator ${ONLY[@]+"${ONLY[@]}"} \
  -test-timeouts-enabled YES -default-test-execution-time-allowance 420 -maximum-test-execution-time-allowance 900 \
  ${FAST[@]+"${FAST[@]}"} ONLY_ACTIVE_ARCH=YES CODE_SIGNING_ALLOWED=YES CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY=- CODE_SIGN_STYLE=Manual DEVELOPMENT_TEAM= 2>&1 | tee /tmp/results/xcodebuild.log \
  | grep --line-buffered -E "error:|Undefined symbols|duplicate symbol|^ld:|CHECKED|Test Case .*(started|passed|failed)|Executed|has crashed|Fatal|exceeded|Timeout \(|^  File \"|^Python: |TEST (BUILD )?(SUCCEEDED|FAILED)" | cut -c1-1500
status=${PIPESTATUS[0]}
# What iOS lets widgets do also depends on which iOS they say they were made for. "[older widgets too]" looks at the bench once more with widgets that say iOS 26.
if [[ "${COMMIT_MESSAGE:-}" == *"[older widgets too]"* ]] && [[ "${SDK_VERSION%%.*}" -ge 27 ]]; then
  bundle=build/simulator/Build/Products/Debug-iphonesimulator/Transformer.app; widgets=$bundle/PlugIns/TransformerWidgets.appex
  for one in "$widgets" "$bundle"; do codesign -d --entitlements "$STAGE/$(basename "$one").plist" --xml "$one" 2>/dev/null; done
  xcrun vtool -show-build "$widgets/TransformerWidgets" | grep -E "platform|sdk|minos" | tr '\n' ' '; echo
  xcrun vtool -set-build-version iossim 18.0 26.0 -replace -output "$STAGE/older" "$widgets/TransformerWidgets" && cp "$STAGE/older" "$widgets/TransformerWidgets" && chmod +x "$widgets/TransformerWidgets"
  for one in "$widgets" "$bundle"; do codesign -f -s - --entitlements "$STAGE/$(basename "$one").plist" "$one" 2>&1 | tail -1; done
  echo "CHECKED older widgets: $(xcrun vtool -show-build "$widgets/TransformerWidgets" | grep -E "sdk|minos" | tr -s ' \n' ' ')"
  TEST_RUNNER_LAB=older xcodebuild test-without-building -project Transformer.xcodeproj -scheme Transformer -destination "id=$DEVICE" -derivedDataPath build/simulator -only-testing:TransformerUITests/ScreenTests/testSpinLab \
    -test-timeouts-enabled YES -default-test-execution-time-allowance 420 2>&1 | grep --line-buffered -E "error:|CHECKED|Test Case .*(started|passed|failed)" | cut -c1-1500
fi
rm -f /tmp/results/film; sleep 3  # lets the camera finish
# What the app told its widgets, and what they asked.
[ ! -f /tmp/results/feed.txt ] || tail -n 120 /tmp/results/feed.txt | cut -c1-300 | sed 's/^/FEED /'
sed -n '/SCREEN-TREE/,/^Path to element/p' /tmp/results/xcodebuild.log | cut -c1-200 | head -n 160
if grep -q "Unable to find a destination" /tmp/results/xcodebuild.log; then grep -A 40 "Unable to find a destination" /tmp/results/xcodebuild.log; fi
if [ $status -ne 0 ]; then
  sleep 5; python3 scripts/crash-report.py
  # A crash report of the widgets doesn't say what went wrong in there, the simulator's own diary does.
  xcrun simctl spawn "$DEVICE" log show --style compact --last 75m --predicate 'process BEGINSWITH "TransformerWid" OR (process == "chronod" AND eventMessage CONTAINS "transformer")' > /tmp/results/widgets.log 2>&1 || true
  echo "DIARY $(wc -l < /tmp/results/widgets.log) lines"
  # What the widgets say themselves comes first, and most of all why they stopped.
  { grep -iE "fatal error|precondition|assertion fail|^[0-9: .-]+ F +Transformer" /tmp/results/widgets.log | head -n 12
    grep -E "TransformerWid" /tmp/results/widgets.log | grep -iE "error|fail|unable|metadata|intent" | grep -v "SecTask\|XPCErrors" | head -n 40
    grep -iE "chronod.*(crash|terminated|fail|error)" /tmp/results/widgets.log | grep -v "placeholder.store\|archiving\|replication" | head -n 20
  } | sed -E 's/^[0-9-]+ //; s/0x[0-9a-f]+//g' | awk '{k=$0; sub(/^[^ ]+ +/, "", k); if (!seen[k]++) print}' | cut -c1-600 | sed 's/^/DIARY /'
  # The descriptions of the buttons' actions, without which iOS doesn't know them.
  find build/simulator/Build/Products -name "extract.actionsdata" | grep -v "Tests\|\.framework" | while read -r file; do
    echo "ACTIONS $file: $(python3 -c 'import json,sys; print(sorted(json.load(open(sys.argv[1])).get("actions", {})))' "$file" 2>&1 | cut -c1-600)"
  done
fi
# Small copies of the screenshots in the log, for reviewing a run without downloading its results.
for shot in /tmp/results/screens/*.png; do
  [ -f "$shot" ] || continue
  sips -s format jpeg -s formatOptions 60 -Z 900 "$shot" --out "$STAGE/shot.jpg" >/dev/null 2>&1
  echo "SCREEN $(basename "$shot" .png) $(base64 -i "$STAGE/shot.jpg" | tr -d '\n')"
done
# How busy the app was while things moved: the longest it took for one picture, per step.
[ -f /tmp/results/frames.txt ] && awk '{ i = index($0, " fps "); step = substr($0, 1, i - 1); split(substr($0, i + 1), v, " "); n[step]++; fps[step] += v[2]; if (v[4] > most[step]) most[step] = v[4]; busy[step] += v[6]; late[step] += v[8]; if (!(step in at)) { at[step] = ++count; name[count] = step } }
  END { for (i = 1; i <= count; i++) { s = name[i]; printf "FRAMES %-20s %3d parts  %3.0f fps  busy %3.0f%%  late %d  longest %.0f ms\n", s, n[s], fps[s] / n[s], busy[s] / n[s], late[s], most[s] } }' /tmp/results/frames.txt
for film in /tmp/results/*.mov; do
  [ -f "$film" ] || continue
  small="$STAGE/$(basename "$film" .mov).mp4"
  avconvert --source "$film" --output "$small" --preset Preset960x540 --replace >/dev/null 2>&1 || cp "$film" "$small"
  echo "FILM-SIZE $(stat -f %z "$film") $(stat -f %z "$small")"
  if [ "$(stat -f %z "$small")" -lt 100000000 ]; then base64 -i "$small" | tr -d '\n' | fold -w 60000 | sed "s/^/FILM $(basename "$film" .mov) /"; echo; fi
done
exit $status
