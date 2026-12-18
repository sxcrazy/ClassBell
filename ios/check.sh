#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
javac -encoding UTF-8 -d "$work" app/src/cn/xiaomeng/bell/SchoolXls.java tests/XlsTests.java ios/Tests/Fixture.java
java -cp "$work" cn.xiaomeng.bell.Fixture "$work/full.xls" "$work/mini.xls"
xcrun --sdk macosx swiftc -target "$(uname -m)-apple-macosx14.0" -swift-version 5 -parse-as-library -I ios/Support \
  -Xcc "-I$(xcrun --sdk macosx --show-sdk-path)/usr/include/libxml2" \
  ios/ClassBell/Core/*.swift ios/Tests/Checks.swift -lxml2 -o "$work/check"
"$work/check" "$work/full.xls"
"$work/check" "$work/mini.xls"
