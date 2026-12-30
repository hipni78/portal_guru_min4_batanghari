#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
mapfile -t src < <(find app/src/main/java tools/mock-android -name '*.java' -print)
if command -v javac >/dev/null; then javac -source 17 -target 17 -d "$tmp" "${src[@]}" tools/AndroidAdapterMockCheck.java
else java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -d "$tmp" "${src[@]}" tools/AndroidAdapterMockCheck.java; fi
java -cp "$tmp" id.min4.bellgatepilot.AndroidAdapterMockCheck
