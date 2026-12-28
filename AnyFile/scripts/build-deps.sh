#!/bin/bash
# Builds the native engines (FFmpeg + codecs, libarchive, 7-Zip) as static libraries.
#   scripts/build-deps.sh iphoneos | iphonesimulator | linux
# "linux" exists so the engines can be exercised without a Mac.
# Sources are unpacked into a fresh temporary directory on every run.
set -euo pipefail

PLATFORM=${1:?usage: build-deps.sh iphoneos|iphonesimulator|linux}
ROOT=$(cd "$(dirname "$0")/.." && pwd)
WORK=${WORK:-$ROOT/build}
PREFIX=$WORK/deps/$PLATFORM
DL=$WORK/downloads
MIN_IOS=16.0
JOBS=$(getconf _NPROCESSORS_ONLN)
mkdir -p "$PREFIX/lib" "$PREFIX/include" "$DL"
SRC=$(mktemp -d)

fetch() { # name url sha256
  [ -f "$DL/$1.tgz" ] || curl -fsSL --retry 5 --retry-all-errors -o "$DL/$1.tgz" "$2"
  echo "$3  $DL/$1.tgz" | shasum -a 256 -c - >/dev/null || { echo "bad checksum: $DL/$1.tgz"; exit 1; }
  mkdir -p "$SRC/$1"
  tar xzf "$DL/$1.tgz" -C "$SRC/$1" --strip-components=1
}
run() { # quiet unless it fails
  "$@" >"$SRC/log.txt" 2>&1 || { tail -n 60 "$SRC/log.txt"; echo "FAILED: $*"; exit 1; }
}

case $PLATFORM in
  linux)
    export CC=gcc CXX=g++ AR=ar RANLIB=ranlib STRIP=strip
    FLAGS="-O2 -fPIC"; HOST=(); VPX=(--target=x86_64-linux-gcc)
    FF=(--disable-x86asm) ;;
  iphoneos|iphonesimulator)
    SDK=$(xcrun --sdk "$PLATFORM" --show-sdk-path)
    SUFFIX=""; VPX=(--target=arm64-darwin-gcc)
    [ "$PLATFORM" = iphonesimulator ] && SUFFIX="-simulator" && VPX=(--target=arm64-iphonesimulator-gcc)
    CC=$(xcrun --sdk "$PLATFORM" -f clang); CXX=$(xcrun --sdk "$PLATFORM" -f clang++)
    AR=$(xcrun --sdk "$PLATFORM" -f ar); RANLIB=$(xcrun --sdk "$PLATFORM" -f ranlib); STRIP=$(xcrun --sdk "$PLATFORM" -f strip)
    export CC CXX AR RANLIB STRIP
    FLAGS="-O2 -target arm64-apple-ios$MIN_IOS$SUFFIX -isysroot $SDK"
    HOST=(--host=aarch64-apple-darwin)
    FF=(--enable-cross-compile --target-os=darwin --arch=arm64 --sysroot="$SDK"
        --enable-videotoolbox --enable-audiotoolbox) ;;
  *) echo "unknown platform $PLATFORM"; exit 1 ;;
esac
export CFLAGS="$FLAGS" CXXFLAGS="$FLAGS" CPPFLAGS="-I$PREFIX/include" LDFLAGS="$FLAGS -L$PREFIX/lib"
export PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig" PKG_CONFIG_PATH=""

autotools() { # name, configure args...
  echo "== $1 ($PLATFORM)"
  cd "$SRC/$1"; shift
  run ./configure --prefix="$PREFIX" ${HOST[@]+"${HOST[@]}"} --disable-shared --enable-static "$@"
  run make -j"$JOBS"
  run make install
}

fetch xz https://github.com/tukaani-project/xz/releases/download/v5.6.4/xz-5.6.4.tar.gz 269e3f2e512cbd3314849982014dc199a7b2148cf5c91cedc6db629acdf5e09b
autotools xz --disable-xz --disable-xzdec --disable-lzmadec --disable-lzmainfo --disable-scripts --disable-doc --disable-nls

fetch zstd https://github.com/facebook/zstd/releases/download/v1.5.7/zstd-1.5.7.tar.gz eb33e51f49a15e023950cd7825ca74a4a2b43db8354825ac24fc1b7ee09e6fa3
echo "== zstd ($PLATFORM)"
cd "$SRC/zstd/lib"
run make -j"$JOBS" libzstd.a ZSTD_NO_ASM=1
cp libzstd.a "$PREFIX/lib/"; cp zstd.h zstd_errors.h zdict.h "$PREFIX/include/"

fetch libarchive https://github.com/libarchive/libarchive/releases/download/v3.8.1/libarchive-3.8.1.tar.gz bde832a5e3344dc723cfe9cc37f8e54bde04565bfe6f136bc1bd31ab352e9fab
autotools libarchive --disable-bsdtar --disable-bsdcpio --disable-bsdcat --disable-bsdunzip \
  --disable-acl --disable-xattr --without-xml2 --without-expat --without-openssl --without-lz4 --without-libb2

fetch sevenzip https://github.com/ip7z/7zip/archive/refs/tags/24.09.tar.gz e4757b307925227724a2044651193664ba3d04e9ac13b8e631f1667896014bbf
echo "== 7-Zip ($PLATFORM)"
python3 "$ROOT/scripts/patch-7zip.py" "$SRC/sevenzip"
cd "$SRC/sevenzip/CPP/7zip/Bundles/Alone2"
mkdir -p "$SRC/sevenzip/objects"
( unset CFLAGS CXXFLAGS CPPFLAGS LDFLAGS
  run make -j"$JOBS" -f makefile.gcc O="$SRC/sevenzip/objects" CC="$CC" CXX="$CXX" MY_ARCH="$FLAGS" \
    CFLAGS_WARN_WALL= anyfile_objects )
"$AR" rcs "$PREFIX/lib/lib7zz.a" "$SRC/sevenzip/objects"/*.o

fetch lame https://downloads.sourceforge.net/project/lame/lame/3.100/lame-3.100.tar.gz ddfe36cab873794038ae2c1210557ad34857a4b6bdc515785d1da9e175b1da1e
# lame 3.100 lists a symbol it no longer defines
sed -i.bak '/lame_init_old/d' "$SRC/lame/include/libmp3lame.sym"
autotools lame --disable-frontend --disable-gtktest --disable-decoder

fetch opus https://github.com/xiph/opus/releases/download/v1.5.2/opus-1.5.2.tar.gz 65c1d2f78b9f2fb20082c38cbe47c951ad5839345876e46941612ee87f9a7ce1
autotools opus --disable-doc --disable-extra-programs --disable-rtcd

fetch webp https://storage.googleapis.com/downloads.webmproject.org/releases/webp/libwebp-1.5.0.tar.gz 7d6fab70cf844bf6769077bd5d7a74893f8ffd4dfb42861745750c63c2a5c92c
autotools webp --enable-libwebpmux --disable-libwebpdemux --disable-png --disable-jpeg --disable-tiff --disable-gif --disable-gl --disable-sdl --disable-wic

fetch vpx https://github.com/webmproject/libvpx/archive/refs/tags/v1.15.0.tar.gz e935eded7d81631a538bfae703fd1e293aad1c7fd3407ba00440c95105d2011e
echo "== vpx ($PLATFORM)"
cd "$SRC/vpx"
( # libvpx has its own toolchain logic: it only wants the deployment target
  unset CC CXX AR RANLIB STRIP CFLAGS CXXFLAGS CPPFLAGS LDFLAGS
  export IPHONEOS_DEPLOYMENT_TARGET=$MIN_IOS
  run ./configure --prefix="$PREFIX" "${VPX[@]}" --disable-shared --enable-static --enable-pic \
    --disable-examples --disable-tools --disable-docs --disable-unit-tests \
    --enable-vp8 --enable-vp9 --disable-webm-io --disable-libyuv --disable-runtime-cpu-detect
  run make -j"$JOBS"
  run make install )

fetch ffmpeg https://github.com/FFmpeg/FFmpeg/archive/refs/tags/n7.1.1.tar.gz f117507dc501f2a6c11f9241d8d0c3213846cfad91764361af37befd6b6c523d
echo "== ffmpeg ($PLATFORM)"
python3 "$ROOT/scripts/patch-fftools.py" "$SRC/ffmpeg"
cd "$SRC/ffmpeg"
./configure --prefix="$PREFIX" --cc="$CC" --ar="$AR" --ranlib="$RANLIB" --strip="$STRIP" "${FF[@]}" \
  --extra-cflags="$FLAGS -I$PREFIX/include" --extra-ldflags="$FLAGS -L$PREFIX/lib" \
  --pkg-config=pkg-config --pkg-config-flags=--static \
  --enable-static --disable-shared --enable-pic --disable-debug --disable-doc \
  --disable-ffplay --disable-ffprobe --disable-avdevice --disable-network --disable-autodetect \
  --enable-zlib --enable-bzlib --enable-iconv \
  --enable-libmp3lame --enable-libopus --enable-libvpx --enable-libwebp >"$SRC/log.txt" 2>&1 \
  || { tail -n 40 "$SRC/log.txt"; tail -n 60 ffbuild/config.log; exit 1; }
OBJS=(); for f in cmdutils opt_common ffmpeg ffmpeg_dec ffmpeg_demux ffmpeg_enc ffmpeg_filter ffmpeg_hw \
  ffmpeg_mux ffmpeg_mux_init ffmpeg_opt ffmpeg_sched objpool sync_queue thread_queue; do OBJS+=("fftools/$f.o"); done
LIBS=(libavutil libavcodec libavformat libavfilter libswscale libswresample)
run make -j"$JOBS" "${OBJS[@]}" $(for l in "${LIBS[@]}"; do echo "$l/$l.a"; done)
run make install-headers
for l in "${LIBS[@]}"; do cp "$l/$l.a" "$PREFIX/lib/"; done
"$AR" rcs "$PREFIX/lib/libfftools.a" "${OBJS[@]}"
echo "Done: $PREFIX"; ls -lh "$PREFIX/lib"
