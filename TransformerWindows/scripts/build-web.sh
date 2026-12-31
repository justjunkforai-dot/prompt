#!/bin/bash
# Builds TransformerWeb.exe, which shows web pages for the app: native/web → build/web/TransformerWeb.exe
# Needs llvm-mingw (LLVM_MINGW, or /opt/llvm-mingw), curl and unzip. The web engine itself is part of Windows.
set -euo pipefail
HERE="$(cd "$(dirname "$0")/.." && pwd)"
TOOLS="${LLVM_MINGW:-/opt/llvm-mingw}/bin"
OUT="$HERE/build/web"; WORK="$HERE/build/web-parts"
VERSION=1.0.4443.33
SUM=a570cb0767db31c525040c4f889aa32cedbd71ff92d5fc2e0e98b85f9530d44b
mkdir -p "$OUT" "$WORK"

SDK="$WORK/sdk-$VERSION"
if [ ! -f "$SDK/build/native/include/WebView2.h" ]; then
  curl -fsSL --retry 5 -o "$WORK/sdk.zip" "https://api.nuget.org/v3-flatcontainer/microsoft.web.webview2/$VERSION/microsoft.web.webview2.$VERSION.nupkg"
  echo "$SUM  $WORK/sdk.zip" | sha256sum -c -
  rm -rf "$SDK"; mkdir -p "$SDK"; unzip -q "$WORK/sdk.zip" 'build/native/*' LICENSE.txt -d "$SDK"; rm "$WORK/sdk.zip"
fi

# Linux is particular about capital letters.
echo '#include <eventtoken.h>' > "$WORK/EventToken.h"
"$TOOLS/x86_64-w64-mingw32-windres" -I "$HERE/native/web" "$HERE/native/web/web.rc" "$WORK/web.o"
# The SDK's header is written for another compiler, so its warnings say nothing about ours.
"$TOOLS/x86_64-w64-mingw32-clang++" -std=c++20 -Os -Wall -Wextra -Wno-parentheses -Wno-missing-field-initializers -fms-extensions -fno-exceptions -fno-rtti -fno-emulated-tls -ffunction-sections -fdata-sections -D_WIN32_WINNT=0x0A00 -DNTDDI_VERSION=0x0A00000B \
  -isystem "$SDK/build/native/include" -isystem "$WORK" "$HERE"/native/web/*.cpp "$WORK/web.o" "$SDK/build/native/x64/WebView2LoaderStatic.lib" \
  -o "$OUT/TransformerWeb.exe" -municode -mwindows -static -s -Wl,--gc-sections,--dynamicbase,--nxcompat,--high-entropy-va -ldwmapi -lshlwapi -lole32 -luser32 -lshell32 -ladvapi32 -lversion
cp "$SDK/LICENSE.txt" "$OUT/WebView2-LICENSE.txt"

# Nothing but what every Windows 10 brings along.
WANTED="$("$TOOLS/llvm-objdump" -p "$OUT/TransformerWeb.exe" | sed -n 's/.*DLL Name: //p' | sort -u)"
OTHER="$(echo "$WANTED" | grep -viE '^(advapi32|dwmapi|gdi32|kernel32|ole32|shell32|shlwapi|user32|version|api-ms-win-crt-[a-z0-9-]+)\.dll$' || true)"
[ -z "$OTHER" ] || { echo "It needs something a PC may not have: $OTHER"; exit 1; }
echo "CHECKED TransformerWeb.exe: $(stat -c %s "$OUT/TransformerWeb.exe") bytes"
