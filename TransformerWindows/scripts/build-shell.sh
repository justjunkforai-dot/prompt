#!/bin/bash
# Builds shell.dll (everything that makes the app a real app of Windows, see native/shell) and TransformerOpen.exe, on Linux.
#   LLVM_MINGW=<https://github.com/mstorsjo/llvm-mingw> scripts/build-shell.sh      →  build/native/windows
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
TOOLS=${LLVM_MINGW:-/opt/llvm-mingw}/bin/x86_64-w64-mingw32
JAVA=${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}
OUT=$ROOT/build/native/windows
WORK=$(mktemp -d); trap 'rm -rf "$WORK"' EXIT
mkdir -p "$OUT" "$WORK/java"
# Not the ones for Linux that lie in the folder below.
cp "$JAVA"/include/{jni,jawt}.h "$ROOT"/native/shell/java/*.h "$WORK/java/"
FLAGS=(-std=c++20 -O2 -DUNICODE -D_UNICODE -D_WIN32_WINNT=0x0A00 -DWINVER=0x0A00 -DNTDDI_VERSION=0x0A00000C -fno-exceptions -fno-rtti -ffunction-sections -Wall -Wno-missing-field-initializers -Wno-unknown-pragmas -I"$WORK/java" -I"$WORK")

# Name, picture and version in Explorer, and "I know about screens with many dots, long paths and all letters of the world".
cat > "$WORK/open.manifest" <<'XML'
<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<assembly xmlns="urn:schemas-microsoft-com:asm.v1" manifestVersion="1.0">
  <trustInfo xmlns="urn:schemas-microsoft-com:asm.v3"><security><requestedPrivileges><requestedExecutionLevel level="asInvoker" uiAccess="false"/></requestedPrivileges></security></trustInfo>
  <compatibility xmlns="urn:schemas-microsoft-com:compatibility.v1"><application><supportedOS Id="{8e0f7a12-bfb3-4fe8-b9a5-48fd50a15a9a}"/></application></compatibility>
  <application xmlns="urn:schemas-microsoft-com:asm.v3"><windowsSettings><longPathAware xmlns="http://schemas.microsoft.com/SMI/2016/WindowsSettings">true</longPathAware></windowsSettings></application>
</assembly>
XML
cat > "$WORK/open.rc" <<RC
1 ICON "$ROOT/packaging/icon.ico"
1 24 "$WORK/open.manifest"
1 VERSIONINFO FILEVERSION 1,0,0,0
{ BLOCK "StringFileInfo" { BLOCK "040904b0" { VALUE "FileDescription", "Transformer" VALUE "ProductName", "Transformer" } } BLOCK "VarFileInfo" { VALUE "Translation", 0x409, 1200 } }
RC
cd "$ROOT/native/shell"
for file in *.cpp; do echo "$file"; done | xargs -P 2 -I{} "$TOOLS-clang++" "${FLAGS[@]}" -c {} -o "$WORK/{}.o"
"$TOOLS-windres" "$WORK/open.rc" "$WORK/open.res.o"
LINK=(-static -s -Wl,--gc-sections)
"$TOOLS-clang++" "${LINK[@]}" -shared -o "$WORK/shell.dll" $(ls "$WORK"/*.cpp.o | grep -v open.cpp) \
  -lole32 -loleaut32 -luuid -lshell32 -lshlwapi -luser32 -lgdi32 -ladvapi32 -ldwmapi -lshcore -lpropsys -lwindowscodecs -lruntimeobject -lcomctl32 -lcrypt32 -lpowrprof -lhid -lsetupapi -lwiaguid -lsapi
"$TOOLS-clang++" "${LINK[@]}" -municode -mwindows -o "$WORK/TransformerOpen.exe" "$WORK/open.cpp.o" "$WORK/open.res.o" -lshell32 -lshlwapi -ladvapi32 -luser32
# Nothing may be asked for that a Windows without extras doesn't have.
"${TOOLS%/*}/llvm-objdump" -p "$WORK/shell.dll" "$WORK/TransformerOpen.exe" | sed -n 's/.*DLL Name: //p' | sort -uf > "$WORK/needs"
if grep -viE '^(api-ms-win-.*|kernel32|user32|gdi32|advapi32|ole32|oleaut32|shell32|shlwapi|dwmapi|shcore|propsys|windowscodecs|comctl32|crypt32|powrprof|hid|setupapi|combase|ntdll|ucrtbase|uxtheme|xinput1_4)\.dll$' "$WORK/needs"; then echo "These aren't on every Windows." >&2; exit 1; fi
mv "$WORK/shell.dll" "$WORK/TransformerOpen.exe" "$OUT/"
ls -l "$OUT"/{shell.dll,TransformerOpen.exe}
