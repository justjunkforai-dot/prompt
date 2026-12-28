# Source this. Uses the newest installed Xcode: apps built with it get iOS's current look.
newest=$(ls -d /Applications/Xcode_[0-9]*.app 2>/dev/null | grep -viE 'beta|_rc' | sort -V | tail -n 1)
[ -n "$newest" ] && export DEVELOPER_DIR="$newest/Contents/Developer"
xcodebuild -version
