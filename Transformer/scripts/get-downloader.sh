#!/bin/bash
# Fetches what the link downloader needs into build/python: Python for iOS (unless "packages" is given) and its packages.
set -euo pipefail
cd "$(dirname "$0")/.."
OUT=build/python
mkdir -p "$OUT"
if [ ! -d "$OUT/packages" ]; then
  WHEELS=$(mktemp -d); STAGE=$(mktemp -d)
  python3 -m pip download --quiet --disable-pip-version-check --no-deps --require-hashes -r Downloader/requirements.txt -d "$WHEELS" \
    --platform any --python-version 313 --implementation py --abi none --only-binary=:all:
  for wheel in "$WHEELS"/*.whl; do unzip -qo "$wheel" -d "$STAGE"; done
  mv "$STAGE" "$OUT/packages"
fi
if [ "${1:-}" != packages ] && [ ! -d "$OUT/Python.xcframework" ]; then
  STAGE=$(mktemp -d)
  curl -fsSL --retry 5 -o "$STAGE/python.tgz" https://github.com/beeware/Python-Apple-support/releases/download/3.13-b16/Python-3.13-iOS-support.b16.tar.gz
  echo "22b96f3d0c3663225f078556b036d2ee6ce3ff98c885706585240681335c71ea  $STAGE/python.tgz" | shasum -a 256 -c - >/dev/null
  tar xzf "$STAGE/python.tgz" -C "$STAGE"
  mv "$STAGE/Python.xcframework" "$OUT/"
fi
ls "$OUT"
