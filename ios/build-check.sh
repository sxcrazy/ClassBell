#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
work=$(mktemp -d)
device=""
cleanup() {
    if [[ -n "$device" ]]; then xcrun simctl shutdown "$device" || true; fi
    rm -rf "$work"
}
trap cleanup EXIT
project=( -project ios/ClassBell.xcodeproj -scheme ClassBell -derivedDataPath "$work/build" )
xcodebuild -version
xcodebuild -quiet "${project[@]}" -configuration Release -destination 'generic/platform=iOS' CODE_SIGNING_ALLOWED=NO build
xcodebuild -quiet "${project[@]}" -configuration Debug -destination 'generic/platform=iOS Simulator' build
device=$(xcrun simctl list devices available -j | python3 -c '
import json,sys
devices=json.load(sys.stdin)["devices"]
print(next(d["udid"] for k in sorted(devices,reverse=True) if "iOS-" in k for d in devices[k] if "iPhone" in d["name"]))
')
xcrun simctl boot "$device" || xcrun simctl list devices booted
xcrun simctl bootstatus "$device" -b
app="$work/build/Build/Products/Debug-iphonesimulator/ClassBell.app"
xcrun simctl install "$device" "$app"
bundle=cn.xiaomeng.bell.ios
container=$(xcrun simctl get_app_container "$device" "$bundle" data)
rm -f "$container/Documents/ready"
xcrun simctl launch "$device" "$bundle" -smoke
for i in {1..45}; do
    if [[ -f "$container/Documents/ready" ]] && grep -q ClassBell "$container/Documents/ready"; then
        echo "PASS iOS simulator rendered Home"
        exit 0
    fi
    sleep 1
done
echo "App did not reach Home" >&2
exit 1
