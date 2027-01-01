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
"${adb[@]}" shell monkey -p $NAME -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1
died=
for n in $(seq 1 60); do
  sleep 1
  kill -0 $PHONE 2>/dev/null || { died=$n; break; }
done
if [ -n "$died" ]; then wait $PHONE; echo "PROBE $API $WISHES $STILL $GPU: the phone died after $died seconds, answer $?"; elif ! timeout 9 "${adb[@]}" shell true; then echo "PROBE $API $WISHES $STILL $GPU: still dying after a minute"; sleep 40; else echo "PROBE $API $WISHES $STILL $GPU: alive after a minute"; timeout 20 "${adb[@]}" exec-out screencap -p > screen.png; timeout 9 "${adb[@]}" shell dumpsys gfxinfo $NAME | head -30; fi
core=$(ls -S /tmp/core.* 2>/dev/null | head -1)
if [ -n "$core" ]; then echo "--- where it died: $core"; sudo apt-get install -y -q gdb > /dev/null 2>&1; timeout 200 gdb -batch -ex bt -ex 'info registers rip' "$(ls "$SDK"/emulator/qemu/linux-x86_64/qemu-system-x86_64*headless* | head -1)" "$core" 2>/dev/null | grep -E "^#|^rip" | head -40; fi
echo "--- emulator"; tail -n 12 emulator.log | cut -c1-400
echo "--- phone"; grep -v "chatty" logcat.txt | tail -n 5 | cut -c1-200
echo "--- what it says about graphics"; grep -iE "skia|shader|gralloc|egl|vulkan|RenderThread|OpenGL|hwui" logcat.txt | tail -n 8 | cut -c1-200
kill $PHONE 2>/dev/null; true
