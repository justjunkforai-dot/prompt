#!/bin/bash
# Puts the engines (see Transformer/scripts/build-deps.sh) and the code around them into one library for the app.
#   scripts/build-native.sh android-arm64 | android-x86_64 | linux
# "linux" is for tests that run without a phone.
set -euo pipefail
PLATFORM=${1:?usage: build-native.sh android-arm64|android-x86_64|linux}
ROOT=$(cd "$(dirname "$0")/.." && pwd)
SHARED=$ROOT/../Transformer
DEPS=${WORK:-$SHARED/build}/deps/$PLATFORM
case $PLATFORM in
  linux)
    CC=gcc CXX=g++ STRIP=strip; OUT=$ROOT/build/linux
    JAVA=${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}
    FLAGS=(-I"$JAVA/include" -I"$JAVA/include/linux"); LIBS=(-lz -lpthread -ldl) ;;
  android-*)
    CPU=${PLATFORM#android-}; CPU=${CPU/arm64/aarch64}
    TOOLS=${ANDROID_NDK_HOME:?where the Android NDK is}/toolchains/llvm/prebuilt/linux-x86_64/bin
    CC=$TOOLS/$CPU-linux-android28-clang CXX=$TOOLS/$CPU-linux-android28-clang++ STRIP=$TOOLS/llvm-strip
    OUT=$ROOT/app/src/main/jniLibs/$([ "$CPU" = aarch64 ] && echo arm64-v8a || echo x86_64)
    FLAGS=()
    # Newer phones have pages of 16 kB.
    LIBS=(-static-libstdc++ -llog -lz -Wl,-z,max-page-size=16384) ;;
esac
WORKING=$(mktemp -d); trap 'rm -rf "$WORKING"' EXIT
mkdir -p "$OUT"
for file in "$SHARED"/Native/{media,pulse,loudness,sing,equalizer}.c "$ROOT"/native/{jni,js}.c; do
  "$CC" -O2 -fPIC -std=gnu11 -Wall -Wno-unused-function -I"$DEPS/include" "${FLAGS[@]}" -c "$file" -o "$WORKING/$(basename "$file" .c).o" &
done
wait
# 7-Zip's formats sign themselves up when the library is loaded. Nothing else mentions them, so all of it has to be asked for.
# Only what Java calls is visible from outside.
printf '{ global: Java_*; local: *; };' > "$WORKING/visible.txt"
"$CXX" -shared -o "$WORKING/libtransformer.so" "$WORKING"/*.o -Wl,--whole-archive "$DEPS/lib/lib7zz.a" -Wl,--no-whole-archive -Wl,--start-group "$DEPS"/lib/{libfftools,libavfilter,libavformat,libavcodec,libswscale,libswresample,libavutil}.a \
  "$DEPS"/lib/{libarchive,liblzma,libzstd,libbz2,libmp3lame,libopus,libvpx,libwebpmux,libwebp,libsharpyuv,libx264,libdav1d,libquickjs}.a -Wl,--end-group \
  -Wl,--version-script="$WORKING/visible.txt" -Wl,--gc-sections -Wl,-Bsymbolic -Wl,--no-undefined -Wl,-soname,libtransformer.so "${LIBS[@]}" -lm
"$STRIP" --strip-unneeded "$WORKING/libtransformer.so"
# In one step: a test that is running keeps the one it has.
mv "$WORKING/libtransformer.so" "$OUT/libtransformer.so"
ls -lh "$OUT/libtransformer.so"
