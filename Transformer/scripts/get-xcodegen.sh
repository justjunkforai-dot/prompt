# Source this. Puts XcodeGen on PATH from its official release (Homebrew compiles it from source on Intel Macs).
if ! command -v xcodegen >/dev/null; then
  XCODEGEN=$(mktemp -d)
  curl -fsSL --retry 5 -o "$XCODEGEN/xcodegen.zip" https://github.com/yonaskolb/XcodeGen/releases/download/2.45.3/xcodegen.zip
  echo "0c90f4d28ca57335f9fa78cf5bf6dabfe20a232036dabe36de2eef79cb7c0878  $XCODEGEN/xcodegen.zip" | shasum -a 256 -c - || exit 1
  unzip -q "$XCODEGEN/xcodegen.zip" -d "$XCODEGEN"
  export PATH="$XCODEGEN/xcodegen/bin:$PATH"
fi
