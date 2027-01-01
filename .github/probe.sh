#!/bin/bash
# probe.sh API APP.apk WISHES STILL GPU   Opens the app on an emulator and says what becomes of it, second by second. For when an emulator dies.
set -uo pipefail
API=$1 APP=$2 WISHES=$3 STILL=$4 GPU=${5:-swiftshader_indirect}
SDK=${ANDROID_HOME:?}; adb=("$SDK/platform-tools/adb"); IMAGE="system-images;android-$API;google_apis;x86_64"; NAME=com.transformer.anyformat
{ yes 2>/dev/null || true; } | "$SDK/cmdline-tools/latest/bin/sdkmanager" emulator platform-tools "$IMAGE" > /dev/null
export ANDROID_AVD_HOME=$HOME/.android/avd; mkdir -p "$ANDROID_AVD_HOME"
echo no | "$SDK/cmdline-tools/latest/bin/avdmanager" create avd --force --name walk --package "$IMAGE" --device pixel_7 > /dev/null
printf 'hw.ramSize=4096\nhw.cpu.ncore=4\ndisk.dataPartition.size=6G\nhw.keyboard=yes\n' >> "$ANDROID_AVD_HOME/walk.avd/config.ini"
"$SDK/emulator/emulator" -version | head -2
ulimit -c unlimited; sudo sysctl -qw kernel.core_pattern=/tmp/core.%e.%p
"$SDK/emulator/emulator" -avd walk -no-window -no-audio -no-boot-anim -no-snapshot -gpu "$GPU" > emulator.log 2>&1 &
PHONE=$!
timeout 240 "${adb[@]}" wait-for-device
for _ in $(seq 120); do [ "$(timeout 9 "${adb[@]}" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
timeout 120 "${adb[@]}" install -r -g "$APP"
[ "$STILL" = still ] && "${adb[@]}" shell settings put global animator_duration_scale 0
"${adb[@]}" shell input keyevent KEYCODE_WAKEUP; "${adb[@]}" shell wm dismiss-keyguard
"${adb[@]}" shell setprop debug.transformer.start "$WISHES"
"${adb[@]}" logcat -c; "${adb[@]}" logcat > logcat.txt 2>&1 &
sleep 5; echo "before: $(grep -c . emulator.log) lines from the emulator"
died=; starts=0
for round in $(seq 1 ${ROUNDS:-10}); do
  kill -0 $PHONE 2>/dev/null || break
  timeout 9 "${adb[@]}" shell am force-stop $NAME; starts=$round
  timeout 20 "${adb[@]}" shell am start -n $NAME/.ui.MainActivity > start.txt 2>&1 || true; [ $round = 1 ] && cat start.txt
  for n in $(seq 1 14); do sleep 1; kill -0 $PHONE 2>/dev/null || { died=$n; break 2; }; done
  timeout 15 "${adb[@]}" shell true || { echo "it doesn't answer"; sleep 30; kill -0 $PHONE 2>/dev/null || { died=later; break; }; }
done
if [ -n "$died" ]; then wait $PHONE; echo "PROBE $API $WISHES $STILL $GPU: the phone died in start $starts after $died seconds, answer $?"; else echo "PROBE $API $WISHES $STILL $GPU: alive after $starts starts"; timeout 20 "${adb[@]}" exec-out screencap -p > screen.png; fi
core=$(ls -S /tmp/core.* 2>/dev/null | head -1)
if [ -n "$core" ]; then ls -la "$core"; df -h /tmp | tail -1; file "$core" | cut -c1-300; (sudo apt-get update -q; sudo apt-get install -y -q gdb) > apt.txt 2>&1 || tail -3 apt.txt; E=$SDK/emulator; exe=$(file "$core" | grep -oE "execfn: '[^']+'" | cut -d"'" -f2); echo "exe $exe"
  timeout 240 gdb -batch -ex "set solib-search-path $E/lib64:$E/lib64/qt/lib:$E/lib64/gles_swiftshader:$E/lib64/gles_angle:$E/lib64/vulkan" -ex "core-file $core" -ex bt -ex 'x/6i $rip' -ex 'info threads' "$exe" > gdb.txt 2>&1; grep -vE "^\[New LWP|warning: |^Reading" gdb.txt | cut -c1-260 | head -60; fi
echo "--- emulator"; tail -n 12 emulator.log | cut -c1-400
echo "--- phone"; grep -v "chatty" logcat.txt | tail -n 5 | cut -c1-200
echo "--- what it says about graphics"; grep -iE "skia|shader|gralloc|egl|vulkan|RenderThread|OpenGL|hwui" logcat.txt | tail -n 8 | cut -c1-200
kill $PHONE 2>/dev/null; true
