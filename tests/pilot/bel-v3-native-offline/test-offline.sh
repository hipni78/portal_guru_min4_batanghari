#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
node tools/vectors.cjs "$tmp/vectors.properties"
src=app/src/main/java/id/min4/bellofflinepilot
if command -v javac >/dev/null; then javac -source 17 -target 17 -d "$tmp" "$src/Lease.java" "$src/LocalGate.java" tools/OfflineJvmCheck.java
else java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -d "$tmp" "$src/Lease.java" "$src/LocalGate.java" tools/OfflineJvmCheck.java; fi
java -cp "$tmp" id.min4.bellofflinepilot.OfflineJvmCheck "$tmp/vectors.properties"
