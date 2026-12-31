#!/bin/bash
# Puts the engines (see Transformer/scripts/build-deps.sh), the code around them and the player into one library for the app.
#   scripts/build-native.sh windows | linux
# "windows" is built with LLVM_MINGW (https://github.com/mstorsjo/llvm-mingw). "linux" is for tests that run without a PC.
set -euo pipefail
PLATFORM=${1:?usage: build-native.sh windows|linux}
ROOT=$(cd "$(dirname "$0")/.." && pwd)
SHARED=$ROOT/../Transformer
PHONE=$ROOT/../TransformerAndroid
DEPS=${WORK:-$SHARED/build}/deps/$PLATFORM
OUT=$ROOT/build/native/$PLATFORM
JAVA=${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}
WORKING=$(mktemp -d); trap 'rm -rf "$WORKING"' EXIT
mkdir -p "$OUT"

# Talks to the loudspeaker. One file, by David Reid, public domain.
AUDIO=0.11.25
AUDIO_SUM=b900edcffe979816e2560a0580b9b1216d674b4f17fbadeca8f777a7f8ab0274
STORE=${WORK:-$SHARED/build}/downloads
mkdir -p "$STORE"
if ! echo "$AUDIO_SUM  $STORE/miniaudio-$AUDIO.tar.gz" | sha256sum -c --status 2>/dev/null; then
  curl -fsSL --retry 3 -o "$WORKING/audio.tar.gz" "https://github.com/mackron/miniaudio/archive/refs/tags/$AUDIO.tar.gz"
  echo "$AUDIO_SUM  $WORKING/audio.tar.gz" | sha256sum -c --status || { echo "miniaudio isn't what it should be" >&2; exit 1; }
  mv "$WORKING/audio.tar.gz" "$STORE/miniaudio-$AUDIO.tar.gz"
fi
mkdir "$WORKING/audio"
tar xzf "$STORE/miniaudio-$AUDIO.tar.gz" -C "$WORKING/audio" --strip-components=1 "miniaudio-$AUDIO/miniaudio.h"

FLAGS=(-O2 -std=gnu11 -Wall -Wno-unused-function -I"$DEPS/include" -I"$WORKING/audio")
case $PLATFORM in
  linux)
    CC=gcc CXX=g++ STRIP=strip NAME=libtransformer.so
    FLAGS+=(-fPIC -I"$JAVA/include" -I"$JAVA/include/linux") ;;
  windows)
    TOOLS=${LLVM_MINGW:?where llvm-mingw is}/bin
    CC=$TOOLS/x86_64-w64-mingw32-clang CXX=$TOOLS/x86_64-w64-mingw32-clang++ STRIP=$TOOLS/llvm-strip NAME=transformer.dll
    # Everything from Windows 10 on.
    FLAGS+=(-D_WIN32_WINNT=0x0A00 -DWINVER=0x0A00 -DLIBARCHIVE_STATIC -DLZMA_API_STATIC -I"$ROOT/native/compat" -I"$JAVA/include" -include "$ROOT/native/compat.h") ;;
esac

for file in "$SHARED"/Native/{media,pulse,loudness,sing,equalizer}.c "$PHONE"/native/{jni,js}.c "$ROOT"/native/*.c; do
  while [ "$(jobs -rp | wc -l)" -ge "${JOBS:-2}" ]; do wait -n; done
  "$CC" "${FLAGS[@]}" -c "$file" -o "$WORKING/$(basename "$file" .c).o" &
done
for job in $(jobs -p); do wait "$job"; done

ENGINES=("$DEPS"/lib/{libfftools,libavfilter,libavformat,libavcodec,libswscale,libswresample,libavutil}.a
  "$DEPS"/lib/{libarchive,liblzma,libzstd,libbz2,libmp3lame,libopus,libvpx,libwebpmux,libwebp,libsharpyuv,libx264,libdav1d,libquickjs}.a)
# 7-Zip's formats sign themselves up when the library is loaded. Nothing else mentions them, so all of it has to be asked for.
# Only what Java calls is visible from outside.
if [ "$PLATFORM" = linux ]; then
  printf '{ global: Java_*; local: *; };' > "$WORKING/visible.txt"
  "$CXX" -shared -o "$WORKING/$NAME" "$WORKING"/*.o -Wl,--whole-archive "$DEPS/lib/lib7zz.a" -Wl,--no-whole-archive -Wl,--start-group "${ENGINES[@]}" -Wl,--end-group \
    -Wl,--version-script="$WORKING/visible.txt" -Wl,--gc-sections -Wl,-Bsymbolic -Wl,--no-undefined -Wl,-soname,$NAME -lz -lpthread -ldl -lm
else
  { echo EXPORTS; "$TOOLS/llvm-nm" --defined-only --extern-only -j "$WORKING"/*.o | grep '^Java_' | sort -u; } > "$WORKING/visible.def"
  # Nothing but what comes with Windows may be asked for: the runtime of the compiler goes in as well.
  "$CXX" -shared -static -o "$WORKING/$NAME" "$WORKING"/*.o "$WORKING/visible.def" -Wl,--whole-archive "$DEPS/lib/lib7zz.a" -Wl,--no-whole-archive -Wl,--start-group "${ENGINES[@]}" "$DEPS"/lib/{libz,libiconv}.a -Wl,--end-group \
    -Wl,--gc-sections -Wl,--exclude-all-symbols -Wl,--dynamicbase,--high-entropy-va,--nxcompat \
    -lole32 -loleaut32 -luuid -lmfuuid -lstrmiids -lws2_32 -lbcrypt -lcrypt32 -ladvapi32 -luser32 -lgdi32 -lshell32 -lshlwapi -lpsapi -lavrt -lxmllite -lpthread
fi
"$STRIP" --strip-unneeded "$WORKING/$NAME"
if [ "$PLATFORM" = windows ]; then
  # A PC without the tools for programmers has to be able to load it.
  "$TOOLS/llvm-objdump" -p "$WORKING/$NAME" | sed -n 's/^ *DLL Name: //p' | sort -fu > "$WORKING/needs.txt"
  if grep -viE '^(api-ms-win-crt-[a-z-]+-l1-1-0|kernel32|user32|gdi32|advapi32|shell32|shlwapi|ole32|oleaut32|bcrypt|crypt32|ws2_32|psapi|avrt|xmllite|secur32|setupapi|ntdll)\.dll$' "$WORKING/needs.txt"; then echo "These aren't on every PC." >&2; exit 1; fi
fi
# In one step: a test that is running keeps the one it has.
mv "$WORKING/$NAME" "$OUT/$NAME"
ls -lh "$OUT/$NAME"
