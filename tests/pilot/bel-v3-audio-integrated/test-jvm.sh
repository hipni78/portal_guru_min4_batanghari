#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
src=app/src/main/java/id/min4/bellaudiopilot
files=("$src"/{Lease,UnifiedGate,AlarmController,SpecialEnvelope,PlaybackArbiter,AudioHub,DryRunAudioProbe}.java tools/{UnifiedJvmCheck,PlaybackArbiterTest,IntegratedAudioJvmCheck}.java)
if command -v javac >/dev/null; then javac -source 17 -target 17 -d "$tmp" "${files[@]}"
else java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -d "$tmp" "${files[@]}"; fi
java -cp "$tmp" id.min4.bellaudiopilot.UnifiedJvmCheck
java -cp "$tmp" id.min4.bellaudiopilot.PlaybackArbiterTest
java -cp "$tmp" id.min4.bellaudiopilot.IntegratedAudioJvmCheck
