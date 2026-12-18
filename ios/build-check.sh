#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
stage=${1:-all}
if [[ "$stage" == all ]]; then
    work=$(mktemp -d)
    trap 'rm -rf "$work"' EXIT
else
    work="${RUNNER_TEMP:?CI only}/ClassBell"
    mkdir -p "$work"
fi
project=( -project ios/ClassBell.xcodeproj -scheme ClassBell -derivedDataPath "$work/build" )
xcodebuild -version
if [[ "$stage" == all || "$stage" == release ]]; then
    xcodebuild -quiet "${project[@]}" -configuration Release -destination 'generic/platform=iOS' CODE_SIGNING_ALLOWED=NO build
fi
if [[ "$stage" == all || "$stage" == simulator ]]; then
    xcodebuild -quiet "${project[@]}" -configuration Debug -destination 'generic/platform=iOS Simulator' build
fi
if [[ "$stage" != all && "$stage" != launch ]]; then exit 0; fi
python3 ios/Tests/launch.py "$work/build/Build/Products/Debug-iphonesimulator/ClassBell.app"
