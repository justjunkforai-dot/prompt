#!/bin/bash
# Makes the Python that comes with the app: the official one for Windows without what nobody needs here, the downloader (shared with the phones) and its packages.
#   scripts/prepare-python.sh windows | linux
# Into build/python/windows, and build/python/linux for the tests. Needs a Python 3.13 on this machine, which turns everything into bytecode.
# There are few files in it on purpose: virus scanners look into every one the first time.
set -euo pipefail
SYSTEM=${1:?usage: prepare-python.sh windows|linux}
cd "$(dirname "$0")/.."
VERSION=3.13.17 SHA=dce409744b088f94c6e37ba41f8100c384c27e029e843237364c602d30d475e5
OUT=build/python/$SYSTEM
WORK=$(mktemp -d); trap 'rm -rf "$WORK"' EXIT
mkdir -p "$WORK"/{wheels,app/packages} build/python
OWN=$(command -v python3.13 || command -v python3)
"$OWN" -I -c 'import sys; sys.exit(sys.version_info[:2] != (3, 13))' || { echo "This needs Python 3.13." >&2; exit 1; }

# Packages. Only the hashes in the lists get in.
case $SYSTEM in windows) PLATFORMS=(--platform win_amd64) ;; linux) PLATFORMS=(--platform manylinux_2_28_x86_64 --platform manylinux_2_27_x86_64 --platform manylinux_2_17_x86_64 --platform manylinux2014_x86_64) ;; *) echo "windows or linux" >&2; exit 1 ;; esac
"$OWN" -m pip download --quiet --disable-pip-version-check --no-deps --require-hashes --only-binary=:all: --platform any --python-version 313 --implementation py --abi none -r ../Transformer/Downloader/requirements.txt -d "$WORK/wheels"
"$OWN" -m pip download --quiet --disable-pip-version-check --no-deps --require-hashes --only-binary=:all: "${PLATFORMS[@]}" --python-version 313 --implementation cp --abi cp313 --abi abi3 --abi none -r python/requirements.txt -d "$WORK/wheels"
for wheel in "$WORK"/wheels/*.whl; do unzip -qo "$wheel" -d "$WORK/all"; done
cp -r "$WORK"/all/*.data/purelib/. "$WORK/all/"
rm -rf "$WORK"/all/{*.data,*/tests,Cryptodome/SelfTest,yt_dlp/__pyinstaller}
find "$WORK/all" \( -name '*.pyi' -o -name '*.pdb' -o -name RECORD -o -name WHEEL \) -delete
cp ../Transformer/Downloader/{grab,music}.py "$WORK/all/"
"$OWN" -I -m compileall -q -b -j0 "$WORK/all"
find "$WORK/all" -name '*.py' -delete
# What has to be a real file lies in a folder, the rest in one zip.
for name in certifi ytmusicapi Cryptodome py_mini_racer curl_cffi 'curl_cffi.libs' brotli.libs _brotli brotli websockets _cffi_backend; do
  for item in "$WORK/all/$name" "$WORK/all/$name".*; do [ -e "$item" ] && mv "$item" "$WORK/app/packages/"; done
done
stored() { (cd "$1" && find . -type f | LC_ALL=C sort | cut -c3- | zip -q0X "$2" -@); }
stored "$WORK/all" "$WORK/app/packages.zip"
# The app asks for it before Python runs.
basename "$(ls -d "$WORK"/all/yt_dlp-*.dist-info)" .dist-info | cut -d- -f2 > "$WORK/app/yt-dlp.txt"
cp python/bridge.py "$WORK/app/"

if [ "$SYSTEM" = windows ]; then
  curl -fsSL --retry 5 -o "$WORK/python.nupkg" "https://api.nuget.org/v3-flatcontainer/python/$VERSION/python.$VERSION.nupkg"
  echo "$SHA  $WORK/python.nupkg" | sha256sum -c - >/dev/null
  unzip -qo "$WORK/python.nupkg" 'tools/*' -d "$WORK/python"
  cd "$WORK/python/tools"
  rm -rf Lib/{site-packages,ensurepip,venv,idlelib,tkinter,turtledemo,turtle.py,pydoc_data,_pyrepl,lib2to3,test,__phello__} DLLs/{python.cat,winsound.pyd,_wmi.pyd,_multiprocessing.pyd,_tkinter.pyd,_test*} DLLs/{tcl,tk}*
  "$OWN" -I -m compileall -q -b -j0 Lib
  find Lib \( -name '*.py' -o -name __pycache__ \) -prune -exec rm -rf {} +
  stored Lib "$WORK/app/python313.zip"
  # pythonw has no console window. With this list next to it, Python looks nowhere else on the computer.
  cp pythonw.exe python3.dll python313.dll vcruntime140.dll vcruntime140_1.dll LICENSE.txt "$WORK/app/"
  cp -r DLLs "$WORK/app/"
  printf 'python313.zip\nDLLs\n' > "$WORK/app/python313._pth"
  cd - >/dev/null
else
  ln -s "$OWN" "$WORK/app/python"
fi
rm -rf "$OUT"; mv "$WORK/app" "$OUT"
echo "$OUT: $(du -sh "$OUT" | cut -f1), $(find "$OUT" -type f | wc -l) files"
