#!/bin/bash
# Builds the native engines (FFmpeg + codecs, libarchive, 7-Zip) as static libraries.
#   scripts/build-deps.sh iphoneos | iphonesimulator | android-arm64 | android-x86_64 | windows | linux
# "windows" is built on Linux, with https://github.com/mstorsjo/llvm-mingw in $LLVM_MINGW.
# "linux" exists so the engines can be exercised without a Mac or a phone.
# Sources are unpacked into a fresh temporary directory on every run. Finished packages are
# remembered in $PREFIX/done, so an interrupted build picks up where it stopped.
set -uo pipefail

PLATFORM=${1:?usage: build-deps.sh iphoneos|iphonesimulator|android-arm64|android-x86_64|windows|linux}
ROOT=$(cd "$(dirname "$0")/.." && pwd)
WORK=${WORK:-$ROOT/build}
PREFIX=$WORK/deps/$PLATFORM
DL=$WORK/downloads
MIN_IOS=16.0
JOBS=$(getconf _NPROCESSORS_ONLN)
mkdir -p "$PREFIX/lib/pkgconfig" "$PREFIX/include" "$PREFIX/done" "$DL"
SRC=$(mktemp -d)
FAILED=()

fetch() { # name url sha256
  [ -f "$DL/$1.tgz" ] || curl -fsSL --retry 5 --retry-all-errors -o "$DL/$1.tgz" "$2" || exit 1
  echo "$3  $DL/$1.tgz" | shasum -a 256 -c - >/dev/null || { echo "bad checksum: $DL/$1.tgz"; exit 1; }
  mkdir -p "$SRC/$1"
  tar xzf "$DL/$1.tgz" -C "$SRC/$1" --strip-components=1
}
run() { # quiet unless it fails
  "$@" >"$SRC/log.txt" 2>&1 && return
  echo "FAILED: $*"; grep -nE "error:|Error|undefined" "$SRC/log.txt" | head -n 25; tail -n 25 "$SRC/log.txt"
  if [ -f config.log ]; then echo "--- config.log"; grep -nE "error|fatal" config.log | head -n 20; fi
  exit 1
}
package() { # name-revision, function that builds it. One failure doesn't stop the others.
  [ -f "$PREFIX/done/$1" ] && { echo "== $1 ($PLATFORM): already built"; return; }
  echo "== $1 ($PLATFORM)"
  if ( set -e; "$2" ); then touch "$PREFIX/done/$1"; else FAILED+=("$1"); fi
}

case $PLATFORM in
  linux)
    export CC=gcc CXX=g++ AR=ar RANLIB=ranlib STRIP=strip
    FLAGS="-O2 -fPIC"; HOST=(); VPX=(--target=x86_64-linux-gcc)
    FF=() ;;  # needs nasm: without it FFmpeg's x86 scaler produces garbage
  android-*)
    NDK=${ANDROID_NDK_HOME:?where the Android NDK is}
    CPU=${PLATFORM#android-}; CPU=${CPU/arm64/aarch64}
    TOOLS=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin
    export CC="$TOOLS/$CPU-linux-android28-clang" CXX="$TOOLS/$CPU-linux-android28-clang++" AR="$TOOLS/llvm-ar" NM="$TOOLS/llvm-nm"
    export RANLIB="$TOOLS/llvm-ranlib" STRIP="$TOOLS/llvm-strip" STRINGS="$TOOLS/llvm-strings"
    FLAGS="-O2 -fPIC"; HOST=(--host="$CPU-linux-android"); VPX=(--target="${CPU/aarch64/arm64}-android-gcc")
    # Threads are part of Android's C library, but some build scripts insist on linking this.
    "$AR" rcs "$PREFIX/lib/libpthread.a"
    FF=(--enable-cross-compile --target-os=android --arch="$CPU" --nm="$NM") ;;
  windows)
    TOOLS=${LLVM_MINGW:?where llvm-mingw is}/bin/x86_64-w64-mingw32
    export PATH="$LLVM_MINGW/bin:$PATH" CC="$TOOLS-clang" CXX="$TOOLS-clang++" AR="$TOOLS-ar" NM="$TOOLS-nm" RANLIB="$TOOLS-ranlib" STRIP="$TOOLS-strip"
    WINDRES="$TOOLS-windres"
    # Windows doesn't care how the names of its headers are spelled. This computer does.
    mkdir -p "$SRC/spelled"
    for n in CommCtrl ShlObj WinUser Shlwapi ShlGuid ShObjIdl Psapi NTSecAPI Windows WinVer TlHelp32 OleCtl MAPI HtmlHelp; do
      ln -s "$LLVM_MINGW/generic-w64-mingw32/include/$(tr A-Z a-z <<< "$n").h" "$SRC/spelled/$n.h"
    done
    CPU=x86_64
    # Windows 10 and later, on every processor of the last 15 years.
    FLAGS="-O2 -D_WIN32_WINNT=0x0A00 -DWINVER=0x0A00 -msse4.2"; HOST=(--host=x86_64-w64-mingw32); VPX=(--target=x86_64-win64-gcc)
    # NVIDIA's and everybody else's video chips. Their drivers are only looked for when they're used.
    FF=(--enable-cross-compile --target-os=mingw32 --arch=x86_64 --cross-prefix="$TOOLS-" --enable-w32threads --disable-pthreads
        --enable-ffnvcodec --enable-nvenc --enable-nvdec --enable-cuvid --enable-d3d11va --enable-dxva2 --enable-mediafoundation) ;;
  iphoneos|iphonesimulator)
    SDK=$(xcrun --sdk "$PLATFORM" --show-sdk-path)
    ARCH=arm64; SUFFIX=""; VPX=(--target=arm64-darwin-gcc)
    if [ "$PLATFORM" = iphonesimulator ]; then
      ARCH=$(uname -m)  # the simulator runs the Mac's own architecture
      SUFFIX="-simulator"
      VPX=(--target=generic-gnu)  # libvpx knows no Apple-silicon simulator: portable C is fast enough for tests
    fi
    CC=$(xcrun --sdk "$PLATFORM" -f clang); CXX=$(xcrun --sdk "$PLATFORM" -f clang++)
    AR=$(xcrun --sdk "$PLATFORM" -f ar); RANLIB=$(xcrun --sdk "$PLATFORM" -f ranlib); STRIP=$(xcrun --sdk "$PLATFORM" -f strip)
    export CC CXX AR RANLIB STRIP
    FLAGS="-O2 -target $ARCH-apple-ios$MIN_IOS$SUFFIX -isysroot $SDK"
    HOST=(--host=${ARCH/arm64/aarch64}-apple-darwin)
    # On x86, FFmpeg needs nasm: without it the scaler produces garbage.
    FF=(--enable-cross-compile --target-os=darwin --arch="$ARCH" --sysroot="$SDK"
        --enable-videotoolbox --enable-audiotoolbox) ;;
  *) echo "unknown platform $PLATFORM"; exit 1 ;;
esac
# CPPFLAGS repeats the flags: configure runs the bare preprocessor too, which needs the SDK path
export CFLAGS="$FLAGS" CXXFLAGS="$FLAGS" CPPFLAGS="$FLAGS -I$PREFIX/include" LDFLAGS="$FLAGS -L$PREFIX/lib"
# The program that makes Windows resources takes "-O2" for a file format.
[ "$PLATFORM" != windows ] || export CPPFLAGS="-D_WIN32_WINNT=0x0A00 -DWINVER=0x0A00 -I$PREFIX/include"
export PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig" PKG_CONFIG_PATH=""

autotools() { # name, configure args...
  cd "$SRC/$1"; shift
  run ./configure --prefix="$PREFIX" ${HOST[@]+"${HOST[@]}"} --disable-shared --enable-static "$@"
  run make -j"$JOBS"
  run make install
}

build_xz() {
  fetch xz https://github.com/tukaani-project/xz/releases/download/v5.6.4/xz-5.6.4.tar.gz 269e3f2e512cbd3314849982014dc199a7b2148cf5c91cedc6db629acdf5e09b
  autotools xz --disable-xz --disable-xzdec --disable-lzmadec --disable-lzmainfo --disable-scripts --disable-doc --disable-nls
}

build_zstd() {
  fetch zstd https://github.com/facebook/zstd/releases/download/v1.5.7/zstd-1.5.7.tar.gz eb33e51f49a15e023950cd7825ca74a4a2b43db8354825ac24fc1b7ee09e6fa3
  cd "$SRC/zstd/lib"
  run make -j"$JOBS" libzstd.a ZSTD_NO_ASM=1
  cp libzstd.a "$PREFIX/lib/"; cp zstd.h zstd_errors.h zdict.h "$PREFIX/include/"
}

build_libarchive() {
  fetch libarchive https://github.com/libarchive/libarchive/releases/download/v3.8.1/libarchive-3.8.1.tar.gz bde832a5e3344dc723cfe9cc37f8e54bde04565bfe6f136bc1bd31ab352e9fab
  local system=() option
  case $PLATFORM in
    iphone*) system=(-DCMAKE_SYSTEM_NAME=iOS -DCMAKE_OSX_SYSROOT="$PLATFORM" -DCMAKE_OSX_ARCHITECTURES="$ARCH"
      -DCMAKE_OSX_DEPLOYMENT_TARGET=$MIN_IOS -DCMAKE_MACOSX_BUNDLE=OFF) ;;
    android-*) system=(-DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" -DANDROID_PLATFORM=android-28
      -DANDROID_ABI="$([ "$CPU" = aarch64 ] && echo arm64-v8a || echo x86_64)" -DBZIP2_INCLUDE_DIR="$PREFIX/include" -DBZIP2_LIBRARIES="$PREFIX/lib/libbz2.a") ;;
  esac
  [ "$PLATFORM" != windows ] || system=(-DCMAKE_SYSTEM_NAME=Windows -DCMAKE_SYSTEM_PROCESSOR=AMD64 -DCMAKE_C_COMPILER="$CC" -DCMAKE_AR="$AR" -DCMAKE_RANLIB="$RANLIB" -DCMAKE_RC_COMPILER="$WINDRES" -DCMAKE_C_FLAGS="$FLAGS"
    -DCMAKE_FIND_ROOT_PATH="$PREFIX" -DCMAKE_FIND_ROOT_PATH_MODE_PROGRAM=NEVER -DZLIB_INCLUDE_DIR="$PREFIX/include" -DZLIB_LIBRARY="$PREFIX/lib/libz.a" -DBZIP2_INCLUDE_DIR="$PREFIX/include" -DBZIP2_LIBRARIES="$PREFIX/lib/libbz2.a"
    -DICONV_INCLUDE_DIR="$PREFIX/include" -DLIBICONV_PATH="$PREFIX/lib/libiconv.a" -DENABLE_CNG=OFF)
  for option in TEST TAR CPIO CAT UNZIP OPENSSL MBEDTLS NETTLE LIBB2 LZ4 LZO LIBXML2 EXPAT ACL XATTR WERROR; do system+=("-DENABLE_$option=OFF"); done
  # Names are UTF-8 in here whatever Windows is set to. What an old archive means by its bytes is guessed later, as on every other system.
  [ "$PLATFORM" != windows ] || python3 - "$SRC/libarchive/libarchive/archive_string.c" <<'PYTHON'
import re, sys
text = open(sys.argv[1]).read()
for name in "get_current_codepage", "get_current_oemcp":
    text, count = re.subn(r"(\nstatic unsigned\n" + name + r"\(void\)\n\{\n)", r"\1#if 1\n\treturn (CP_UTF8);\n#endif\n", text)
    assert count == 2, name
# Windows refuses this mark for UTF-8, and names came out empty.
text, count = re.subn(r"(sc->from_cp,\n\t\t    )MB_PRECOMPOSED", r"\1sc->from_cp == CP_UTF8 ? 0 : MB_PRECOMPOSED", text)
assert count == 2, "MB_PRECOMPOSED"
open(sys.argv[1], "w").write(text)
PYTHON
  [ $? -eq 0 ] || exit 1
  mkdir -p "$SRC/libarchive/out"; cd "$SRC/libarchive/out"
  # CMake picks the compiler and target itself
  unset CC CXX CFLAGS CXXFLAGS CPPFLAGS LDFLAGS
  run cmake .. -DCMAKE_BUILD_TYPE=Release -DCMAKE_POLICY_VERSION_MINIMUM=3.5 -DBUILD_SHARED_LIBS=OFF -DCMAKE_INSTALL_PREFIX="$PREFIX" -DCMAKE_INSTALL_LIBDIR=lib \
    -DCMAKE_POSITION_INDEPENDENT_CODE=ON -DENABLE_LZMA=ON -DENABLE_ZSTD=ON \
    -DLIBLZMA_INCLUDE_DIR="$PREFIX/include" -DLIBLZMA_LIBRARY="$PREFIX/lib/liblzma.a" \
    -DZSTD_INCLUDE_DIR="$PREFIX/include" -DZSTD_LIBRARY="$PREFIX/lib/libzstd.a" "${system[@]}"
  grep -E "HAVE_(LIBLZMA|LIBZSTD|LIBZ|LIBBZ2|ICONV|STDINT_H) " config.h || true
  run make -j"$JOBS"
  run make install
}

# On Windows a program asks the system for its command line, and changes how the whole process finds files and libraries.
# In here it gets its words from whoever calls, as UTF-8, and leaves the rest alone. What it prints is UTF-8 as well.
patch_sevenzip_windows() {
  python3 - "$1" <<'PYTHON' || exit 1
import pathlib, sys
root = pathlib.Path(sys.argv[1])
def patch(name, *edits):
    path = root / name
    text = path.read_bytes().decode("utf-8").replace("\r\n", "\n")
    for count, old, new in edits:
        assert text.count(old) == count, (name, text.count(old), old)
        text = text.replace(old, new)
    path.write_text(text)
words = "  #ifndef _WIN32\n  int numArgs, char *args[]\n  #endif\n"
patch("7zip/UI/Console/Main.cpp",
    (2, words, "  int numArgs, char *args[]\n"),
    (1, "  SetFileApisToOEM();\n", ""),
    (1, "  NCommandLineParser::SplitCommandLine(GetCommandLineW(), commandStrings);\n",
        "  for (int i = 0; i < numArgs; i++) { UString s; ConvertUTF8ToUnicode(AString(args[i]), s); commandStrings.Add(s); }\n"))
patch("7zip/UI/Console/MainAr.cpp",
    (2, words, "  int numArgs, char *args[]\n"),
    (1, "    #ifndef _WIN32\n    numArgs, args\n    #endif\n", "    numArgs, args\n"),
    (1, "    My_SetDefaultDllDirectories();\n", ""),
    (1, 'extern "C" void af_7z_cancel(void);\n', 'extern "C" void af_7z_cancel(void);\nextern "C" FILE *tf_fopen(const char *path, const char *mode);  // TransformerWindows/native/compat.c\n'),
    (1, 'fopen(log_path, "w")', 'tf_fopen(log_path, "wb")'),
    (1, "  g_StdErr.AttachStdStream(log);\n", "  g_StdErr.AttachStdStream(log);\n  g_StdOut.CodePage = g_StdErr.CodePage = CP_UTF8;\n"))
PYTHON
}

build_sevenzip() {
  fetch sevenzip https://github.com/ip7z/7zip/archive/refs/tags/24.09.tar.gz e4757b307925227724a2044651193664ba3d04e9ac13b8e631f1667896014bbf
  python3 "$ROOT/scripts/patch-7zip.py" "$SRC/sevenzip"
  # Android has the name of this clock from version 9, but the clock itself only from 10.
  case $PLATFORM in android-*) sed -i 's/^#if defined(TIME_UTC)$/#if 0/' "$SRC/sevenzip/CPP/Windows/TimeUtils.cpp" ;; esac
  [ "$PLATFORM" != windows ] || patch_sevenzip_windows "$SRC/sevenzip/CPP"
  cd "$SRC/sevenzip/CPP/7zip/Bundles/Alone2"
  mkdir -p "$SRC/sevenzip/objects"
  unset CFLAGS CXXFLAGS CPPFLAGS LDFLAGS
  local system=()
  [ "$PLATFORM" != windows ] || system=(IS_MINGW=1 MSYSTEM=1 RC="$WINDRES" MY_ARCH="$FLAGS -I$SRC/spelled")
  run make -j"$JOBS" -f makefile.gcc O="$SRC/sevenzip/objects" CC="$CC" CXX="$CXX" MY_ARCH="$FLAGS" \
    CFLAGS_WARN_WALL= ${system[@]+"${system[@]}"} transformer_objects
  "$AR" rcs "$PREFIX/lib/lib7zz.a" "$SRC/sevenzip/objects"/*.o
}

build_lame() {
  fetch lame https://downloads.sourceforge.net/project/lame/lame/3.100/lame-3.100.tar.gz ddfe36cab873794038ae2c1210557ad34857a4b6bdc515785d1da9e175b1da1e
  # lame 3.100 lists a symbol it no longer defines
  sed -i.bak '/lame_init_old/d' "$SRC/lame/include/libmp3lame.sym"
  case $PLATFORM in android-*) HOST=(--host="$CPU-linux-gnu") ;; esac  # it's older than Android
  autotools lame --disable-frontend --disable-gtktest --disable-decoder
}

build_opus() {
  fetch opus https://github.com/xiph/opus/releases/download/v1.5.2/opus-1.5.2.tar.gz 65c1d2f78b9f2fb20082c38cbe47c951ad5839345876e46941612ee87f9a7ce1
  autotools opus --disable-doc --disable-extra-programs --disable-rtcd
}

build_webp() {
  fetch webp https://storage.googleapis.com/downloads.webmproject.org/releases/webp/libwebp-1.5.0.tar.gz 7d6fab70cf844bf6769077bd5d7a74893f8ffd4dfb42861745750c63c2a5c92c
  autotools webp --enable-libwebpmux --disable-libwebpdemux --disable-png --disable-jpeg --disable-tiff --disable-gif --disable-gl --disable-sdl --disable-wic
}

build_vpx() {
  fetch vpx https://github.com/webmproject/libvpx/archive/refs/tags/v1.15.0.tar.gz e935eded7d81631a538bfae703fd1e293aad1c7fd3407ba00440c95105d2011e
  cd "$SRC/vpx"
  # libvpx has its own toolchain logic: it only wants the deployment target
  if [ "${VPX[0]}" = --target=generic-gnu ]; then
    export CC="$CC $FLAGS" CXX="$CXX $FLAGS"; export LD="$CC"
    unset STRIP CFLAGS CXXFLAGS CPPFLAGS LDFLAGS
  elif [[ ${VPX[0]} = *-android-* || $PLATFORM = windows ]]; then
    export LD="$CC"  # the tools of the NDK are what it should use
    unset CFLAGS CXXFLAGS CPPFLAGS LDFLAGS
    [ "$CPU" = x86_64 ] || export AS="$CC"
  else
    unset CC CXX AR RANLIB STRIP CFLAGS CXXFLAGS CPPFLAGS LDFLAGS
  fi
  export IPHONEOS_DEPLOYMENT_TARGET=$MIN_IOS
  run ./configure --prefix="$PREFIX" "${VPX[@]}" --disable-shared --enable-static --enable-pic \
    --disable-examples --disable-tools --disable-docs --disable-unit-tests \
    --enable-vp8 --enable-vp9 --disable-webm-io --disable-libyuv --disable-runtime-cpu-detect
  run make -j"$JOBS"
  run make install
}

# What every other system brings along.
build_zlib() {
  fetch zlib https://github.com/madler/zlib/releases/download/v1.3.1/zlib-1.3.1.tar.gz 9a93b2b7dfdac77ceba5a558a580e74667dd6fede4585b91eefb60f03b72df23
  cd "$SRC/zlib"
  run make -j"$JOBS" -f win32/Makefile.gcc libz.a CC="$CC" AR="$AR" RC="$WINDRES" CFLAGS="$FLAGS"
  cp libz.a "$PREFIX/lib/"; cp zlib.h zconf.h "$PREFIX/include/"
}
build_iconv() {
  fetch iconv https://github.com/win-iconv/win-iconv/archive/refs/tags/v0.0.8.tar.gz 23adea990a8303c6e69e32a64a30171efcb1b73824a1c2da1bbf576b0ae7c520
  cd "$SRC/iconv"
  run "$CC" $FLAGS -c win_iconv.c -o win_iconv.o
  "$AR" rcs "$PREFIX/lib/libiconv.a" win_iconv.o; cp iconv.h "$PREFIX/include/"
}
build_nvidia() {
  fetch nvidia https://github.com/FFmpeg/nv-codec-headers/archive/refs/tags/n12.2.72.0.tar.gz dbeaec433d93b850714760282f1d0992b1254fc3b5a6cb7d76fc1340a1e47563
  cd "$SRC/nvidia"
  run make install PREFIX="$PREFIX"
}

# iPhones bring these along: bzip2, and a chip that makes H.264. Android has neither (its chips differ too much to rely on),
# and iOS knows AV1 and JavaScript too.
build_bzip2() {
  fetch bzip2 https://archive.ubuntu.com/ubuntu/pool/main/b/bzip2/bzip2_1.0.8.orig.tar.gz ab5a03176ee106d3f0fa90e381da478ddae405918153cca248e682cd0c4a2269
  cd "$SRC/bzip2"
  run make -j"$JOBS" libbz2.a CC="$CC" AR="$AR" RANLIB="$RANLIB" CFLAGS="$FLAGS -D_FILE_OFFSET_BITS=64"
  cp libbz2.a "$PREFIX/lib/"; cp bzlib.h "$PREFIX/include/"
}

build_x264() {
  fetch x264 https://github.com/mirror/x264/archive/31e19f92f00c7003fa115047ce50978bc98c3a0d.tar.gz d053c9d86988d6bc78237ca5205865c5ddf99c98ef4cd9927eec8f6d388f6dd9
  autotools x264 --disable-cli --enable-pic --disable-opencl --bit-depth=8 --extra-cflags="$FLAGS"
}

build_dav1d() {
  fetch dav1d https://github.com/videolan/dav1d/archive/refs/tags/1.6.0.tar.gz e3793e721f13318e5793f6c6d38dd4584a53870b24a39af76f1ad2cb2c6d294a
  cd "$SRC/dav1d"
  local cross=()
  if [ "$PLATFORM" != linux ]; then
    printf "[binaries]\nc='%s'\ncpp='%s'\nar='%s'\nstrip='%s'\n[host_machine]\nsystem='%s'\ncpu_family='%s'\ncpu='%s'\nendian='little'\n" \
      "$CC" "$CXX" "$AR" "$STRIP" "${PLATFORM%%-*}" "$CPU" "$CPU" > cross.txt
    cross=(--cross-file cross.txt)
  fi
  unset CFLAGS CXXFLAGS CPPFLAGS LDFLAGS
  run meson setup out ${cross[@]+"${cross[@]}"} --prefix="$PREFIX" --libdir=lib --buildtype=release --default-library=static -Db_staticpic=true -Denable_tools=false -Denable_tests=false
  run ninja -C out install
}

build_quickjs() {
  fetch quickjs https://github.com/quickjs-ng/quickjs/archive/refs/tags/v0.19.0.tar.gz 99e20b45dc75293abad3a795957de1a5302e16bdbc707c93550aaf20c9891baf
  cd "$SRC/quickjs"
  local n
  for n in dtoa libregexp libunicode quickjs; do run "$CC" $FLAGS -std=gnu11 -D_GNU_SOURCE -DNDEBUG -funsigned-char -c $n.c -o $n.o; done
  "$AR" rcs "$PREFIX/lib/libquickjs.a" dtoa.o libregexp.o libunicode.o quickjs.o
  cp quickjs.h "$PREFIX/include/"
}

build_ffmpeg() {
  fetch ffmpeg https://github.com/FFmpeg/FFmpeg/archive/refs/tags/n7.1.1.tar.gz f117507dc501f2a6c11f9241d8d0c3213846cfad91764361af37befd6b6c523d
  python3 "$ROOT/scripts/patch-fftools.py" "$SRC/ffmpeg"
  # The words come from whoever calls, not from the command line of the app.
  [ "$PLATFORM" != windows ] || sed -i 's/^#if HAVE_COMMANDLINETOARGVW && defined(_WIN32)$/#if 0/; s/^#if HAVE_SETDLLDIRECTORY && defined(_WIN32)$/#if 0/' "$SRC/ffmpeg/fftools/cmdutils.c"
  case $PLATFORM in iphone*) ;; *) FF+=(--enable-gpl --disable-postproc --enable-libx264 --enable-libdav1d) ;; esac
  cd "$SRC/ffmpeg"
  ./configure --prefix="$PREFIX" --cc="$CC" --ar="$AR" --ranlib="$RANLIB" --strip="$STRIP" "${FF[@]}" \
    --extra-cflags="$FLAGS -I$PREFIX/include" --extra-ldflags="$FLAGS -L$PREFIX/lib" \
    --pkg-config=pkg-config --pkg-config-flags=--static \
    --enable-static --disable-shared --enable-pic --disable-debug --disable-doc \
    --disable-ffplay --disable-ffprobe --disable-avdevice --disable-network --disable-autodetect \
    --enable-zlib --enable-bzlib --enable-iconv \
    --enable-libmp3lame --enable-libopus --enable-libvpx --enable-libwebp >"$SRC/log.txt" 2>&1 \
    || { tail -n 20 "$SRC/log.txt"; tail -n 50 ffbuild/config.log; exit 1; }
  local objects=() libs=(libavutil libavcodec libavformat libavfilter libswscale libswresample) archives=() n
  for n in cmdutils opt_common ffmpeg ffmpeg_dec ffmpeg_demux ffmpeg_enc ffmpeg_filter ffmpeg_hw ffmpeg_mux ffmpeg_mux_init \
    ffmpeg_opt ffmpeg_sched objpool sync_queue thread_queue; do objects+=("fftools/$n.o"); done
  for n in "${libs[@]}"; do archives+=("$n/$n.a"); done
  run make -j"$JOBS" "${objects[@]}" "${archives[@]}"
  run make install-headers
  cp "${archives[@]}" "$PREFIX/lib/"
  "$AR" rcs "$PREFIX/lib/libfftools.a" "${objects[@]}"
}

FFMPEG=ffmpeg-7.1.1
case $PLATFORM in iphone*) ;; *)
  FFMPEG=ffmpeg-7.1.1-x264-3
  if [ "$PLATFORM" = windows ]; then package zlib-1.3.1 build_zlib; package win-iconv-0.0.8 build_iconv; package nv-codec-12.2.72 build_nvidia; fi
  package bzip2-1.0.8 build_bzip2
  package x264-31e19f9 build_x264
  package dav1d-1.6.0 build_dav1d
  package quickjs-0.19.0 build_quickjs ;;
esac
package xz-5.6.4 build_xz
package zstd-1.5.7 build_zstd
if [ "$PLATFORM" = windows ]; then package libarchive-3.8.1-3 build_libarchive; else package libarchive-3.8.1 build_libarchive; fi
package sevenzip-24.09-2 build_sevenzip
package lame-3.100 build_lame
package opus-1.5.2 build_opus
package webp-1.5.0 build_webp
case $PLATFORM in android-*) package vpx-1.15.0-ndk build_vpx ;; *) package vpx-1.15.0 build_vpx ;; esac
if [ ${#FAILED[@]} -eq 0 ]; then package "$FFMPEG" build_ffmpeg; fi
ls -lh "$PREFIX/lib"
[ ${#FAILED[@]} -eq 0 ] || { echo "Failed: ${FAILED[*]}"; exit 1; }
echo "Done: $PREFIX"
