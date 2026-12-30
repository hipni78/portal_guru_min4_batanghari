#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
src=app/src/main/java/id/min4/belloutputpilot
files=("$src"/{Lease,UnifiedGate,AlarmController,SpecialEnvelope,PlaybackArbiter,AudioHub,DryRunAudioProbe,PlaybackLifecycle,TtsVoicePolicy}.java tools/{UnifiedJvmCheck,PlaybackArbiterTest,IntegratedAudioJvmCheck,PlaybackLifecycleTest,TtsVoicePolicyTest}.java)
if command -v javac >/dev/null; then javac -source 17 -target 17 -d "$tmp" "${files[@]}"
else java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -d "$tmp" "${files[@]}"; fi
java -cp "$tmp" id.min4.belloutputpilot.UnifiedJvmCheck
java -cp "$tmp" id.min4.belloutputpilot.PlaybackArbiterTest
java -cp "$tmp" id.min4.belloutputpilot.IntegratedAudioJvmCheck
java -cp "$tmp" id.min4.belloutputpilot.PlaybackLifecycleTest
java -Djava.locale.useOldISOCodes=false -cp "$tmp" id.min4.belloutputpilot.TtsVoicePolicyTest
java -Djava.locale.useOldISOCodes=true -cp "$tmp" id.min4.belloutputpilot.TtsVoicePolicyTest
