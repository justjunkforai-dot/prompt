#!/bin/bash
# Puts the downloader (shared with the iPhone app) and the packages it needs where the build looks for them.
set -euo pipefail
cd "$(dirname "$0")/.."
../Transformer/scripts/get-downloader.sh packages >/dev/null
rm -rf build/python
mkdir -p build
cp -r ../Transformer/build/python/packages build/python
cp ../Transformer/Downloader/*.py build/python/
find build/python -name __pycache__ -prune -exec rm -rf {} + -o -name '*.data' -prune -exec rm -rf {} +
du -sh build/python
