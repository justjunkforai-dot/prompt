#!/bin/bash
# Compiles every Swift file without linking, with the default Xcode and with the newest one.
set -uo pipefail
cd "$(dirname "$0")/.."
TMP=$(mktemp -d)
curl -fsSL --retry 5 https://github.com/libarchive/libarchive/releases/download/v3.8.1/libarchive-3.8.1.tar.gz | tar xz -C "$TMP" --strip-components=1
mkdir -p "$TMP/yams"
echo 'public func load(yaml: String) throws -> Any? { nil }' > "$TMP/yams/Yams.swift"
status=0
newest=$(ls -d /Applications/Xcode_[0-9]*.app | grep -viE 'beta|_rc' | sort -V | tail -n 1)
for xcode in "$(xcode-select -p | sed 's|/Contents/Developer||')" "$newest"; do
  export DEVELOPER_DIR="$xcode/Contents/Developer"
  SDK=$(xcrun --sdk iphonesimulator --show-sdk-path) || continue
  echo "== $xcode — $SDK"
  flags=(-sdk "$SDK" -target arm64-apple-ios16.0-simulator -swift-version 5)
  (cd "$TMP/yams" && xcrun swiftc "${flags[@]}" -emit-module -module-name Yams Yams.swift) || { status=1; continue; }
  xcrun swiftc "${flags[@]}" -typecheck -D DEBUG -module-name Transformer -parse-as-library -I "$TMP/yams" -import-objc-header Native/Bridging.h \
    -Xcc -I"$TMP/libarchive" -Xcc -I"$SDK/usr/include/libxml2" $(find App -name '*.swift') 2>&1 | grep -E "error|warning: (var|imm|unused|no )" -A3 | head -n 150
  [ "${PIPESTATUS[0]}" -eq 0 ] || status=1
done
exit $status
