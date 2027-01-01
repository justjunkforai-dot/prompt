#!/bin/bash
# walk.sh API APP.apk WALK.apk OUT   Starts an emulator with this version of Android, installs the app and walks through it.
# ONLY="FilesWalk#moving,MusicWalk" walks only there, LONGEST is after how many seconds it gives up. Pictures and the log land in OUT. Needs the Android SDK and /dev/kvm.
set -euo pipefail
API=$1 APP=$2 WALK=$3 OUT=$4
SDK=${ANDROID_HOME:?}
KIND=$([ "$API" -ge 30 ] && echo google_apis || echo default)
IMAGE="system-images;android-$API;$KIND;x86_64"
mkdir -p "$OUT"
{ yes 2>/dev/null || true; } | "$SDK/cmdline-tools/latest/bin/sdkmanager" emulator platform-tools "$IMAGE" > /dev/null
export ANDROID_AVD_HOME=${ANDROID_AVD_HOME:-$HOME/.android/avd}
mkdir -p "$ANDROID_AVD_HOME"
echo no | "$SDK/cmdline-tools/latest/bin/avdmanager" create avd --force --name walk --package "$IMAGE" --device pixel_7 > /dev/null
printf 'hw.ramSize=4096\nhw.cpu.ncore=4\ndisk.dataPartition.size=6G\nhw.keyboard=yes\n' >> "$ANDROID_AVD_HOME/walk.avd/config.ini"
"$SDK/emulator/emulator" -avd walk -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect > "$OUT/emulator.log" 2>&1 &
PHONE=$!
trap 'kill $PHONE 2>/dev/null || true' EXIT
adb=("$SDK/platform-tools/adb")
timeout 240 "${adb[@]}" wait-for-device
for _ in $(seq 120); do [ "$("${adb[@]}" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
"${adb[@]}" shell settings put global window_animation_scale 1
"${adb[@]}" shell settings put secure immersive_mode_confirmations confirmed
"${adb[@]}" logcat -c || true
"${adb[@]}" install -r -g "$APP" || "${adb[@]}" install -r "$APP"
"${adb[@]}" install -r "$WALK"
"${adb[@]}" shell rm -rf /data/local/tmp/walk
only=()
if [ -n "${ONLY:-}" ]; then only=(-e class "$(tr ',' '\n' <<< "$ONLY" | sed 's/^ */com.transformer.walk./' | paste -sd,)"); fi
# It says what it's doing while it does it, and when the emulator dies there's no use in waiting.
( while kill -0 $PHONE 2>/dev/null; do sleep 2; done; echo "THE EMULATOR DIED" | tee -a "$OUT/walk.txt"; "${adb[@]}" kill-server 2>/dev/null ) &
WATCH=$!
trap 'kill $WATCH $PHONE 2>/dev/null || true' EXIT
timeout ${LONGEST:-1800} "${adb[@]}" shell am instrument -w -r "${only[@]}" com.transformer.walk/androidx.test.runner.AndroidJUnitRunner > "$OUT/walk.txt" 2>&1 || { [ $? -ne 124 ] || echo "OUT OF TIME" >> "$OUT/walk.txt"; }
timeout 60 "${adb[@]}" logcat -d > "$OUT/logcat.txt" || true
timeout 120 "${adb[@]}" pull /data/local/tmp/walk "$OUT/screens" > /dev/null || true
if grep -q "THE EMULATOR DIED" "$OUT/walk.txt"; then tail -n 30 "$OUT/emulator.log" | cut -c1-300; fi
# In plain words
python3 - "$OUT" "$API" <<'PY'
import re, sys, pathlib
out, api = pathlib.Path(sys.argv[1]), sys.argv[2]
text = (out / 'walk.txt').read_text(errors='replace')
names = {'0': 'passed', '-1': 'FAILED', '-2': 'FAILED', '-3': 'skipped', '-4': 'skipped'}
bad = 0
for block in re.split(r'(?=INSTRUMENTATION_STATUS: class=)', text):
    code = re.search(r'INSTRUMENTATION_STATUS_CODE: (-?\d+)', block)
    if not code or code[1] == '1': continue
    name = re.search(r'test=(\S+)', block)
    result = names.get(code[1], code[1])
    bad += result == 'FAILED'
    why = re.search(r'stack=([\s\S]*?)INSTRUMENTATION_STATUS', block)
    print(f'WALK Android {api}: {name[1] if name else "?"} {result}' + (('\n    ' + '\n    '.join(why[1].strip().splitlines()[:9])) if why else ''))
log = (out / 'logcat.txt').read_text(errors='replace').splitlines()
# How long each one took
began = {}
for line in log:
    step = re.search(r'^\S+ (\d+):(\d+):(\d+)\S* .*TestRunner\s*: (started|finished): (\w+)', line)
    if not step: continue
    now = int(step[1]) * 3600 + int(step[2]) * 60 + int(step[3])
    if step[4] == 'started': began[step[5]] = now
    else: print(f'WALK Android {api}: {step[5]} took {(now - began.pop(step[5], now)) % 86400} s')
if 'OK (' not in text and not bad: print(f'WALK Android {api}: ' + ('the time was up' if 'OUT OF TIME' in text else 'it broke off') + (f' during {", ".join(began)}' if began else '') + '\n' + text[-1500:]); bad = 1
for line in log:
    if ' WALK ' in line or 'WALK    :' in line: print('CHECKED ' + re.sub(r'^.*?WALK\s*:\s*', '', line)[:3200])
    if re.search(r' Transformer\s*: ', line): print('CHECKED the app says: ' + re.sub(r'^.*? Transformer\s*:\s*', '', line)[:600])
for n, line in enumerate(log):
    if 'FATAL EXCEPTION' in line or 'Fatal signal' in line: print('CRASH ' + '\n    '.join(log[n:n + 22] + [l for m, l in enumerate(log[n + 22:n + 200], n + 22) if any('Caused by' in log[k] for k in range(m - 6, m + 1))]))
sys.exit(1 if bad else 0)
PY
